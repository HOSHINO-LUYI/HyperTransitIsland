package com.xiaomi.transitisland.hook;

import android.app.Application;
import android.content.Context;
import android.util.Log;

import io.github.libxposed.api.XposedInterface;

/**
 * 高德/百度进程内 hook 根：持有 XposedInterface（api）与地图 App Application（发 IPC 用）。
 * 所有 hook 全部 try/catch 防御——地图版本差异只影响对应功能，不拖垮整体。
 * v1.2.0：同时安装 BaiduHook（百度公交导航 OEM 通道）。
 */
public final class HookRoot {

    private static final String TAG = "HTI-link";
    private static volatile XposedInterface sApi;
    private static volatile Context sApp;

    private HookRoot() {
    }

    static void install(XposedInterface api, ClassLoader cl) {
        sApi = api;
        // 捕获高德 Application（IPC 发往主 App 需要 Context）
        try {
            Class<?> instr = Class.forName("android.app.Instrumentation", false, cl);
            for (java.lang.reflect.Executable ex : instr.getDeclaredMethods()) {
                if (!"callApplicationOnCreate".equals(ex.getName())) continue;
                ex.setAccessible(true);
                api.hook(ex).intercept(chain -> {
                    Object out = chain.proceed();
                    try {
                        Object app = chain.getArg(0);
                        if (app instanceof Application) {
                            sApp = (Application) app;
                            // v1.6.67：挂活动栈 + 动态注册「结束导航」指令接收器
                            EndRemote.attach((Application) app);
                        }
                    } catch (Throwable ignored) {
                    }
                    return out;
                });
                break;
            }
            log("app captured");
        } catch (Throwable t) {
            log("app capture fail: " + t);
        }
        OppoBridge.install(api, cl);
        WearableHook.install(api, cl);
        BaiduHook.install(api, cl);
        EndRemote.install(api, cl);
        TripSession.init(api);
        log("linked-mode hook installed");
    }

    /** 高德 Application（可为 null——主 App 未装/进程早期） */
    static Context app() {
        return sApp;
    }

    static void log(String msg) {
        if (sApi != null) {
            try {
                sApi.log(Log.INFO, TAG, msg);
            } catch (Throwable ignored) {
            }
        }
    }
}
