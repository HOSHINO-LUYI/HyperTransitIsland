package com.xiaomi.transitisland.hook;

import android.app.Notification;
import android.content.Context;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;

/**
 * v1.6.16：内置焦点通知白名单移除（实现方式分析自 1812z/HyperIsland，MIT 许可）：
 *  1) com.android.systemui：hook
 *     miui.systemui.notification.NotificationSettingsManager 的
 *     canShowFocus / canCustomFocus（boolean 返回值）→ 开关开启时直接 true；
 *     miui.systemui.notification.focus.SignatureChecker.checkSignatures → true。
 *     新版 HyperOS 这些类在焦点通知插件的 ClassLoader 里 → 钩
 *     PluginInstance$PluginFactory.createPluginContext，取插件 Context 的
 *     ClassLoader 补钩（与 HyperIsland 同路）。
 *  2) com.xiaomi.xmsf：hook com.xiaomi.xms.auth.AuthSession.b(error)——
 *     error 非 null（签名验证失败）时把 errorCode 字段 a 置 0 并调用 h()
 *     返回成功结果、跳过原方法（XMSF 焦点授权签名校验绕过）。
 *  3) v1.6.51 新增 com.mi.health（小米运动健康）：hook
 *     NotificationFilterHelper.isNotificationSpotlightAppInWhiteList → true，
 *     并摘掉焦点通知的 FLAG_ONGOING_EVENT —— 让第三方应用的焦点通知能在手表/
 *     手环上以焦点通知（手表超级岛）样式转发（等价 HyperCeiler 同名开关）。
 * 开关通道：Settings.Global「hti_unlock_focus_whitelist」（主 App 经 su 写入，
 * 任意进程可读）；在 intercept 内实时判定——切换开关立即生效，无需重启 SystemUI。
 * 全部 try/catch 防御：类/方法缺失只影响对应路，不拖垮 SystemUI。
 */
public final class FocusWhitelistHook {

    private static final String TAG = "HTI-focus";
    public static final String GLOBAL_KEY = "hti_unlock_focus_whitelist";
    /** v1.6.51：表端焦点通知放行（Hook 小米运动健康转发表端焦点通知的白名单） */
    public static final String GLOBAL_KEY_WATCH = "hti_unlock_watch_focus";

    private static final String SETTINGS_MGR =
            "miui.systemui.notification.NotificationSettingsManager";
    private static final String SIGN_CHECKER =
            "miui.systemui.notification.focus.SignatureChecker";
    private static final String PLUGIN_FACTORY =
            "com.android.systemui.shared.plugins.PluginInstance$PluginFactory";
    private static final String AUTH_SESSION = "com.xiaomi.xms.auth.AuthSession";

    private static volatile Context sCtx;
    private static final Set<ClassLoader> sHooked =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private FocusWhitelistHook() {
    }

    public static void install(XposedInterface api, ClassLoader cl, String pkg) {
        if ("com.android.systemui".equals(pkg)) {
            hookWhitelist(api, cl);
            // 插件 ClassLoader 可能晚于主 ClassLoader 出现：工厂钩常驻兜底
            hookPluginFactory(api, cl);
        } else if ("com.xiaomi.xmsf".equals(pkg)) {
            hookAuth(api, cl);
        } else if ("com.mi.health".equals(pkg)) {
            hookHealth(api, cl);
        }
    }

    // ── SystemUI 白名单判定 ────────────────────────────────

    private static boolean hookWhitelist(XposedInterface api, ClassLoader cl) {
        if (sHooked.contains(cl)) return true;
        boolean hooked = false;
        try {
            Class<?> c = cl.loadClass(SETTINGS_MGR);
            for (Method ex : c.getDeclaredMethods()) {
                String n = ex.getName();
                if (!"canShowFocus".equals(n) && !"canCustomFocus".equals(n)) continue;
                if (ex.getReturnType() != boolean.class) continue;
                ex.setAccessible(true);
                api.hook(ex).intercept(chain -> enabled() ? Boolean.TRUE : chain.proceed());
                hooked = true;
                log(api, "hooked " + n);
            }
        } catch (ClassNotFoundException ignored) {
            // 新版 HyperOS：类在焦点插件 ClassLoader 里，走工厂钩
        } catch (Throwable t) {
            log(api, "whitelist hook fail: " + t);
        }
        try {
            Class<?> c = cl.loadClass(SIGN_CHECKER);
            for (Method ex : c.getDeclaredMethods()) {
                if (!"checkSignatures".equals(ex.getName())) continue;
                if (ex.getReturnType() != boolean.class) continue;
                ex.setAccessible(true);
                api.hook(ex).intercept(chain -> enabled() ? Boolean.TRUE : chain.proceed());
                hooked = true;
                log(api, "hooked SignatureChecker.checkSignatures");
            }
        } catch (ClassNotFoundException ignored) {
            // 仅新版焦点插件存在
        } catch (Throwable t) {
            log(api, "signature checker hook fail: " + t);
        }
        if (hooked) sHooked.add(cl);
        return hooked;
    }

