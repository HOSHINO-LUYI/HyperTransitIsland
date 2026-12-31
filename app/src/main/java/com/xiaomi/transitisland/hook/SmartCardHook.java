package com.xiaomi.transitisland.hook;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.util.Log;

import java.lang.reflect.Executable;
import java.util.ArrayList;
import java.util.List;

import io.github.libxposed.api.XposedInterface;

/**
 * v1.7.11：小米智能卡（com.miui.tsmclient）辅助 Hook。
 *
 * 小米智能卡没有桌面入口，且刷卡页为私有 Activity，主 App 直接 startActivity
 * 可能被 exported 限制拦截。模块注入 com.miui.tsmclient 后动态注册一个接收器，
 * 收到大岛/小组件「智能卡刷卡」按钮发来的广播时，在智能卡进程内直接拉起刷卡页，
 * 绕过跨应用启动限制。未启用该作用域时，主 App 仍会尝试普通入口/显式 Activity。
 */
public final class SmartCardHook {

    private static final String TAG = "HTI-smartcard";
    public static final String PKG = "com.miui.tsmclient";
    public static final String ACTION_OPEN =
            "com.xiaomi.transitisland.action.OPEN_SMART_CARD";

    /** 常见版本的快捷刷卡入口（按新到旧顺序尝试，不存在会自动跳过） */
    private static final String[] KNOWN_ACTIVITIES = {
            "com.miui.tsmclient.ui.quick.DoubleClickActivity",
            "com.miui.tsmclient.ui.quick.QuickCardActivity",
            "com.miui.tsmclient.ui.quick.QuickActivity",
            "com.miui.tsmclient.ui.MainActivity",
            "com.miui.tsmclient.ui.activity.MainActivity",
            "com.miui.tsmclient.ui.launcher.LauncherActivity",
            "com.miui.tsmclient.ui.LaunchActivity",
            "com.miui.tsmclient.ui.home.MainActivity"
    };

    private static volatile boolean sRegistered;

    private SmartCardHook() {
    }

    public static void install(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> instr = Class.forName("android.app.Instrumentation", false, cl);
            for (Executable ex : instr.getDeclaredMethods()) {
                if (!"callApplicationOnCreate".equals(ex.getName())) continue;
                ex.setAccessible(true);
                api.hook(ex).intercept(chain -> {
                    Object out = chain.proceed();
                    try {
                        Object app = chain.getArg(0);
                        if (app instanceof Application) {
                            register((Application) app);
                        }
                    } catch (Throwable ignored) {
                    }
                    return out;
                });
                log("smart card hook waiting application");
                break;
            }
        } catch (Throwable t) {
            log("install fail: " + t);
        }
    }

    private static synchronized void register(Application app) {
        if (sRegistered) return;
        try {
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    try {
                        if (intent == null) return;
                        if (!ACTION_OPEN.equals(intent.getAction())) return;
                        openFromProcess(context);
                    } catch (Throwable t) {
                        Log.w(TAG, "open smart card receiver fail", t);
                    }
                }
            };
            IntentFilter filter = new IntentFilter(ACTION_OPEN);
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                app.registerReceiver(receiver, filter);
            }
            sRegistered = true;
            log("receiver registered");
        } catch (Throwable t) {
            log("register fail: " + t);
        }
    }

    /**
     * 从当前 Context 所属应用进程内启动小米智能卡。放在同进程 Hook 里调用可避免
     * 跨应用 exported/后台启动限制；主 App 也会先调用 tryPublicLaunch 作为普通路径尝试。
     */
    public static boolean openFromProcess(Context ctx) {
        if (ctx == null) return false;
        Context c = ctx.getApplicationContext();
        if (c == null) c = ctx;
        PackageManager pm = c.getPackageManager();
        if (tryPublicLaunch(c, pm)) return true;
        // 3) 枚举包内全部 Activity，按刷卡/快捷/入口关键字优先（仅同进程 Hook 调用）
        try {
            PackageInfo pi = pm.getPackageInfo(PKG, PackageManager.GET_ACTIVITIES);
            if (pi != null && pi.activities != null) {
                List<String> names = new ArrayList<>();
                for (ActivityInfo ai : pi.activities) {
                    if (ai != null && ai.name != null) names.add(ai.name);
                }
                List<String> ordered = new ArrayList<>();
                for (String n : names) {
                    String low = n.toLowerCase();
                    if (low.contains("doubleclick") || low.contains("quick")
                            || low.contains("launcher") || low.contains("mainactivity")) {
                        ordered.add(n);
                    }
                }
                for (String n : names) {
                    if (!ordered.contains(n)) ordered.add(n);
                }
                for (String n : ordered) {
                    String low = n.toLowerCase();
                    if (low.contains("setting") || low.contains("web") || low.contains("capture")
                            || low.contains("nfc") || low.contains("dialog")) {
                        continue;
                    }
                    try {
                        Intent i = new Intent(Intent.ACTION_MAIN);
                        i.setComponent(new ComponentName(PKG, n));
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        c.startActivity(i);
                        log("started fallback " + n);
                        return true;
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        log("no launchable smart card activity");
        return false;
    }

    /** 主 App 可尝试的普通入口：launcher Activity + 已知快捷 Activity，不做全量枚举。 */
    public static boolean tryPublicLaunch(Context ctx) {
        if (ctx == null) return false;
        Context c = ctx.getApplicationContext();
        if (c == null) c = ctx;
        return tryPublicLaunch(c, c.getPackageManager());
    }

    private static boolean tryPublicLaunch(Context c, PackageManager pm) {
        // 1) 系统/应用声明的 launcher 入口（若存在）
        try {
            Intent launch = pm.getLaunchIntentForPackage(PKG);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                c.startActivity(launch);
                log("started launcher activity");
                return true;
            }
        } catch (Throwable ignored) {
        }
        // 2) 已知快捷刷卡 Activity（新版旧版兼容）
        for (String name : KNOWN_ACTIVITIES) {
            try {
                ComponentName cn = new ComponentName(PKG, name);
                ActivityInfo ai = pm.getActivityInfo(cn, 0);
                if (ai == null) continue;
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.setComponent(cn);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                c.startActivity(i);
                log("started known " + name);
                return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static void log(String msg) {
        try {
            Log.i(TAG, msg);
        } catch (Throwable ignored) {
        }
    }
}
