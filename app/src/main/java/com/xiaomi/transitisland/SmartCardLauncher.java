package com.xiaomi.transitisland;

import android.content.Context;
import android.content.Intent;

import com.xiaomi.transitisland.hook.SmartCardHook;

/**
 * v1.7.11：大岛/小组件「小米智能卡」刷卡按钮拉起入口。
 * 先尝试本应用普通显式启动；若被非导出/后台启动限制拦截，再向小米智能卡进程内
 * 的模块接收器发广播，由 SmartCardHook 在智能卡进程内拉起刷卡页。
 */
public final class SmartCardLauncher {

    private SmartCardLauncher() {
    }

    public static void requestOpen(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        if (app == null) app = ctx;
        AppLog.i("智能卡: 请求打开刷卡页");
        boolean opened = false;
        try {
            // 传入原始 context：Activity 场景可携带前台窗口令牌，避免后台启动限制
            opened = SmartCardHook.tryPublicLaunch(ctx);
        } catch (Throwable t) {
            AppLog.e("智能卡: 普通启动失败 " + t);
        }
        if (opened) return;
        try {
            Intent b = new Intent(SmartCardHook.ACTION_OPEN);
            b.setPackage(SmartCardHook.PKG);
            app.sendBroadcast(b);
            AppLog.i("智能卡: 已发送 Hook 广播");
        } catch (Throwable t) {
            AppLog.e("智能卡: 发送 Hook 广播失败 " + t);
        }
    }
}
