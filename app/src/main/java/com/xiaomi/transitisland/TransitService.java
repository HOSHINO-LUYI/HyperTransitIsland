package com.xiaomi.transitisland;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * v3.4.8：行程前台服务（独立前台通知，与主岛焦点通知分离）。
 *
 * v3.4.6 及更早：startForeground 直接复用主岛通知（NOTIFY_ID）。实测发现
 * HyperOS SystemUI 会把「前台服务通知」（FLAG_FOREGROUND_SERVICE）当作持续
 * 任务，不渲染超级岛——表现为「开始导航后退后台：通知中心有、小岛不弹」；
 * 重新进 App 时服务被系统回收、通知恢复普通属性后才上岛。
 *
 * v3.4.8 改为：前台服务使用独立的低优先级通知（SVC_NOTIFY_ID + transit_svc
 * 渠道，静音无振动、折叠一行），只负责保活进程 + 后台震动豁免；
 * 主岛焦点通知（NOTIFY_ID）始终以纯 notify() 发布，保持焦点协议属性，
 * 退后台/锁屏后 SystemUI 稳定渲染小岛与大岛。
 */
public class TransitService extends Service {

    /** 前台服务通知 ID（独立于主岛通知，避免 startForeground 污染焦点通知） */
    public static final int SVC_NOTIFY_ID = IslandSender.NOTIFY_ID + 1;
    private static final String SVC_CHANNEL_ID = "transit_svc";

    /** 服务是否已在前台运行 */
    private static volatile boolean sRunning = false;

    public static boolean isRunning() { return sRunning; }

    /**
     * v1.6.73：前台服务类型按运行场景选择。
     *
     * location 类型在 targetSdk 35+ 要求「FOREGROUND_SERVICE_LOCATION + 运行时定位授权」，
     * 联动模式只用地图 hook 快照、不跑自驱定位引擎，未授权定位时每帧 startForeground
     * 都抛 SecurityException 并 stopSelf（真机日志「Starting FGS with type location …
     * requires …」→「TransitService: 已停止」），进程失去保活，岛状态随之不稳定。
     * 联动模式或无定位授权时改用 specialUse 类型（manifest 已声明且无需运行时授权）。
     */
    private static int fgsType(Context c) {
        try {
            boolean locGranted = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED
                    || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
            if (locGranted && !AppPrefs.isLinkedMode(c)) {
                return ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
            }
        } catch (Throwable ignored) {
            if (!AppPrefs.isLinkedMode(c)) return ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
        }
        return ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
    }

    /** v469：行程期间每 15 秒同步桌面小组件（进程活着即持续刷新，覆盖"退后台后无人 push"） */
    private static final Handler mHandler = new Handler(Looper.getMainLooper());
    private static final Runnable widgetSync = new Runnable() {
        @Override public void run() {
            try {
                if (appCtx == null) {
                    mHandler.postDelayed(this, 15000);
                    return;
                }
                // v471：进程重启后内存态丢失 → 从持久化恢复 current 再 push
                // v1.1.1：联动模式下不加载自驱持久化行程（高德快照到达后由
                // LinkedTripAdapter 实时重建 current/route，避免旧自驱数据上岛）
                if ((IslandSender.current == null || IslandSender.current.ended)
                        && !AppPrefs.isLinkedMode(appCtx)) {
                    TripStateStore.Restore r = TripStateStore.load(appCtx);
                    if (r != null && r.state != null && r.route != null
                            && r.state.active && !r.state.ended) {
                        IslandSender.current = r.state;
                        IslandSender.currentRoute = r.route;
                    }
                }
                if (IslandSender.current != null && !IslandSender.current.ended) {
                    TransitWidgetProvider.push(appCtx);
                }
            } catch (Throwable t) {
                AppLog.e("widgetSync: " + t);
            }
            mHandler.postDelayed(this, 15000);
        }
    };

