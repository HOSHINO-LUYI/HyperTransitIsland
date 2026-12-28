package com.xiaomi.transitisland.hook;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.libxposed.api.XposedInterface;

/**
 * 超级小爱码号上岛取证 Hook（首版只记录结构化字段，不推送手表）。
 *
 * 静态锚点：
 *  - 数据模型：com.xiaomi.ai.api.Agent$SuperIsland（8.3.50 / 8.4.30 字段与 getter 均未变）
 *  - 管理器：com.xiaomi.voiceassistant.memory.island.d
 *    notify(Context, String, Agent$SuperIsland, PendingIntent, Function2, Function0)
 *    8.3.50 混淆名为 notify；8.4.30(508004030) 混淆名为 R —— 一律按参数签名匹配，不依赖方法名。
 *  - 取消：8.4.30 中 E(Context,int)=按通知 id 取消、F(Context,String)=按 MEMORY_ID 取消；
 *    最终都会走 NotificationManager.cancel，系统 API 钩子作为跨版本主路径。
 *  - 指令操作（旧版 fallback）：bi1.p#onProcessOp(...)，新版混淆类已漂移，找不到仅记日志。
 *  - getter 兜底：管理器签名也漂移时，直接钩 SuperIsland.getTitle/getContent，
 *    带内容指纹去重、实例级节流与码号场景门控，避免 UI 重绑定时跨进程刷屏。
 *
 * 所有反射均包在 try/catch 中；锚点缺失只影响小爱取证，不影响地图联动链路。
 */
final class VoiceAssistantHook {

    private static final String SUPER_ISLAND = "com.xiaomi.ai.api.Agent$SuperIsland";
    private static final String MANAGER = "com.xiaomi.voiceassistant.memory.island.d";
    private static final String OPERATION = "bi1.p";

    /** 码号类场景：getter 兜底只收这些场景（或标题本身像码号），避免误采日程等其他岛卡。 */
    private static final Set<String> CODE_SCENES = new HashSet<>();
    static {
        CODE_SCENES.add("pickup_drink");
        CODE_SCENES.add("pickup_food");
        CODE_SCENES.add("delivery");
        CODE_SCENES.add("queue");
        CODE_SCENES.add("locker");
    }

    /**
     * 本链路 notify 的 memoryId 参数为 null，通知 extras 不会写入 MEMORY_ID；
     * 因此在 Hook 进程内按通知 ID 保留岛卡快照，供取消帧关联具体卡片。
     */
    private static final Map<Integer, String> ACTIVE_BY_NOTIFICATION_ID = new HashMap<>();
    private static final Map<String, String> PENDING_SNAPSHOT = new HashMap<>();
    private static final Set<String> PENDING_FINGERPRINT = new HashSet<>();
    private static final Deque<String> PENDING_ORDER = new ArrayDeque<>();

