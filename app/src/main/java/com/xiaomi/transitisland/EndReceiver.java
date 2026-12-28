package com.xiaomi.transitisland;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 结束行程：点击岛上的「结束行程」动作后，同步结束 TripManager 行程状态
 * （通知取消 + 状态清除 + 主页/小组件刷新），保证手动结束后主页行程卡一并消失。
 */
public class EndReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && IslandSender.ACTION_END.equals(intent.getAction())) {
            TripManager.get().end(context);
        }
    }
}
