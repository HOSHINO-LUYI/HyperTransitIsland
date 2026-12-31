package com.xiaomi.transitisland;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * v1.7.12：小米智能卡按钮的透明中转入场页。
 *
 * 大岛通知栏由 SystemUI 通过 PendingIntent 触发；若直接发广播给后台 Receiver，
 * Android 14+ 的背景启动限制可能拦截拉起智能卡页面（小组件/应用内点击则正常）。
 * 改为 PendingIntent.getActivity 启动本透明 Activity，在拥有前台窗口时再拉起
 * 小米智能卡，立即 finish 且无转场动画，用户只会看到智能卡刷卡页。
 */
public final class SmartCardLaunchActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(android.R.style.Theme_Translucent_NoTitleBar);
        super.onCreate(savedInstanceState);
        try {
            SmartCardLauncher.requestOpen(this);
        } catch (Throwable t) {
            AppLog.e("智能卡中转页: " + t);
        }
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        try {
            SmartCardLauncher.requestOpen(this);
        } catch (Throwable ignored) {
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