    /**
     * getter 兜底已上报的内容指纹（LRU）。管理器主路径每上报一条也会写入，
     * 保证同一张卡片不会因为 UI 反复调用 getTitle/getContent 而重复跨进程发送。
     */
    private static final Map<String, Long> CAPTURED_FP =
            Collections.synchronizedMap(new LinkedHashMap<String, Long>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                    return size() > 256;
                }
            });
    /** 同一 SuperIsland 实例 getter 评估节流（identityHashCode -> 上次评估时间）。 */
    private static final Map<Integer, Long> GETTER_EVAL_AT =
            Collections.synchronizedMap(new LinkedHashMap<Integer, Long>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Integer, Long> eldest) {
                    return size() > 128;
                }
            });
    /** getter 钩子内部反射读取 getter 时的重入保护（被钩方法内再反射调用会再次进钩）。 */
    private static final ThreadLocal<Boolean> IN_GETTER_CAPTURE = new ThreadLocal<>();
    /** 管理器签名钩子是否安装成功；仅用于日志/诊断，getter 兜底始终带指纹去重运行。 */
    private static volatile boolean managerNotifyHooked;

    /**
     * v1.6.22：主 App → 小爱进程的反向通道。
     * 手表端点「已取餐/已取件/已完成」时，主 App 发一条定向广播，
     * 本进程按码号定位岛卡通知并撤掉（同时回传 memory_clear 保持两端一致）。
     */
    private static final String ACTION_MEMORY_CLOSE = "com.xiaomi.transitisland.action.MEMORY_CLOSE";
    /** Context.RECEIVER_EXPORTED（API 33+），用反射传值避免低版本编译/运行期问题 */
    private static final int RECEIVER_EXPORTED = 0x2;
    private static volatile boolean receiverRegistered;

    private VoiceAssistantHook() {
    }

    static void install(XposedInterface api, ClassLoader cl) {
        hookManagerNotify(api, cl);
        hookOperationProcess(api, cl);
        hookNotificationManager(api);
        hookSystemCancel(api);
        hookManagerCancelBySignature(api, cl);
        hookIslandGetters(api, cl);
        ensureReceiver(context());
        HookRoot.log("voice assistant evidence hook installed (managerNotify="
                + managerNotifyHooked + ")");
    }

    /** 动态注册反向关闭广播接收器（幂等；拿不到 Context 时等下一次 record 再注册） */
    private static void ensureReceiver(Context ctx) {
        if (receiverRegistered || ctx == null) {
            return;
        }
        try {
            final Context appCtx = ctx.getApplicationContext() != null
                    ? ctx.getApplicationContext() : ctx;
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    try {
                        if (intent == null) return;
                        String code = intent.getStringExtra("code");
                        String scene = intent.getStringExtra("scene");
                        String fp = intent.getStringExtra("fp");
                        String label = intent.getStringExtra("label");
                        String brandName = intent.getStringExtra("brandName");
                        String subtitle = intent.getStringExtra("subtitle");
                        closeCard(appCtx,
                                code == null ? "" : code,
                                scene == null ? "" : scene,
                                fp == null ? "" : fp,
                                label == null ? "" : label,
                                brandName == null ? "" : brandName,
                                subtitle == null ? "" : subtitle);
                    } catch (Throwable t) {
                        HookRoot.log("memory close receiver fail: " + t);
                    }
                }
            };
            IntentFilter filter = new IntentFilter(ACTION_MEMORY_CLOSE);
            try {
                Method m = Context.class.getMethod("registerReceiver",
                        BroadcastReceiver.class, IntentFilter.class, int.class);
                m.invoke(appCtx, receiver, filter, RECEIVER_EXPORTED);
            } catch (Throwable t) {
                appCtx.registerReceiver(receiver, filter);
            }
            receiverRegistered = true;
            HookRoot.log("memory close receiver registered");
        } catch (Throwable t) {
            HookRoot.log("register memory close receiver fail: " + t);
        }
    }

    /** 按码号（+场景）/品牌名/店名定位小爱岛卡通知并撤掉 */
    private static void closeCard(Context ctx, String code, String scene, String fp,
                                  String label, String brandName, String subtitle) {
        Integer target = null;
        String targetTag = null;
        String snapshot = null;
        synchronized (ACTIVE_BY_NOTIFICATION_ID) {
            for (Map.Entry<Integer, String> entry : ACTIVE_BY_NOTIFICATION_ID.entrySet()) {
                try {
                    JSONObject o = new JSONObject(entry.getValue());
                    boolean codeHit = !code.isEmpty() && code.equals(o.optString("code", ""));
                    boolean sceneHit = scene.isEmpty() || scene.equals(o.optString("scene", ""));
                    boolean nameHit = fieldHit(o, "label", label)
                            || fieldHit(o, "brandName", brandName)
                            || fieldHit(o, "subtitle", subtitle);
                    if ((codeHit && sceneHit) || nameHit) {
                        target = entry.getKey();
                        snapshot = entry.getValue();
                        break;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (target != null) {
                ACTIVE_BY_NOTIFICATION_ID.remove(target);
            }
        }
        // 兜底：活动表未命中（绑定错位 / 进程重启后表为空）时，枚举当前通知按可见文本匹配
        if (target == null) {
            NotificationManager nm = null;
            try {
                nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            } catch (Throwable ignored) {
            }
            if (nm != null) {
                StatusBarNotification[] all = null;
                try {
                    all = nm.getActiveNotifications();
                } catch (Throwable ignored) {
                }
                if (all != null) {
                    for (StatusBarNotification sbn : all) {
                        Notification n = sbn.getNotification();
                        if (notificationMatches(n, code, label, brandName, subtitle)) {
                            target = sbn.getId();
                            targetTag = sbn.getTag();
                            break;
                        }
                    }
                }
            }
        }
        if (target == null) {
            HookRoot.log("memory close: 未找到活动岛卡 code=" + code + " scene=" + scene
                    + " fp=" + fp + " label=" + label);
            return;
        }
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                if (targetTag != null) {
                    nm.cancel(targetTag, target);
                } else {
                    nm.cancel(target);
                }
            }
        } catch (Throwable t) {
            HookRoot.log("memory close cancel fail: " + t);
        }
        HookRoot.log("memory close: 已撤岛卡 id=" + target + " code=" + code);
        BridgeSender.sendMemoryClear(ctx, "notification:" + target, snapshot);
    }

    /**
     * 管理器 notify 钩子：不依赖混淆方法名，按 6 参签名
     * (Context, String, Agent$SuperIsland, PendingIntent, *, *) 匹配。
     * 8.3.50 名为 notify，8.4.30 名为 R，参数结构一致；命中所有同签名方法（通常仅 1 个）。
     */
    private static void hookManagerNotify(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> c = cl.loadClass(MANAGER);
            int hooked = 0;
            for (Method m : c.getDeclaredMethods()) {
                if (!isNotifySignature(m)) continue;
                m.setAccessible(true);
                final String sig = m.getName() + m.getParameterCount();
                api.hook(m).intercept(chain -> {
                    // 先把岛卡快照入队，再走原流程：内部 nm.notify 触发时快照已就位，
                    // 避免通知先于快照消费导致 ACTIVE 表错位（取餐/排队码撤不掉的根因之一）
                    try {
                        List<Object> args = chain.getArgs();
                        Object ctx = args.get(0);
                        String id = String.valueOf(args.get(1));
                        Object island = args.size() > 2 ? args.get(2) : null;
                        if (island != null) {
                            record("manager_notify:" + sig, id, island,
                                    ctx instanceof Context ? (Context) ctx : context());
                        }
                    } catch (Throwable ignored) {
                    }
                    return chain.proceed();
                });
                hooked++;
                HookRoot.log("voice manager notify hooked: " + methodSignature(m));
            }
            if (hooked == 0) {
                managerNotifyHooked = false;
                HookRoot.log("voice manager notify signature not found, dump "
                        + MANAGER + " declared methods:");
                dumpManagerMethods(c);
            } else {
                managerNotifyHooked = true;
                HookRoot.log("voice manager notify hooked count=" + hooked);
            }
        } catch (Throwable t) {
            managerNotifyHooked = false;
            HookRoot.log("voice manager hook fail: " + t);
        }
    }

    /** 跨版本 notify 签名判定：前 4 个核心参数类型固定，后两个为回调（Function 类型）。 */
    private static boolean isNotifySignature(Method m) {
        Class<?>[] p = m.getParameterTypes();
        if (p.length != 6) return false;
        return p[0] == Context.class
                && p[1] == String.class
                && SUPER_ISLAND.equals(p[2].getName())
                && p[3] == PendingIntent.class;
    }

    private static String methodSignature(Method m) {
        StringBuilder sb = new StringBuilder();
        sb.append(m.getReturnType().getSimpleName()).append(' ').append(m.getName()).append('(');
        Class<?>[] ps = m.getParameterTypes();
        for (int i = 0; i < ps.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(ps[i].getName());
        }
        return sb.append(')').toString();
    }

    /** 锚点漂移时一次性打印管理器全部方法签名，下次适配无需重新解包。 */
    private static void dumpManagerMethods(Class<?> c) {
        try {
            Method[] ms = c.getDeclaredMethods();
            int n = 0;
            for (Method m : ms) {
                HookRoot.log("  d.method " + methodSignature(m));
                if (++n >= 120) {
                    HookRoot.log("  d.method ... truncated at 120");
                    break;
                }
            }
            HookRoot.log("voice manager dump total=" + ms.length);
        } catch (Throwable t) {
            HookRoot.log("voice manager dump fail: " + t);
        }
    }

    private static void hookOperationProcess(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> c = cl.loadClass(OPERATION);
            Method target = null;
            for (Method m : c.getDeclaredMethods()) {
                if ("onProcessOp".equals(m.getName()) && m.getParameterCount() == 1) {
                    target = m;
                    break;
                }
            }
            if (target == null) {
                HookRoot.log("voice operation method not found");
                return;
            }
            target.setAccessible(true);
            api.hook(target).intercept(chain -> {
                // 先取证入队再 proceed，与 manager_notify 同一口径
                try {
                    Object op = chain.getThisObject();
                    Object instruction = callGetter(op, "getInstruction");
                    Object payload = instruction == null ? null : callGetter(instruction, "getPayload");
                    String id = String.valueOf(callGetter(op, "getDialogId"));
                    if (payload != null && SUPER_ISLAND.equals(payload.getClass().getName())) {
                        record("operation", id, payload, context());
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            });
            HookRoot.log("voice operation hooked");
        } catch (Throwable t) {
            HookRoot.log("voice operation hook fail: " + t);
        }
    }

    /** 把待绑定快照按通知 ID 关联到活动表：先内容匹配，FIFO 顺序作为兜底 */
    private static void bindPending(int notificationId, Notification n) {
        String snapshot = matchPendingByContent(n);
        synchronized (PENDING_FINGERPRINT) {
            if (snapshot == null) {
                String fp = PENDING_ORDER.pollFirst();
                if (fp != null) {
                    PENDING_FINGERPRINT.remove(fp);
                    snapshot = PENDING_SNAPSHOT.remove(fp);
                }
            } else {
                for (Map.Entry<String, String> e : PENDING_SNAPSHOT.entrySet()) {
                    if (e.getValue().equals(snapshot)) {
                        PENDING_FINGERPRINT.remove(e.getKey());
                        PENDING_SNAPSHOT.remove(e.getKey());
                        break;
                    }
                }
            }
        }
        if (snapshot != null) {
            synchronized (ACTIVE_BY_NOTIFICATION_ID) {
                ACTIVE_BY_NOTIFICATION_ID.put(notificationId, snapshot);
            }
        }
    }

    private static void hookNotificationManager(XposedInterface api) {
        try {
            Method m = NotificationManager.class.getDeclaredMethod("notify", int.class, Notification.class);
            m.setAccessible(true);
            api.hook(m).intercept(chain -> {
                Object out = chain.proceed();
                try {
                    List<Object> args = chain.getArgs();
                    if (args.get(0) instanceof Number) {
                        int notificationId = ((Number) args.get(0)).intValue();
                        Notification n = args.size() > 1 ? (Notification) args.get(1) : null;
                        bindPending(notificationId, n);
                    }
                } catch (Throwable ignored) {
                }
                return out;
            });
            // 部分岛卡走带 tag 的 notify(String, int, Notification) 重载，同样绑定
            Method mTag = NotificationManager.class.getDeclaredMethod(
                    "notify", String.class, int.class, Notification.class);
            mTag.setAccessible(true);
            api.hook(mTag).intercept(chain -> {
                Object out = chain.proceed();
                try {
                    List<Object> args = chain.getArgs();
                    if (args.get(1) instanceof Number) {
                        int notificationId = ((Number) args.get(1)).intValue();
                        Notification n = args.size() > 2 ? (Notification) args.get(2) : null;
                        bindPending(notificationId, n);
                    }
                } catch (Throwable ignored) {
                }
                return out;
            });
            HookRoot.log("voice notification manager hooked");
        } catch (Throwable t) {
            HookRoot.log("voice notification manager hook fail: " + t);
        }
    }

    /**
     * 系统通知撤钩（跨版本主路径，8.3.50 / 8.4.30 均适用）：
     * 小爱内部按 id / tag+id / memoryId 撤卡最终都会走 NotificationManager.cancel。
     * 仅当通知 id 命中本模块维护的岛卡快照表时才发 memory_clear，
     * 不影响小爱进程内其他通知的取消行为，也不产生多余 IPC。
     */
    private static void hookSystemCancel(XposedInterface api) {
        try {
            Method cancelId = NotificationManager.class.getDeclaredMethod("cancel", int.class);
            cancelId.setAccessible(true);
            api.hook(cancelId).intercept(chain -> {
                Object out = chain.proceed();
                try {
                    List<Object> args = chain.getArgs();
                    if (args.get(0) instanceof Number) {
                        onSystemNotificationCancel(((Number) args.get(0)).intValue());
                    }
                } catch (Throwable ignored) {
                }
                return out;
            });

            Method cancelTagId = NotificationManager.class.getDeclaredMethod(
                    "cancel", String.class, int.class);
            cancelTagId.setAccessible(true);
            api.hook(cancelTagId).intercept(chain -> {
                Object out = chain.proceed();
                try {
                    List<Object> args = chain.getArgs();
                    if (args.get(1) instanceof Number) {
                        onSystemNotificationCancel(((Number) args.get(1)).intValue());
                    }
                } catch (Throwable ignored) {
                }
                return out;
            });

            Method cancelAll = NotificationManager.class.getDeclaredMethod("cancelAll");
            cancelAll.setAccessible(true);
            api.hook(cancelAll).intercept(chain -> {
                Object out = chain.proceed();
                try {
                    Context ctx = context();
                    synchronized (ACTIVE_BY_NOTIFICATION_ID) {
                        if (ctx != null && !ACTIVE_BY_NOTIFICATION_ID.isEmpty()) {
                            for (Map.Entry<Integer, String> e
                                    : ACTIVE_BY_NOTIFICATION_ID.entrySet()) {
                                BridgeSender.sendMemoryClear(ctx,
                                        "notification:" + e.getKey(), e.getValue());
                            }
                        }
                        ACTIVE_BY_NOTIFICATION_ID.clear();
                    }
                } catch (Throwable ignored) {
                }
                return out;
            });
            HookRoot.log("voice system cancel hooks installed");
        } catch (Throwable t) {
            HookRoot.log("voice system cancel hook fail: " + t);
        }
    }

    /** 系统 cancel 回调：只处理绑定过岛卡快照的通知 id。 */
    private static void onSystemNotificationCancel(int notificationId) {
        String snapshot;
        synchronized (ACTIVE_BY_NOTIFICATION_ID) {
            if (!ACTIVE_BY_NOTIFICATION_ID.containsKey(notificationId)) return;
            snapshot = ACTIVE_BY_NOTIFICATION_ID.remove(notificationId);
        }
        Context ctx = context();
        if (ctx != null) {
            BridgeSender.sendMemoryClear(ctx, "notification:" + notificationId, snapshot);
        }
    }

    /**
     * 小爱管理器撤卡方法的签名补充钩子（不依赖混淆名）：
     *  - (Context, int) void：按通知 id 撤卡（8.4.30 为 E，旧版为 cancel）；
     *    撤卡前先摘快照并直接发 clear，随后内部 nm.cancel 会因映射已移除而跳过，避免重复帧。
     *  - (Context, String) boolean/void：按 memoryId 撤卡（8.4.30 为 F，旧版为
     *    cancelByMemoryId）；返回 int 的同名参数方法是 id 解析（如 D），不能钩。
     */
    private static void hookManagerCancelBySignature(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> c = cl.loadClass(MANAGER);
            int idHooks = 0;
            int memoryHooks = 0;
            for (Method m : c.getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                boolean cancelById = p.length == 2
                        && p[0] == Context.class
                        && p[1] == int.class
                        && m.getReturnType() == void.class;
                boolean cancelByMemory = p.length == 2
                        && p[0] == Context.class
                        && p[1] == String.class
                        && (m.getReturnType() == boolean.class
                            || m.getReturnType() == void.class);
                if (!cancelById && !cancelByMemory) continue;

                m.setAccessible(true);
                if (cancelById) {
                    api.hook(m).intercept(chain -> {
                        Context ctx = null;
                        int notificationId = -1;
                        String snapshot = null;
                        try {
                            List<Object> args = chain.getArgs();
                            Object ctxObj = args.get(0);
                            ctx = ctxObj instanceof Context ? (Context) ctxObj : context();
                            notificationId = args.get(1) instanceof Number
                                    ? ((Number) args.get(1)).intValue() : -1;
                            if (notificationId >= 0) {
                                synchronized (ACTIVE_BY_NOTIFICATION_ID) {
                                    snapshot = ACTIVE_BY_NOTIFICATION_ID.remove(notificationId);
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                        Object out = chain.proceed();
                        try {
                            if (ctx != null && notificationId >= 0) {
                                BridgeSender.sendMemoryClear(ctx,
                                        "notification:" + notificationId, snapshot);
                            }
                        } catch (Throwable ignored) {
                        }
                        return out;
                    });
                    idHooks++;
                    HookRoot.log("voice manager cancel-by-id hooked: " + methodSignature(m));
                } else {
                    api.hook(m).intercept(chain -> {
                        Object out = chain.proceed();
                        try {
                            List<Object> args = chain.getArgs();
                            Object ctxObj = args.get(0);
                            Context ctx = ctxObj instanceof Context
                                    ? (Context) ctxObj : context();
                            String memoryId = String.valueOf(args.get(1));
                            if (ctx != null) {
                                BridgeSender.sendMemoryClear(ctx, "memory:" + memoryId, null);
                            }
                        } catch (Throwable ignored) {
                        }
                        return out;
                    });
                    memoryHooks++;
                    HookRoot.log("voice manager cancel-by-memory hooked: " + methodSignature(m));
                }
            }
            HookRoot.log("voice manager cancel hooks installed: id=" + idHooks
                    + " memory=" + memoryHooks);
        } catch (Throwable t) {
            HookRoot.log("voice manager cancel hook fail: " + t);
        }
    }

    /**
     * getter 兜底采集：管理器签名再次漂移、R/notify 钩不到时，
     * SuperIsland 被 UI 读取（getTitle/getContent）仍可取证。
     * 三重保护：线程重入保护 + 实例级 800ms 评估节流 + 内容指纹 LRU 去重；
     * 且只收码号场景或标题像码号的卡片，避免日程等其他岛卡与高频重绑定刷屏。
     */
    private static void hookIslandGetters(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> c = cl.loadClass(SUPER_ISLAND);
            for (final String getter : new String[]{"getTitle", "getContent"}) {
                Method m = c.getDeclaredMethod(getter);
                m.setAccessible(true);
                api.hook(m).intercept(chain -> {
                    Object result = chain.proceed();
                    if (!Boolean.TRUE.equals(IN_GETTER_CAPTURE.get())) {
                        try {
                            Object island = chain.getThisObject();
                            if (island != null) {
                                IN_GETTER_CAPTURE.set(Boolean.TRUE);
                                maybeGetterCapture(island, getter);
                            }
                        } catch (Throwable ignored) {
                        } finally {
                            IN_GETTER_CAPTURE.remove();
                        }
                    }
                    return result;
                });
            }
            HookRoot.log("voice island getter fallback hooks installed");
        } catch (Throwable t) {
            HookRoot.log("voice island getter hook fail: " + t);
        }
    }

    private static void maybeGetterCapture(Object island, String getter) {
        try {
            long now = System.currentTimeMillis();
            int identity = System.identityHashCode(island);
            synchronized (GETTER_EVAL_AT) {
                Long last = GETTER_EVAL_AT.get(identity);
                if (last != null && now - last < 800L) return;
                GETTER_EVAL_AT.put(identity, now);
            }
            Context ctx = context();
            if (ctx == null) return;

            String json = captureSnapshot("getter:" + getter,
                    Integer.toHexString(identity), island);
            JSONObject o = new JSONObject(json);
            if (!getterCaptureAllowed(o)) return;

            String fp = fingerprintOf(o);
            synchronized (CAPTURED_FP) {
                if (!fp.isEmpty() && CAPTURED_FP.containsKey(fp)) return;
                CAPTURED_FP.put(fp, now);
            }
            ensureReceiver(ctx);
            BridgeSender.sendMemory(ctx, json);
            queuePendingSnapshot(json);
            HookRoot.log("voice getter fallback capture: " + fp);
        } catch (Throwable t) {
            HookRoot.log("voice getter capture fail: " + t);
        }
    }

    /** getter 路径门控：码号场景且有码号/文案，或非码号场景但标题含数字码。 */
    private static boolean getterCaptureAllowed(JSONObject o) {
        if (o == null) return false;
        String code = o.optString("code", "");
        String label = o.optString("label", "");
        if (code.isEmpty() && label.isEmpty()) return false;
        String scene = o.optString("scene", "");
        if (CODE_SCENES.contains(scene)) return true;
        return !code.isEmpty() && code.matches(".*\\d.*");
    }

    /** 从岛卡对象提取结构化快照 JSON（不含发送/入队副作用） */
    private static String captureSnapshot(String source, String id, Object island)
            throws org.json.JSONException {
        // 真机 RAW 取证确认：大号码号在 title，卡片中部文案/商品名在 content。
        String sceneValue = scene(island);
        String rawTitle = str(island, "getTitle");
        String code = isCodePlaceholder(rawTitle, sceneValue) ? "" : rawTitle;
        String label = str(island, "getContent");
        JSONObject o = new JSONObject();
        o.put("v", 1);
        o.put("source", source);
        o.put("id", id);
        o.put("scene", sceneValue);
        o.put("sceneLabel", sceneLabel(sceneValue));
        o.put("code", code);
        o.put("label", label);
        o.put("title", label);
        o.put("subtitle", str(island, "getSubtitle"));
        o.put("brandName", str(island, "getBrandName"));
        o.put("productNames", productNames(island));
        o.put("actions", actions(island));
        o.put("actionText", actionText(sceneValue));
        o.put("rawTitle", rawTitle);
        o.put("rawContent", label);
        o.put("capturedAt", System.currentTimeMillis());
        return o.toString();
    }

    private static void record(String source, String id, Object island, Context ctx) {
        try {
            // 反向关闭通道需要进程内注册接收器；install 时可能还拿不到 Context
            ensureReceiver(ctx != null ? ctx : context());
            String json = captureSnapshot(source, id, island);
            // 播种内容指纹，getter 兜底遇到同内容卡片时不再重复发送
            try {
                String fp = fingerprintOf(new JSONObject(json));
                if (!fp.isEmpty()) {
                    CAPTURED_FP.put(fp, System.currentTimeMillis());
                }
            } catch (Throwable ignored) {
            }
            BridgeSender.sendMemory(ctx, json);
            queuePendingSnapshot(json);
        } catch (Throwable t) {
            HookRoot.log("voice record fail: " + t);
        }
    }

    /** 读取通知 extras 中的标题/正文/副标题文本 */
    private static String notificationText(Notification n) {
        if (n == null || n.extras == null) return "";
        StringBuilder sb = new StringBuilder();
        String[] keys = {Notification.EXTRA_TITLE, Notification.EXTRA_TEXT,
                Notification.EXTRA_SUB_TEXT, Notification.EXTRA_TITLE_BIG};
        for (String k : keys) {
            CharSequence v = n.extras.getCharSequence(k);
            if (v != null) sb.append(v).append(' ');
        }
        return sb.toString().trim();
    }

    /**
     * 按通知可见文本与待绑定快照做内容匹配（码号/商品名/品牌出现在标题或正文即命中）。
     * 返回匹配到的待绑定 JSON；未命中返回 null。
     */
    private static String matchPendingByContent(Notification n) {
        String hay = notificationText(n);
        if (hay.isEmpty()) return null;
        synchronized (PENDING_FINGERPRINT) {
            for (Map.Entry<String, String> e : PENDING_SNAPSHOT.entrySet()) {
                try {
                    JSONObject o = new JSONObject(e.getValue());
                    String code = o.optString("code", "");
                    if (!code.isEmpty() && hay.contains(code)) return e.getValue();
                    String label = o.optString("label", "");
                    if (!label.isEmpty() && hay.contains(label)) return e.getValue();
                    String subtitle = o.optString("subtitle", "");
                    if (!subtitle.isEmpty() && hay.contains(subtitle)) return e.getValue();
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    /** 通知可见文本是否与目标码号/品牌/店名匹配（closeCard 兜底枚举用） */
    private static boolean notificationMatches(Notification n, String code,
                                               String label, String brandName, String subtitle) {
        if (n == null) return false;
        String hay = notificationText(n);
        if (hay.isEmpty()) return false;
        return termHit(hay, code) || termHit(hay, label)
                || termHit(hay, brandName) || termHit(hay, subtitle);
    }

    private static boolean termHit(String hay, String term) {
        return term != null && !term.isEmpty() && hay.contains(term);
    }

    private static boolean fieldHit(JSONObject o, String key, String want) {
        return want != null && !want.isEmpty() && want.equals(o.optString(key, ""));
    }

    private static boolean isCodePlaceholder(String value, String scene) {
        if (value == null) return true;
        String v = value.trim();
        if (v.isEmpty() || v.equals(scene)) return true;
        return v.endsWith("_code") && v.matches("[a-z_]+");
    }

    private static String scene(Object island) {
        return str(island, "getScene");
    }

    private static void queuePendingSnapshot(String json) {
        try {
            JSONObject o = new JSONObject(json);
            String fingerprint = fingerprintOf(o);
            synchronized (PENDING_FINGERPRINT) {
                if (!PENDING_FINGERPRINT.add(fingerprint)) return;
                PENDING_SNAPSHOT.put(fingerprint, json);
                PENDING_ORDER.addLast(fingerprint);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 卡片内容指纹（不含 id/时间戳/source），用于待绑定队列与 getter 兜底去重。 */
    private static String fingerprintOf(JSONObject o) {
        if (o == null) return "";
        String products = joinArray(o.optJSONArray("productNames"));
        return o.optString("scene", "") + "|" + o.optString("code", "") + "|"
                + o.optString("label", "") + "|" + o.optString("subtitle", "") + "|"
                + o.optString("brandName", "") + "|" + products + "|"
                + o.optString("actionText", "");
    }

    private static JSONArray productNames(Object island) {
        JSONArray arr = new JSONArray();
        try {
            Object value = unwrap(callGetter(island, "getProductNames"));
            if (value instanceof List) {
                for (Object item : (List<?>) value) {
                    arr.put(item == null ? "" : String.valueOf(item));
                }
            }
        } catch (Throwable ignored) {
        }
        return arr;
    }

    private static String joinArray(JSONArray arr) {
        StringBuilder sb = new StringBuilder();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "");
                if (v.isEmpty()) continue;
                if (sb.length() > 0) sb.append(",");
                sb.append(v);
            }
        }
        return sb.toString();
    }

    private static JSONArray actions(Object island) {
        JSONArray arr = new JSONArray();
        try {
            Object value = unwrap(callGetter(island, "getActions"));
            if (value instanceof Map) {
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                    JSONObject a = new JSONObject();
                    a.put("key", entry.getKey() == null ? "" : String.valueOf(entry.getKey()));
                    a.put("label", actionLabel(entry.getValue()));
                    arr.put(a);
                }
            }
        } catch (Throwable ignored) {
        }
        return arr;
    }

    private static String actionLabel(Object value) {
        if (value == null) return "";
        if (value instanceof String) return (String) value;
        if (value instanceof JSONObject) {
            JSONObject j = (JSONObject) value;
            for (String key : new String[]{"label", "text", "name", "title", "display"}) {
                String v = j.optString(key, "");
                if (!v.isEmpty()) return v;
            }
        }
        if (value instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) value;
            for (String key : new String[]{"label", "text", "name", "title", "display"}) {
                Object v = m.get(key);
                if (v != null && !String.valueOf(v).isEmpty()) return String.valueOf(v);
            }
        }
        return String.valueOf(value);
    }

    private static String str(Object island, String getter) {
        Object value = unwrap(callGetter(island, getter));
        return value == null ? "" : String.valueOf(value);
    }

    private static Object callGetter(Object obj, String name) {
        if (obj == null) return null;
        Class<?> c = obj.getClass();
        while (c != null) {
            try {
                Method m = c.getDeclaredMethod(name);
                m.setAccessible(true);
                return m.invoke(obj);
            } catch (NoSuchMethodException e) {
                c = c.getSuperclass();
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    private static Object unwrap(Object optional) {
        if (optional == null) return null;
        try {
            Method present = optional.getClass().getMethod("isPresent");
            if (!Boolean.TRUE.equals(present.invoke(optional))) return null;
            Method get = optional.getClass().getMethod("get");
            return get.invoke(optional);
        } catch (Throwable t) {
            return optional;
        }
    }

    private static String sceneLabel(String scene) {
        if (scene == null) return "";
        switch (scene) {
            case "pickup_drink":
            case "pickup_food":
                return "取餐码";
            case "delivery":
                return "取件码/退货码";
            case "queue":
                return "排队号";
            case "locker":
                return "寄存柜";
            case "calendar":
                return "日程";
            default:
                return "";
        }
    }

    private static String actionText(String scene) {
        if (scene == null) return "";
        switch (scene) {
            case "pickup_drink":
            case "pickup_food":
                return "已取餐";
            case "delivery":
            case "locker":
                return "已取件";
            case "queue":
                return "已完成";
            case "calendar":
                return "添加日程";
            default:
                return "";
        }
    }

    private static Context context() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Application) return (Application) app;
        } catch (Throwable ignored) {
        }
        return null;
    }
}