    /** v471：服务（START_STICKY）重启后恢复行程与定位，保证后台到站持续刷新 */
    private static void restoreTripIfNeeded(Context c) {
        try {
            // v1.1.0：高德联动模式下行程数据由高德 hook 通道持续推送，
            // 自驱 GPS/到站判定不参与，避免两套逻辑互相覆盖
            if (AppPrefs.isLinkedMode(c)) {
                AppLog.i("TransitService: 联动模式，跳过自驱行程恢复");
                return;
            }
            if (TripManager.get().currentState() != null) return;
            TripStateStore.Restore r = TripStateStore.load(c);
            if (r != null && r.state != null && r.route != null
                    && r.state.active && !r.state.ended) {
                TripManager.get().restore(c, r.state, r.route);
                AppLog.i("TransitService: 服务重启，已恢复行程 " + r.route.label);
            }
        } catch (Throwable t) {
            AppLog.e("TransitService.restoreTrip: " + t);
        }
    }

    /**
     * 确保前台服务运行：已运行 → startService 触发刷新；未运行 → 前台启动。
     * （开始导航在 App 前台调用，满足前台启动约束；之后行程期间服务常驻。）
     */
    public static void start(Context ctx) {
        try {
            Intent i = new Intent(ctx, TransitService.class);
            if (sRunning) {
                ctx.startService(i);
            } else {
                ctx.startForegroundService(i);
            }
        } catch (Throwable t) {
            AppLog.e("TransitService.start: " + t);
        }
    }

    /** 行程结束时调用：停止前台服务（前台通知随 stopForeground(true) 移除，不影响主岛通知） */
    public static void stop(Context ctx) {
        try {
            ctx.stopService(new Intent(ctx, TransitService.class));
        } catch (Throwable t) {
            AppLog.e("TransitService.stop: " + t);
        }
    }

    /** 构建前台服务通知：静音、无振动、折叠一行，避免打扰 */
    private static Notification svcNotification() {
        ensureChannel(getAppContext());
        return new Notification.Builder(getAppContext(), SVC_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_arrow)
                .setContentTitle("公交地铁导航运行中")
                .setContentText("定位与到站提醒进行中")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }

    private static Context appCtx;
    private static Context getAppContext() {
        return appCtx;
    }
    private static void ensureChannel(Context c) {
        try {
            NotificationManager m = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (m.getNotificationChannel(SVC_CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(SVC_CHANNEL_ID, "导航服务",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("行程前台服务运行状态");
                ch.enableLights(false);
                ch.enableVibration(false);
                ch.setSound(null, null);
                m.createNotificationChannel(ch);
            }
        } catch (Throwable t) {
            AppLog.e("TransitService.ensureChannel: " + t);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        appCtx = getApplicationContext();
        sRunning = true;
        try {
            // v1061：显式声明 location 前台服务类型——Android 12+ 下只有带该类型
            // 的前台服务在后台/息屏时才能持续高频接收定位，否则系统按省电策略节流
            // （表现为"退后台站点不刷新，回 App 才补刷新"）。
            // v1062：LOCATION 前台服务运行期间读加速度计无需 sensor 类型
            //（当前 AGP 的 FGS attribute 不支持 sensor 位，且定位服务内读普通传感器无限制）
            startForeground(SVC_NOTIFY_ID, svcNotification(), fgsType(getApplicationContext()));
            AppLog.i("TransitService: 前台服务已启动（type="
                    + fgsType(getApplicationContext()) + "，联动模式用 specialUse）");
        } catch (Throwable t) {
            AppLog.e("TransitService.onCreate: " + t);
            try { startForeground(SVC_NOTIFY_ID, svcNotification()); } catch (Throwable t2) { stopSelf(); }
        }
        mHandler.removeCallbacks(widgetSync);
        mHandler.postDelayed(widgetSync, 5000);
        restoreTripIfNeeded(getApplicationContext());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        appCtx = getApplicationContext();
        sRunning = true;
        try {
            startForeground(SVC_NOTIFY_ID, svcNotification(), fgsType(getApplicationContext()));
        } catch (Throwable t) {
            AppLog.e("TransitService.onStartCommand: " + t);
            try { startForeground(SVC_NOTIFY_ID, svcNotification()); } catch (Throwable t2) {}
        }
        mHandler.removeCallbacks(widgetSync);
        mHandler.postDelayed(widgetSync, 5000);
        restoreTripIfNeeded(getApplicationContext());
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        mHandler.removeCallbacks(widgetSync);
        sRunning = false;
        try {
            stopForeground(true);
        } catch (Throwable t) {
            AppLog.e("TransitService.stopForeground: " + t);
        }
        AppLog.i("TransitService: 已停止");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
