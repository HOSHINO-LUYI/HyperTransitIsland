package com.xiaomi.transitisland;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.widget.RemoteViews;

/**
 * v3.3.0：超级岛自定义 RemoteViews 通知发送器。
 *
 * 移植 GitHub MUKAPP/CustomLand 的上岛实现（HyperOS 3 原生焦点协议）：
 * 发送高优先级常驻通知，extras 注入 miui.focus.param.custom + miui.focus.rv
 * 系列自定义 RemoteViews + miui.focus.pics + miui.focus.ticker，
 * SystemUI 直接把通知渲染成超级岛：
 *  - 小岛/胶囊：layout_focus_island（应用图标 + 左线路 + 右当前站）
 *  - 大岛展开态：layout_focus_island_expand（六行完整导航卡片，
 *    线路/当前站→终点/站点胶囊序列+换乘徽标/剩余·分钟·ETA/票价/结束行程）
 *  - 通知中心卡片：setCustomContentView / setCustomBigContentView 高信息大卡
 *
 * 不需要 HyperIsland / LSPosed / root，纯系统标准协议。
 */
public final class IslandSender {
    private static final String TAG = "公交地铁上岛";

    public static final String CHANNEL_ID = "transit_island";
    /** v3.5.8 独立震动渠道：仅触发系统震动（无声、低优先级），
     *  用独立通知 ID 首次 alert 播放震动，不受主通知 onlyAlertOnce 抑制，
     *  且不干扰小岛/大岛/通知中心卡片。 */
    public static final String VIB_CHANNEL = "trip_vib";
    public static final String CHANNEL_NAME = "公交地铁导航";
    /** 即将到达终点提醒通知 ID（已复用主通知，保留常量仅用于清理旧残留） */
    private static final int REMINDER_NOTIFY_ID = 0x54723;
    private static final int VIB_NOTIFY_ID = 0x54722;
    public static final int NOTIFY_ID = 0x54721;

    public static final String ACTION_END = "com.xiaomi.transitisland.ACTION_END";

    /** 最近一次操作结果（设置页展示用） */
    public static volatile String lastNote = "";

    /** 当前导航状态（小组件/恢复场景读取；send 维护，cancel 清空） */
    public static volatile NavState current;
    public static volatile RouteConfig currentRoute;

    /** v489：终点前一站"即将到达"提醒态（大岛/小组件同步，3 秒后恢复） */
    public static volatile boolean arrivingNow = false;
    /** v1.1.4：震动/到达提醒去重键（当前站+状态），同站只提醒一次（终点前一站
     *  高德持续推 remain=1 快照，不加锁会每 8 秒重复震动+弹"即将到达"提醒） */
    private static volatile int lastVibeKey = -1;

    /** v1.4.9：上一帧行程的指纹，用于判断"这是新行程首帧"，避免每站都拉起手表 */
    private static String lastTripKey;

    /** v1.4.9：上一帧是否处于换乘站，用于识别"刚到达"这一瞬，避免每帧都拉起 */
    private static boolean lastTransferStop;

    private static Context appCtx;

    /** 到达终点后：5 秒自动收起大岛（关闭通知）；10 秒后小组件才结束行程（用户主动结束会先移除两个任务） */
    private static final Handler endHandler = new Handler(Looper.getMainLooper());
    private static final Runnable autoEndRunnable = new Runnable() {
        @Override public void run() {
            try {
                if (appCtx != null) {
                    AppLog.i("到达终点 5 秒后自动收起大岛（通知关闭，行程状态保留）");
                    TransitService.stop(appCtx);
                    nm(appCtx).cancel(NOTIFY_ID);
                }
            } catch (Throwable t) {
                AppLog.e("autoEnd: " + t);
            }
        }
    };
    private static final Runnable widgetEndRunnable = new Runnable() {
        @Override public void run() {
            try {
                if (appCtx != null) {
                    AppLog.i("到达终点 10 秒后结束行程，小组件恢复空态（无行程信息）");
                    current = null;
                    currentRoute = null;
                    TransitWidgetProvider.push(appCtx);
                }
            } catch (Throwable t) {
                AppLog.e("widgetEnd: " + t);
            }
        }
    };
    /** 即将到达终点提醒：3 秒后主通知恢复普通状态（不强制弹出，重新构建发送） */
    private static final Runnable arriveRunnable = new Runnable() {
        @Override public void run() {
            try {
                if (appCtx != null && current != null && current.active && !current.ended) {
                    arrivingNow = false;
                    Notification n = buildNotification(appCtx, current, currentRoute, null);
                    TransitService.start(appCtx);
                    nm(appCtx).notify(NOTIFY_ID, n);
                    TransitWidgetProvider.push(appCtx);
                    AppLog.i("即将到达提醒已收起，主通知恢复普通状态（3 秒）");
                }
            } catch (Throwable t) {
                AppLog.e("arriveRemind hide: " + t);
            }
        }
    };

