package com.xiaomi.transitisland.watch;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.xiaomi.transitisland.AppLog;
import com.xiaomi.transitisland.AppPrefs;
import com.xiaomi.transitisland.CityPalette;
import com.xiaomi.transitisland.CityStations;
import com.xiaomi.transitisland.IslandSender;
import com.xiaomi.transitisland.MemoryFocusSender;
import com.xiaomi.transitisland.MemoryStore;
import com.xiaomi.transitisland.NavState;
import com.xiaomi.transitisland.RouteConfig;
import com.xiaomi.transitisland.TripOrigin;
import com.xiaomi.xms.wearable.Wearable;
import com.xiaomi.xms.wearable.auth.AuthApi;
import com.xiaomi.xms.wearable.auth.Permission;
import com.xiaomi.xms.wearable.message.MessageApi;
import com.xiaomi.xms.wearable.message.OnMessageReceivedListener;
import com.xiaomi.xms.wearable.node.Node;
import com.xiaomi.xms.wearable.node.NodeApi;
import com.xiaomi.xms.wearable.service.OnServiceConnectionListener;
import com.xiaomi.xms.wearable.service.ServiceApi;
import com.xiaomi.xms.wearable.tasks.OnFailureListener;
import com.xiaomi.xms.wearable.tasks.OnSuccessListener;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 手表互联桥：把手机端已持久化的行程状态推送到红米手表6 的自绘行程卡快应用。
 *
 * 设计原则（重要）：
 * 1. 完全不修改宿主 App 原有任何代码与 dex，仅新增本模块（classes5.dex）。
 * 2. 入口是新增的 WatchProvider（ContentProvider，进程启动即创建）。
 * 3. 通过 SharedPreferences 变更监听感知行程变化，不使用轮询，不做侵入式 Hook。
 * 4. 所有入口方法全部 try/catch，绝不向上抛异常，避免影响宿主 App 稳定性。
 */
public final class WatchBridge {

    private static final String TAG = "TransitWatch";
    private static final String PREFS = "trip_state";
    private static final String KEY = "json";
    /** v1.6.22：码号多卡片列表已迁到 MemoryStore（memory_state/list），此处仅保留兼容键名 */
    private static final String MEMORY_PREFS = "memory_state";
    private static final String MEMORY_KEY = "json";
    /** v1.6.22：手表点动作按钮 → 通知小爱进程撤岛卡的广播（Hook 侧动态注册接收器） */
    public static final String ACTION_MEMORY_CLOSE = "com.xiaomi.transitisland.action.MEMORY_CLOSE";
    private static final String VOICE_PKG = "com.miui.voiceassist";
    /** v1.6.10：手表端上报的自身版本号落盘用（进程被杀后设备卡仍能显示上次已知版本） */
    private static final String INFO_PREFS = "watch_info";
    private static final String KEY_VER = "app_ver";
    private static final String KEY_VC = "app_vc";
    private static final String KEY_APP = "app_name";
    /** 手表最近一次请求距今超过该毫秒数，视为未在查看行程卡，停止主动推送 */
    private static final long PUSH_WINDOW_MS = 90000L;

    private static Context sCtx;
    private static Handler sMain;
    private static SharedPreferences sPrefs;
    private static volatile boolean sInit;
    private static volatile String sNodeId;
    /** v1.6.1：SDK Node.name（设备显示名，如 REDMI Watch 6），仅用于展示 */
    private static volatile String sNodeName;
    /** v1.6.10：手表端快应用版本（由手表端连接/每次取数时上报），未上报为 null */
    private static volatile String sWatchAppVer;
    private static volatile int sWatchAppVc;
    private static volatile String sWatchAppName;
    /** 手机端设置页“同步超级小爱码号”开关，由 AppPrefs 本地读取 */
    private static volatile WatchInfoListener sInfoListener;
    private static volatile boolean sListening;
    private static volatile boolean sBinding;
    private static volatile long sLastWatchTs;
    /** v1.6.27：上次互联权限复核时刻（手表重装会重置授权，需周期性复核） */
    private static volatile long sLastPermCheck;
    private static Runnable sPending;
    /** v1.7.11：按用户设置的秒数周期同步手表（1~5 秒，默认 1 秒） */
    private static Runnable sPeriodic;
    private static int sPeriodicSec = -1;
    /** v1.6.24：码号上岛时节点尚未绑定，待绑定成功后补拉手表码号页 */
    private static volatile boolean sPendingMemoryLaunch;

    /** v1.6.10：手表端版本等信息变化时回调（主线程），供设备卡即时刷新 */
    public interface WatchInfoListener {
        void onWatchInfoChanged();
    }

    private WatchBridge() {
    }

    /** 由 WatchProvider.onCreate 调用，进程启动即执行 */
    public static synchronized void init(Context ctx) {
        if (sInit) {
            return;
        }
        try {
            if (ctx == null) {
                return;
            }
            Context app = ctx.getApplicationContext();
            sCtx = (app != null) ? app : ctx;
            sMain = new Handler(Looper.getMainLooper());
            sInit = true;
            Log.i(TAG, "bridge init");
            loadWatchAppInfo();
            registerPrefsListener();
            registerServiceListener();
            schedulePeriodicSync();
        } catch (Throwable t) {
            Log.e(TAG, "init failed", t);
        }
    }

    /** 监听行程状态写入：宿主 App 每次 save 都会触发，无需改动其代码 */
    private static void registerPrefsListener() {
        try {
            sPrefs = sCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            sPrefs.registerOnSharedPreferenceChangeListener(sPrefsListener);
            Log.i(TAG, "prefs listener installed");
        } catch (Throwable t) {
            Log.e(TAG, "registerPrefsListener failed", t);
        }
    }

