package com.xiaomi.transitisland;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.xiaomi.transitisland.hook.SmartCardHook;
import com.xiaomi.transitisland.watch.WatchBridge;

/**
 * v1.6.48：焦点通知卡片上的交互按钮回调（「已取餐 / 已取件 / 已完成」）。
 *
 * 复用手机端已有的「码号完成」链路（手表端动作按钮走的就是同一条）：
 * 移除本地码号 → 通知小爱进程撤掉对应岛卡 → 重新推送手表码号帧 → 刷新本应用焦点通知。
 */
public final class FocusActionReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (intent == null || context == null) return;
            String action = intent.getAction();
            if (SmartCardHook.ACTION_OPEN.equals(action)) {
                SmartCardLauncher.requestOpen(context);
                return;
            }
            if (action != null && !MemoryFocusSender.ACTION_DONE.equals(action)) return;
            Context c = context.getApplicationContext();
            WatchBridge.completeMemory(c,
                    intent.getStringExtra("fp"),
                    intent.getStringExtra("code"),
                    intent.getStringExtra("scene"),
                    intent.getStringExtra("label"),
                    intent.getStringExtra("brandName"),
                    intent.getStringExtra("subtitle"));
        } catch (Throwable t) {
            AppLog.e("码号焦点通知 按钮回调: " + t);
        }
    }
}