    private static void hookPluginFactory(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> c = cl.loadClass(PLUGIN_FACTORY);
            for (Method ex : c.getDeclaredMethods()) {
                if (!"createPluginContext".equals(ex.getName())) continue;
                ex.setAccessible(true);
                api.hook(ex).intercept(chain -> {
                    Object out = chain.proceed();
                    try {
                        if (out instanceof Context) {
                            hookWhitelist(api, ((Context) out).getClassLoader());
                        }
                    } catch (Throwable ignored) {
                    }
                    return out;
                });
            }
            log(api, "plugin factory hooked (waiting focus plugin loader)");
        } catch (Throwable t) {
            log(api, "plugin factory hook fail: " + t);
        }
    }

    // ── XMSF 签名校验绕过 ─────────────────────────────────

    private static void hookAuth(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> c = cl.loadClass(AUTH_SESSION);
            Method target = null;
            for (Method m : c.getDeclaredMethods()) {
                if ("b".equals(m.getName()) && m.getParameterCount() == 1) {
                    target = m;
                    break;
                }
            }
            if (target == null) {
                log(api, "AuthSession.b(error) not found");
                return;
            }
            target.setAccessible(true);
            api.hook(target).intercept(chain -> {
                if (!enabled()) return chain.proceed();
                Object err = chain.getArg(0);
                if (err == null) return chain.proceed();
                try {
                    setIntField(err, "a", 0);
                    Object ok = invokeNoArg(chain.getThisObject(), "h");
                    log(api, "xmsf auth bypassed");
                    return ok;
                } catch (Throwable t) {
                    return chain.proceed();
                }
            });
            log(api, "AuthSession.b hooked");
        } catch (Throwable t) {
            log(api, "auth hook fail: " + t);
        }
    }

    private static void setIntField(Object obj, String name, int value) throws Exception {
        Class<?> c = obj.getClass();
        while (c != null) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.setInt(obj, value);
                return;
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object invokeNoArg(Object obj, String name) throws Exception {
        Class<?> c = obj.getClass();
        while (c != null) {
            try {
                Method m = c.getDeclaredMethod(name);
                m.setAccessible(true);
                return m.invoke(obj);
            } catch (NoSuchMethodException e) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchMethodException(name);
    }

    // ── 小米运动健康：表端焦点通知放行（v1.6.51） ─────────────
    /**
     * 运动健康把手机通知转发到手表/手环时，焦点通知分支有两道会丢弃我们通知的门禁：
     *  1) BaseNotifySyncService.handleNotificationPosted 在焦点分支前按 sbn.isOngoing()
     *     过滤常驻通知（带 FLAG_ONGOING_EVENT 的直接丢），故对带 miui.focus.param 的
     *     通知摘掉该标记；
     *  2) NotificationFilterHelper.isNotificationSpotlightAppInWhiteList(pkg) 查云端下发
     *     的白名单（ConfigPreference 里的 String → Gson List），第三方包名不在名单内就
     *     打 "focusNotify not in list" 后 return；此处开关开启时直接返回 true，等价于
     *     HyperCeiler 的「允许所有应用发送焦点通知到手表/手环」。
     * 说明：白名单不是硬编码也不是 Settings 开关，存在运动健康私有 prefs 里、由云控写入，
     * 免 root 改不了（Shizuku 是 shell 域，进不了该进程、也写不了它的 prefs），只能注入。
     */
    private static final String FILTER_HELPER =
            "com.xiaomi.fitness.notify.util.NotificationFilterHelper";
    private static final String NOTIFY_SYNC =
            "com.xiaomi.fitness.notify.BaseNotifySyncService";
    private static final String FOCUS_PARAM = "miui.focus.param";

    private static void hookHealth(XposedInterface api, ClassLoader cl) {
        boolean ok = false;
        try {
            Class<?> c = cl.loadClass(FILTER_HELPER);
            for (Method m : c.getDeclaredMethods()) {
                if (!"isNotificationSpotlightAppInWhiteList".equals(m.getName())) continue;
                if (m.getReturnType() != boolean.class || m.getParameterCount() != 1) continue;
                m.setAccessible(true);
                api.hook(m).intercept(chain -> watchEnabled() ? Boolean.TRUE : chain.proceed());
                ok = true;
                log(api, "hooked health whitelist gate");
            }
        } catch (Throwable t) {
            log(api, "health whitelist hook fail: " + t);
        }
        try {
            Class<?> c = cl.loadClass(NOTIFY_SYNC);
            for (Method m : c.getDeclaredMethods()) {
                if (!"handleNotificationPosted".equals(m.getName())) continue;
                if (m.getParameterCount() != 1) continue;
                m.setAccessible(true);
                api.hook(m).intercept(chain -> {
                    if (watchEnabled()) {
                        try {
                            clearOngoingIfFocus(chain.getArg(0));
                        } catch (Throwable ignored) {
                        }
                    }
                    return chain.proceed();
                });
                ok = true;
                log(api, "hooked health notify post");
            }
        } catch (Throwable t) {
            log(api, "health notify hook fail: " + t);
        }
        log(api, ok ? "health focus unlock ready" : "health focus unlock: target not found");
    }

    /** 只对带焦点载荷（miui.focus.param）的通知摘 FLAG_ONGOING_EVENT，避免放行无关常驻通知 */
    private static void clearOngoingIfFocus(Object arg) {
        if (!(arg instanceof StatusBarNotification)) return;
        Notification n = ((StatusBarNotification) arg).getNotification();
        if (n == null || n.extras == null) return;
        if (!n.extras.containsKey(FOCUS_PARAM)) return;
        n.flags &= ~Notification.FLAG_ONGOING_EVENT;
    }

    // ── 开关读取（跨进程 Settings.Global，实时生效） ──────────

    private static boolean watchEnabled() {
        try {
            Context c = ctx();
            if (c == null) return false;
            return Settings.Global.getInt(c.getContentResolver(), GLOBAL_KEY_WATCH, 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean enabled() {
        try {
            Context c = ctx();
            if (c == null) return false;
            return Settings.Global.getInt(c.getContentResolver(), GLOBAL_KEY, 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Context ctx() {
        Context c = sCtx;
        if (c != null) return c;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Context) {
                sCtx = (Context) app;
                return sCtx;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void log(XposedInterface api, String msg) {
        try {
            api.log(android.util.Log.INFO, TAG, msg);
        } catch (Throwable ignored) {
        }
    }
}