    private IslandSender() {}

    private static NotificationManager nm(Context c) {
        return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    public static boolean hasPerm(Context ctx) {
        if (Build.VERSION.SDK_INT >= 33) {
            return ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    /**
     * 通知渠道：IMPORTANCE_HIGH 触发上岛/横幅。
     * v3.3.46：删除独立的「到站提醒」渠道（transit_alert）——通知设置里不再出现
     * "到站提醒"类别；震动已由前台服务内 Vibrator 直调完成，无需通知渠道辅助。
     */
    public static void ensureChannel(Context c) {
        try {
            NotificationManager m = nm(c);
            NotificationChannel ch = m.getNotificationChannel(CHANNEL_ID);
            if (ch == null) {
                ch = new NotificationChannel(CHANNEL_ID, CHANNEL_NAME,
                        NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("公交地铁导航上岛通知");
                ch.enableLights(false);
                ch.enableVibration(false);
                ch.setSound(null, null);
                m.createNotificationChannel(ch);
            }
            // v3.5.8 独立震动渠道（无声、仅震动；只播系统震动，不弹横幅）。
            // v1.0：重要度由 LOW 提升到 DEFAULT——部分 HyperOS 版本对 LOW 渠道
            // 静默处理不播震动（前台 Vibrator 直调成功但后台无感）。
            try {
                NotificationChannel vc = m.getNotificationChannel(VIB_CHANNEL);
                if (vc == null
                        || vc.getImportance() < NotificationManager.IMPORTANCE_DEFAULT) {
                    if (vc != null) m.deleteNotificationChannel(VIB_CHANNEL);
                    NotificationChannel nvc = new NotificationChannel(VIB_CHANNEL,
                            "震动提醒", NotificationManager.IMPORTANCE_DEFAULT);
                    nvc.setDescription("换乘/到达终点时的震动提醒（不影响上岛显示）");
                    nvc.enableLights(false);
                    nvc.enableVibration(true);
                    nvc.setVibrationPattern(new long[]{0, 300});
                    nvc.setSound(null, null);
                    m.createNotificationChannel(nvc);
                }
            } catch (Throwable ignored) {
            }
            // 清理旧「到站提醒」渠道（系统已创建不会自动消失，通知设置里会残留该项）
            try {
                if (m.getNotificationChannel("transit_alert") != null) {
                    m.deleteNotificationChannel("transit_alert");
                }
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            AppLog.e("ensureChannel: " + t);
        }
    }

    /**
     * 构建焦点通知：CustomLand 通道（param.custom + rv 系列）。
     * @param route 线路配置（换乘徽标数据源）
     * @param endPi 结束行程广播 PendingIntent（可 null，null 时用默认 ACTION_END）
     */
    public static Notification buildNotification(Context ctx, NavState s,
                                                 RouteConfig route, PendingIntent endPi) {
        ensureChannel(ctx);
        String line = FocusParamBuilder.metro(
                (s.lineName == null || s.lineName.isEmpty() ? "公交地铁" : s.lineName), s.isBus);
        String cur = FocusParamBuilder.station(
                (s.curStation == null || s.curStation.isEmpty()) ? "" : s.curStation);
        // 标题/正文：通知中心置顶小条 = contentTitle + contentText。
        // v3.3.37 试验结论：小岛与通知中心小条都读焦点 JSON 通道（imageTextInfoLeft/Right
        // 等），contentTitle/contentText 对两者均无效、显示不变；两者为同一焦点模板，
        // 同源同显示、无法分开控制。恢复 v3.3.36 文案，保持与 JSON 一致口径。
        String title = line + " " + cur;
        String baseText = (s.upcoming != null && s.upcoming.length > 0)
                ? "下一站 " + FocusParamBuilder.station(s.upcoming[0])
                + " · 剩余" + s.remainStations + "站"
                : "即将到站";
        String[] curXfs = route != null ? route.xferLinesAtAny(s.curIndex, s.lineName) : null;
        String text = (curXfs != null && curXfs.length > 0)
                ? "本站可换乘 " + FocusParamBuilder.joinLines(curXfs) + " · " + baseText
                : baseText;

        // 通知中心正文（可展开多行，内容与大岛展开态一致）：
        // 方向 / 票价 / ETA / 站点序列(含换乘标记) / 换乘提示四态
        StringBuilder big = new StringBuilder();
        big.append(baseText);
        if (s.direction != null && !s.direction.isEmpty()) {
            big.append("\n").append(s.direction);
        }
        if (s.fare > 0) {
            big.append("\n票价 ¥").append(s.fare);
        }
        CharSequence eta = FocusParamBuilder.buildEta(s, isNight(ctx));
        if (eta != null && eta.length() > 0) {
            big.append(" · 预计到达 ").append(eta);
        }
        // 站点序列：当前 → 后两站 → … → 终点（可换乘站带线路标记）
        StringBuilder seq = new StringBuilder();
        if (s.curStation != null && !s.curStation.isEmpty()) {
            seq.append(s.curStation).append(appendXfMark(s, s.curIndex, route));
        }
        if (s.upcoming != null) {
            for (int i = 0; i < 2 && i < s.upcoming.length; i++) {
                String st = s.upcoming[i];
                if (st == null || st.isEmpty()) continue;
                seq.append(" → ").append(st).append(appendXfMark(s, s.curIndex + 1 + i, route));
            }
            if (s.upcoming.length > 2) seq.append(" → …");
        }
        String endName = (s.endName == null) ? "" : s.endName;
        if (!endName.isEmpty()) {
            seq.append(" → ").append(endName)
                    .append(appendXfMark(s, s.totalStations - 1, route));
        }
        if (seq.length() > 0) {
            big.append("\n").append(seq);
        }
        // 换乘提示（与大岛行2四态完全一致）
        String xfer = buildXferHint(s, route);
        big.append("\n").append(xfer);

        // v1.5.0：点击超级岛的去向
        //  - Root 模式（地图联动）→ 发起本次行程的地图 App（高德/百度），
        //    把它的任务栈整体提到前台，直接回到导航详情
        //  - 免 Root 模式（本机自驱）→ 回本应用主界面
        // v1.6.13：抽成 openTargetPi，桌面小组件点击复用同一去向
        PendingIntent openPi = openTargetPi(ctx);

        Notification.Builder b = new Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_arrow)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_NAVIGATION)
                .setWhen(System.currentTimeMillis());
        try {
            b.setColor(0xFF6A00);
            b.setLargeIcon(android.graphics.drawable.Icon.createWithResource(
                    ctx, AppPrefs.sourceIcon(ctx)));
        } catch (Throwable ignored) {}

        // 通知中心大卡片关键：addAction（CustomLand 同款）。
        // 实测带 Action 按钮的焦点通知在 HyperOS 3 通知中心按"展开卡片"渲染
        // （按钮动作行 + BigTextStyle 多行正文），而不是折叠成单行小条；
        // 按钮点击 = 结束行程（与大岛/小组件共用 EndReceiver），不影响岛渲染。
        if (endPi == null) {
            endPi = endPi(ctx);
        }
        try {
            b.addAction(new Notification.Action.Builder(
                    R.drawable.ic_arrow, "结束行程", endPi).build());
        } catch (Throwable t) {
            AppLog.e("addAction: " + t);
        }

        // 通知中心：标准文本 + BigTextStyle（CustomLand 同款）。
        // 实测带 setCustomContentView/DecoratedCustomViewStyle 的焦点通知在
        // HyperOS 3 通知中心被系统强制渲染为单行小条；去掉自定义视图后
        // 通知中心显示标准卡片，折叠一行、展开可看全部多行信息，且不影响岛。
        try {
            b.setStyle(new Notification.BigTextStyle().bigText(big.toString()));
        } catch (Throwable t) {
            AppLog.e("big text style: " + t);
        }

        // v474：通知中心展开大卡（layout_notif_card 浅色深字 /
        // layout-night 深色白字，RemoteViews 按系统深浅色自动加载）
        try {
            b.setCustomBigContentView(buildNotifBigCard(ctx, s, route, endPi));
        } catch (Throwable t) {
            AppLog.e("custom big view: " + t);
        }

        if (endPi == null) {
            endPi = endPi(ctx);
        }

        // 通知中心自定义卡片：上一版实测 DecoratedCustomViewStyle + 自定义视图在
        // 焦点通知上被系统强制回退单行小条，故弃用（buildNotifCard 保留备查）。
        // 改用上面的标准文本 + BigTextStyle：通知中心折叠一行、展开多行。

        try {
            Notification n = b.build();
            n.extras.putAll(FocusParamBuilder.buildExtras(ctx, s, route, endPi));
            return n;
        } catch (Throwable t) {
            AppLog.e("focus extras inject: " + t);
            return b.build();
        }
    }

    /**
     * Maling-Island 同款"预热通知"：断网窗口内先发一条同 ID 通知，触发
     * SystemUI 完成白名单校验（xmsf 断网 → 查询失败/降级），120ms 后同 ID
     * 更新为正式通知——同一通知 ID 的更新复用首次校验结果，从而上岛。
     * 之前只发一次时，校验失败直接拒绝渲染。
     */
    private static void notifyWithWarmup(Context ctx, Notification n) {
        try {
            nm(ctx).notify(NOTIFY_ID, n);
            Thread.sleep(120);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        nm(ctx).notify(NOTIFY_ID, n);
    }

    /** 结束行程按钮 PendingIntent（显式 component + 显式 action，通知/大岛/小组件共用） */
    public static PendingIntent endPi(Context ctx) {
        Intent endIntent = new Intent(ACTION_END).setClass(ctx, EndReceiver.class);
        return PendingIntent.getBroadcast(ctx, 2, endIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** 锁屏/通知中心「行程详情」大卡片：独立标准通知（无焦点 extras）。
     * 焦点通知在锁屏被系统渲染为胶囊小条（不可改），此卡在锁屏与通知中心
     * 以可展开大卡片形态显示完整行程信息；onGoing + BigTextStyle + 结束行程按钮，
     * 与岛数据同源同步更新。 */
    /**
     * 震动提醒（换乘/终点/即将到达时）：双通道。
     * 通道1 Vibrator 直调（前台/进程存活立即生效）；
     * 通道2 独立震动渠道（trip_vib）+ 独立通知 ID 发一条瞬时通知，
     *      由系统通知服务播放震动——后台/锁屏可靠，且首次 alert 不受
     *      onlyAlertOnce 抑制（v3.5.8 修复后台/锁屏不震）；0.6 秒后自动取消。
     */
    private static void vibrateNow(Context ctx, NavState s, RouteConfig route) {
        // 通道1：Vibrator 直调（立即反馈）
        try {
            Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= 26) {
                    v.vibrate(VibrationEffect.createOneShot(400,
                            VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    v.vibrate(400);
                }
                AppLog.i("vibrateNow: Vibrator 直调 OK");
            } else {
                AppLog.w("vibrateNow: 无振动马达");
            }
        } catch (Throwable t) {
            AppLog.e("vibrateNow vibrator: " + t);
        }
        // 通道2：独立震动渠道 + 独立 ID 瞬时通知（系统播放震动，后台/锁屏可靠）
        try {
            NotificationManager m = nm(ctx);
            if (m.getNotificationChannel(VIB_CHANNEL) == null) ensureChannel(ctx);
            Notification n = new Notification.Builder(ctx, VIB_CHANNEL)
                    .setSmallIcon(R.drawable.ic_arrow)
                    .setContentTitle("震动提醒")
                    .setPriority(Notification.PRIORITY_MIN)
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(false)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    // v1.0：显式声明默认震动，绕过部分系统对通知渠道震动的静默处理
                    .setDefaults(Notification.DEFAULT_VIBRATE)
                    .build();
            m.notify(VIB_NOTIFY_ID, n);
            endHandler.removeCallbacks(vibCancelRunnable);
            endHandler.postDelayed(vibCancelRunnable, 600);
            AppLog.i("vibrateNow: 独立震动渠道触发 OK");
        } catch (Throwable t) {
            AppLog.e("vibrateNow channel: " + t);
        }
    }

    /** 震动瞬时通知 0.6 秒后取消（不残留通知卡片） */
    static final Runnable vibCancelRunnable = () -> {
        try {
            nm(appCtx).cancel(VIB_NOTIFY_ID);
        } catch (Throwable ignored) {
        }
    };

    /** 即将到达终点提醒：复用主通知（NOTIFY_ID）强制弹出大岛"即将到达 终点站"，
     * 不再创建独立提醒通知 → 通知中心/锁屏不出现"到站提醒"卡片；
     * 震动与自动弹出不受影响。3 秒后主通知恢复普通状态。 */
    private static void sendArriveReminder(Context ctx, NavState s, RouteConfig route) {
        try {
            arrivingNow = true;
            String end = (s.endName == null || s.endName.isEmpty()) ? "终点" : s.endName;
            Notification n = buildNotification(ctx, s, route, null);
            // 强制自动弹出大岛，并覆盖大岛标题为"即将到达 终点站"
            Bundle extras = FocusParamBuilder.buildExtras(ctx, s, route, endPi(ctx), true);
            RemoteViews exp = extras.getParcelable("miui.focus.rv.island.expand");
            if (exp != null) {
                exp.setTextViewText(R.id.islandTitle, "即将到达 " + FocusParamBuilder.station(end));
                exp.setTextViewText(R.id.islandSub, "剩余约 1 分钟 · 请准备下车");
                extras.putParcelable("miui.focus.rv.island.expand", exp);
            }
            n.extras.putAll(extras);
            TransitService.start(appCtx == null ? ctx.getApplicationContext() : appCtx);
            // 按绕过方式发布：Shizuku 断网预热 / 模块直接发布
            final Context fCtx = appCtx == null ? ctx.getApplicationContext() : appCtx;
            XmsfIslandBypass.runWithBypass(fCtx, AppPrefs.isShizukuBypass(fCtx),
                    () -> notifyWithWarmup(ctx, n));
            endHandler.removeCallbacks(arriveRunnable);
            endHandler.postDelayed(arriveRunnable, 3000);
            AppLog.i("sendArriveReminder: 即将到达 " + end + "（复用主通知，3 秒恢复）");
        } catch (Throwable t) {
            AppLog.e("sendArriveReminder: " + t);
        }
    }

    /** 换乘提示四态（与大岛行2完全一致）：到站换乘 / 预告 / 本站可换乘+预告 / 无可换乘 */
    public static String buildXferHint(NavState s, RouteConfig route) {
        boolean hasPlan = s.xferText != null && !s.xferText.isEmpty()
                && !"后续无换乘 · 直达终点".equals(s.xferText);
        String[] curXfs = route != null ? route.xferLinesAtAny(s.curIndex, s.lineName) : null;
        boolean curXf = curXfs != null && curXfs.length > 0;
        if (hasPlan) {
            boolean isPlanStation = route != null && route.xferLineAt(s.curIndex) != null;
            if (isPlanStation) {
                // 到达换乘站：本站可换乘 + 在此换乘几号线及方向
                return curXf ? ("本站可换乘 " + FocusParamBuilder.joinLines(curXfs)
                        + " · " + s.xferText) : s.xferText;
            }
            if (curXf) {
                return "本站可换乘 " + FocusParamBuilder.joinLines(curXfs) + " · " + s.xferText;
            }
            return s.xferText;
        }
        return curXf ? ("本站可换乘 " + FocusParamBuilder.joinLines(curXfs))
                : "本站无可换乘线路";
    }

    /** 当前系统是否深色模式（通知中心深浅色适配用） */
    private static boolean isNight(Context ctx) {
        return (ctx.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    /** 站名后附加可换乘线路标记（如"红土地(10)"），无可换乘返回空串 */
    private static String appendXfMark(NavState s, int idx, RouteConfig route) {
        if (route == null) return "";
        String[] xfs = route.xferLinesAtAny(idx, s.lineName);
        if (xfs == null || xfs.length == 0) return "";
        StringBuilder sb = new StringBuilder("(");
        for (int i = 0; i < xfs.length; i++) {
            if (i > 0) sb.append("·");
            sb.append(FocusParamBuilder.xfShort(xfs[i]));
        }
        sb.append(")");
        return sb.toString();
    }

    /** 通知中心收起态高卡（折叠即显示多行：标题/票价 + 副标题 + 站点序列） */
    private static RemoteViews buildNotifCard(Context ctx, NavState s, RouteConfig route) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.layout_notif_card_small);
        String line = (s.lineName == null || s.lineName.isEmpty() ? "公交地铁" : s.lineName);
        String dir = (s.direction == null) ? "" : s.direction;
        String cur = (s.curStation == null || s.curStation.isEmpty()) ? "当前站" : s.curStation;
        String end = (s.endName == null) ? "" : s.endName;
        String lineDir = line + (dir.isEmpty() ? "" : "(" + dir + ")");

        rv.setImageViewResource(R.id.notifIcon, AppPrefs.sourceIcon(ctx));
        rv.setTextViewText(R.id.notifTitle, line + " · " + cur + "→" + end);
        rv.setTextViewText(R.id.notifFare, s.fare > 0 ? "票价 ¥" + s.fare : "票价 --");
        rv.setTextViewText(R.id.notifSub, lineDir + " · 剩余" + s.remainStations + "站 · "
                + FocusParamBuilder.buildEta(s, isNight(ctx)));

        // 站点序列：当前橙 + 下一站白蓝 + 省略号 + 终点金
        rv.setTextViewText(R.id.notifCurChip,
                FocusParamBuilder.fitChip((s.curIndex + 1) + " " + cur, 6));
        boolean hasNext = s.upcoming != null && s.upcoming.length > 0
                && s.upcoming[0] != null && !s.upcoming[0].isEmpty();
        if (hasNext) {
            rv.setTextViewText(R.id.notifChip1,
                    FocusParamBuilder.fitChip(s.upcoming[0], 5));
            rv.setViewVisibility(R.id.notifChip1, android.view.View.VISIBLE);
        } else {
            rv.setViewVisibility(R.id.notifChip1, android.view.View.GONE);
        }
        boolean more = s.upcoming != null && s.upcoming.length > 1;
        rv.setViewVisibility(R.id.notifMore, more ? android.view.View.VISIBLE : android.view.View.GONE);

        String endName = (end == null) ? "" : end;
        boolean endShown = false;
        if (s.upcoming != null) {
            for (String u : s.upcoming) {
                if (endName.equals(u)) { endShown = true; break; }
            }
        }
        if ((more || !endShown) && !endName.isEmpty()) {
            rv.setTextViewText(R.id.notifEndChip,
                    FocusParamBuilder.fitChip(endName, 8));
            rv.setViewVisibility(R.id.notifEndChip, android.view.View.VISIBLE);
        } else {
            rv.setViewVisibility(R.id.notifEndChip, android.view.View.GONE);
        }
        return rv;
    }

    /** 通知中心展开大卡（高信息量：标题/副标题/票价 + 站点胶囊 + 换乘 + 结束按钮） */
    private static RemoteViews buildNotifBigCard(Context ctx, NavState s, RouteConfig route,
                                                 PendingIntent endPi) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.layout_notif_card);
        // v1.7.18：通知中心大卡也不设置任何自定义背景（用系统默认渲染），
        // 地标建筑放中部偏右，图片用 drawable 里的动态 webp（首帧即完整建筑）
        try {
            LandmarkLib.Lm lm = LandmarkLib.pickFor(s);
            if (lm == null) {
                rv.setViewVisibility(R.id.notifLandmarkDeco, 8 /* View.GONE */);
            } else {
                rv.setImageViewResource(R.id.notifLandmarkDeco, lm.resStatic);
            }
        } catch (Throwable t) {
            AppLog.e("通知大卡地标: " + t);
        }
        String line = (s.lineName == null || s.lineName.isEmpty() ? "公交地铁" : s.lineName);
        String dir = (s.direction == null) ? "" : s.direction;
        String cur = (s.curStation == null || s.curStation.isEmpty()) ? "当前站" : s.curStation;
        String end = (s.endName == null || s.endName.isEmpty()) ? "" : s.endName;
        String lineDir = line + (dir.isEmpty() ? "" : "(" + dir + ")");

        rv.setImageViewResource(R.id.notifIcon, AppPrefs.sourceIcon(ctx));
        rv.setTextViewText(R.id.notifTitle, line + " · " + cur + "→" + end);
        rv.setTextViewText(R.id.notifSub, lineDir + " · 剩余" + s.remainStations + "站 · "
                + FocusParamBuilder.buildEta(s, isNight(ctx)));
        rv.setTextViewText(R.id.notifFare, s.fare > 0 ? "票价 ¥" + s.fare : "票价 --");

        // 站点胶囊序列
        rv.setTextViewText(R.id.notifCurChip,
                FocusParamBuilder.fitChip((s.curIndex + 1) + " " + cur, 6));
        String curXf = route != null ? route.xferLineAt(s.curIndex) : null;
        FocusParamBuilder.setXferChip(rv, R.id.notifXfChipA, curXf);

        if (s.upcoming != null) {
            for (int i = 0; i < 2; i++) {
                int chipId = (i == 0) ? R.id.notifChip1 : R.id.notifChip2;
                int xfId = (i == 0) ? R.id.notifXfChipB : R.id.notifXfChipC;
                if (i < s.upcoming.length && s.upcoming[i] != null && !s.upcoming[i].isEmpty()) {
                    rv.setTextViewText(chipId,
                            FocusParamBuilder.fitChip(s.upcoming[i], 5));
                    rv.setViewVisibility(chipId, android.view.View.VISIBLE);
                    String xf = route != null ? route.xferLineAt(s.curIndex + 1 + i) : null;
                    FocusParamBuilder.setXferChip(rv, xfId, xf);
                } else {
                    rv.setViewVisibility(chipId, android.view.View.GONE);
                    rv.setViewVisibility(xfId, android.view.View.GONE);
                }
            }
        } else {
            rv.setViewVisibility(R.id.notifChip1, android.view.View.GONE);
            rv.setViewVisibility(R.id.notifChip2, android.view.View.GONE);
            rv.setViewVisibility(R.id.notifXfChipB, android.view.View.GONE);
            rv.setViewVisibility(R.id.notifXfChipC, android.view.View.GONE);
        }

        boolean more = s.upcoming != null && s.upcoming.length > 2;
        rv.setViewVisibility(R.id.notifMore, more ? android.view.View.VISIBLE : android.view.View.GONE);

        String endName = (end == null) ? "" : end;
        boolean endShown = false;
        if (s.upcoming != null) {
            for (String u : s.upcoming) {
                if (endName.equals(u)) { endShown = true; break; }
            }
        }
        if ((more || !endShown) && !endName.isEmpty()) {
            rv.setTextViewText(R.id.notifEndChip,
                    FocusParamBuilder.fitChip(endName, 8));
            rv.setViewVisibility(R.id.notifEndChip, android.view.View.VISIBLE);
            String endXf = (route != null && s.totalStations > 0)
                    ? route.xferLineAt(s.totalStations - 1) : null;
            FocusParamBuilder.setXferChip(rv, R.id.notifEndXfChip, endXf);
        } else {
            rv.setViewVisibility(R.id.notifEndChip, android.view.View.GONE);
            rv.setViewVisibility(R.id.notifEndXfChip, android.view.View.GONE);
        }

        // 换乘提示 + 结束按钮
        String xfer = (s.xferText != null && !s.xferText.isEmpty())
                ? s.xferText : "后续无换乘 · 直达终点";
        rv.setTextViewText(R.id.notifXfer, xfer);
        if (endPi != null) {
            rv.setOnClickPendingIntent(R.id.notifEndBtn, endPi);
        }
        return rv;
    }

    /** 发送 / 更新导航通知（同步小组件；换乘/终点弹大岛时震动；终点 5 秒后自动结束） */
    public static void send(Context ctx, NavState s, RouteConfig route) {
        ensureChannel(ctx);
        if (!hasPerm(ctx)) {
            lastNote = "无通知权限：请到系统设置允许通知";
            AppLog.w("send no notify permission");
            return;
        }
        try {
            // 状态判定：
            //  atEnd     到达终点 → 主通知弹大岛 + 震动 + 5 秒自动结束
            //  arriving  终点前一站（下一站即终点）且非换乘站 → 弹"即将到达终点站"提醒，3 秒收起 + 震动
            //  needPop   换乘站 / 终点 → 主通知 enableFloat 自动弹大岛 + 震动
            // v1.6.73：候车（wait）不可能到达终点——公交/地铁在起点站、换乘站等车时
            // 数据源可能把剩余站报成 0（百度 getRemainStopCountInStep 实测恒 0），
            // 单凭 remain<=0 判终点会 5 秒自动收岛。wait 态一律不算到终点。
            boolean atEnd = s.remainStations <= 0 && !"wait".equals(s.milestone);
            // 换乘站到达时全程剩余也可能是 1（换乘后只剩一站），但那不是“终点前一站”。
            boolean arriving = s.remainStations == 1 && !s.segmentArrived;
            boolean needPop = route != null
                    && (route.xferLineAt(s.curIndex) != null || atEnd);
            // appCtx 提前赋值：后续（含震动/前台服务）统一用 Application 上下文，
            // 避免 Activity 上下文退后台后失效
            appCtx = ctx.getApplicationContext();
            Notification n = buildNotification(ctx, s, route, null);
            // 发送通道分流（v1.0 双通道）：
            //  - Shizuku 授权 → 发布前临时断开 com.xiaomi.xmsf 联网使白名单校验失效
            //  - 默认「模块解锁白名单」（root+HyperCeiler 环境）→ 直接发布
            boolean shizukuBypass = AppPrefs.isShizukuBypass(ctx);
            XmsfIslandBypass.runWithBypass(appCtx, shizukuBypass,
                    () -> notifyWithWarmup(ctx, n));
            // 顺序：先发主岛焦点通知（SystemUI 上岛），再确保前台服务运行。
            // 前台服务使用独立 SVC_NOTIFY_ID，不碰主岛通知 → 焦点属性纯净，
            // 退后台/锁屏后 SystemUI 稳定渲染小岛（v3.4.8 分离方案）。
            TransitService.start(appCtx);
            int vibeKey = (s.curIndex << 4) | (arriving ? 1 : (atEnd ? 2 : 0));
            if (vibeKey != lastVibeKey) {
                lastVibeKey = vibeKey;
                if (arriving && !needPop) {
                    sendArriveReminder(ctx, s, route);
                    vibrateNow(appCtx, s, route);
                } else if (needPop) {
                    vibrateNow(appCtx, s, route);
                }
            }
            // v1.4.9：新行程首帧 → 拉起手表端快应用（同一条行程内每站不重复拉起）
            // v1.6.73：tripKey 去掉 lineName——步行→线路切换（"步行|观音桥站|8" →
            // "3号线|观音桥站|8"）会把同一条行程判成新行程，重复拉起手表端
            String tripKey = (s.endName == null ? "" : s.endName) + "|" + s.totalStations;
            if (!tripKey.equals(lastTripKey)) {
                lastTripKey = tripKey;
                AppLog.i("new trip -> launch watch app: " + tripKey);
                com.xiaomi.transitisland.watch.WatchBridge.onTripStarted();
            }
            // v1.4.9：刚到达换乘站 → 拉起手表，由手表端执行震动 + 亮屏
            boolean transferNow = false;
            try {
                transferNow = com.xiaomi.transitisland.watch.WatchBridge
                        .isTransferStop(s.curIndex, route);
            } catch (Throwable t) {
                transferNow = false;
            }
            if (transferNow && !lastTransferStop) {
                AppLog.i("transfer stop arrived -> launch watch app");
                com.xiaomi.transitisland.watch.WatchBridge.onTripStarted();
            }
            lastTransferStop = transferNow;
            current = s;
            currentRoute = route;
            // 持久化行程状态：进程被系统回收后 App/小组件可恢复（v3.4.6）
            // v1.1.1：高德联动行程不写入持久化——快照由高德 hook 通道实时推送，
            // 写入会把自驱恢复路径污染成联动数据（curStation/lineName 脏值，
            // 日志中"第6/14站 cur=4 lineName=步行"即由此产生）
            if (!AppPrefs.isLinkedMode(appCtx)) {
                TripStateStore.save(appCtx, s, route);
            }

            // 无条件清掉旧行程残留的自动结束任务（新行程开始时防误杀）
            endHandler.removeCallbacks(autoEndRunnable);
            endHandler.removeCallbacks(widgetEndRunnable);
            // 到达终点：5 秒后自动收起大岛；10 秒后小组件结束行程（用户主动结束会先取消）
            if (s.remainStations <= 0) {
                endHandler.postDelayed(autoEndRunnable, 5000);
                endHandler.postDelayed(widgetEndRunnable, 10000);
            }

            // 小组件同步：4×2 大组件（大岛同款内容）+ 2×2 小组件（精简信息）
            TransitWidgetProvider.push(ctx);
            // v1.6.13：通知主页行程卡实时刷新（此前仅切页/onResume 才刷）
            notifyState();
            // v1.6.22：行程每帧更新立即推手表（联动模式不写 trip_state，prefs 监听不触发，
            // 只能靠手表轮询 → 手表比手机慢一站；这里直接推一帧消除轮询延迟）
            try {
                com.xiaomi.transitisland.watch.WatchBridge.notifyTripUpdate();
            } catch (Throwable t) {
                AppLog.e("notifyTripUpdate: " + t);
            }

            lastNote = "已发送超级岛通知: " + (s.lineName == null ? "" : s.lineName) + " · "
                    + s.curStation + "→" + s.endName;
            AppLog.i("send() focus notify OK, ver=3.3.46 protocol="
                    + FocusParamBuilder.focusProtocol(ctx)
                    + " cur=" + s.curStation + " remain=" + s.remainStations
                    + " min=" + s.remainMinutes + " eta=" + s.eta + " fare=" + s.fare
                    + " pop=" + needPop);
        } catch (Throwable t) {
            AppLog.e("send: " + t);
            lastNote = "发送失败: " + t;
        }
    }

    /** 结束行程：停止前台服务 + 关闭通知 + 清空行程状态 + 小组件恢复空态 */
    public static void cancel(Context ctx) {
        try {
            endHandler.removeCallbacks(autoEndRunnable);
            endHandler.removeCallbacks(widgetEndRunnable);
            endHandler.removeCallbacks(arriveRunnable);
            arrivingNow = false;
            lastVibeKey = -1;
            TransitService.stop(ctx);
            // 1.4.4：先告诉手表端行程已结束，再清 trip_state；
            // 否则手表下次请求读到空状态，会闪回"未开始导航"
            com.xiaomi.transitisland.watch.WatchBridge.notifyTripEnd();
            nm(ctx).cancel(NOTIFY_ID);
            nm(ctx).cancel(REMINDER_NOTIFY_ID);
            nm(ctx).cancel(VIB_NOTIFY_ID);
            nm(ctx).cancel(TransitService.SVC_NOTIFY_ID);
            current = null;
            currentRoute = null;
            lastTripKey = null;
            lastTransferStop = false;
            TripStateStore.clear(ctx);
            TransitWidgetProvider.push(ctx);
            AppLog.i("cancel() notification cancelled");
            notifyState();
        } catch (Throwable t) {
            AppLog.e("cancel: " + t);
        }
    }

    // ───────────── v1.6.13：主页行程卡实时刷新 + 岛/小组件统一点击去向 ─────────────

    /** 行程状态变化监听（MainActivity.onResume 注册、onPause 摘除） */
    public interface StateListener {
        void onIslandStateChanged();
    }

    private static volatile StateListener stateListener;

    public static void setStateListener(StateListener l) {
        stateListener = l;
    }

    private static void notifyState() {
        StateListener l = stateListener;
        if (l != null) {
            try {
                l.onIslandStateChanged();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 岛/小组件点击的统一去向：Root 联动 → 发起行程的地图 App（任务栈提前台），
     * 免 Root / 地图缺失 → 本应用主页。requestCode 101 与历史岛点击保持一致。
     */
    public static PendingIntent openTargetPi(Context ctx) {
        Intent open = null;
        try {
            String mapPkg = TripOrigin.mapPackage(ctx);
            if (mapPkg != null) {
                open = TripOrigin.launchIntent(ctx, mapPkg);
                AppLog.i("open target -> " + (open == null ? "map app missing, fallback"
                        : TripOrigin.label(mapPkg)));
            }
        } catch (Throwable t) {
            AppLog.e("openTargetPi: " + t);
        }
        if (open == null) {
            open = new Intent(ctx, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return PendingIntent.getActivity(ctx, 101, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