    private static final SharedPreferences.OnSharedPreferenceChangeListener sPrefsListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                    try {
                        if (KEY.equals(key)) {
                            schedulePush();
                        }
                    } catch (Throwable t) {
                        Log.e(TAG, "prefs change failed", t);
                    }
                }
            };

    private static void schedulePush() {
        if (sMain == null) {
            return;
        }
        if (sPending != null) {
            sMain.removeCallbacks(sPending);
        }
        sPending = new Runnable() {
            @Override
            public void run() {
                sPending = null;
                try {
                    if (sNodeId == null) {
                        bindNode();
                        return;
                    }
                    long now = System.currentTimeMillis();
                    if (now - sLastWatchTs > PUSH_WINDOW_MS) {
                        // 手表未在查看行程卡，不主动推送，等它来取
                        return;
                    }
                    sendText(buildTripJson());
                } catch (Throwable t) {
                    Log.e(TAG, "push failed", t);
                }
            }
        };
        sMain.postDelayed(sPending, 400L);
    }

    /** v1.7.11：读取当前同步间隔并按周期向手表推送（仅手表近期活跃时发送）。 */
    private static void schedulePeriodicSync() {
        if (sMain == null || sCtx == null) return;
        try {
            if (sPeriodic != null) {
                sMain.removeCallbacks(sPeriodic);
                sPeriodic = null;
            }
            final int sec = AppPrefs.watchSyncSec(sCtx);
            sPeriodicSec = sec;
            sPeriodic = new Runnable() {
                @Override
                public void run() {
                    if (sMain == null || sCtx == null) return;
                    int cur = sPeriodicSec;
                    try {
                        cur = AppPrefs.watchSyncSec(sCtx);
                        if (cur != sPeriodicSec) {
                            schedulePeriodicSync();
                            return;
                        }
                        if (sNodeId != null
                                && System.currentTimeMillis() - sLastWatchTs <= PUSH_WINDOW_MS) {
                            sendSyncConfig();
                            sendText(buildTripJson());
                        }
                    } catch (Throwable t) {
                        Log.e(TAG, "periodic sync failed", t);
                    }
                    if (sMain != null && sPeriodic == this) {
                        long delay = Math.max(1, cur) * 1000L;
                        sMain.postDelayed(this, delay);
                    }
                }
            };
            sMain.postDelayed(sPeriodic, Math.max(1, sec) * 1000L);
            Log.i(TAG, "periodic sync every " + sec + "s");
        } catch (Throwable t) {
            Log.e(TAG, "schedulePeriodicSync failed", t);
        }
    }

    /** v1.7.11：设置页修改间隔后立即重排定时器并把新间隔下发给手表。 */
    public static void onSyncIntervalChanged() {
        try {
            schedulePeriodicSync();
            if (sNodeId != null) {
                sendSyncConfig();
                sendText(buildTripJson());
            }
        } catch (Throwable t) {
            Log.e(TAG, "onSyncIntervalChanged failed", t);
        }
    }

    /** v1.7.11：下发手表查询间隔命令（sync_config），手表端据此重设轮询定时器。 */
    private static void sendSyncConfig() {
        if (sCtx == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("type", "sync_config");
            o.put("syncSec", AppPrefs.watchSyncSec(sCtx));
            sendText(o.toString());
        } catch (Throwable t) {
            Log.e(TAG, "sendSyncConfig failed", t);
        }
    }

    private static void registerServiceListener() {
        try {
            ServiceApi sp = Wearable.getServiceApi(sCtx);
            sp.registerServiceConnectionListener(new OnServiceConnectionListener() {
                @Override
                public void onServiceConnected() {
                    Log.i(TAG, "service connected");
                    bindNode();
                }

                @Override
                public void onServiceDisconnected() {
                    Log.i(TAG, "service disconnected");
                    sNodeId = null;
                    sNodeName = null;
                    sListening = false;
                }
            });
        } catch (Throwable t) {
            Log.e(TAG, "registerServiceListener failed", t);
        }
    }

    private static void bindNode() {
        if (sBinding || sCtx == null) {
            return;
        }
        sBinding = true;
        try {
            NodeApi api = Wearable.getNodeApi(sCtx);
            api.getConnectedNodes()
                    .addOnSuccessListener(new OnSuccessListener<List<Node>>() {
                        @Override
                        public void onSuccess(List<Node> nodes) {
                            sBinding = false;
                            try {
                                if (nodes == null || nodes.isEmpty()) {
                                    Log.w(TAG, "no connected node");
                                    return;
                                }
                                Node node = nodes.get(0);
                                if (node == null || node.id == null) {
                                    return;
                                }
                                sNodeId = node.id;
                                String rawName = node.name;
                                sNodeName = (rawName == null || rawName.trim().isEmpty())
                                        ? null : rawName.trim();
                                Log.i(TAG, "node=" + node.id + " name=" + node.name);
                                ensurePermission(node.id);
                                addMessageListener(node.id);
                                // 码号上岛时节点还没绑上：绑定成功后补拉一次码号页
                                if (sPendingMemoryLaunch) {
                                    sPendingMemoryLaunch = false;
                                    launchWatchApp("pages/memory");
                                }
                            } catch (Throwable t) {
                                Log.e(TAG, "node handling failed", t);
                            }
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            sBinding = false;
                            Log.w(TAG, "getConnectedNodes failed: " + e);
                        }
                    });
        } catch (Throwable t) {
            sBinding = false;
            Log.e(TAG, "bindNode failed", t);
        }
    }

    private static void ensurePermission(final String nodeId) {
        try {
            AuthApi auth = Wearable.getAuthApi(sCtx);
            auth.checkPermission(nodeId, Permission.DEVICE_MANAGER)
                    .addOnSuccessListener(new OnSuccessListener<Boolean>() {
                        @Override
                        public void onSuccess(Boolean granted) {
                            if (granted == null || !granted.booleanValue()) {
                                requestPermission(nodeId);
                            }
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            Log.w(TAG, "checkPermission failed: " + e);
                            requestPermission(nodeId);
                        }
                    });
        } catch (Throwable t) {
            Log.e(TAG, "ensurePermission failed", t);
        }
    }

    private static void requestPermission(String nodeId) {
        try {
            Wearable.getAuthApi(sCtx)
                    .requestPermission(nodeId, Permission.DEVICE_MANAGER, Permission.NOTIFY)
                    .addOnSuccessListener(new OnSuccessListener<Permission[]>() {
                        @Override
                        public void onSuccess(Permission[] permissions) {
                            Log.i(TAG, "permission granted");
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            Log.w(TAG, "requestPermission failed: " + e);
                        }
                    });
        } catch (Throwable t) {
            Log.e(TAG, "requestPermission failed", t);
        }
    }

    private static void addMessageListener(String nodeId) {
        if (sListening) {
            return;
        }
        try {
            MessageApi api = Wearable.getMessageApi(sCtx);
            api.addListener(nodeId, sMessageListener)
                    .addOnSuccessListener(new OnSuccessListener<Void>() {
                        @Override
                        public void onSuccess(Void v) {
                            sListening = true;
                            Log.i(TAG, "message listener installed");
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            Log.w(TAG, "addListener failed: " + e);
                        }
                    });
        } catch (Throwable t) {
            Log.e(TAG, "addListener failed", t);
        }
    }

    private static final OnMessageReceivedListener sMessageListener = new OnMessageReceivedListener() {
        @Override
        public void onMessageReceived(String nodeId, byte[] message) {
            try {
                if (message == null) {
                    return;
                }
                sLastWatchTs = System.currentTimeMillis();
                String text = new String(message, "UTF-8");
                JSONObject req;
                try {
                    req = new JSONObject(text);
                } catch (Throwable bad) {
                    Log.w(TAG, "bad request payload");
                    return;
                }
                // v1.6.10：手表端版本号随每条上行消息携带（连接时另有 app_info）。
                // 必须放在"节点未就绪"早退之前处理，否则刚连上那一帧的版本上报会丢
                saveWatchAppInfo(req);

                // v1.6.27：手表快应用冷启动/卸载重装后重连会先发 app_info —— 视为一次会话开始：
                // 复核互联权限（重装会重置授权，否则下行 sendMessage 静默失败）、
                // 清空高铁指纹并全量补推，根治"重装手表后不再同步"
                if ("app_info".equals(req.optString("type", ""))) {
                    onWatchSessionStart();
                } else if (System.currentTimeMillis() - sLastPermCheck > 300000L) {
                    sLastPermCheck = System.currentTimeMillis();
                    if (sNodeId != null) {
                        ensurePermission(sNodeId);
                    }
                }

                if (sNodeId == null) {
                    // 1.4.4：服务刚重连、节点 id 还没拿到时先别丢请求，立刻补绑定，
                    // 等节点就绪后手表下一轮（5s）请求即可正常应答
                    bindNode();
                    return;
                }
                String type = req.optString("type", "");
                if ("get_trip_info".equals(type) || "get_trip".equals(type)) {
                    sendSyncConfig();
                    sendText(buildTripJson());
                    pushMemoryFrames();
                    // v1.6.26：首页 3s 兜底轮询顺带刷新高铁卡（现算过期）
                    pushTrainFrame();
                } else if ("get_train_info".equals(type)) {
                    pushTrainFrame();
                } else if ("ping".equals(type)) {
                    try {
                        JSONObject pong = new JSONObject();
                        pong.put("type", "pong");
                        if (sCtx != null) pong.put("syncSec", AppPrefs.watchSyncSec(sCtx));
                        sendText(pong.toString());
                    } catch (Throwable ignore) {
                        sendText("{\"type\":\"pong\"}");
                    }
                } else if ("memory_hide".equals(type)) {
                    // v1.6.22：手表端点「删除」→ 只在手表侧隐藏，手机端岛卡不受影响
                    MemoryStore.hide(sCtx, req.optString("fp", ""));
                    Log.i(TAG, "memory_hide fp=" + req.optString("fp", ""));
                    pushMemoryFrames();
                } else if ("memory_action".equals(type)) {
                    // v1.6.22：手表端点右侧动作按钮 → 手机同步关闭该码号
                    handleMemoryAction(req);
                }
            } catch (Throwable t) {
                Log.e(TAG, "onMessageReceived failed", t);
            }
        }
    };

    // ============ v1.6.10：手表端版本号接收 / 落盘 / 通知 ============

    /**
     * 从上行消息里取出手表端上报的版本号（字段 v / vc / app）。
     * 手表端 1.6.4+ 在连接建立时发 {type:'app_info'}，并且每次 get_trip_info 都带上同一组字段。
     */
    private static void saveWatchAppInfo(JSONObject req) {
        try {
            if (req == null) {
                return;
            }
            String ver = req.optString("v", "");
            if (ver == null || ver.trim().isEmpty()) {
                return;
            }
            ver = ver.trim();
            int vc = req.optInt("vc", 0);
            String name = req.optString("app", "");
            boolean changed = !ver.equals(sWatchAppVer) || vc != sWatchAppVc;
            sWatchAppVer = ver;
            sWatchAppVc = vc;
            if (name != null && !name.trim().isEmpty()) {
                sWatchAppName = name.trim();
            }
            if (changed) {
                Log.i(TAG, "watch app info: v=" + ver + " vc=" + vc + " app=" + sWatchAppName);
                persistWatchAppInfo();
                notifyWatchInfoChanged();
            }
        } catch (Throwable t) {
            Log.e(TAG, "saveWatchAppInfo failed", t);
        }
    }

    private static void persistWatchAppInfo() {
        try {
            if (sCtx == null) {
                return;
            }
            sCtx.getSharedPreferences(INFO_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_VER, sWatchAppVer)
                    .putInt(KEY_VC, sWatchAppVc)
                    .putString(KEY_APP, sWatchAppName)
                    .apply();
        } catch (Throwable t) {
            Log.e(TAG, "persistWatchAppInfo failed", t);
        }
    }

    private static void loadWatchAppInfo() {
        try {
            if (sCtx == null) {
                return;
            }
            SharedPreferences sp = sCtx.getSharedPreferences(INFO_PREFS, Context.MODE_PRIVATE);
            String ver = sp.getString(KEY_VER, null);
            if (ver != null && !ver.isEmpty()) {
                sWatchAppVer = ver;
            }
            sWatchAppVc = sp.getInt(KEY_VC, 0);
            String name = sp.getString(KEY_APP, null);
            if (name != null && !name.isEmpty()) {
                sWatchAppName = name;
            }
        } catch (Throwable t) {
            Log.e(TAG, "loadWatchAppInfo failed", t);
        }
    }

    private static void notifyWatchInfoChanged() {
        final WatchInfoListener l = sInfoListener;
        if (l == null) {
            return;
        }
        if (sMain != null) {
            sMain.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        l.onWatchInfoChanged();
                    } catch (Throwable t) {
                        Log.e(TAG, "watch info listener failed", t);
                    }
                }
            });
        }
    }

    /** v1.6.10：页面在 onResume 注册、onPause 注销，收到上报后刷新设备卡 */
    public static void setWatchInfoListener(WatchInfoListener l) {
        sInfoListener = l;
    }

    /** v1.6.10：手表端快应用版本号（versionName）；从未上报返回 null */
    public static String watchAppVersion() {
        return sWatchAppVer;
    }

    /** v1.6.10：手表端快应用 versionCode；未上报返回 0 */
    public static int watchAppVersionCode() {
        return sWatchAppVc;
    }

    /** v1.6.10：手表端快应用名（WatchTransit）；未上报返回 null */
    public static String watchAppName() {
        return sWatchAppName;
    }

    private static void sendText(String text) {
        String id = sNodeId;
        if (id == null || text == null) {
            return;
        }
        try {
            MessageApi api = Wearable.getMessageApi(sCtx);
            api.sendMessage(id, text.getBytes("UTF-8"))
                    .addOnSuccessListener(new OnSuccessListener<Void>() {
                        @Override
                        public void onSuccess(Void v) {
                            Log.i(TAG, "trip payload sent");
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            Log.w(TAG, "sendMessage failed: " + e);
                        }
                    });
        } catch (Throwable t) {
            Log.e(TAG, "sendText failed", t);
        }
    }

    /**
     * 1.4.4：通知手表端行程已结束。
     * 手动结束会清空 trip_state，手表下次请求会读到空状态并回落成"未开始导航"，
     * 所以必须在清理前先推一帧明确的结束帧。
     */
    public static void notifyTripEnd() {
        // v1.6.15：trip_end 附带 exitApp——手表端展示结束卡 3 秒后自动退出快应用，
        // 修行程结束后手表停留在未开始行程页持续耗电（用户实测反馈）
        sendText("{\"type\":\"trip_end\",\"exitApp\":true}");
    }

    /**
     * v1.6.22：行程状态每帧更新后立即推手表（不等手表轮询）。
     *
     * 联动（Root）模式下行程不写 trip_state，prefs 监听不会触发，
     * 手表只能靠 5 秒轮询取数 —— 这就是"手表比手机慢一站"的根因。
     * 这里在 IslandSender.send() 末尾直接推一帧，把延迟压到推送链路本身。
     */
    public static void notifyTripUpdate() {
        try {
            if (sNodeId == null) {
                bindNode();
                return;
            }
            sendText(buildTripJson());
        } catch (Throwable t) {
            Log.e(TAG, "notifyTripUpdate failed", t);
        }
    }

    /** 手机端 Root 模式 + 手机端码号同步开关同时满足时，才允许把小爱码号推到手表。 */
    public static boolean shouldPushMemory() {
        try {
            return sCtx != null && AppPrefs.isRootMode(sCtx) && AppPrefs.memorySyncEnabled(sCtx);
        } catch (Throwable t) {
            Log.e(TAG, "shouldPushMemory failed", t);
            return false;
        }
    }

    /** 小爱码号上岛：写入多卡片列表，拉起手表码号页并立即补推一帧。 */
    public static void notifyMemory(String json) {
        try {
            if (json == null || json.trim().isEmpty()) {
                return;
            }
            if (!shouldPushMemory()) {
                Log.i(TAG, "memory push skipped: root or local memory switch closed");
                return;
            }
            MemoryStore.add(sCtx, json);
            int r = launchWatchApp("pages/memory");
            pushMemoryFrames();
            // 节点未就绪导致首拉失败：挂起待绑定成功后补拉；同时 1.2s 后再拉一次，
            // 覆盖"快应用已在后台、launchWearApp 首帧未落到 memory 页"的竞态
            if (r == 0) {
                sPendingMemoryLaunch = true;
            }
            if (sMain == null) return;
            sMain.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        launchWatchApp("pages/memory");
                        pushMemoryFrames();
                    } catch (Throwable t) {
                        Log.e(TAG, "notifyMemory retry push failed", t);
                    }
                }
            }, 1200L);
        } catch (Throwable t) {
            Log.e(TAG, "notifyMemory failed", t);
        }
    }

    /** 小爱码号取消（无快照）：清空列表并通知手表。 */
    public static void notifyMemoryClear(String id) {
        notifyMemoryClear(id, null, "", "");
    }

    /**
     * 小爱码号取消：按快照移除对应卡片并通知手表。
     *
     * @param snapshot Hook 侧保留的岛卡快照（可为 null）
     * @param code     快照里的码号（用于手表端按码号定位卡片）
     * @param scene    快照里的场景
     */
    public static void notifyMemoryClear(String id, String snapshot, String code, String scene) {
        try {
            JSONObject out = new JSONObject();
            out.put("type", "memory_clear");
            out.put("id", id == null ? "" : id);
            if (code != null && !code.isEmpty()) {
                out.put("code", code);
            }
            if (scene != null && !scene.isEmpty()) {
                out.put("scene", scene);
            }
            sendText(out.toString());
            pushMemoryFrames();
        } catch (Throwable t) {
            Log.e(TAG, "notifyMemoryClear failed", t);
        }
    }

    /** 手机端关闭码号同步：清除本地列表并通知手表清空当前码号页。 */
    public static void clearMemorySyncSnapshot() {
        try {
            MemoryStore.clear(sCtx);
            MemoryStore.clearHidden(sCtx);
            MemoryFocusSender.cancel(sCtx);
            JSONObject out = new JSONObject();
            out.put("type", "memory_clear");
            out.put("id", "switch_off");
            sendText(out.toString());
        } catch (Throwable t) {
            Log.e(TAG, "clearMemorySyncSnapshot failed", t);
        }
    }

    /**
     * v1.6.22：手表端点右侧动作按钮（「已取餐/已取件/已完成」）→
     * 手机端同步关闭该码号：移除本地卡片 + 通知小爱进程撤掉对应岛卡。
     */
    private static void handleMemoryAction(JSONObject req) {
        try {
            String fp = req.optString("fp", "");
            String code = req.optString("code", "");
            String scene = req.optString("scene", "");
            String label = req.optString("label", "");
            String brandName = req.optString("brandName", "");
            String subtitle = req.optString("subtitle", "");
            // v1.6.57：fp / code+scene 精确匹配失败时，再按场景归一化与品牌副标题兜底，
            // 避免手表本地已乐观删卡、手机端 MemoryStore 未命中导致焦点通知残留。
            JSONObject removed = MemoryStore.removeByMatch(
                    sCtx, fp, code, scene, label, brandName, subtitle);
            boolean hit = removed != null;
            int remain = MemoryStore.visibleList(sCtx).length();
            String msg = "memory_action fp=" + fp + " code=" + code + " scene=" + scene
                    + " hit=" + hit + " remain=" + remain;
            Log.i(TAG, msg);
            AppLog.i("WatchBridge 手表完成动作 " + msg);
            requestVoiceClose(code, scene, fp, label, brandName, subtitle);
            // 命中删除时强制刷新焦点通知（绕过去重指纹，空列表会直接 cancel）；
            // 未命中时走普通 sync，避免把没删掉的卡重新弹一次岛。
            pushMemoryFrames(hit);
        } catch (Throwable t) {
            Log.e(TAG, "handleMemoryAction failed", t);
        }
    }

    /**
     * v1.6.48：焦点通知卡片按钮（手机端/表端「已取餐 / 已取件 / 已完成」）入口。
     * 走和手表动作按钮完全相同的完成链路：移除本地码号 → 通知小爱撤岛卡 →
     * 重新推送手表码号帧 → 刷新本应用的码号焦点通知。异常一律不外抛。
     */
    public static void completeMemory(Context ctx, String fp, String code, String scene,
                                      String label, String brandName, String subtitle) {
        try {
            if (sCtx == null) {
                if (ctx == null) return;
                sCtx = ctx.getApplicationContext();
                sMain = new Handler(Looper.getMainLooper());
            }
            // v1.6.57：与手表动作按钮统一走宽松匹配（中文 sceneLabel / fp 口径差异兜底）。
            JSONObject removed = MemoryStore.removeByMatch(
                    sCtx, fp, code, scene, label, brandName, subtitle);
            boolean hit = removed != null;
            int remain = MemoryStore.visibleList(sCtx).length();
            Log.i(TAG, "focus_action code=" + code + " scene=" + scene
                    + " hit=" + hit + " remain=" + remain);
            AppLog.i("WatchBridge 焦点通知完成动作 code=" + code + " hit=" + hit
                    + " remain=" + remain);
            requestVoiceClose(code, scene, fp, label, brandName, subtitle);
            pushMemoryFrames(hit);
        } catch (Throwable t) {
            Log.e(TAG, "completeMemory failed", t);
        }
    }

    /**
     * 通知小爱进程（Hook 侧动态注册的接收器）撤掉指定码号的岛卡通知。
     * 小爱进程不在时广播会被丢弃——此时手机端列表已移除，手表端同步刷新即可。
     * 接收器注册有竞态：首广播发不出时，400ms 后补发一次提高命中率。
     */
    private static void requestVoiceClose(final String code, final String scene, final String fp,
                                          final String label, final String brandName, final String subtitle) {
        try {
            if (sCtx == null) {
                return;
            }
            sendCloseBroadcast(code, scene, fp, label, brandName, subtitle);
            if (sMain != null) {
                sMain.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            sendCloseBroadcast(code, scene, fp, label, brandName, subtitle);
                        } catch (Throwable t) {
                            Log.e(TAG, "voice close retry failed", t);
                        }
                    }
                }, 400L);
            }
        } catch (Throwable t) {
            Log.e(TAG, "requestVoiceClose failed", t);
        }
    }

    private static void sendCloseBroadcast(String code, String scene, String fp,
                                           String label, String brandName, String subtitle) {
        try {
            if (sCtx == null) {
                return;
            }
            Intent i = new Intent(ACTION_MEMORY_CLOSE);
            i.setPackage(VOICE_PKG);
            i.putExtra("code", code == null ? "" : code);
            i.putExtra("scene", scene == null ? "" : scene);
            i.putExtra("fp", fp == null ? "" : fp);
            i.putExtra("label", label == null ? "" : label);
            i.putExtra("brandName", brandName == null ? "" : brandName);
            i.putExtra("subtitle", subtitle == null ? "" : subtitle);
            sCtx.sendBroadcast(i);
            Log.i(TAG, "voice close broadcast sent code=" + code);
        } catch (Throwable t) {
            Log.e(TAG, "sendCloseBroadcast failed", t);
        }
    }

    /** 下发码号帧：门控不满足发清空帧；否则发列表帧 + 兼容旧版的单条帧。 */
    private static void pushMemoryFrames() {
        pushMemoryFrames(false);
    }

    /**
     * v1.6.57：用户主动点「完成」且确实删掉条目时 forceFocus=true，
     * 绕开焦点通知的内容指纹去重，保证最后一条删除后通知被立即 cancel；
     * 其余被动刷新（Hook 撤卡 / 轮询）仍走普通 sync，避免无谓重弹岛。
     */
    private static void pushMemoryFrames(boolean forceFocus) {
        try {
            // v1.6.28（试验）：码号焦点通知随列表同步刷新（独立开关/独立通知 ID，
            // 只增不减——不影响下面原有的 memory_list / memory_info 推送）
            if (forceFocus) {
                MemoryFocusSender.forceSync(sCtx);
            } else {
                MemoryFocusSender.sync(sCtx);
            }
            if (!shouldPushMemory()) {
                sendText("{\"type\":\"memory_clear\",\"id\":\"gate_off\"}");
                return;
            }
            String list = buildMemoryListJson();
            if (list != null && !list.isEmpty()) {
                sendText(list);
            }
            String single = buildMemoryJson();
            if (single != null && !single.isEmpty()) {
                sendText(single);
            }
        } catch (Throwable t) {
            Log.e(TAG, "pushMemoryFrames failed", t);
        }
    }

    /** v1.6.27：高铁同步门控（Root + 本机开关）；不满足发清空帧让手表撤卡 */
    public static boolean shouldPushTrain() {
        try {
            return sCtx != null && AppPrefs.isRootMode(sCtx) && AppPrefs.trainSyncEnabled(sCtx);
        } catch (Throwable t) {
            Log.e(TAG, "shouldPushTrain failed", t);
            return false;
        }
    }

    private static void pushTrainFrame() {
        try {
            if (!shouldPushTrain()) {
                sendText("{\"type\":\"train_clear\",\"id\":\"gate_off\"}");
                return;
            }
            sendText(buildTrainJson());
        } catch (Throwable t) {
            Log.e(TAG, "pushTrainFrame failed", t);
        }
    }

    /** v1.6.27：主页开关打开时立即补推对应类别 */
    public static void syncMemoryNow() {
        try {
            pushMemoryFrames();
        } catch (Throwable t) {
            Log.e(TAG, "syncMemoryNow failed", t);
        }
    }

    public static void syncTrainNow() {
        try {
            pushTrainFrame();
        } catch (Throwable t) {
            Log.e(TAG, "syncTrainNow failed", t);
        }
    }

    /**
     * v1.6.27：手表会话开始（app_info 上行）——重装/冷启动后权限与缓存都已失效：
     * 复核互联授权、清高铁指纹、延迟 700ms 全量补推（等节点/权限就绪）。
     */
    private static void onWatchSessionStart() {
        Log.i(TAG, "watch session start: resync");
        sTrainFp = "";
        sLastPermCheck = System.currentTimeMillis();
        if (sNodeId != null) {
            ensurePermission(sNodeId);
        } else {
            bindNode();
        }
        if (sMain == null) {
            return;
        }
        sMain.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    if (sNodeId == null) {
                        return;
                    }
                    sendText(buildTripJson());
                    pushMemoryFrames();
                    pushTrainFrame();
                    Log.i(TAG, "session full push done");
                } catch (Throwable t) {
                    Log.e(TAG, "session full push failed", t);
                }
            }
        }, 700L);
    }

    /** v1.6.22：多码号列表帧（新 → 旧，已剔除手表侧删除项） */
    private static String buildMemoryListJson() {
        try {
            JSONArray items = MemoryStore.visibleList(sCtx);
            JSONObject out = new JSONObject();
            out.put("type", "memory_list");
            out.put("items", items);
            out.put("count", items.length());
            out.put("updatedAt", new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()));
            return out.toString();
        } catch (Throwable t) {
            Log.e(TAG, "buildMemoryListJson failed", t);
            return "";
        }
    }

    /** 兼容旧版手表端（1.7.7 及更早）：最新一条码号帧 */
    private static String buildMemoryJson() {
        try {
            JSONObject root = MemoryStore.newestVisible(sCtx);
            if (root == null) {
                return "";
            }
            if (root.optString("code", "").isEmpty()) {
                return "";
            }
            JSONObject out = new JSONObject(root.toString());
            out.put("type", "memory_info");
            out.put("updatedAt", new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()));
            return out.toString();
        } catch (Throwable t) {
            Log.e(TAG, "buildMemoryJson failed", t);
            return "";
        }
    }

    // ============ v1.6.26：智能助理高铁行程 train_info 下发 ============
    // 取证帧（SmartAssistantHook → TrainEvidenceAdapter）在此归一化：
    // 剔除已取消/已到达冷却项 → 按发车时间排序 → 手表直接渲染的字段（含中文日期/星期）。
    // 列表收缩到 0 时发 train_clear，手表同步撤卡。

    private static final Object TRAIN_LOCK = new Object();
    /** eventId → 原始取证 item；list 帧全量替换，bean 单条帧增量 upsert */
    private static final java.util.HashMap<String, JSONObject> TRAIN_RAW = new java.util.HashMap<>();
    private static volatile String sTrainFp = "";

    /** 取证入口：上游已按内容指纹 3s 去重；这里重建列表，指纹变化才推手表 */
    public static void onTrainEvidence(String json) {
        try {
            JSONObject root = new JSONObject(json);
            String type = root.optString("type", "list");
            synchronized (TRAIN_LOCK) {
                if ("item".equals(type)) {
                    JSONObject one = root.optJSONObject("item");
                    if (one != null) TRAIN_RAW.put(trainKey(one), one);
                } else {
                    JSONArray items = root.optJSONArray("items");
                    TRAIN_RAW.clear();
                    if (items != null) {
                        for (int i = 0; i < items.length(); i++) {
                            JSONObject o = items.optJSONObject(i);
                            if (o != null) TRAIN_RAW.put(trainKey(o), o);
                        }
                    }
                }
            }
            String frame = buildTrainJson();
            String fp = trainFpOf(frame);
            if (!fp.equals(sTrainFp)) {
                sTrainFp = fp;
                pushTrainFrame();
                Log.i(TAG, "train push items fp=" + fp);
            }
        } catch (Throwable t) {
            Log.e(TAG, "onTrainEvidence failed", t);
        }
    }

    private static String trainKey(JSONObject o) {
        String key = o.optString("eventId", "");
        return key.isEmpty() ? o.optString("trainNo") + "@" + o.optString("depTime") : key;
    }

    private static String trainFpOf(String frame) {
        try {
            JSONObject root = new JSONObject(frame);
            JSONArray items = root.optJSONArray("items");
            if (items == null) return "clear";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < items.length(); i++) {
                JSONObject o = items.optJSONObject(i);
                if (o == null) continue;
                sb.append(o.optString("no")).append('|')
                        .append(o.optString("status")).append('|')
                        .append(o.optString("gate")).append('|')
                        .append(o.optString("seat")).append('|')
                        .append(o.optLong("depMs")).append(';');
            }
            return sb.toString();
        } catch (Throwable t) {
            return "err";
        }
    }

    /** 手表 get_train_info 应答 / 首页轮询随 trip_info 附带：每次现算过期，保证到达后撤卡 */
    private static String buildTrainJson() {
        JSONObject out = new JSONObject();
        try {
            JSONArray arr = rebuildTrainItems();
            if (arr.length() == 0) {
                out.put("type", "train_clear");
            } else {
                out.put("type", "train_info");
                out.put("items", arr);
                out.put("ts", System.currentTimeMillis());
            }
        } catch (Throwable t) {
            Log.e(TAG, "buildTrainJson failed", t);
            out = new JSONObject();
            try {
                out.put("type", "train_clear");
            } catch (Throwable ignored) {
            }
        }
        return out.toString();
    }

    private static JSONArray rebuildTrainItems() {
        long now = System.currentTimeMillis();
        java.util.ArrayList<JSONObject> list = new java.util.ArrayList<>();
        synchronized (TRAIN_LOCK) {
            for (JSONObject o : TRAIN_RAW.values()) {
                String sid = o.optString("statusId", "");
                if ("Train_09_00".equals(sid)) continue; // 已取消/删除
                long depMs = epochMs(o.optLong("startTravelTime", -1), o.optString("depTime", ""), "yyyy/MM/dd HH:mm");
                long arrMs = epochMs(o.optLong("arriveTime", -1), o.optString("arrTime", ""), "yyyy/MM/dd HH:mm");
                if (arrMs <= 0) arrMs = parseMs(o.optString("eventEndTime", ""), "yyyy-MM-dd HH:mm");
                if (arrMs > 0 && arrMs < now - 5 * 60_000L) continue; // 已到达且冷却 5 分钟
                JSONObject n = new JSONObject();
                try {
                    n.put("no", o.optString("trainNo", ""));
                    n.put("from", o.optString("depStation", ""));
                    n.put("to", o.optString("arrStation", ""));
                    n.put("depMs", depMs);
                    n.put("arrMs", arrMs);
                    n.put("dep", fmtMs(depMs, "HH:mm", o.optString("depTime", ""), 11, 16));
                    n.put("arr", fmtMs(arrMs, "HH:mm", o.optString("arrTime", ""), 11, 16));
                    n.put("date", fmtMs(depMs, "yyyy/MM/dd", o.optString("depTime", ""), 0, 10));
                    n.put("dateShort", fmtMs(depMs, "M月d日", "", -1, -1));
                    n.put("week", fmtMs(depMs, "EEE", "", -1, -1));
                    String sn = o.optString("statusName", "");
                    String status = "Train_01_00".equals(sid) ? "待出行" : (sn.isEmpty() ? "待出行" : sn);
                    // 与手表 train 页 deriveTrainStatus 对齐：发车 1 分钟后上游仍停在
                    // “已进站/检票中”等滞后态时，下发层直接修正为“行程中”，
                    // 这样只直接显示 status 的手表首页高铁卡也能在 3s 轮询内同步。
                    status = deriveTrainStatus(status, depMs, arrMs, now);
                    n.put("status", status);
                    n.put("statusId", sid);
                    n.put("gate", o.optString("gate", ""));
                    n.put("seat", o.optString("seatNumber", ""));
                    n.put("room", o.optString("waitingRoom", ""));
                    n.put("delay", o.optString("delayDesc", ""));
                } catch (Throwable ignored) {
                }
                list.add(n);
            }
        }
        java.util.Collections.sort(list, new java.util.Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                return Long.compare(a.optLong("depMs"), b.optLong("depMs"));
            }
        });
        JSONArray arr = new JSONArray();
        for (int i = 0; i < list.size() && i < 5; i++) arr.put(list.get(i));
        return arr;
    }

    /** startTravelTime/arriveTime 为 epoch 秒（实机日志确认）；缺失时回退字符串解析 */
    private static long epochMs(long sec, String raw, String fmt) {
        if (sec > 0) return sec * 1000L;
        return parseMs(raw, fmt);
    }

    private static long parseMs(String s, String fmt) {
        if (s == null || s.isEmpty()) return 0L;
        try {
            return new SimpleDateFormat(fmt, Locale.CHINA).parse(s).getTime();
        } catch (Throwable t) {
            return 0L;
        }
    }

    private static String fmtMs(long ms, String fmt, String raw, int from, int to) {
        if (ms > 0) {
            try {
                return new SimpleDateFormat(fmt, Locale.CHINA).format(new Date(ms));
            } catch (Throwable ignored) {
            }
        }
        if (raw != null && from >= 0 && raw.length() >= to) return raw.substring(from, to);
        return raw == null ? "" : raw;
    }

    /** 终态（到达/取消/退票等）不做时间兜底覆盖 */
    private static final java.util.regex.Pattern TRAIN_FINAL_STATUS =
            java.util.regex.Pattern.compile("到达|到站|终点|已结束|行程结束|已完成|取消|退票|停运");
    /** 发车当天仍停留在购票票务态时，对齐焦点通知“列车发车提醒” */
    private static final java.util.regex.Pattern TRAIN_TICKET_STATUS =
            java.util.regex.Pattern.compile("已支付|待出行|已购票|购票成功|出票成功|未出行");

    /**
     * 高铁状态时间兜底，规则与手表端 train.ux deriveTrainStatus 保持一致：
     * 已过发车 60s 且未到到达后 10min 缓冲 → “行程中”；发车当天票务态 → “列车发车提醒”；
     * 终态与检票中/已进站等未到点状态原样返回。
     */
    private static String deriveTrainStatus(String raw, long depMs, long arrMs, long now) {
        String s = (raw == null || raw.isEmpty()) ? "待出行" : raw;
        if (TRAIN_FINAL_STATUS.matcher(s).find()) return s;
        if (depMs > 0 && now >= depMs + 60_000L) {
            if (arrMs <= 0 || now < arrMs + 600_000L) return "行程中";
        }
        if (depMs > 0) {
            java.util.Calendar cNow = java.util.Calendar.getInstance();
            cNow.setTimeInMillis(now);
            java.util.Calendar cDep = java.util.Calendar.getInstance();
            cDep.setTimeInMillis(depMs);
            boolean sameDay = cNow.get(java.util.Calendar.YEAR) == cDep.get(java.util.Calendar.YEAR)
                    && cNow.get(java.util.Calendar.DAY_OF_YEAR) == cDep.get(java.util.Calendar.DAY_OF_YEAR);
            if (sameDay && TRAIN_TICKET_STATUS.matcher(s).find()) return "列车发车提醒";
        }
        return s;
    }

    /** 供 UI 展示：手表节点是否已绑定（节点已绑定才可能收发消息） */
    public static boolean isWatchBound() {
        return sNodeId != null;
    }

    /** 供 UI 展示：手表最近一次请求的时刻（毫秒），0 表示从未请求 */
    public static long lastWatchTs() {
        return sLastWatchTs;
    }

    /** v1.6.1：供 UI 展示的设备显示名（SDK Node.name）；空/未连接返回 null */
    public static String watchName() {
        return sNodeName;
    }

    // ============ v1.4.9：拉起手表端快应用 ============
    // 小米穿戴 SDK 的 NodeApi.launchWearApp(nodeId, uri) 可以打开"与本 App 同包名同签名"的
    // 手表端应用；uri 决定打开哪一页，不是包名。
    // 手表端 manifest.package 与手机端 applicationId 同为 com.xiaomi.transitisland，天然匹配。

    /** 手表端 entry 页 uri（手表端 manifest router.entry = pages/trip） */
    private static final String WEAR_APP_URI = "pages/trip";

    /**
     * 拉起手表端快应用。
     *
     * @return 1 已发起；0 节点未绑定（已触发重连，稍后重试）；-1 异常
     */
    public static int launchWatchApp() {
        return launchWatchApp(WEAR_APP_URI);
    }

    private static int launchWatchApp(String uri) {
        String id = sNodeId;
        if (id == null) {
            bindNode();
            return 0;
        }
        String target = (uri == null || uri.trim().isEmpty()) ? WEAR_APP_URI : uri;
        try {
            Wearable.getNodeApi(sCtx)
                    .launchWearApp(id, target)
                    .addOnSuccessListener(new OnSuccessListener<Void>() {
                        @Override
                        public void onSuccess(Void v) {
                            Log.i(TAG, "launchWearApp ok uri=" + target);
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            Log.w(TAG, "launchWearApp failed: " + e);
                        }
                    });
            return 1;
        } catch (Throwable t) {
            Log.e(TAG, "launchWatchApp failed", t);
            return -1;
        }
    }

    /**
     * 新行程首帧调用一次：拉起手表端，并补推一帧兜底。
     * 拉起后手表端 onShow 会自己 requestData(true)，正常 5 秒内就有数据；
     * 这里的延迟补推只用于"应用起来了但请求与节点就绪错位"的极端情况。
     */
    public static void onTripStarted() {
        Log.i(TAG, "onTripStarted");
        int r = launchWatchApp();
        if (r != 1 || sMain == null) {
            return;
        }
        sMain.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    if (sNodeId != null) {
                        sendText(buildTripJson());
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "onTripStarted push failed", t);
                }
            }
        }, 1200L);
    }

    /** v1.4.9：供 IslandSender 判断"本帧是否已到换乘站" */
    public static boolean isTransferStop(int curIndex, JSONObject route) {
        try {
            return mustTransferNow(curIndex, route);
        } catch (Throwable t) {
            Log.e(TAG, "isTransferStop failed", t);
            return false;
        }
    }

    /**
     * v1.4.9：重载 —— IslandSender.send() 里的 route 是 RouteConfig（不是 JSONObject）。
     * 直接用当前帧 RouteConfig.xferAt 判断，不依赖 currentRoute 赋值时序。
     */
    public static boolean isTransferStop(int curIndex, RouteConfig route) {
        try {
            if (route != null && route.xferAt != null) {
                for (int at : route.xferAt) {
                    if (at == curIndex) {
                        return true;
                    }
                }
            }
            return false;
        } catch (Throwable t) {
            Log.e(TAG, "isTransferStop failed", t);
            return false;
        }
    }

    /**
     * 1.4.4：供设置页「立即同步手表」调用，无视 90 秒活跃窗口立即下发一帧。
     *
     * @return 1 已发送；0 节点未绑定（已触发重连，请稍后重试）；-1 异常
     */
    public static int syncNow() {
        try {
            if (sNodeId == null) {
                bindNode();
                return 0;
            }
            // v1.4.9：先把手表端拉起来，再推一帧 —— 用户点「立即同步」时期望"手表直接亮起来"
            launchWatchApp();
            // v1.6.27：主动同步=全量（行程提醒 + 码号 + 高铁行程），不再只推行程帧
            sendSyncConfig();
            sendText(buildTripJson());
            pushMemoryFrames();
            pushTrainFrame();
            Log.i(TAG, "syncNow full push");
            return 1;
        } catch (Throwable t) {
            Log.e(TAG, "syncNow failed", t);
            return -1;
        }
    }

    /** 读取行程状态并组装成手表端需要的 trip_info 帧；任何异常都返回可用的兜底帧 */
    private static String buildTripJson() {
        JSONObject out = new JSONObject();
        try {
            out.put("type", "trip_info");

            JSONObject state = null;
            JSONObject route = null;
            String raw = readState();
            if (raw != null && raw.length() > 0) {
                try {
                    JSONObject root = new JSONObject(raw);
                    state = root.optJSONObject("state");
                    route = root.optJSONObject("route");
                } catch (Throwable ignore) {
                    // 状态 JSON 不完整时按“无数据”处理
                }
            }

            // v1.4.0 联动兜底：联动（百度/高德）行程不写 trip_state（避免污染自驱
            // 恢复链路，见 IslandSender 持久化分支），此时 trip_state 无 active 数据；
            // 直接从 IslandSender 内存态投影，保证手表在联动场景也能取到实时行程。
            // 自驱场景 trip_state 有 active 数据，不进入本分支，行为与原方案一致。
            if ((state == null || !state.optBoolean("active", false))
                    && IslandSender.current != null && IslandSender.current.active) {
                state = stateToJson(IslandSender.current);
                if (route == null && IslandSender.currentRoute != null) {
                    route = new JSONObject().put("label", IslandSender.currentRoute.label);
                }
            }

            boolean active = state != null && state.optBoolean("active", false);
            boolean ended = state != null && state.optBoolean("ended", false);
            boolean weak = state != null && state.optBoolean("signalWeak", false);

            String line = state != null ? state.optString("lineName", "") : "";
            // v1.6.0：不再用 route.label 兜底——label 是"百度行程 → 终点站"整串，
            // 当作线路名会让手表胶囊撑爆、线路色查不到、换乘过滤失效。
            // lineName 为空时给中性名（线路色保持灰，徽标退化为"公交/地铁"）。
            if (line.length() == 0) {
                boolean bus = IslandSender.current != null && IslandSender.current.isBus;
                line = bus ? "公交" : "地铁";
            }
            String current = state != null ? state.optString("curStation", "") : "";
            String direction = state != null ? state.optString("direction", "") : "";
            String eta = state != null ? state.optString("eta", "") : "";
            // 1.4.4：终点站（自驱持久化/联动投影均含 endName）
            String terminus = state != null ? state.optString("endName", "") : "";
            int total = state != null ? state.optInt("totalStations", 0) : 0;
            int curIndex = state != null ? state.optInt("curIndex", 0) : 0;
            int remain = state != null ? state.optInt("remainStations", -1) : -1;

            // 1.4.4：upcoming 提到块外，帧里下发完整序列（末项即终点，兜底用）
            JSONArray upcoming = null;
            if (state != null) {
                upcoming = state.optJSONArray("upcoming");
            }
            String next = "";
            if (upcoming != null && upcoming.length() > 0) {
                next = upcoming.optString(0, "");
            }

            if (remain < 0) {
                remain = total > 0 ? Math.max(total - curIndex - 1, 0) : 0;
            }

            int progress = 0;
            if (total > 0) {
                progress = (int) Math.round((total - remain) * 100.0 / total);
            }
            if (progress < 0) {
                progress = 0;
            }
            if (progress > 100) {
                progress = 100;
            }

            String status;
            if (ended) {
                status = "行程已结束";
            } else if (!active) {
                status = "未开始导航";
            } else if (weak) {
                status = "弱信号定位中";
            } else {
                status = "行程进行中";
            }

            if (eta.length() == 0 && state != null) {
                int minutes = state.optInt("remainMinutes", 0);
                if (minutes > 0) {
                    eta = minutes + " 分钟";
                }
            }

            String badge = compactLine(line);
            out.put("line", badge.length() > 0 ? badge : "--");
            out.put("current", current.length() > 0 ? current : "--");
            out.put("next", next.length() > 0 ? next : "--");
            out.put("direction", direction);
            // 1.4.4：终点站；空发 "--"，手表端会跳过继续走 upcoming/direction 兜底
            out.put("terminus", terminus.length() > 0 ? terminus : "--");
            out.put("status", status);
            out.put("totalStations", total);
            out.put("remainStations", remain);
            // v1.6.10：剩余时间（分钟）——手表端 1.6.4 新卡片"剩余时间"列用。
            // 持久化态/联动投影都带 remainMinutes；缺失时按每站 2 分钟兜底（与
            // LinkedTripAdapter 的估法一致），无行程时保持 0，手表端显示 "--"
            int remainMinutes = (state != null) ? state.optInt("remainMinutes", 0) : 0;
            if (remainMinutes <= 0 && remain > 0) {
                remainMinutes = Math.max(1, remain * 2);
            }
            out.put("remainMinutes", remainMinutes);
            out.put("curIndex", curIndex);
            out.put("upcoming", upcoming != null ? upcoming : new JSONArray());
            out.put("progress", progress);
            out.put("eta", eta.length() > 0 ? eta : "--");
            // v1.6.12：步行段里程/耗时（米/秒）——手表步行态副行用，与手机大岛同口径
            int walkM = state != null ? state.optInt("walkMeters", 0) : 0;
            int walkS = state != null ? state.optInt("walkSeconds", 0) : 0;
            if (walkM > 0) out.put("walkLen", walkM);
            if (walkS > 0) out.put("walkTime", walkS);

            // ===== 手表端 1.4.6：线路真实色 + 三站换乘线路 =====
            // 城市 id：先读持久化定位结果（跨重启稳），空则回退内存默认值
            String cityId = "";
            try {
                if (sCtx != null) {
                    cityId = AppPrefs.locatedCity(sCtx);
                }
            } catch (Throwable ignore) {
            }
            if (cityId == null || cityId.length() == 0) {
                cityId = CityPalette.currentCityId;
            }
            // 用原始 line/current/next/terminus（badge 是压缩产物，查色表/站表会失配）
            out.put("lineColor", lineHex(cityId, line));
            out.put("curTransfer", transfersFor(cityId, current, line));
            out.put("nextTransfer", transfersFor(cityId, next, line));
            out.put("endTransfer", transfersFor(cityId, terminus, line));
            // 手表端 1.4.7：curTransfer 只是"本站可换乘哪些线"的静态属性；当当前站
            // 命中本次行程规划的换乘点（xferAt）时，下发 mustTransfer=true 让手表显示
            // "本次在此换乘"。不下发该字段时手表按"本站可换乘"处理，不会显示错文案。
            if (mustTransferNow(curIndex, route)) {
                out.put("mustTransfer", true);
                // v1.6.11：本次换乘要换入的线路与方向——手表端在"请在本站换乘"后追加显示
                // （如「请在本站换乘 6号线 往北碚方向」）。取不到就只发 mustTransfer。
                String[] xf = xferPlanAt(curIndex, route);
                if (xf != null) {
                    out.put("xferLine", xf[0]);
                    if (xf[1] != null && xf[1].length() > 0) {
                        out.put("xferDir", xf[1]);
                    }
                }
            }
            // ===== 新增结束 =====

            // v1.6.11：手表设备型号（SDK Node.name）——手表端设置页"设备型号"行的兜底来源，
            // 手表端 device.getInfo() 取不到时使用
            if (sNodeName != null && sNodeName.length() > 0) {
                out.put("watchModel", sNodeName);
            }
            out.put("rootMode", sCtx != null && AppPrefs.isRootMode(sCtx));
            out.put("syncSec", sCtx != null ? AppPrefs.watchSyncSec(sCtx) : 1);

            // v1.6.22：主页行程卡用 —— 发起导航的地图 App（手表端据此换图标）、
            // 起点站与终点站（手表端卡片副行显示「起点——终点」）
            String source = "";
            try {
                source = TripOrigin.recorded();
                if ((source == null || source.isEmpty()) && sCtx != null) {
                    source = AppPrefs.isAmap(sCtx) ? "amap" : "baidu";
                }
            } catch (Throwable ignore) {
            }
            out.put("source", source == null ? "" : source);

            String startName = "";
            try {
                if (route != null) {
                    JSONArray st = route.optJSONArray("stations");
                    if (st != null && st.length() > 0) {
                        startName = st.optString(0, "");
                    }
                }
                if ((startName == null || startName.isEmpty())
                        && IslandSender.currentRoute != null
                        && IslandSender.currentRoute.stations != null
                        && IslandSender.currentRoute.stations.length > 0) {
                    startName = IslandSender.currentRoute.stations[0];
                }
            } catch (Throwable ignore) {
            }
            out.put("startName", startName == null ? "" : startName);
            out.put("endName", terminus == null ? "" : terminus);

            out.put("updatedAt", new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()));
        } catch (Throwable t) {
            Log.e(TAG, "buildTripJson failed", t);
        }
        return out.toString();
    }

    /**
     * v1.4.0 联动兜底：把 IslandSender 内存态 NavState 投影成与 trip_state
     * 同构的 state JSON，使后续帧字段读取逻辑无需区分数据来源。
     */
    private static JSONObject stateToJson(NavState s) throws Exception {
        JSONObject j = new JSONObject();
        j.put("active", s.active);
        j.put("ended", s.ended);
        j.put("curStation", s.curStation);
        j.put("curIndex", s.curIndex);
        j.put("totalStations", s.totalStations);
        j.put("remainStations", s.remainStations);
        j.put("lineName", s.lineName);
        j.put("direction", s.direction);
        // 1.4.4：补终点站（联动内存投影此前漏了 endName）
        j.put("endName", s.endName == null ? "" : s.endName);
        JSONArray upcoming = new JSONArray();
        if (s.upcoming != null) {
            for (int i = 0; i < s.upcoming.length; i++) {
                upcoming.put(s.upcoming[i] == null ? "" : s.upcoming[i]);
            }
        }
        j.put("upcoming", upcoming);
        j.put("remainMinutes", s.remainMinutes);
        j.put("eta", s.eta);
        j.put("signalWeak", s.signalWeak);
        // v1.6.12：步行里程/耗时投影给手表（步行态副行「步行N米 · M分钟」）
        j.put("walkMeters", s.walkMeters);
        j.put("walkSeconds", s.walkSeconds);
        return j;
    }

    private static String readState() {
        try {
            if (sCtx == null) {
                return null;
            }
            SharedPreferences sp = sCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            return sp.getString(KEY, null);
        } catch (Throwable t) {
            Log.e(TAG, "readState failed", t);
            return null;
        }
    }

    /**
     * 线路名压缩到徽标能显示的长度（v1.5.0 / B2 修复）。
     *  - 去掉交通方式前缀：地铁/公交/轻轨/有轨/BRT
     *  - 去掉地名前缀：前导连续汉字、后接数字时，保留数字及其后段（万盛117路 → 117路）
     *  - 不再按字符数硬截断：旧逻辑 substring(0,4) 会把「万盛117路」截成「万盛11」，
     *    末尾「7路」永久丢失，手表端 simplifyBus() 也补不回来
     *  - 全汉字线名（环线/国博线/璧铜线）无数字，原样保留
     */
    private static String compactLine(String line) {
        if (line == null) {
            return "";
        }
        String s = line.trim();
        String[] prefixes = {"地铁", "公交", "轻轨", "有轨", "BRT", "brt"};
        for (int i = 0; i < prefixes.length; i++) {
            if (s.startsWith(prefixes[i])) {
                s = s.substring(prefixes[i].length());
                break;
            }
        }
        // 地名前缀剥离：如「万盛117路」->「117路」；只在「汉字前缀 + 数字开头」时生效
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^[\\u4e00-\\u9fa5]+(\\d.*)$")
                .matcher(s);
        if (m.matches()) {
            s = m.group(1);
        }
        return s;
    }

    // ===== 手表端 1.4.6 辅助：线路色 / 线号徽标 / 站点换乘推导 =====

    /** 线路色 → "#RRGGBB"；未收录城市/线路回退中性灰 */
    private static String lineHex(String cityId, String lineName) {
        try {
            int c = CityPalette.color(cityId, lineName);
            return String.format(Locale.US, "#%06X", c & 0xFFFFFF);
        } catch (Throwable t) {
            return "#666666";
        }
    }

    /** 线号短名：6号线→6、18号线→18、环线→环、国博线→国博（最多 2 字，20px 圆点放得下） */
    private static String lineBadge(String lineName) {
        try {
            String s = CityStations.shortName(lineName);
            if (s.contains("环线")) return "环";
            // 顺序不能反：先去"号线"再去"线"，否则会留下"1号"
            s = s.replace("号线", "").replace("线", "");
            if (s.length() > 2) {
                s = s.substring(0, 2);
            }
            return s;
        } catch (Throwable t) {
            return "";
        }
    }

    /** 某站的换乘线路（去掉本线），最多 2 条 —— 手表端一行只放得下 2 个徽标 */
    private static JSONArray transfersFor(String cityId, String station, String selfLine) {
        JSONArray arr = new JSONArray();
        try {
            if (station == null || station.length() == 0 || "--".equals(station)) {
                return arr;
            }
            String self = CityStations.shortName(selfLine == null ? "" : selfLine);
            String[] lines = CityStations.transferLines(cityId, station);
            for (int i = 0; i < lines.length; i++) {
                String ln = lines[i];
                if (ln == null || ln.length() == 0) {
                    continue;
                }
                if (CityStations.shortName(ln).equals(self)) {
                    continue;   // 本线不算换乘
                }
                JSONObject o = new JSONObject();
                o.put("line", lineBadge(ln));
                o.put("color", lineHex(cityId, ln));
                arr.put(o);
                if (arr.length() >= 2) {
                    break;
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "transfersFor failed", t);
        }
        return arr;
    }

    /**
     * 判断当前站是否为本次行程规划的换乘点（curIndex 与 xferAt 同为全局 0-based 索引）。
     * 兼容两个数据来源：持久化 route 的 "xferAt"，以及联动内存投影的 IslandSender.currentRoute。
     */
    private static boolean mustTransferNow(int curIndex, JSONObject route) {
        try {
            if (route != null) {
                JSONArray xferAt = route.optJSONArray("xferAt");
                if (xferAt != null) {
                    for (int i = 0; i < xferAt.length(); i++) {
                        if (xferAt.optInt(i, -1) == curIndex) {
                            return true;
                        }
                    }
                }
            }
            if (IslandSender.currentRoute != null && IslandSender.currentRoute.xferAt != null) {
                for (int at : IslandSender.currentRoute.xferAt) {
                    if (at == curIndex) {
                        return true;
                    }
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "mustTransferNow failed", t);
        }
        return false;
    }

    /**
     * v1.6.11：当前站为换乘点时，取"本次要换入的线路 + 该线路方向"。
     * 兼容两个数据来源：持久化 route 的 xferAt/xferLine/xferDir，以及联动内存投影的
     * IslandSender.currentRoute。取不到返回 null。
     */
    private static String[] xferPlanAt(int curIndex, JSONObject route) {
        try {
            if (route != null) {
                JSONArray xferAt = route.optJSONArray("xferAt");
                JSONArray xferLine = route.optJSONArray("xferLine");
                JSONArray xferDir = route.optJSONArray("xferDir");
                if (xferAt != null) {
                    for (int i = 0; i < xferAt.length(); i++) {
                        if (xferAt.optInt(i, -1) == curIndex) {
                            String l = xferLine != null ? xferLine.optString(i, "") : "";
                            String d = xferDir != null ? xferDir.optString(i, "") : "";
                            if (l != null && l.length() > 0) {
                                return new String[]{l, d == null ? "" : d};
                            }
                        }
                    }
                }
            }
            RouteConfig rc = IslandSender.currentRoute;
            if (rc != null && rc.xferAt != null) {
                for (int i = 0; i < rc.xferAt.length; i++) {
                    if (rc.xferAt[i] == curIndex) {
                        String l = (rc.xferLine != null && i < rc.xferLine.length)
                                ? rc.xferLine[i] : "";
                        String d = (rc.xferDir != null && i < rc.xferDir.length)
                                ? rc.xferDir[i] : "";
                        if (l != null && l.length() > 0) {
                            return new String[]{l, d == null ? "" : d};
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "xferPlanAt failed", t);
        }
        return null;
    }
}
