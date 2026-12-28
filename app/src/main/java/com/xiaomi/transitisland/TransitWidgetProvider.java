package com.xiaomi.transitisland;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.widget.RemoteViews;

/**
 * v3.3.14：4×2 桌面小组件。
 * 有行程时渲染与大岛展开态一致的内容（buildExpandRv，布局为 layout_widget），
 * 与通知/大岛/小岛同步更新；无行程或行程结束时显示「当前无行程」。
 * 深浅色由布局内 day/night 资源自动适配（Launcher 按系统主题解析），
 * 切换深浅色模式无需应用刷新。
 */
public class TransitWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        push(context);
    }

    /** 把当前导航状态推送到所有已添加的小组件（无行程 → 空态卡片） */
    public static void push(Context context) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(context);
            int[] ids = mgr.getAppWidgetIds(
                    new ComponentName(context, TransitWidgetProvider.class));
            if (ids == null || ids.length == 0) return;

            NavState s = IslandSender.current;
            RouteConfig route = IslandSender.currentRoute;
            // v3.4.6：进程被回收后内存态缺失，从持久化恢复行程展示
            // v1.1.1：联动模式下不加载自驱持久化行程（高德快照到达后重建）
            AppLog.i("widget push(4x2): ids=" + (ids == null ? 0 : ids.length)
                    + " s=" + (s == null ? "null" : (s.active && !s.ended ? "active" : "ended"))
                    + " route=" + (route == null ? "null" : route.label));
            if (s == null && !AppPrefs.isLinkedMode(context)) {
                TripStateStore.Restore r = TripStateStore.load(context);
                if (r != null && r.state != null && r.route != null) {
                    s = r.state;
                    route = r.route;
                    IslandSender.current = s;
                    IslandSender.currentRoute = route;
                }
            }
            // v489：到达终点后仍显示"已到达"态 10 秒（widgetEndRunnable 清空后才空态）
            boolean empty = (s == null || !s.active);
            for (int id : ids) {
                RemoteViews rv;
                if (empty) {
                    rv = new RemoteViews(context.getPackageName(), R.layout.widget_empty);
                    rv.setTextViewText(R.id.widgetEmptyText, "无行程信息");
                    // v1.6.13：空态点击回本应用主页（有行程时整卡点击去地图 App）
                    android.content.Intent home = new android.content.Intent(
                            context, MainActivity.class);
                    home.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                    rv.setOnClickPendingIntent(R.id.widgetEmptyRoot,
                            PendingIntent.getActivity(context, 102, home,
                                    PendingIntent.FLAG_UPDATE_CURRENT
                                            | PendingIntent.FLAG_IMMUTABLE));
                } else {
                    // v481：按组件实际宽度自绘轨道面板（节点按 25/50/75% 定位）
                    int wDp = 0;
                    try {
                        android.os.Bundle opt = mgr.getAppWidgetOptions(id);
                        wDp = opt.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) - 30;
                    } catch (Throwable ignored) {
                    }
                    rv = FocusParamBuilder.buildWidgetRv4(context, s, route,
                            IslandSender.endPi(context), wDp);
                }
                mgr.updateAppWidget(id, rv);
            }
        } catch (Throwable t) {
            AppLog.e("widget push: " + t);
        }
    }
}
