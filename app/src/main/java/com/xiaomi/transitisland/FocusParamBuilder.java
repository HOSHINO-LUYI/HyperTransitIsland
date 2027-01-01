package com.xiaomi.transitisland;

import android.app.PendingIntent;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.RemoteViews;

import com.xiaomi.transitisland.AppLog;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * v3.3.0：超级岛自定义焦点通知参数构建器。
 *
 * 移植自 GitHub MUKAPP/CustomLand 的上岛实现（HyperOS 3 原生焦点协议，
 * 不需要 HyperIsland / LSPosed 模块）。核心：
 *  - extras["miui.focus.param.custom"] = 自定义焦点 JSON（protocol=1，
 *    param_island.bigIslandArea 等；注意：此键的 JSON 直接是 param_v2
 *    内容，无外层包装）
 *  - extras["miui.focus.rv"] / rvNight / rv.fullAod / rv.island.expand
 *    = 自定义 RemoteViews（小岛/夜间/AOD/大岛展开态布局），
 *    布局完全由应用定义 → 大岛展开态可塞六行完整导航信息
 *  - extras["miui.focus.pics"] = 岛图标 Bundle（pic_icon_light / _secondary / _dark）
 *
 * v3.3.5 变更：
 *  - 小岛精简为「应用图标 + 左线路 + 右当前站」
 *  - 大岛站点预览省略号后补终点胶囊（金底），终点可换乘也挂线路徽标
 *  - 自动弹出按官方 islandFirstFloat / enableFloat 字段控制：
 *    仅在「此站需换乘」或「到达终点要下车」时自动弹出，其余保持收起由用户手动展开
 */
public final class FocusParamBuilder {

    private FocusParamBuilder() {}

    /** 设备焦点协议版本（0=不支持，1=OS1，2=OS2，3=OS3 超级岛） */
    public static int focusProtocol(Context ctx) {
        try {
            return Settings.System.getInt(ctx.getContentResolver(), "notification_focus_protocol", 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * 构建焦点通知所需 extras。
     * @param route 线路配置（换乘徽标数据源）
     * @param endPi 结束行程按钮 PendingIntent（广播，关闭通知）
     */
    public static Bundle buildExtras(Context ctx, NavState s, RouteConfig route,
                                     PendingIntent endPi) {
        return buildExtras(ctx, s, route, endPi, false);
    }

    /**
     * @param forceFloat 强制自动弹出大岛（用于"即将到达终点"提醒等一次性提醒通知；
     *                   false 时按换乘/终点自动判断）
     */
    public static Bundle buildExtras(Context ctx, NavState s, RouteConfig route,
                                     PendingIntent endPi, boolean forceFloat) {
        Bundle b = new Bundle();
        if (s != null && transferArrivalState(s)) {
            AppLog.i("TransferSlot: left=" + islandLeft(s, route)
                    + " right=" + islandRight(s, route)
                    + " ticker=" + islandTicker(s, route)
                    + " target=" + transferTargetLine(s, route)
                    + " cur=" + s.curStation + " idx=" + s.curIndex);
        }

        // 1. 岛图标（标准 key + 兼容 key 都放；AOD 用数据源图标）
        b.putBundle("miui.focus.pics", buildPics(ctx, s));
        b.putParcelable("miui.appIcon", Icon.createWithResource(ctx, AppPrefs.sourceIcon(ctx)));

        // 2. 动作 Bundle（两通道共用，供"结束行程"按钮）
        try {
            Bundle actions = new Bundle();
            actions.putParcelable("miui.focus.action_complete",
                    new android.app.Notification.Action.Builder(
                            android.R.drawable.ic_menu_close_clear_cancel,
                            "结束行程", endPi).build());
            b.putBundle("miui.focus.actions", actions);
        } catch (Throwable t) {
            AppLog.e("focus actions: " + t);
        }

        // 3. 通道按设置分流（v1.0 实测结论）：
        //    - 模块解锁白名单（默认，HyperCeiler 移除白名单）→ 全面放行，
        //      走自定义通道（param.custom + rv 六行 RemoteViews 大岛布局）；
        //    - Shizuku 授权 → 仅标准通道放行，custom/rv 存在会拖垮整个通知，
        //      只注入标准通道（param_v2 包装，保底上岛）。
        boolean shizuku = AppPrefs.BYPASS_SHIZUKU.equals(AppPrefs.bypassMode(ctx));
        if (shizuku) {
            String stdJson = buildStandardJson(ctx, s, route, endPi, forceFloat);
            if (stdJson != null) {
                b.putString("miui.focus.param", stdJson);
            }
            // v1.0.453 试验：标准通道加 channeltype（航旅纵横 SDK 实证 key=value travel01）。
            // 目的：观察 SystemUI 是否据此切换"出行类"模板渲染（可能是模板选择开关）。
            b.putString("miui.focus.param.channeltype", "travel01");
            AppLog.i("FocusParamBuilder: 绕过方式=Shizuku → 标准通道 + channeltype=travel01");
        } else {
            String customJson = buildCustomJson(s, route, forceFloat);
            if (customJson != null) {
                b.putString("miui.focus.param.custom", customJson);
            }
            try {
                b.putParcelable("miui.focus.rv", buildExpandRvLight(ctx, s, route, endPi));
                b.putParcelable("miui.focus.rvNight", buildExpandRv(ctx, s, route, endPi));
                b.putParcelable("miui.focus.rv.fullAod",
                        buildIslandRv(ctx, s, route, endPi, true));
                b.putParcelable("miui.focus.rv.island.expand",
                        buildExpandRv(ctx, s, route, endPi));
            } catch (Throwable t) {
                AppLog.e("focus rv: " + t);
            }
            try {
                b.putString("miui.focus.ticker", buildIslandText(s, route));
            } catch (Throwable t) {
                AppLog.e("focus ticker: " + t);
            }
            AppLog.i("FocusParamBuilder: 绕过方式=模块 → 自定义通道（六行布局）");
        }

        return b;
    }

    /** 岛图标 Bundle：应用图标 + AOD 息屏线路色徽标（v3.5.8 随数据源切换） */
    private static Bundle buildPics(Context ctx, NavState s) {
        Bundle pics = new Bundle();
        String lineName = s.lineName;
        boolean isBus = s.isBus;
        int icon = AppPrefs.sourceIcon(ctx);
        pics.putParcelable("miui.focus.pic_icon_light",
                Icon.createWithResource(ctx, icon));
        pics.putParcelable("miui.focus.pic_icon_light_secondary",
                Icon.createWithResource(ctx, icon));
        pics.putParcelable("miui.focus.pic_icon_dark",
                Icon.createWithResource(ctx, icon));
        // v1.0：标准焦点协议（miui.focus.param, protocol=3）引用的图标 key
        // （Maling-Island 同款）：pic_icon_main / pic_app / pic_ticker / pic_im_badge
        pics.putParcelable("miui.focus.pic_icon_main",
                Icon.createWithResource(ctx, icon));
        pics.putParcelable("miui.focus.pic_app",
                Icon.createWithResource(ctx, icon));
        pics.putParcelable("miui.focus.pic_ticker",
                Icon.createWithResource(ctx, icon));
        pics.putParcelable("miui.focus.pic_im_badge",
                Icon.createWithResource(ctx, icon));
        // AOD 息屏图标：线路色圆角徽标（白色线路名），更直观
        try {
            pics.putParcelable("miui.focus.pic_aod", buildAodIcon(ctx, lineName));
        } catch (Throwable t) {
            AppLog.e("buildAodIcon: " + t);
        }
        // v466：coverInfo 左上角交通方式图标（地铁→蓝底"地"字徽标；公交→绿底"公"字徽标）。
        // SystemUI getIcon 按 key 从 bundle 取 Icon（任意 key 可用，pic_none 已验证）。
        try {
            pics.putParcelable("miui.focus.pic_metro", buildTransitIcon(ctx, false));
            pics.putParcelable("miui.focus.pic_bus", buildTransitIcon(ctx, true));
        } catch (Throwable t) {
            AppLog.e("buildTransitIcon: " + t);
        }
        // v1.1.6：线路徽章（线路色圆角+白色线路名）——候车/进站未上车时小岛左图
        try {
            pics.putParcelable("miui.focus.pic_line_badge",
                    Icon.createWithBitmap(buildLineBadgeBmp(ctx, lineName, isBus)));
        } catch (Throwable t) {
            AppLog.e("buildLineBadge: " + t);
        }
        // v1.1.9：圆形数字徽章（HMC badge()：地铁1号线→1、轨道交通3号线→3，
        // 无数字取去"地铁/线"前2字）——行驶/换乘/到站/终点左图
        try {
            pics.putParcelable("miui.focus.pic_line_badge_circle",
                    Icon.createWithBitmap(buildCircleBadgeBmp(ctx, lineName, isBus)));
        } catch (Throwable t) {
            AppLog.e("buildCircleBadge: " + t);
        }
        // v1.1.9：圆形蓝色步行人（HMC walker()）——步行段左图
        try {
            pics.putParcelable("miui.focus.pic_walker",
                    Icon.createWithBitmap(buildWalkerBmp()));
        } catch (Throwable t) {
            AppLog.e("buildWalker: " + t);
        }
        // v1.1.9：弱信号图（HMC weakSignal()：红底白竖条）——gpsSignalStatus==0 主图
        try {
            pics.putParcelable("miui.focus.pic_weak_signal",
                    Icon.createWithBitmap(buildWeakSignalBmp()));
        } catch (Throwable t) {
            AppLog.e("buildWeakSignal: " + t);
        }
        // v1.1.9：换乘右槽 chip（下一线路短名+色，HMC transferCard rightLine）
        if (s.nextLine != null && !s.nextLine.isEmpty()) {
            try {
                pics.putParcelable("miui.focus.pic_line_badge_next",
                        Icon.createWithBitmap(buildChipBmp(ctx,
                                lineShort(s.nextLine, s.nextLineBus),
                                CityPalette.colorForCurrent(s.nextLine))));
            } catch (Throwable t) {
                AppLog.e("buildNextBadge: " + t);
            }
        }
        // v464：透明占位图标（保留，供其他通道引用）
        try {
            android.graphics.Bitmap noneBmp = android.graphics.Bitmap.createBitmap(1, 1,
                    android.graphics.Bitmap.Config.ARGB_8888);
            pics.putParcelable("miui.focus.pic_none", Icon.createWithBitmap(noneBmp));
        } catch (Throwable t) {
            AppLog.e("buildPicNone: " + t);
        }
        return pics;
    }

    /** v1.1.6：HMC 式线路徽章——线路色圆角矩形 + 白色线路名
     *  （对齐 HyperMusicCover chip() 视觉：候车/进站未上车时小岛左侧图片槽）。
     *  线路名去「地铁」前缀（避免与右侧重复），长名按比例缩字号 */
    private static android.graphics.Bitmap buildLineBadgeBmp(Context ctx, String lineName,
                                                              boolean isBus) {
        int color;
        try {
            color = CityPalette.colorForCurrent(lineName == null ? "" : lineName);
        } catch (Throwable t) {
            color = isBus ? 0xFF10B981 : 0xFF2563EB;
        }
        // v1.3.7：徽标短名「3号线」（数字+号线）——用户要求矩形框内线路色底
        // 只显示「3号线」（「轨道交通3号线」→「3号线」）
        String label = badgeShort(lineName, isBus);
        if (label.isEmpty()) label = isBus ? "公交" : "地铁";
        return buildChipBmp(ctx, label, color);
    }

    /** v1.1.8：通用 chip 绘制（HMC chip()：线路色圆角 + 白色文本，长名按宽高比缩字号） */
    /** v1.1.9：HMC badge() 圆形线路徽章——线路色圆 + 白字数字
     *  （「地铁1号线」→1、「轨道交通3号线」→3；无数字取去「地铁/公交/线」前2字，空→"M"） */
    private static android.graphics.Bitmap buildCircleBadgeBmp(Context ctx, String lineName,
                                                               boolean isBus) {
        int size = 96;
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(size, size,
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
        android.graphics.Paint p = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        int color;
        try {
            color = CityPalette.colorForCurrent(lineName == null ? "" : lineName);
        } catch (Throwable t) {
            color = isBus ? 0xFF10B981 : 0xFF2563EB;
        }
        p.setColor(color);
        cv.drawCircle(size / 2f, size / 2f, size / 2f, p);
        String base = lineShort(lineName, isBus)
                .replaceAll("[(（][^)）]*[)）]", "").trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(base);
        String digits = m.find() ? m.group() : null;
        String label = digits != null ? digits
                : base.replaceAll("^(地铁|公交)", "").replaceAll("线$", "").trim();
        if (label.isEmpty()) label = "M";
        // v1.6.14：公交数字路号允许 3 位（117/116 不再被截成"11"）；
        // 仅非数字短名超 3 字才截断
        if (label.length() > 3) label = label.substring(0, 3);
        p.setColor(0xFFFFFFFF);
        p.setTextAlign(android.graphics.Paint.Align.CENTER);
        p.setTypeface(android.graphics.Typeface.create("sans-serif-medium",
                android.graphics.Typeface.BOLD));
        p.setTextSize(label.length() <= 1 ? 56f : (label.length() == 2 ? 44f : 32f));
        android.graphics.Paint.FontMetrics fm = p.getFontMetrics();
        cv.drawText(label, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, p);
        return bmp;
    }

    /** v1.1.9：HMC walker() 圆形蓝色步行人（步行段小岛左图） */
    /** v1.6.11：主页行程卡步行态图标（蓝底白色步行小人，与小岛/大岛一致） */
    public static android.graphics.Bitmap walkerBmp() {
        return buildWalkerBmp();
    }

    private static android.graphics.Bitmap buildWalkerBmp() {
        int size = 96;
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(size, size,
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
        android.graphics.Paint p = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF4A86FF);
        cv.drawCircle(size / 2f, size / 2f, size / 2f, p);
        p.setColor(0xFFFFFFFF);
        cv.drawCircle(size / 2f + 4f, size / 2f - 27f, 7.5f, p);
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setStrokeWidth(8f);
        p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        cv.drawLine(size / 2f + 1f, size / 2f - 14f, size / 2f - 4f, size / 2f + 8f, p);
        android.graphics.Path body = new android.graphics.Path();
        body.moveTo(size / 2f - 17f, size / 2f + 2f);
        body.lineTo(size / 2f - 9f, size / 2f - 9f);
        body.lineTo(size / 2f + 1f, size / 2f - 13f);
        body.lineTo(size / 2f + 10f, size / 2f - 2f);
        body.lineTo(size / 2f + 18f, size / 2f);
        cv.drawPath(body, p);
        android.graphics.Path leg1 = new android.graphics.Path();
        leg1.moveTo(size / 2f - 4f, size / 2f + 8f);
        leg1.lineTo(size / 2f + 5f, size / 2f + 18f);
        leg1.lineTo(size / 2f + 7f, size / 2f + 32f);
        cv.drawPath(leg1, p);
        android.graphics.Path leg2 = new android.graphics.Path();
        leg2.moveTo(size / 2f - 4f, size / 2f + 8f);
        leg2.lineTo(size / 2f - 10f, size / 2f + 21f);
        leg2.lineTo(size / 2f - 19f, size / 2f + 30f);
        cv.drawPath(leg2, p);
        return bmp;
    }

    /** v1.1.9：HMC weakSignal() 弱信号图——红底白竖条（gpsSignalStatus==0 主图） */
    private static android.graphics.Bitmap buildWeakSignalBmp() {
        int size = 96;
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(size, size,
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
        android.graphics.Paint p = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFE5484D);
        cv.drawCircle(size / 2f, size / 2f, size / 2f, p);
        float w = 12f, gap = 7f;
        float left = size / 2f - (3 * w + 2 * gap) / 2f;
        for (int i = 0; i < 3; i++) {
            p.setColor(i == 0 ? 0xFFFFFFFF : 0x59FFFFFF);
            float x = left + i * (w + gap);
            float top = size / 2f + 18f - (i + 1) * 12f;
            cv.drawRoundRect(new android.graphics.RectF(x, top, x + w, size / 2f + 20f),
                    3f, 3f, p);
        }
        return bmp;
    }

    /** v1.1.9：小岛左槽图（HMC PIC_LEFT 三态）——
     *  步行=walker；候车/到站出口=chip（线路短名/出口名）；其余=圆形数字徽章。
     *  v1.3.3：候车态改用圆形数字徽章（线路底色+数字）——与行进态一致，
     *  不再显示"轨道交通3"矩形文字牌（用户明确要求） */
    private static android.graphics.Bitmap islandPicBmp(Context ctx, NavState s) {
        if ("步行".equals(s.lineName)) return buildWalkerBmp();
        String m = s.milestone == null ? "" : s.milestone;
        boolean waitLike = s.boarding || "wait".equals(m);
        boolean exitArrive = ("arrive".equals(m) || s.remainStations <= 0)
                && s.exit != null && !s.exit.isEmpty();
        // v1.3.7：候车态=矩形线路徽标（线路色底+「3号线」短名，用户要求）；
        // 到站出口=出口 chip；行进/其他=圆形数字徽章（与行程中一致）
        if (waitLike) return buildLineBadgeBmp(ctx, s);
        if (exitArrive) return buildLineBadgeBmp(ctx, s);
        return buildCircleBadgeBmp(ctx, s.lineName, s.isBus);
    }

    /**
     * v1.7.27：桌面小组件地标动图的「一次性播放」哨兵。
     * RemoteViews 每次推送都重建 ImageView 的 drawable，动画必然从头播；
     * 记下上次下发动图时的行程关键帧，相同就不再下发，避免看起来在无限循环。
     */
    private static String lastWidgetLandmarkKey = "";

    private static String islandPicKey(NavState s) {
        if ("步行".equals(s.lineName)) return "miui.focus.pic_walker";
        String m = s.milestone == null ? "" : s.milestone;
        boolean waitLike = s.boarding || "wait".equals(m);
        boolean exitArrive = ("arrive".equals(m) || s.remainStations <= 0)
                && s.exit != null && !s.exit.isEmpty();
        if (waitLike || exitArrive) return "miui.focus.pic_line_badge";
        return "miui.focus.pic_line_badge_circle";
    }

    private static android.graphics.Bitmap buildChipBmp(Context ctx, String text, int color) {
        int sz = 144;
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(sz, sz,
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
        android.graphics.Paint p = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        String label = (text == null || text.trim().isEmpty()) ? "地铁" : text.trim();
        p.setColor(color);
        cv.drawRoundRect(new android.graphics.RectF(0, 0, sz, sz), sz * 0.22f, sz * 0.22f, p);
        p.setColor(0xFFFFFFFF);
        p.setTextAlign(android.graphics.Paint.Align.CENTER);
        p.setTypeface(android.graphics.Typeface.create("sans-serif-medium",
                android.graphics.Typeface.BOLD));
        float ts = 54f;
        p.setTextSize(ts);
        float tw = p.measureText(label);
        float maxW = sz - 24f;
        if (tw > maxW) p.setTextSize(ts * maxW / tw);
        android.graphics.Paint.FontMetrics fm = p.getFontMetrics();
        cv.drawText(label, sz / 2f, sz / 2f - (fm.ascent + fm.descent) / 2f, p);
        return bmp;
    }

    private static android.graphics.Bitmap buildLineBadgeBmp(Context ctx, NavState s) {
        // v1.1.8：到站且有出站口 → chip 显示出口名（HMC arrivalCard：leftLine=exit）
        String m = s.milestone == null ? "" : s.milestone;
        if (("arrive".equals(m) || s.remainStations <= 0)
                && s.exit != null && !s.exit.isEmpty()) {
            return buildChipBmp(ctx, s.exit,
                    CityPalette.colorForCurrent(s.lineName == null ? "" : s.lineName));
        }
        return buildLineBadgeBmp(ctx, s.lineName, s.isBus);
    }

    /**
     * v468：左上角交通方式图标（渐变圆角底 + 更丰富图形元素）：
     * 地铁/火车 = 蓝系渐变底，白色列车（车窗/车灯/轨道/枕木/高光）；
     * 公交 = 绿系渐变底，白色公交车（挡风/车窗/车门线/车轮/车顶灯）。
     */
    private static Icon buildTransitIcon(Context ctx, boolean isBus) {
        int sz = 144;
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(sz, sz,
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
        android.graphics.Paint p = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        float r = sz * 0.24f;
        // 对角渐变背景（更立体、颜色更丰富）
        android.graphics.LinearGradient lg = new android.graphics.LinearGradient(
                0, 0, sz, sz,
                isBus
                        ? new int[]{0xFF4ADE80, 0xFF10B981, 0xFF047857}
                        : new int[]{0xFF60A5FA, 0xFF2563EB, 0xFF1D4ED8},
                null, android.graphics.Shader.TileMode.CLAMP);
        p.setShader(lg);
        cv.drawRoundRect(new android.graphics.RectF(0, 0, sz, sz), r, r, p);
        p.setShader(null);

        p.setColor(0xFFFFFFFF);
        if (isBus) {
            // 白色公交车车身
            cv.drawRoundRect(new android.graphics.RectF(14, 26, 128, 88),
                    sz * 0.10f, sz * 0.10f, p);
            // 车窗与前挡风（深绿挖空）
            p.setColor(0xFF065F46);
            cv.drawRoundRect(new android.graphics.RectF(32, 32, 52, 56),
                    sz * 0.04f, sz * 0.04f, p);
            cv.drawRoundRect(new android.graphics.RectF(60, 32, 80, 56),
                    sz * 0.04f, sz * 0.04f, p);
            cv.drawRoundRect(new android.graphics.RectF(98, 32, 122, 56),
                    sz * 0.06f, sz * 0.06f, p);
            // 车门分隔线（半透明白）
            p.setColor(0x66FFFFFF);
            cv.drawRect(new android.graphics.RectF(89, 32, 91, 88), p);
            // 车轮（深绿）+ 白色轮轴心
            p.setColor(0xFF065F46);
            cv.drawCircle(40, 96, sz * 0.085f, p);
            cv.drawCircle(106, 96, sz * 0.085f, p);
            p.setColor(0xFFFFFFFF);
            cv.drawCircle(40, 96, sz * 0.03f, p);
            cv.drawCircle(106, 96, sz * 0.03f, p);
            // 车顶灯（黄色）
            p.setColor(0xFFFFD000);
            cv.drawRoundRect(new android.graphics.RectF(70, 18, 82, 26),
                    sz * 0.03f, sz * 0.03f, p);
            // 车身高光（上缘亮条）
            p.setColor(0x55FFFFFF);
            cv.drawRoundRect(new android.graphics.RectF(22, 36, 120, 40),
                    sz * 0.02f, sz * 0.02f, p);
        } else {
            // 白色地铁列车主体
            cv.drawRoundRect(new android.graphics.RectF(20, 44, 122, 84),
                    sz * 0.085f, sz * 0.085f, p);
            // 车窗（深蓝挖空）
            p.setColor(0xFF1E3A8A);
            cv.drawRoundRect(new android.graphics.RectF(44, 53, 62, 75),
                    sz * 0.03f, sz * 0.03f, p);
            cv.drawRoundRect(new android.graphics.RectF(74, 53, 92, 75),
                    sz * 0.03f, sz * 0.03f, p);
            // 车头灯（黄色）
            p.setColor(0xFFFFD000);
            cv.drawRoundRect(new android.graphics.RectF(112, 58, 118, 66),
                    sz * 0.02f, sz * 0.02f, p);
            // 车身高光（上缘亮条）
            p.setColor(0x55FFFFFF);
            cv.drawRoundRect(new android.graphics.RectF(28, 48, 114, 52),
                    sz * 0.02f, sz * 0.02f, p);
            // 轨道双线
            p.setColor(0xE6FFFFFF);
            cv.drawRoundRect(new android.graphics.RectF(24, 102, 120, 106),
                    sz * 0.02f, sz * 0.02f, p);
            cv.drawRoundRect(new android.graphics.RectF(24, 114, 120, 118),
                    sz * 0.02f, sz * 0.02f, p);
            // 枕木（轨道间竖短线）
            p.setColor(0x44FFFFFF);
            for (int x = 28; x <= 116; x += 16) {
                cv.drawRect(new android.graphics.RectF(x, 106, x + 4, 114), p);
            }
        }
        return Icon.createWithBitmap(bmp);
    }

    

    /** AOD 息屏图标：数据源图标（与岛图标一致） */
    private static Icon buildAodIcon(Context ctx, String lineName) {
        return Icon.createWithResource(ctx, AppPrefs.sourceIcon(ctx));
    }

    private static volatile android.graphics.Bitmap sAmapBmp;
    private static volatile String sAmapBmpSrc;

    /** 圆角数据源图标位图（带透明圆角）；setImageViewBitmap 绕过小组件透明丢失，随数据源切换 */
    static android.graphics.Bitmap amapIconBmp(Context ctx) {
        String src = AppPrefs.source(ctx);
        if (sAmapBmp == null || !src.equals(sAmapBmpSrc)) {
            synchronized (FocusParamBuilder.class) {
                if (sAmapBmp == null || !src.equals(sAmapBmpSrc)) {
                    sAmapBmp = decodeIconScaled(ctx);
                    sAmapBmpSrc = src;
                }
            }
        }
        return sAmapBmp;
    }

    /**
     * v472：解码数据源图标并统一缩放到 192px。
     * 原实现直接 decodeResource：无密度限定 drawable 中的大图（如 1024x1024）
     * 在 xxxhdpi 屏会被放大到 3328x3328（≈44MB），导致小组件 RemoteViews
     * 超过系统 20MB 位图上限（IllegalArgumentException: exceeds maximum bitmap
     * memory usage），大岛通知不受限可显示、小组件 push 每次失败。
     */
    private static android.graphics.Bitmap decodeIconScaled(Context ctx) {
        try {
            android.graphics.Bitmap src = android.graphics.BitmapFactory.decodeResource(
                    ctx.getResources(), AppPrefs.sourceIcon(ctx));
            if (src == null) return null;
            int max = 192;
            if (src.getWidth() <= max && src.getHeight() <= max) return src;
            android.graphics.Bitmap out = android.graphics.Bitmap.createScaledBitmap(
                    src, max, max, true);
            if (out != src) src.recycle();
            return out;
        } catch (Throwable t) {
            AppLog.w("decodeIconScaled: " + t);
            return null;
        }
    }

    /**
     * v1.1.6：小岛完全对齐 HyperMusicCover（AmapTransitCard/AmapTransitIsland）的
     * 模板与信息逻辑——小岛=「左侧状态词/方向 + 右侧站名/方向/目的地」，
     * ticker/aodTitle=「状态词+站名」（HMC lockTitle），不再显示线路名文字
     * （线路名由左侧图片槽的线路徽章承载，HMC 式 chip）。
     *
     * 状态映射（HMC leftWhite / rightWhite / lockTitle）：
     *  步行   → 左"步行至" 右=进站口/目的地        ticker="步行至 X"
     *  候车   → 左=方向文字+线路徽章图 右=起点站名   ticker=站名（HMC waitingCard）
     *  行驶   → 左"下一站/当前站" 右=当前站         ticker="下一站/当前站 X"
     *  换乘   → 左"换乘" 右=下一线路方向            ticker="准备换乘 X"
     *  到站   → 左"到站" 右=当前站                 ticker=站名
     *  终点   → 左"已到达" 右=目的地               ticker="已到达 X"
     */
    /** HMC ya.b.B：线路 chip 短名——地铁取「号线」前（「轨道交通3号线」→「轨道交通3」），
     *  无「号线」取「线」前；公交取「路」前（「公交601路」→「公交601」） */
    private static String lineShort(String name, boolean isBus) {
        String s = name == null ? "" : name.trim();
        if (s.isEmpty()) return isBus ? "公交" : "地铁";
        String cut = isBus ? "路" : (s.contains("号线") ? "号线" : "线");
        int i = s.indexOf(cut);
        if (i > 0) return s.substring(0, i);
        return s;
    }

    /** v1.3.7：徽标短名——「3号线」样式（数字+号线）：
     *  「轨道交通3号线」→「3号线」；「地铁环线」→「环线」；无数字保留原名 */
    private static String badgeShort(String name, boolean isBus) {
        String base = lineShort(name, isBus).replaceAll("[(（][^)）]*[)）]", "").trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*号线?").matcher(base);
        String digits = m.find() ? m.group(1) : null;
        if (digits != null) return digits + "号线";
        String loop = base.replaceAll("^(地铁|公交|轨道交通)", "");
        if (loop.endsWith("环线") || loop.endsWith("线")) return loop;
        return base;
    }

    /** HMC ya.b.x：方向规范化——去「开往/往」前缀、去「方向」后缀，
     *  统一为「往X方向」（「开往鱼洞方向」/「鱼洞」→「往鱼洞方向」） */
    private static String dirText(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.startsWith("开往")) s = s.substring(2);
        else if (s.startsWith("往")) s = s.substring(1);
        s = s.replaceAll("方向$", "").trim();
        return s.isEmpty() ? "" : "往" + s + "方向";
    }

    // ───────────── v1.6.11：步行段（对齐 HMC walkCard / walkTo / walkSummary） ─────────────

    /** 步行目的地：hook 权威值优先（下一乘车段上车站 / 末段为行程目的地），回退 curStation */
    private static String walkDest(NavState s) {
        String d = s.walkTo == null ? "" : s.walkTo.trim();
        if (d.isEmpty()) d = s.curStation == null ? "" : s.curStation.trim();
        return d.isEmpty() ? "步行中" : d;
    }

    /** 换乘帧副文案：优先使用 Hook/适配器生成的换乘提示，缺失时用下一段线路兜底。 */
    private static String transferSub(NavState s, String cur) {
        String hint = s.xferText == null ? "" : s.xferText.trim();
        if (!hint.isEmpty() && !"后续无换乘 · 直达终点".equals(hint)) return hint;
        String station = cur == null || cur.isEmpty() ? "当前站" : cur;
        if (!station.endsWith("站")) station += "站";
        String nextLine = RouteConfig.shortLine(s.nextLine);
        return nextLine.isEmpty() ? (station + "准备换乘") : (station + "换乘" + nextLine);
    }

    /**
     * 步行摘要「步行450米 · 7分钟」（v1.6.12 按用户要求改口径：距离 + 预计步行时间）：
     * 里程与耗时都有 → 两者；只有里程 → 「步行N米」；只有耗时 → 「步行约M分钟」
     * （耗时可能由里程按 80 米/分钟推算，故加"约"）；都未知 → 空串（调用方回退原副行）。
     */
    static String walkSummary(NavState s) {
        int m = s.walkMeters;
        int sec = s.walkSeconds;
        if (m <= 0 && sec <= 0) return "";
        String dist = m > 0 ? fmtDistance(m) : "";
        String mins = sec > 0 ? fmtMinutes(sec) : "";
        if (dist.isEmpty()) return "步行约" + mins;
        if (mins.isEmpty()) return "步行" + dist;
        return "步行" + dist + " · " + mins;
    }

    /** HMC distance()：<1000 米原样；≥1000 用公里（整公里不带小数，否则一位小数） */
    private static String fmtDistance(int metres) {
        if (metres < 1000) return metres + "米";
        double km = metres / 1000d;
        return (km == Math.floor(km))
                ? ((int) km + "公里")
                : String.format(java.util.Locale.US, "%.1f公里", km);
    }

    /** HMC minutes()：<60 秒按 1 分钟；<60 分钟向上取整；≥60 分钟「H小时M分钟」 */
    private static String fmtMinutes(int seconds) {
        if (seconds < 60) return "1分钟";
        int mins = (int) Math.ceil(seconds / 60d);
        if (mins < 60) return mins + "分钟";
        return (mins / 60) + "小时" + (mins % 60) + "分钟";
    }

    /** 换乘站到达/换乘 hold 时，右槽展示的换入线路短名。 */
    static String transferTargetLine(NavState s, RouteConfig route) {
        if (s == null) return "";
        String next = RouteConfig.shortLine(s.nextLine);
        if (!next.isEmpty()) return next;
        if (route != null) {
            String planned = route.xferLineAt(s.curIndex);
            if (planned != null && !planned.isEmpty()) return RouteConfig.shortLine(planned);
        }
        String m = s.milestone == null ? "" : s.milestone;
        if ("transfer".equals(m) && s.lineName != null && !"步行".equals(s.lineName)) {
            return RouteConfig.shortLine(s.lineName);
        }
        return "";
    }

    private static boolean transferArrivalState(NavState s) {
        if (s == null || "步行".equals(s.lineName)) return false;
        String m = s.milestone == null ? "" : s.milestone;
        return "transfer".equals(m)
                || (s.segmentArrived && "arrive".equals(m));
    }

    /** 大卡标题右侧的换入线路胶囊；非换乘到达帧隐藏，避免占用乘车码按钮空间。 */
    private static void applyTransferChip(RemoteViews rv, int viewId,
                                          NavState s, RouteConfig route) {
        if (rv == null) return;
        String target = transferArrivalState(s) ? transferTargetLine(s, route) : "";
        if (target.isEmpty()) {
            rv.setViewVisibility(viewId, android.view.View.GONE);
        } else {
            rv.setViewVisibility(viewId, android.view.View.VISIBLE);
            rv.setTextViewText(viewId, target);
        }
    }

    private static String islandLeft(NavState s) {
        return islandLeft(s, null);
    }

    private static String islandLeft(NavState s, RouteConfig route) {
        if ("步行".equals(s.lineName)) return "步行至";
        String m = s.milestone == null ? "" : s.milestone;
        if (s.boarding || "wait".equals(m)) {
            // v1.3.5：候车态左=方向（百度候车 next 时刻为空时也不再空白——
            // 原来 next 空返回 ""，方向被挤到右槽）
            String d = dirText(s.direction);
            return d.isEmpty() ? "候车" : d;
        }
        if ("final".equals(m)) return "已到达"; // v1.3.7：终点左槽=已到达（右槽=终点名）
        // 换乘站强到达帧可能仍带 remain=0，必须在“remain<=0=终到”兜底前识别。
        if (transferArrivalState(s)) return "准备换乘";
        if (s.segmentArrived && "arrive".equals(m)) return "到达";
        if (s.remainStations <= 0) {
            return (s.exit != null && !s.exit.isEmpty()) ? "" : "到达";
        }
        if ("transfer".equals(m)) return "准备换乘";
        // v1.6.14：remain==1（下一站即终点）优先于 arrive 里程碑——百度到站缓冲/
        // 高德"即将到达"预告窗口期小岛应显示"下一站 X"而非"到达 X"。
        // 换乘段到达例外：此时 remain=1 是换乘后的下一段区间，不是当前车即将到终点。
        if ("next".equals(m) || (s.remainStations == 1 && !s.segmentArrived)) return "下一站";
        if ("arrive".equals(m)) {
            // v1.1.8：HMC arrivalCard——有出口：左=""（chip=出口名）；无出口："到达"
            // v1.3.7：文案"到站"→"到达"（用户要求）
            return (s.exit != null && !s.exit.isEmpty()) ? "" : "到达";
        }
        return "当前站";
    }

    private static String islandRight(NavState s) {
        return islandRight(s, null);
    }

    private static String islandRight(NavState s, RouteConfig route) {
        if ("步行".equals(s.lineName)) return walkDest(s);
        String m = s.milestone == null ? "" : s.milestone;
        if (s.boarding || "wait".equals(m)) {
            // v1.1.8：HMC waitingCard rightWhite=S()（时刻）+ rightGray=R()（"进站"）
            // —— 时刻已知：「3分钟 进站」；未知：方向（S() 兜底）
            // v1.3.5：时刻已知加"预计"（"预计2分钟 进站"）；"即将进站"原样不加；
            // 时刻未知（百度无候车时刻数据）→ 当前站站名（候车站），方向已移左槽
            if (s.next != null && !s.next.isEmpty()) {
                if (s.next.matches("\\d+\\s*分钟")) return "预计" + s.next + " 进站";
                return s.next;
            }
            // v1.3.7：无进站时刻（百度/高德无数据）→ 当前站名（候车站），加"站"后缀
            // （用户要求；站名本身带"站"则不重复）
            String cs = emptyTo(s.curStation, "");
            return cs.endsWith("站") ? cs : cs + "站";
        }
        String transferLine = transferTargetLine(s, route);
        if ("transfer".equals(m)) {
            // 小岛右槽优先展示换入线路；方向/步行详情在展开态和副标题中保留。
            if (!transferLine.isEmpty()) return transferLine;
            String d = dirText(s.direction);
            return d.isEmpty() ? emptyTo(s.curStation, "") : d;
        }
        if (s.segmentArrived && "arrive".equals(m) && !transferLine.isEmpty()) {
            return transferLine;
        }
        if ("final".equals(m)) {
            // v1.3.7：终点右槽=到达的终点站名（左槽=已到达）；终点站名带"站"不重复
            String end = emptyTo(s.endName, emptyTo(s.curStation, "终点"));
            return end.endsWith("站") ? end : end + "站";
        }
        if (s.segmentArrived && "arrive".equals(m)) {
            return islandCurText(s, route);
        }
        if ("next".equals(m) || (s.remainStations == 1 && !s.segmentArrived)) {
            // v1.3.5：下一站态右槽=下一站站名（upcoming[0]）而非当前站——
            // 用户要求"下一站+下一站站名"（百度/高德都适用；upcoming 由
            // LinkedTripAdapter 按数据源语义组装：高德=curIndex 后一位，
            // 百度 NEXT 态含绑定站本身）
            if (s.upcoming != null && s.upcoming.length > 0
                    && s.upcoming[0] != null && !s.upcoming[0].isEmpty()) {
                return station(s.upcoming[0]);
            }
            return islandCurText(s, route);
        }
        return islandCurText(s, route);
    }

    /** HMC lockTitle：小岛 ticker/aodTitle/通知标题 */
    private static String islandTicker(NavState s) {
        return islandTicker(s, null);
    }

    private static String islandTicker(NavState s, RouteConfig route) {
        if ("步行".equals(s.lineName)) return "步行至 " + walkDest(s);
        String m = s.milestone == null ? "" : s.milestone;
        // v1.1.8：waiting lockTitle=station（站名）；右侧显示时刻/方向不占 ticker
        if (s.boarding || "wait".equals(m)) return islandCurText(s, route);
        if ("final".equals(m)) {
            return "已到达 " + emptyTo(s.endName, emptyTo(s.curStation, "目的地"));
        }
        if ("transfer".equals(m)) {
            // v1.1.7：HMC primary="准备换乘"（方向已在胶囊右侧显示，不重复）
            return "准备换乘";
        }
        if (s.segmentArrived && "arrive".equals(m)) {
            String transferLine = transferTargetLine(s, route);
            String cur = islandCurText(s, route);
            return transferLine.isEmpty()
                    ? "到达 " + cur
                    : "到达 " + cur + " · 准备换乘 " + transferLine;
        }
        String right = islandRight(s, route);
        // v1.6.14：remain==1/next 优先于 arrive（预告窗口期显示"下一站 X"）；
        // 换乘段到站的 remain=1 属于下一段，不能按终点前一站处理。
        if (s.remainStations <= 0) return "到达 " + right;
        if ("next".equals(m) || (s.remainStations == 1 && !s.segmentArrived)) {
            return "下一站 " + right;
        }
        // v1.3.7：ticker 到站=「到达 X」（文案对齐小岛左槽"到达"）
        if ("arrive".equals(m)) return "到达 " + right;
        return "当前站 " + right;
    }

    /** 小岛（胶囊摘要态）统一文本 = HMC lockTitle（各通道统一） */
    private static String buildIslandText(NavState s, RouteConfig route) {
        return islandTicker(s, route);
    }

    

    /** 站名序列（含当前站 → 终点） */
    private static String joinSeq(NavState s) {
        StringBuilder sb = new StringBuilder();
        if (s.curStation != null && !s.curStation.isEmpty()) sb.append(s.curStation);
        if (s.upcoming != null) {
            for (String st : s.upcoming) {
                if (st == null || st.isEmpty()) continue;
                if (sb.length() > 0) sb.append(" → ");
                sb.append(st);
            }
        }
        if (sb.length() == 0 && s.endName != null && !s.endName.isEmpty()) sb.append(s.endName);
        return sb.toString();
    }

    private static String emptyTo(String v, String dft) {
        return (v == null || v.isEmpty()) ? dft : v;
    }

    /** 线路名统一显示为「地铁X号线」；公交显示「公交601路」 */
    static String metro(String line) {
        return metro(line, false);
    }

    static String metro(String line, boolean bus) {
        if (line == null || line.isEmpty()) return bus ? "公交" : "地铁";
        if (bus) {
            return line.startsWith("公交") ? line : "公交" + line;
        }
        return line.startsWith("地铁") ? line : "地铁" + line;
    }

    /** 站名统一加「站」后缀（已含"站"的不重复加） */
    static String station(String name) {
        if (name == null || name.isEmpty()) return name;
        return name.endsWith("站") ? name : name + "站";
    }

    /**
     * 小岛右侧当前站文本：站名 +「站」后缀。
     * （v3.3.11：按用户要求去掉可换乘线路数字，小岛只显示站点信息）
     */
    private static String islandCurText(NavState s, RouteConfig route) {
        return station(emptyTo(s.curStation, ""));
    }

    /**
     * 胶囊文本截断：超过 maxChars 个字符时截为「前 maxChars-1 字 + …」。
     * RemoteViews 中 wrap_content + maxWidth + ellipsize 组合下省略号不可靠
     * （实测长文本会挤在胶囊里不显示省略号），因此代码层直接截断，
     * 保证任何长站名都能装进胶囊：空间足够显示全名，不足时用省略号。
     */
    static String fitChip(String text, int maxChars) {
        if (text == null || text.isEmpty()) return text;
        if (maxChars <= 0) return "";
        if (text.length() > maxChars) {
            return text.substring(0, maxChars - 1) + "…";
        }
        return text;
    }

    /**
     * 标准焦点 JSON（miui.focus.param, protocol=3，Maling-Island 同款通道）。
     * HyperOS 3 标准通道：SystemUI 用内置模板渲染（小岛/大岛/AOD），
     * 白名单校验走 canShowFocus；与 param.custom + rv 自定义通道并存，
     * SystemUI 优先标准通道。大岛内容：当前站 / 方向 / 换乘提示 / 剩余·ETA /
     * 票价 / 结束行程按钮。
     */
    private static String buildStandardJson(Context ctx, NavState s, RouteConfig route,
                                            PendingIntent endPi) {
        return buildStandardJson(ctx, s, route, endPi, false);
    }

    /**
     * 标准焦点 JSON（miui.focus.param, protocol=3，Maling-Island 同款通道）。
     * HyperOS 3 标准通道：SystemUI 用内置模板渲染（小岛/大岛/AOD），
     * 白名单校验走 canShowFocus；Shizuku 环境仅标准通道放行。
     * 大岛内容：当前站 / 方向 / 换乘提示 / 剩余·ETA / 票价 / 结束行程按钮。
     */
    private static String buildStandardJson(Context ctx, NavState s, RouteConfig route,
                                            PendingIntent endPi, boolean forceFloat) {
        try {
            // v1.1.6：小岛完全对齐 HMC——左=状态词/方向（标准通道 share/bigIslandArea
            // 为小岛渲染源），右=站名/方向/目的地；线路名由左图徽章承载
            boolean walking = "步行".equals(s.lineName);
            boolean badgeLike = !walking;
            String line = islandLeft(s, route);
            String cur = islandRight(s, route);
            String end = emptyTo(s.endName, "");
            // v1.1.8：share title 空兜底线路名（候车时刻未知/终点/出口到站时左槽文字空）
            String shareTitle = line.isEmpty()
                    ? metro(emptyTo(s.lineName, "公交地铁"), s.isBus) : line;
            String islandText = buildIslandText(s, route);
            String xfer = IslandSender.buildXferHint(s, route);
            CharSequence etaSeq = buildEta(s);
            String eta = (etaSeq == null || etaSeq.length() == 0) ? "—" : etaSeq.toString();
            String dir = emptyTo(s.direction, "");
            String fare = s.fare > 0 ? ("票价 ¥" + s.fare) : "";
            String remain = "剩余" + s.remainStations + "站";
            String seq = joinSeq(s);
            if (seq.length() == 0) seq = cur + " → " + end;

            boolean needPop = forceFloat;
            if (route != null) {
                needPop = needPop || route.xferLineAt(s.curIndex) != null || s.remainStations <= 0;
            }

            JSONObject param = new JSONObject();
            param.put("protocol", 3);
            param.put("business", "transit_island");
            param.put("updatable", true);
            param.put("ticker", islandText);
            param.put("tickerPic", "miui.focus.pic_ticker");
            param.put("enableFloat", needPop);
            param.put("isShowNotification", true);
            param.put("islandFirstFloat", needPop);
            param.put("timeout", 3600);
            param.put("aodTitle", islandText);
            param.put("aodPic", "miui.focus.pic_aod");
            param.put("outEffectSrc", "");
            // v465：右上角图形区图标统一在 buildStandardJson 末尾设置（picInfo type=1 + pic_app）

            JSONObject smallWindow = new JSONObject();
            smallWindow.put("targetPage", ctx.getPackageName() + ".MainActivity");
            param.put("smallWindowInfo", smallWindow);

            // param_island：小岛/大岛分区
            JSONObject island = new JSONObject();
            island.put("islandProperty", 1);
            island.put("islandOrder", false);
            island.put("dismissIsland", false);
            island.put("needCloseAnimation", true);

            JSONObject share = new JSONObject();
            share.put("pic", "miui.focus.pic_icon_main");
            share.put("title", shareTitle);
            share.put("content", cur + " → " + end);
            // ⚠️ 标准通道小岛实测渲染的是 shareData（title=线路 已显示）；
            //   shareContent 决定小岛右侧文本 → 改为当前站名（用户要求：
            //   小岛 = 图标 + 线路 + 当前站名）
            share.put("shareContent", cur);
            island.put("shareData", share);

            // ⚠️ 实测（v445/v446）：此 SystemUI 上"小岛胶囊"渲染的是 bigIslandArea
            //   （A区图标+线路 + B区票价/文字），而非 smallIslandArea/shareData。
            //   因此 bigIslandArea 同时服务小岛展示：
            //     A区 = 应用图标 + 线路；B区 = 当前站名（用户要求：小岛 = 图标+线路+当前站）。
            //   大岛展开态由 param 顶层 baseInfo（六槽）+ multiProgressInfo + hintInfo 承载。
            JSONObject bigArea = new JSONObject();
            JSONObject bigLeft = new JSONObject();
            bigLeft.put("type", 1);
            JSONObject leftPic = new JSONObject();
            leftPic.put("type", 1);
            // v1.1.9：左图三态（HMC PIC_LEFT）——walker/chip/圆形徽章
            leftPic.put("pic", islandPicKey(s));
            leftPic.put("loop", false);
            leftPic.put("autoplay", false);
            leftPic.put("number", 0);
            bigLeft.put("picInfo", leftPic);
            JSONObject leftText = new JSONObject();
            leftText.put("title", line);
            leftText.put("content", "");
            leftText.put("showHighlightColor", false);
            leftText.put("narrowFont", true);
            bigLeft.put("textInfo", leftText);
            bigArea.put("imageTextInfoLeft", bigLeft);

            JSONObject bigCapsule = new JSONObject();
            bigCapsule.put("frontTitle", "");
            bigCapsule.put("title", cur);
            bigCapsule.put("content", "");
            bigCapsule.put("showHighlightColor", false);
            bigCapsule.put("narrowFont", true);
            bigArea.put("textInfo", bigCapsule);
            island.put("bigIslandArea", bigArea);

            JSONObject smallArea = new JSONObject();
            JSONObject smallRight = new JSONObject();
            smallRight.put("type", 6);
            JSONObject smallText = new JSONObject();
            smallText.put("title", cur);
            smallText.put("showHighlightColor", false);
            smallText.put("narrowFont", true);
            smallRight.put("textInfo", smallText);
            JSONObject smallPic = new JSONObject();
            smallPic.put("type", 4);
            smallPic.put("pic", "miui.focus.pic_icon_main");
            smallRight.put("picInfo", smallPic);
            smallArea.put("imageTextInfoRight", smallRight);
            island.put("smallIslandArea", smallArea);
            param.put("param_island", island);

            // 大岛展开态（param 顶层）：展开态模板 = 文本组件2(baseInfo 六槽)
            //   + 识别图形组件1(picInfo 顶层已有) + 按钮组件3(hintInfo)。
            //   ⚠️ 模板体系（v447/v448 实测）：
            //     v443 baseInfo 放 bigIslandArea → 降级不上岛；
            //     v448 baseInfo+multiProgressInfo 共存 → SystemUI 按「模板19」
            //       （无按钮槽位）渲染，hintInfo 被忽略 → 底部按钮行消失；
            //     v449/v450 用「模板10」组合（baseInfo+hintInfo）→ 全渲染。
            //   v451 按用户简化需求重排内容（不显示票价）：
            //     第一行：当前站（大字）| 下一站 | 换乘提示
            //     第二行：线路 | 方向
            //     底部：  预计 HH:MM 到达 | [结束行程]
            //   v454 试验（标准通道票务卡）：参考 SystemUI 模板工厂 V3 反编译
            //     （plugin_out/miui/systemui/notification/focus/templateV3 + model），
            //     模板9（电影票）= 文本组件2 + 识别图形1 + 按钮2，全部由 param_v2
            //     槽位决定 → 按票务卡布局重排 baseInfo 六槽：
            //       title（主要文本1）      = 线路（类车次）
            //       subTitle（主要文本2）   = 当前站 → 终点站
            //       content（次要文本1）    = 下一站
            //       subContent（次要文本2） = 方向
            //       extraTitle（补充文本）  = 换乘提示
            //       specialTitle（特殊标签）= 票价胶囊（票务卡特色，橙底）
            //     底部按钮 hintInfo（按钮组件）= 预计到达时间 + [结束行程]
            // 线路色（进度条/线路文字共用）：当前城市官方配色
            int lineCol = CityPalette.colorForCurrent(s.lineName);
            String lineColorHex = String.format("#%06X", lineCol & 0xFFFFFF);
            // v463：改用封面组件（coverInfo）→ 图标左上角 + 三行文本：
            //   title=线路（线路色大字）、content=方向 | 当前站（当前站放方向后）、
            //   subContent=换乘提示；右上图形区不再放图标；
            //   ETA 描述 + 分段进度条 = multiProgressInfo（area_d）。
            //   换乘提示：去掉"换乘"后空格；本站可换乘时"本站可换乘X号线"。
            JSONObject base = new JSONObject();
            String xferShort = "";
            boolean isXferStation = route != null && route.xferLineAt(s.curIndex) != null;
            String[] curXfs = route != null ? route.xferLinesAtAny(s.curIndex, s.lineName) : null;
            if (isXferStation) {
                // 本站是换乘站：在此换乘X号线（Y方向）
                xferShort = s.xferText != null ? s.xferText.replace(" ", "") : "";
            } else if (curXfs != null && curXfs.length > 0) {
                // 本站可换乘其他线路（非换乘计划站）
                xferShort = "本站可换乘" + joinLines(curXfs);
            } else {
                // 无可换乘
                xferShort = "本站无可换乘线路";
            }
            String dirText = dir.isEmpty() ? dir : dir.replaceFirst("^往", "");
            // v465：到达终点（remainStations<=0）→ 已到达+终点名 + 请拿好随身物品；
            // 其余时刻文本不变（方向·当前站 / 换乘提示）
            boolean atEnd = s.remainStations <= 0;
            // v466：左上角图标 → 交通方式图标（地铁=蓝底"地"字；公交=绿底"公"字），
            // 不再使用透明占位（用户反馈 1x1 透明图留白一大块不美观）
            base.put("picCover", s.isBus ? "miui.focus.pic_bus" : "miui.focus.pic_metro");
            base.put("title", line);                          // 线路（线路色）
            base.put("content", atEnd
                    ? ("已到达 " + emptyTo(s.endName, "终点"))
                    : (dirText + "·当前" + cur));              // 方向·当前站（"当前"前缀）
            base.put("subContent", atEnd ? "请拿好您的随身物品" : xferShort);  // 换乘提示
            // 底行：剩余X站·预计Y分钟·HH:mm 到达
            String etaFull = "";
            String remainSt = (s.remainStations > 0)
                    ? ("剩余" + s.remainStations + "站·") : "";
            if (s.eta != null && !s.eta.isEmpty()) {
                etaFull = "预计"
                        + (s.remainMinutes > 0 ? (s.remainMinutes + "分钟·") : "")
                        + s.eta + " 到达"
                        + (s.remainStations > 0 ? (" · 剩余" + s.remainStations + "站") : "");
            } else if (s.remainMinutes > 0) {
                etaFull = "预计" + s.remainMinutes + "分钟到达"
                        + (s.remainStations > 0 ? (" · 剩余" + s.remainStations + "站") : "");
            }
            base.put("colorTitle", lineColorHex);
            base.put("colorTitleDark", lineColorHex);
            base.put("colorContent", "#000000");
            base.put("colorContentDark", "#FFFFFF");
            base.put("colorSubContent", "#8A000000");
            base.put("colorSubContentDark", "#CCFFFFFF");
            param.put("coverInfo", base);

            // v455 试验：换带进度条的模板（SystemUI 模板工厂 V3 反编译实证：
            //   area_d 模块选择 textButton > highlightInfoV3 > multiProgressInfo >
            //   competitionIconTextInfo > progressInfo > hintInfo）
            //   → progressInfo（进度组件1，打车/外卖模板4同款）会覆盖 hintInfo，
            //     结束行程按钮改用 actions（area_c 按钮组件1，手电筒官方同款）。
            //   progressInfo 必传：progress(0-100) + colorProgress。
            // 进度 = (当前站-1)/(总站-1)，上车=0%，到终点=100%。
            // v461：复刻 v447 参考图效果 —— multiProgressInfo（多进度组件）：
            //   title   = 剩余X站·预计Y分钟·HH:mm 到达（描述文本，渲染在进度条上方）
            //   progress= 已过站比例(0-100)
            //   color   = 线路色
            //   points  = 分段节点(0-4，SystemUI 上限 4)
            //   baseInfo + picInfo + multiProgressInfo 共存时 SystemUI 按模板19
            //   渲染（v447/v448 实测）：两行文本 + 描述文本 + 分段进度条 + 右侧图标。
            JSONObject multi = new JSONObject();
            int total = Math.max(s.totalStations, 1);
            int prog = atEnd ? 100
                    : ((total <= 1) ? 0
                    : Math.max(0, Math.min(100,
                            (s.curIndex - 1) * 100 / (total - 1))));
            multi.put("title", etaFull);
            multi.put("progress", prog);
            multi.put("color", lineColorHex);
            // v466：进度条只留终点一个圆点（points=1）。
            //   SystemUI ModuleMultiProgressViewHolder.convertToDrawableParts 实证：
            //   Point 绘制在对应 Segment 右端（f10 段尾），points=1 时圆点落在
            //   进度条 100%（终点）位置；第1个 Point faded=i6>i5=0>i5 恒 false，
            //   因此终点圆点常亮（系统硬逻辑，JSON 无法改成"到达才亮"）。
            //   不再用换乘节点（用户已确认去掉中间节点）。
            multi.put("points", 1);
            param.put("multiProgressInfo", multi);

            // v465：右上角图形区 → 应用图标（用户要求图标在右上角显示，
            // 左上角 coverInfo 已改为透明占位；SystemUI 空 area_c 也会 fallback
            // 应用图标，显式 picInfo type=1 保证图标稳定渲染在右上角）
            JSONObject picInfo = new JSONObject();
            picInfo.put("type", 1);
            // v1.1.9：gpsSignalStatus==0（地下段弱信号）主图换红底白竖条（HMC）
            picInfo.put("pic", s.signalWeak ? "miui.focus.pic_weak_signal"
                    : "miui.focus.pic_app");
            param.put("picInfo", picInfo);

            // v457：换打车模板形态（模板4：文本2 + 图形1 + 进度1）。
            //   SystemUI 模板工厂 chooseModule 证实：area_c 里 actions(BUTTON_1)
            //   优先于 picInfo(MARK)，二者互斥 → 删掉 actions 让顶层 picInfo
            //   type=1 恢复为 MARK_1（打车大图形区），布局变为：
            //     文本区（当前站/线路·方向/ETA/换乘/票价）
            //     + 大图形区（应用图标，参考图左侧图标位）
            //     + 进度条（progressInfo）
            //   结束行程改为由用户从通知中心操作（后续可再研究 AREA_E 图形+按钮共存）。

            // ⚠️ 关键：标准通道 miui.focus.param 的值必须带 param_v2 外层包装
            // （Maling-Island 同款）。无包装的裸 JSON 会被 SystemUI 解析失败
            // （找不到 param_v2 字段）→ 降级为普通通知 → 不上岛。
            JSONObject root = new JSONObject();
            root.put("param_v2", param);
            return root.toString();
        } catch (Throwable t) {
            AppLog.e("buildStandardJson: " + t);
            return null;
        }
    }

    /** 自定义焦点 JSON（miui.focus.param.custom）。
     * 直接是 param_v2 内容，无外层 param_v2 包装（与 CustomLand 一致）。
     *
     * 自动弹出策略（官方字段）：
     *  - islandFirstFloat = 通知【第一次出现】时是否自动显示展开态（true 展开 / false 摘要态）
     *  - enableFloat      = 通知【更新】时是否自动展开为展开态（true 展开 / false 不展开）
     * 两者都设为「此站需换乘 或 到达终点要下车」时才为 true，其余时间保持收起，
     * 由用户手动点击展开大岛。
     */
    private static String buildCustomJson(NavState s, RouteConfig route) {
        return buildCustomJson(s, route, false);
    }

    /** @param forceFloat 强制自动弹出（提醒通知用），否则按换乘/终点判断 */
    private static String buildCustomJson(NavState s, RouteConfig route, boolean forceFloat) {
        try {
            // v1.1.6：小岛完全对齐 HMC——左=状态词/方向（imageTextInfoLeft），
            // 右=站名/方向/目的地（imageTextInfoRight）；线路名由左图徽章承载
            boolean walking = "步行".equals(s.lineName);
            boolean badgeLike = !walking;
            String line = islandLeft(s, route);
            String cur = islandRight(s, route);
            String end = emptyTo(s.endName, "");
            // 小岛（胶囊摘要态）文本：系统渲染源是 JSON 里的 ticker/aodTitle/
            // bigIslandArea.textInfo/shareData，而非 rv 布局。
            // 统一为「地铁X号线 + 当前站(+站)」。
            String islandText = buildIslandText(s, route);

            // 自动弹出条件：强制 或（当前站可换乘其他线路 或 已到终点站需要下车）
            boolean needPop = forceFloat;
            if (route != null && !needPop) {
                needPop = route.xferLineAt(s.curIndex) != null || s.remainStations <= 0;
            }
            boolean firstFloat = needPop;
            boolean enableFloat = needPop;

            JSONObject json = new JSONObject();
            // ⚠️ custom 通道 protocol 必须为 1（CustomLand 验证值）。
            // 实测（v440/v441）：protocol=3 即使模块移除白名单也无法上岛，
            // 改回 1 后模块环境下自定义通道正常渲染。标准通道 miui.focus.param
            // 保持 protocol=3（param_v2 包装，Shizuku 环境验证可行）。
            json.put("protocol", 1);
            // v1.1.9：对齐 HMC 官方模板场景（AmapTransitIsland.template() 的 scene）
            json.put("scene", "template_v2");
            json.put("islandFirstFloat", firstFloat);
            json.put("enableFloat", enableFloat);
            json.put("updatable", true);
            json.put("ticker", islandText);
            json.put("reopen", "reopen");
            json.put("aodTitle", islandText);
            json.put("aodPic", "miui.focus.pic_aod");
            // v1.1.9：主图（HMC PIC：圆形徽章；gpsSignalStatus==0 → 弱信号红图）
            JSONObject topPic = new JSONObject();
            topPic.put("type", 1);
            topPic.put("pic", s.signalWeak ? "miui.focus.pic_weak_signal"
                    : "miui.focus.pic_line_badge_circle");
            json.put("picInfo", topPic);

            // 大岛（展开态）区域：左侧图标+文字，右侧文字。
            // ⚠️ 实测小岛（胶囊态）也读取这里的 imageTextInfoLeft/Right 作为文本源
            //    （CustomLand 同机制：左=标签、右=内容），因此这里必须用
            //    「地铁X号线」+「站名站+换乘数字」；大岛展开态实际由
            //    miui.focus.rv.island.expand 布局渲染（不加前缀后缀），不受影响。
            JSONObject bigLeft = new JSONObject();
            bigLeft.put("type", 1);
            JSONObject leftText = new JSONObject();
            leftText.put("title", line);
            bigLeft.put("textInfo", leftText);
            JSONObject picInfo = new JSONObject();
            picInfo.put("type", 1);
            // v1.1.9：左图三态（HMC PIC_LEFT）——walker/chip/圆形徽章
            picInfo.put("pic", islandPicKey(s));
            bigLeft.put("picInfo", picInfo);

            JSONObject bigRight = new JSONObject();
            bigRight.put("type", 2);
            // v1.1.9：换乘右槽下一线路 chip（HMC transferCard rightLine）
            if (transferArrivalState(s)
                    && s.nextLine != null && !s.nextLine.isEmpty()) {
                JSONObject rightPic = new JSONObject();
                rightPic.put("type", 1);
                rightPic.put("pic", "miui.focus.pic_line_badge_next");
                bigRight.put("picInfo", rightPic);
            }
            JSONObject rightText = new JSONObject();
            rightText.put("title", cur);
            bigRight.put("textInfo", rightText);

            JSONObject bigArea = new JSONObject();
            bigArea.put("imageTextInfoLeft", bigLeft);
            bigArea.put("imageTextInfoRight", bigRight);

            // 岛分享数据
            JSONObject share = new JSONObject();
            share.put("title", line);
            share.put("pic", "miui.focus.pic_icon_light");
            share.put("content", cur);
            share.put("shareContent", islandText);

            JSONObject island = new JSONObject();
            island.put("islandProperty", 1);
            island.put("islandTimeout", 7200);
            island.put("bigIslandArea", bigArea);
            island.put("shareData", share);

            json.put("param_island", island);
            // ⚠️ custom 通道必须为裸 JSON（protocol=1，CustomLand 验证结构）：
            // 实测 v441：custom 带 param_v2 包装时 SystemUI 按"标准模板"管线渲染
            // （小岛退化为 图标+单行文字 的默认样式，rv 布局失效）。
            // 去掉包装后恢复自定义渲染：小岛用 imageTextInfo（左线路右站点），
            // 大岛用 miui.focus.rv.island.expand 六行布局。
            // （param_v2 包装仅标准通道 miui.focus.param 需要，Maling 同款。）
            return json.toString();
        } catch (JSONException e) {
            AppLog.e("FocusParamBuilder.custom: " + e);
            return null;
        }
    }

    /** 小岛（胶囊）RemoteViews：应用图标 + 左侧线路/步行至 + 右侧当前站/方向/进站口 */
    private static RemoteViews buildIslandRv(Context ctx, NavState s, RouteConfig route,
                                             PendingIntent endPi, boolean aod) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.layout_focus_island);
        // v1.1.9：左图三态（HMC PIC_LEFT）——步行=walker；候车/到站出口=chip；
        // 行驶/换乘/终点=圆形数字徽章
        rv.setImageViewBitmap(R.id.islandIcon, islandPicBmp(ctx, s));
        // v1.1.6：完全对齐 HMC 小岛——左=状态词/方向，右=站名/方向/目的地
        rv.setTextViewText(R.id.islandLine, islandLeft(s, route));
        rv.setTextViewText(R.id.islandCur, islandRight(s, route));
        // v3.3.11：小岛不再显示可换乘线路（用户要求只留站点信息），徽标隐藏
        rv.setViewVisibility(R.id.islandXf, android.view.View.GONE);
        rv.setViewVisibility(R.id.islandXf2, android.view.View.GONE);
        return rv;
    }

    /** 大岛展开态 RemoteViews：方案 A + 站点胶囊序列 + 换乘徽标 + 终点胶囊（widget 复用） */
    static RemoteViews buildExpandRv(Context ctx, NavState s, RouteConfig route,
                                     PendingIntent endPi) {
        return buildExpandRv(ctx, s, route, endPi, R.layout.layout_focus_island_expand);
    }

    /**
     * 大岛/小组件展开态 RemoteViews（统一填充逻辑）。
     * @param layoutRes 大岛用 layout_focus_island_expand（深色卡片）；
     *                  4×2 小组件用 layout_widget（widget_card_bg，day/night 自动适配深浅色）
     */
    /**
     * v477：4×2 小组件【图二风格】独立填充——当前站大标题 + 线路方向·剩余站·终点下车
     * + 红色行程进度条 + 上一站/当前站/下一站三连 + ETA + 结束按钮。
     * 液态玻璃背景与深浅色文字由 layout_widget 的 day/night 资源自动适配。
     */
    /** v491：微信乘车码跳转——明文 URL Scheme 已被微信开放文档与真机实测双重证伪
     *  （乘车码小程序后台未开启"明文Scheme拉起"），任何 weixin://app/...jumpWxa
     *  组合都会在微信内失败或被转交给浏览器。
     *  当前没有微信开放平台凭证（openSDK WXLaunchMiniProgram 需要 AppID+签名MD5），
     *  因此直接拉起微信 App（com.tencent.mm）主界面；未安装才回退官网。 */
    static android.content.Intent wechatRideCodeIntent(Context ctx) {
        try {
            android.content.Intent li = ctx.getPackageManager()
                    .getLaunchIntentForPackage("com.tencent.mm");
            if (li != null) {
                li.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                return li;
            }
        } catch (Throwable lg) {
            AppLog.e("微信拉起: " + lg);
        }
        return new android.content.Intent(android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("https://weixin.qq.com/"));
    }

    /**
     * v1.7.11：统一绑定大岛/小组件右上角乘车码与智能卡按钮。
     * 按模板偏好控制支付宝/微信按钮显隐；智能卡按钮独立开关，点击后优先普通拉起，
     * 失败则由 Hook 在小米智能卡进程内拉起刷卡页。
     */
    private static void applyIslandQrButtons(RemoteViews rv, Context ctx, boolean light, int reqBase) {
        try {
            boolean showAli = AppPrefs.showAlipayQr(ctx);
            boolean showWx = AppPrefs.showWechatQr(ctx);
            boolean showSmart = AppPrefs.showSmartCardButton(ctx);
            rv.setViewVisibility(R.id.islandQrAlipay,
                    showAli ? android.view.View.VISIBLE : android.view.View.GONE);
            rv.setViewVisibility(R.id.islandQrWechat,
                    showWx ? android.view.View.VISIBLE : android.view.View.GONE);
            rv.setViewVisibility(R.id.islandQrSmartCard,
                    showSmart ? android.view.View.VISIBLE : android.view.View.GONE);
            if (showAli) {
                rv.setImageViewResource(R.id.islandQrAlipay,
                        light ? R.drawable.qr_alipay_icon_light : R.drawable.qr_alipay_icon);
                android.content.Intent ia = new android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("alipays://platformapi/startapp?appId=200011235"));
                PendingIntent pa = PendingIntent.getActivity(ctx, reqBase + 1, ia,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                rv.setOnClickPendingIntent(R.id.islandQrAlipay, pa);
            }
            if (showWx) {
                rv.setImageViewResource(R.id.islandQrWechat,
                        light ? R.drawable.qr_wechat_icon_light : R.drawable.qr_wechat_icon);
                android.content.Intent iw = wechatRideCodeIntent(ctx);
                PendingIntent pw = PendingIntent.getActivity(ctx, reqBase + 2, iw,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                rv.setOnClickPendingIntent(R.id.islandQrWechat, pw);
            }
            if (showSmart) {
                rv.setImageViewResource(R.id.islandQrSmartCard,
                        light ? R.drawable.qr_smartcard_icon_light : R.drawable.qr_smartcard_icon);
                // v1.7.12：走透明 Activity 中转入场，确保通知栏大岛点击时拥有前台令牌，
                // 避免后台 BroadcastReceiver 被 Android 14+ 背景启动限制拦截。
                android.content.Intent sc = new android.content.Intent(
                        ctx, SmartCardLaunchActivity.class);
                sc.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                        | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
                PendingIntent ps = PendingIntent.getActivity(ctx, reqBase + 3, sc,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                rv.setOnClickPendingIntent(R.id.islandQrSmartCard, ps);
            }
        } catch (Throwable t) {
            AppLog.e("大岛乘车码/智能卡按钮: " + t);
        }
    }

    static RemoteViews buildWidgetRv4(Context ctx, NavState s, RouteConfig route,
                                      PendingIntent endPi) {
        return buildWidgetRv4(ctx, s, route, endPi, 0);
    }

    /**
     * v481：4x2 小组件 1:1 复刻 ColorOS 流体云 publictransit 卡片（反编译 SeedlingSdk
     * ULE 引擎所得权威规格）。轨道/节点/站名由 renderTransitTrack 按官方 onDraw 逻辑
     * 自绘到一张 Bitmap；线路胶囊由 renderLineCapsule 自绘。
     * @param widthDp 小组件实际内容宽度(dp，已去外边距)；0 时按 300dp 兜底
     */
    static RemoteViews buildWidgetRv4(Context ctx, NavState s, RouteConfig route,
                                      PendingIntent endPi, int widthDp) {
        // 桌面小组件：保留自定义深色玻璃卡底 + 静态地标角标（桌面上必须有卡底）
        return buildCardRv(ctx, s, route, endPi, widthDp,
                R.layout.layout_widget, false);
    }

    /**
     * v1.7.19：大岛「简洁信息模板」专用卡片。内容与桌面小组件一致，
     * 但不再设任何自定义卡底（交给系统默认渲染），地标放大并移到卡片中部偏右，
     * 图片直接用 drawable 里的动态 webp。
     */
    static RemoteViews buildSimpleIslandRv(Context ctx, NavState s, RouteConfig route,
                                           PendingIntent endPi, int widthDp) {
        return buildCardRv(ctx, s, route, endPi, widthDp,
                R.layout.layout_island_simple, true);
    }

    static RemoteViews buildCardRv(Context ctx, NavState s, RouteConfig route,
                                   PendingIntent endPi, int widthDp,
                                   int layoutRes, boolean islandMode) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), layoutRes);
        try {
            // v1.7.30：改用内置地标库（43 城 115 处，名称图标已合成到右下角）。
            // 公交行程只在站名/邻近站命中地标时显示，未命中一律不显示（连通用图也不要）。
            LandmarkLib.Lm lm = LandmarkLib.pickFor(s);
            if (lm == null) {
                rv.setViewVisibility(R.id.islandLandmarkDeco, 8 /* View.GONE */);
                lastWidgetLandmarkKey = "";
            } else if (islandMode) {
                rv.setImageViewResource(R.id.islandLandmarkDeco, lm.resStatic);
            } else {
                // v1.7.27：桌面小组件用透明底动图，且「整段行程只播一次」——
                // RemoteViews 每次 updateAppWidget 都会重新 setImageViewResource，
                // drawable 被重建 → 动画从头播，外观上就是无限重复。
                // 因此仅在「地标/线路/站点/终点/是否结束」变化时下发动图，其余推送下发静态整帧。
                String lmKey = lm.slug + "|" + emptyTo(s.lineName, "")
                        + "|" + emptyTo(s.curStation, "") + "|" + emptyTo(s.endName, "")
                        + "|" + (s.remainStations <= 0 ? 1 : 0);
                boolean playAnim = !lmKey.equals(lastWidgetLandmarkKey);
                lastWidgetLandmarkKey = lmKey;
                rv.setImageViewResource(R.id.islandLandmarkDeco,
                        (playAnim && lm.hasAnim) ? lm.resAnim : lm.resStatic);
            }
        } catch (Throwable t) {
            AppLog.e("卡片地标: " + t);
        }
        String line = emptyTo(s.lineName, "公交地铁");
        String cur = emptyTo(s.curStation, "当前站");
        String end = emptyTo(s.endName, "终点");
        String dirText = emptyTo(s.direction, ""); // v1.1.3：进站未上车行1显示方向
        boolean ended = s.remainStations <= 0;

        // 行1：大标题（起始=上车站X / 中途=当前站X / 终点=已到达X / 步行=步行文案 /
        // 进站未上车=线路·方向 / 即将到达=即将到达X）+ 右上角乘车码按钮
        boolean atStart = s.curIndex <= 0;
        boolean walking = "步行".equals(s.lineName); // v1.1.2：进站/换乘步行态
        boolean boarding = !walking && s.boarding;   // v1.1.3：进站未上车（显示方向）
        boolean transferArrival = transferArrivalState(s);
        boolean arrivingNow = IslandSender.arrivingNow;
        // v1.6.11：步行态标题=「步行至 X」（X=步行目的地，hook 权威值），不再用端口名
        String walkTitle = "步行至 " + walkDest(s);
        String walkSum = walkSummary(s);
        String widgetTitle;
        if (walking) {
            widgetTitle = walkTitle;
        } else if (transferArrival) {
            // v1.6.64：到达换乘站的强到达帧与换乘 hold 统一左槽“准备换乘”，
            // 换入线由标题右侧胶囊展示，避免先闪一帧普通“到达南湖”。
            widgetTitle = "准备换乘";
        } else if (s.segmentArrived) {
            widgetTitle = "到达 " + cur;
        } else if ("transfer".equals(s.milestone)) {
            widgetTitle = "准备换乘";
        } else if (arrivingNow) {
            widgetTitle = "即将到达 " + end;
        } else if (boarding) {
            widgetTitle = line + " " + dirText;
        } else if (ended) {
            widgetTitle = "已到达 " + end;
        } else if (atStart) {
            widgetTitle = "上车站 " + cur;
        } else {
            widgetTitle = "当前站 " + cur;
        }
        rv.setTextViewText(R.id.islandTitle, widgetTitle);
        applyTransferChip(rv, R.id.islandTransferChip, s, route);
        applyIslandQrButtons(rv, ctx, false, 2010);

        // 行2：车厢/公交图标 + N站·终点下车（v1.1.2：终点已带"站"不再重复拼）
        // v1.6.11：步行态行2 改「步行图标 + 共步行416米，6分钟 · 剩余N站」
        if (walking) {
            try {
                rv.setImageViewBitmap(R.id.islandTrainIcon, buildWalkerBmp());
            } catch (Throwable we) {
                AppLog.e("步行图标: " + we);
            }
            String walkSub = walkSum.isEmpty()
                    ? ("剩余" + s.remainStations + "站 " + end
                            + (end.endsWith("站") ? "" : "站") + "下车")
                    : walkSum; // v1.6.12：步行副行只给「步行N米 · M分钟」，不再拼剩余站数
            rv.setTextViewText(R.id.islandSub, walkSub);
        } else if (transferArrival) {
            rv.setImageViewResource(R.id.islandTrainIcon,
                    s.isBus ? R.drawable.widget_bus_icon : R.drawable.widget_train_icon);
            rv.setTextViewText(R.id.islandSub, transferSub(s, cur));
        } else {
            rv.setImageViewResource(R.id.islandTrainIcon,
                    s.isBus ? R.drawable.widget_bus_icon : R.drawable.widget_train_icon);
            rv.setTextViewText(R.id.islandSub,
                    ended ? "请拿好您的随身物品有序下车"
                            : ("剩余" + s.remainStations + "站 " + end
                                    + (end.endsWith("站") ? "" : "站") + "下车"));
        }

        // 行3：自绘轨道面板（线路色轨道 + 三节点 + 站名）
        int contentDp = widthDp > 40 ? widthDp : 300;
        rv.setImageViewBitmap(R.id.islandTrack, renderTransitTrack(ctx, route, s, contentDp));

        // v486：换乘/当前线胶囊已并入轨道面板顶部胶囊行（renderTransitTrack）

        rv.setTextViewText(R.id.islandEta, buildEta(s, true));
        if (endPi != null) {
            rv.setOnClickPendingIntent(R.id.islandEndBtn, endPi);
        }
        // v1.6.13：小组件整卡点击 → 发起行程的地图 App（与超级岛点击同去向）
        rv.setOnClickPendingIntent(R.id.islandRoot, IslandSender.openTargetPi(ctx));
        return rv;
    }

    /** v1.6.4：主页真实 View 行程卡片复用小组件文案与轨道位图（口径与桌面小组件一致） */
    public static class WidgetCardContent {
        public String title;
        public String sub;
        public CharSequence eta;
        public android.graphics.Bitmap track;
        public boolean isBus;
        /** v1.6.11：步行态（主页卡片据此改用步行图标） */
        public boolean walking;
    }

    /** 生成主页行程卡片所需文案/ETA/轨道位图，避免在 Activity 内复制小组件口径 */
    public static WidgetCardContent widgetCardContent(Context ctx, NavState s, RouteConfig route,
                                                      int widthDp) {
        WidgetCardContent w = new WidgetCardContent();
        String line = emptyTo(s.lineName, "公交地铁");
        String cur = emptyTo(s.curStation, "当前站");
        String end = emptyTo(s.endName, "终点");
        String dirText = emptyTo(s.direction, "");
        boolean ended = s.remainStations <= 0;
        boolean atStart = s.curIndex <= 0;
        boolean walking = "步行".equals(s.lineName);
        boolean boarding = !walking && s.boarding;
        boolean arrivingNow = IslandSender.arrivingNow;
        // v1.6.11：步行态标题=「步行至 X」（X=步行目的地），副行=「共步行416米，6分钟 · 剩余N站」
        w.walking = walking;
        if (walking) {
            w.title = "步行至 " + walkDest(s);
        } else if (s.segmentArrived) {
            w.title = "到达 " + cur;
        } else if ("transfer".equals(s.milestone)) {
            w.title = "准备换乘";
        } else if (arrivingNow) {
            w.title = "即将到达 " + end;
        } else if (boarding) {
            w.title = line + " " + dirText;
        } else if (ended) {
            w.title = "已到达 " + end;
        } else if (atStart) {
            w.title = "上车站 " + cur;
        } else {
            w.title = "当前站 " + cur;
        }
        if (walking) {
            String walkSum = walkSummary(s);
            w.sub = walkSum.isEmpty()
                    ? ("剩余" + s.remainStations + "站 " + end
                            + (end.endsWith("站") ? "" : "站") + "下车")
                    : walkSum; // v1.6.12：步行副行只给距离+预计时间
        } else if ("transfer".equals(s.milestone)) {
            w.sub = transferSub(s, cur);
        } else {
            w.sub = ended ? "请拿好您的随身物品有序下车"
                    : ("剩余" + s.remainStations + "站 " + end
                            + (end.endsWith("站") ? "" : "站") + "下车");
        }
        w.track = renderTransitTrack(ctx, route, s, widthDp > 40 ? widthDp : 300);
        w.eta = buildEta(s, true);
        w.isBus = s.isBus;
        return w;
    }

    /** 当前乘坐段线路色（按换乘段取 planLineColors，否则内置调色板），兜底红色 */
    private static int currentLineColor(RouteConfig route, NavState s) {
        AppLog.tag("[线路色]", "lineName=" + s.lineName
                + " planLineColors=" + (route == null || route.planLineColors == null ? "null"
                    : java.util.Arrays.toString(route.planLineColors))
                + " xferAt=" + (route == null || route.xferAt == null ? "null"
                    : java.util.Arrays.toString(route.xferAt)));
        if (route != null && route.planLineColors != null
                && route.planLineColors.length > 0 && route.xferAt != null) {
            int seg = 0;
            for (int i = 0; i < route.xferAt.length; i++) {
                if (s.curIndex > route.xferAt[i]) seg = i + 1;
            }
            if (seg < route.planLineColors.length
                    && planColorValid(route.planLineColors[seg])) {
                return opaqueColor(route.planLineColors[seg], 0xFFE53935);
            }
        }
        return opaqueColor(RouteConfig.lineColor(s.lineName), 0xFFE53935);
    }

    private static boolean planColorValid(int c) {
        return c != 0 && c != -1 && c != 1
                && (c & 0xFFFFFF) != 0x666666; // v524：灰色兜底色当无效，回退到固定重庆配色
    }

    /** 颜色补不透明 alpha；无效时返回兜底色 */
    private static int opaqueColor(int c, int fallback) {
        if (!planColorValid(c)) return fallback;
        if (((c >>> 24) & 0xFF) == 0) return 0xFF000000 | (c & 0xFFFFFF);
        return c;
    }

    // ===================== v481 流体云轨道面板自绘（权威规格） =====================

    /**
     * 按 SeedlingSdk ULE 引擎 SingleLineTrackView / SingleLineStationsView($c/$d) /
     * StationsNameView 的 onDraw 规格绘制轨道面板：
     *  - 轨道高 10dp 全圆角，底轨22%白，当前点到右端当前线路色（待行驶），两端 alpha 渐隐；
     *  - 三节点位于宽 25%/50%/75%：已过站=实心圆直径6(#CDFFFFFF)，当前普通站=白实心圆直径9.6
     *    +白色描边光晕外圈，未来站=白描边空心圆直径8，终点站=纯白空心圆；
     *    换乘站=胶囊(当前28x18白实心+24x14描边+双向箭头)；
     *  - 站名 12sp：当前白色加粗，其余 #CDFFFFFF，居中节点、超宽截断。
     */
    private static android.graphics.Bitmap renderTransitTrack(Context ctx, RouteConfig route,
                                                              NavState s, int widthDp) {
        float d = ctx.getResources().getDisplayMetrics().density;
        int wPx = Math.round(widthDp * d);
        // v487：面板 68dp —— 顶部换乘胶囊行 + 轨道/节点(ty，当前线胶囊骑在轨道最左端) + 站名(14sp)
        // v1.7.27：ty 33→38dp、顶部胶囊行 14→17dp：轨道与站名整体下移 5dp，
        // 与底部「到达时间 · 结束行程」一行的间距相应缩小 5dp（面板总高不变，不挤压下面内容）。
        int hPx = Math.round(68f * d);
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                Math.max(wPx, 1), Math.max(hPx, 1), android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(bmp);
        c.setDensity(ctx.getResources().getDisplayMetrics().densityDpi);

        float ty = 38f * d;                 // 轨道/节点垂直中心（v1.7.27：33→38dp）
        float trackH = 12f * d;
        float trackR = trackH / 2f;
        int lineColor = currentLineColor(route, s);
        int n = (route != null && route.stations != null && route.stations.length > 0)
                ? route.stations.length : Math.max(2, s.totalStations);
        int ci = Math.max(0, Math.min(s.curIndex, n - 1));
        boolean ended = s.remainStations <= 0 || ci >= n - 1;

        int[] idx = new int[3];
        final int ST_PAST = 0, ST_CUR = 1, ST_NEXT = 2;
        int[] state = new int[3];
        if (ci == 0) {
            idx[0] = 0; idx[1] = Math.min(1, n - 1); idx[2] = Math.min(2, n - 1);
            state[0] = ST_CUR; state[1] = ST_NEXT; state[2] = ST_NEXT;
        } else if (ended) {
            idx[0] = Math.max(0, n - 3); idx[1] = Math.max(0, n - 2); idx[2] = n - 1;
            state[0] = ST_PAST; state[1] = ST_PAST; state[2] = ST_CUR;
        } else {
            idx[0] = ci - 1; idx[1] = ci; idx[2] = Math.min(ci + 1, n - 1);
            state[0] = ST_PAST; state[1] = ST_CUR; state[2] = ST_NEXT;
        }
        float[] xs = new float[]{0.175f * wPx, 0.50f * wPx, 0.825f * wPx};
        float xCur = xs[state[0] == ST_CUR ? 0 : (state[2] == ST_CUR ? 2 : 1)];

        // —— 轨道：整底22%白，当前点到右端线路色 ——
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setStyle(android.graphics.Paint.Style.FILL);
        p.setColor(0x33FFFFFF);
        c.drawRoundRect(new android.graphics.RectF(0, ty - trackR, wPx, ty + trackR),
                trackR, trackR, p);
        if (!ended) {
            p.setColor(lineColor);
            c.drawRoundRect(new android.graphics.RectF(xCur, ty - trackR, wPx, ty + trackR),
                    trackR, trackR, p);
        }
        android.graphics.Paint mask = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        mask.setXfermode(new android.graphics.PorterDuffXfermode(
                android.graphics.PorterDuff.Mode.DST_IN));
        mask.setShader(new android.graphics.LinearGradient(
                0, 0, wPx, 0,
                new int[]{0x00000000, 0xFF000000, 0xFF000000, 0x00000000},
                new float[]{0f, 0.12f, 0.88f, 1f},
                android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, wPx, hPx, mask);
        mask.setShader(null);
        mask.setXfermode(null);

        // —— 节点 ——
        android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(android.graphics.Paint.Style.FILL);
        android.graphics.Paint stroke = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(android.graphics.Paint.Style.STROKE);
        int white80 = 0xCDFFFFFF;
        for (int k = 0; k < 3; k++) {
            boolean transfer = isTransferStation(route, idx[k], n);
            boolean terminal = idx[k] == n - 1;
            float x = xs[k];
            if (state[k] == ST_CUR) {
                if (transfer) drawCurTransferNode(c, x, ty, d, fill, stroke, lineColor);
                else drawCurDot(c, x, ty, d, fill, stroke);
            } else if (transfer) {
                stroke.setColor(state[k] == ST_PAST ? white80 : 0xFFFFFFFF);
                stroke.setStrokeWidth(1.4f * d);
                c.drawRoundRect(new android.graphics.RectF(x - 12f * d, ty - 7f * d,
                        x + 12f * d, ty + 7f * d), 7f * d, 7f * d, stroke);
            } else if (terminal) {
                stroke.setColor(0xFFFFFFFF);
                stroke.setStrokeWidth(1.6f * d);
                c.drawCircle(x, ty, 4f * d, stroke);
            } else if (state[k] == ST_PAST) {
                fill.setColor(white80);
                c.drawCircle(x, ty, 3f * d, fill);
            } else {
                stroke.setColor(white80);
                stroke.setStrokeWidth(1.5f * d);
                c.drawCircle(x, ty, 4f * d, stroke);
            }
        }

        // —— 胶囊画笔 ——
        android.graphics.Paint pillBg = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pillBg.setStyle(android.graphics.Paint.Style.FILL);
        android.graphics.Paint pillStroke = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pillStroke.setStyle(android.graphics.Paint.Style.STROKE);
        pillStroke.setStrokeWidth(1f * d);
        android.graphics.Paint pillText = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pillText.setTextSize(9f * d);
        pillText.setColor(0xFFFFFFFF);
        pillText.setFakeBoldText(true);
        float pad = 5f * d;

        // —— 当前线路胶囊：骑在轨道线最左端（y=ty），线路色底+白描边 ——
        // v499：胶囊右端硬截止到当前站圆点左侧（圆点半径4d + 间隙6d = 10d），
        // 不再设 60dp 下限——窄屏上 60dp 会压到圆点左边缘（v498 残留 bug）
        String curLine = RouteConfig.shortLine(emptyTo(s.lineName, ""));
        if (!curLine.isEmpty()) {
            float cyTop = ty - 7f * d, cyBot = ty + 7f * d;
            float maxPw = xCur - 10f * d;
            if (maxPw < 24f * d) maxPw = 24f * d;
            String shown = curLine;
            float tw = pillText.measureText(shown);
            float pw = tw + pad * 2f;
            if (pw > maxPw) {
                shown = ellipsizeName(pillText, curLine, maxPw - pad * 2f);
                tw = pillText.measureText(shown);
                pw = tw + pad * 2f;
            }
            pillBg.setColor(lineColor);
            c.drawRoundRect(new android.graphics.RectF(0, cyTop, pw, cyBot),
                    2f * d, 2f * d, pillBg);
            pillStroke.setColor(0x59FFFFFF);
            c.drawRoundRect(new android.graphics.RectF(0.5f * d, cyTop + 0.5f * d,
                    pw - 0.5f * d, cyBot - 0.5f * d), 2f * d, 2f * d, pillStroke);
            c.drawText(shown, pad, ty - (pillText.ascent() + pillText.descent()) / 2f, pillText);
        }

        // —— 顶部胶囊行（pillCy=11dp，节点正上方）——
        //     换乘站：换入线胶囊 + 方向文字（"1号线 璧山方向"）；
        //     非换乘站：该站可换乘线路胶囊组（不含当前线，中心对齐节点）
        float pillCy = 17f * d; // v511：11->14dp 离开Bitmap上边界，修复顶部被截；v1.7.27：14->17dp 跟随轨道下移
        String planXferRaw = (route != null) ? route.xferLineAt(ci) : null;
        String planXfer = RouteConfig.shortLine(planXferRaw);
        String planDir = null;
        if (route != null && planXfer != null && route.xferDir != null) {
            for (int i = 0; i < route.xferAt.length && i < route.xferDir.length; i++) {
                if (route.xferAt[i] == ci) {
                    planDir = route.xferDir[i];
                    break;
                }
            }
        }
        if (planXfer != null && !planXfer.trim().isEmpty()) {
            // v490：换乘站——换入线胶囊 + 方向文字，两者之间的空隙中心对齐下方节点圆点
            float tw = pillText.measureText(planXfer);
            float pw = tw + pad * 2f;
            float gap = 8f * d;
            float left = xCur - gap / 2f - pw;
            if (left < 4f * d) left = 4f * d;
            int xc = RouteConfig.lineColor(planXfer);
            pillBg.setColor(xc);
            c.drawRoundRect(new android.graphics.RectF(left, pillCy - 7f * d,
                    left + pw, pillCy + 7f * d), 2f * d, 2f * d, pillBg);
            pillStroke.setColor(0x59FFFFFF);
            c.drawRoundRect(new android.graphics.RectF(left + 0.5f * d, pillCy - 6.5f * d,
                    left + pw - 0.5f * d, pillCy + 6.5f * d), 2f * d, 2f * d, pillStroke);
            c.drawText(planXfer, left + pad,
                    pillCy - (pillText.ascent() + pillText.descent()) / 2f, pillText);
            if (planDir != null && !planDir.isEmpty()) {
                android.graphics.Paint dirText = new android.graphics.Paint(
                        android.graphics.Paint.ANTI_ALIAS_FLAG);
                dirText.setTextSize(9f * d);
                dirText.setColor(0xE6FFFFFF);
                dirText.setFakeBoldText(true);
                float dirX = left + pw + gap;
                c.drawText(planDir, dirX,
                        pillCy - (dirText.ascent() + dirText.descent()) / 2f, dirText);
            }
        } else {
            String[] rawXfs = (route != null) ? route.xferLinesAtAny(ci, s.lineName) : null;
            java.util.List<String> xfs = new java.util.ArrayList<>();
            if (rawXfs != null) {
                for (String rawXf : rawXfs) {
                    String xf = RouteConfig.shortLine(rawXf);
                    // 空线路名只画灰底会形成无意义灰块，必须在绘制前丢弃。
                    if (xf != null && !xf.trim().isEmpty()) xfs.add(xf);
                }
            }
            if (!xfs.isEmpty()) {
                int xfCnt = xfs.size();
                float[] pw2 = new float[xfCnt];
                float total = 0f;
                float gap = 4f * d;
                for (int i = 0; i < xfCnt; i++) {
                    pw2[i] = pillText.measureText(xfs.get(i)) + pad * 2f;
                    total += pw2[i];
                }
                total += gap * (xfCnt - 1);
                float left = xCur - total / 2f;
                if (left < 4f * d) left = 4f * d;
                for (int i = 0; i < xfCnt; i++) {
                    String xf = xfs.get(i);
                    int xc = RouteConfig.lineColor(xf);
                    pillBg.setColor(xc);
                    c.drawRoundRect(new android.graphics.RectF(left, pillCy - 7f * d,
                            left + pw2[i], pillCy + 7f * d), 2f * d, 2f * d, pillBg);
                    pillStroke.setColor(0x59FFFFFF);
                    c.drawRoundRect(new android.graphics.RectF(left + 0.5f * d, pillCy - 6.5f * d,
                            left + pw2[i] - 0.5f * d, pillCy + 6.5f * d), 2f * d, 2f * d, pillStroke);
                    c.drawText(xf, left + pad,
                            pillCy - (pillText.ascent() + pillText.descent()) / 2f, pillText);
                    left += pw2[i];
                    if (i < xfCnt - 1) left += gap;
                }
            }
        }

        // —— 站名（14sp，当前白粗 / 其余 80%白；官方三槽位布局 + 右侧 20dp 渐隐） ——
        android.graphics.Paint tp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(14f * d);
        // v1.7.23：站名加一层极细的深色投影——地标建筑改为岛背景后，站名会压在建筑上，
        // 投影保证白字在亮面玻璃/深蓝幕墙上的对比度（1.6dp 半径、0.8dp 下沉）。
        tp.setShadowLayer(1.6f * d, 0f, 0.8f * d, 0xCC000000);
        tp.setTextAlign(android.graphics.Paint.Align.LEFT);
        float baseY = ty + 10f * d + 3f * d + 11f * d;
        float slotW = 0.25f * wPx;
        float fadeW = 20f * d;
        float textTop = baseY - 20f * d;
        float textBot = baseY + 8f * d;
        for (int k = 0; k < 3; k++) {
            String name = stationName(route, idx[k], n, s);
            if (name == null || name.isEmpty()) continue;
            boolean isCur = state[k] == ST_CUR;
            tp.setFakeBoldText(isCur);
            tp.setColor(isCur ? 0xFFFFFFFF : white80);
            float slotC = (0.175f + 0.325f * k) * wPx;
            float tw = tp.measureText(name);
            if (tw <= slotW) {
                c.drawText(name, slotC - tw / 2f, baseY, tp);
            } else {
                float dx = slotC - slotW / 2f;
                int save = c.saveLayer(dx, textTop, dx + slotW, textBot, null);
                c.drawText(name, dx, baseY, tp);
                android.graphics.Paint nameMask = new android.graphics.Paint();
                nameMask.setXfermode(new android.graphics.PorterDuffXfermode(
                        android.graphics.PorterDuff.Mode.DST_IN));
                nameMask.setShader(new android.graphics.LinearGradient(
                        dx + slotW - fadeW, 0, dx + slotW, 0,
                        new int[]{0xFF000000, 0x00000000},
                        new float[]{0f, 1f}, android.graphics.Shader.TileMode.CLAMP));
                c.drawRect(dx + slotW - fadeW, textTop, dx + slotW, textBot, nameMask);
                c.restoreToCount(save);
            }
        }
        return bmp;
    }

    /** 当前普通站节点：白实心圆 直径9.6 + 白色描边光晕外圈 直径15/线宽1.5/1dp 模糊 */
    private static void drawCurDot(android.graphics.Canvas c, float x, float ty, float d,
                                   android.graphics.Paint fill, android.graphics.Paint stroke) {
        fill.setColor(0xFFFFFFFF);
        c.drawCircle(x, ty, 4.8f * d, fill);
        stroke.setColor(0xFFFFFFFF);
        stroke.setStrokeWidth(1.5f * d);
        stroke.setMaskFilter(new android.graphics.BlurMaskFilter(
                1f * d, android.graphics.BlurMaskFilter.Blur.NORMAL));
        c.drawCircle(x, ty, 7.5f * d, stroke);
        stroke.setMaskFilter(null);
        c.drawCircle(x, ty, 7.5f * d, stroke);
    }

    /** 当前换乘站节点：白实心胶囊 28x18 + 白色描边胶囊 24x14(光晕) + 深灰双向箭头 */
    private static void drawCurTransferNode(android.graphics.Canvas c, float x, float ty, float d,
                                            android.graphics.Paint fill,
                                            android.graphics.Paint stroke,
                                            int arrowColor) {
        fill.setColor(0xFFFFFFFF);
        c.drawRoundRect(new android.graphics.RectF(x - 14f * d, ty - 9f * d,
                x + 14f * d, ty + 9f * d), 9f * d, 9f * d, fill);
        stroke.setColor(0xCCFFFFFF);
        stroke.setStrokeWidth(0.9f * d);
        stroke.setMaskFilter(new android.graphics.BlurMaskFilter(
                1f * d, android.graphics.BlurMaskFilter.Blur.NORMAL));
        c.drawRoundRect(new android.graphics.RectF(x - 12f * d, ty - 7f * d,
                x + 12f * d, ty + 7f * d), 7f * d, 7f * d, stroke);
        stroke.setMaskFilter(null);
        // v497：图二布局——两根竖线左右并排，左竖线顶左翅(向上箭头)，右竖线底右翅(向下箭头)，颜色=当前线路底色
        android.graphics.Paint ap = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        ap.setColor(arrowColor);
        ap.setStyle(android.graphics.Paint.Style.STROKE);
        ap.setStrokeWidth(1.6f * d);
        ap.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        ap.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        float sep = 4.5f * d, h = 6.5f * d, wing = 2.5f * d;
        float cx1 = x - sep / 2f, cx2 = x + sep / 2f;
        android.graphics.Path arrow = new android.graphics.Path();
        // 左竖线（向上箭头）：整根竖线 + 顶端左翅
        arrow.moveTo(cx1, ty - h);
        arrow.lineTo(cx1, ty + h);
        arrow.moveTo(cx1, ty - h);
        arrow.lineTo(cx1 - wing, ty - h + wing);
        // 右竖线（向下箭头）：整根竖线 + 底端右翅
        arrow.moveTo(cx2, ty - h);
        arrow.lineTo(cx2, ty + h);
        arrow.moveTo(cx2, ty + h);
        arrow.lineTo(cx2 + wing, ty + h - wing);
        c.drawPath(arrow, ap);
    }

    private static boolean isTransferStation(RouteConfig route, int idx, int n) {
        if (route == null || route.xferAt == null || idx < 0 || idx >= n) return false;
        for (int a : route.xferAt) if (a == idx) return true;
        return false;
    }

    private static String stationName(RouteConfig route, int idx, int n, NavState s) {
        if (route != null && route.stations != null && idx >= 0 && idx < route.stations.length) {
            return route.stations[idx];
        }
        if (idx == 0) return s.curStation;
        if (idx == n - 1) return s.endName;
        int off = idx - s.curIndex;
        return (off >= 1 && s.upcoming != null && off - 1 < s.upcoming.length)
                ? s.upcoming[off - 1] : "";
    }

    private static String ellipsizeName(android.graphics.Paint paint, String text, float maxW) {
        if (paint.measureText(text) <= maxW) return text;
        String ell = "…";
        int lo = 0, hi = text.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (paint.measureText(text, 0, mid) + paint.measureText(ell) <= maxW) lo = mid;
            else hi = mid - 1;
        }
        return lo > 0 ? text.substring(0, lo) + ell : ell;
    }

    /**
     * 线路胶囊 Bitmap（官方 TransferLinesView 规格放大版）：高 20dp 全圆角药丸，
     * 线路色底/半透明白底（当前线），白字 11sp 粗体；换乘胶囊左侧带白色步行小人。
     */
    private static android.graphics.Bitmap renderLineCapsule(Context ctx, String text, int color,
                                                             boolean walk, float textSp) {
        return renderLineCapsule(ctx, text, color, walk, textSp, false);
    }

    private static android.graphics.Bitmap renderLineCapsule(Context ctx, String text, int color,
                                                             boolean walk, float textSp,
                                                             boolean currentLine) {
        float d = ctx.getResources().getDisplayMetrics().density;
        android.graphics.Paint tp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(textSp * d);
        tp.setFakeBoldText(true);
        tp.setColor(0xFFFFFFFF);
        float tw = tp.measureText(text);
        float h = 20f * d;
        float padX = 8f * d;
        float walkW = walk ? (17f * d) : 0f;
        float w = tw + padX * 2f + walkW;
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                Math.round(w), Math.round(h), android.graphics.Bitmap.Config.ARGB_8888);
        bmp.setDensity(ctx.getResources().getDisplayMetrics().densityDpi);
        android.graphics.Canvas c = new android.graphics.Canvas(bmp);
        android.graphics.Paint bg = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        bg.setStyle(android.graphics.Paint.Style.FILL);
        bg.setColor(currentLine ? 0x40FFFFFF : color);
        android.graphics.RectF rc = new android.graphics.RectF(0, 0, w, h);
        c.drawRoundRect(rc, h / 2f, h / 2f, bg);
        // v483：换乘胶囊（线路色底）加 1dp 白色细描边，更精致、与当前线胶囊区分
        if (!currentLine) {
            android.graphics.Paint st = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            st.setStyle(android.graphics.Paint.Style.STROKE);
            st.setStrokeWidth(1f * d);
            st.setColor(0x59FFFFFF);
            c.drawRoundRect(new android.graphics.RectF(0.5f * d, 0.5f * d,
                    w - 0.5f * d, h - 0.5f * d), h / 2f, h / 2f, st);
        }
        if (walk) drawWalkMan(c, d, h);
        android.graphics.Paint.FontMetrics fm = tp.getFontMetrics();
        c.drawText(text, padX + walkW, h / 2f - (fm.ascent + fm.descent) / 2f, tp);
        return bmp;
    }

    /** 白色步行小人（原生几何手绘，约 15dp 见方，垂直居中于高 h 胶囊；v483 放大优化） */
    private static void drawWalkMan(android.graphics.Canvas c, float d, float h) {
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFFFFFF);
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        p.setStrokeWidth(1.8f * d);
        float ox = 3f * d;
        float top = (h - 15f * d) / 2f;
        // 头（实心圆）
        android.graphics.Paint pf = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pf.setColor(0xFFFFFFFF);
        c.drawCircle(ox + 3f * d, top + 2.6f * d, 1.7f * d, pf);
        // 躯干
        android.graphics.Path body = new android.graphics.Path();
        body.moveTo(ox + 3f * d, top + 5f * d);
        body.lineTo(ox + 4.2f * d, top + 9.4f * d);
        // 两腿
        body.moveTo(ox + 4.2f * d, top + 9.4f * d);
        body.lineTo(ox + 1.9f * d, top + 14.2f * d);
        body.moveTo(ox + 4.2f * d, top + 9.4f * d);
        body.lineTo(ox + 7.2f * d, top + 13f * d);
        // 手臂
        body.moveTo(ox + 1.4f * d, top + 6.8f * d);
        body.lineTo(ox + 5.4f * d, top + 6.2f * d);
        c.drawPath(body, p);
    }

    /** 通知中心白天版：浅色白底深字（miui.focus.rv 白天通道）；大岛/夜间仍用深色版 */
    static RemoteViews buildExpandRvLight(Context ctx, NavState s, RouteConfig route,
                                          PendingIntent endPi) {
        return buildExpandRv(ctx, s, route, endPi,
                R.layout.layout_focus_island_expand, true);
    }

    static RemoteViews buildExpandRv(Context ctx, NavState s, RouteConfig route,
                                     PendingIntent endPi, int layoutRes) {
        return buildExpandRv(ctx, s, route, endPi, layoutRes, false);
    }

    static RemoteViews buildExpandRv(Context ctx, NavState s, RouteConfig route,
                                     PendingIntent endPi, int layoutRes, boolean light) {
        // v490：大岛模板切换——简洁信息模板直接复用 4×2 小组件布局（layout_widget，
        // day/night 自动适配深浅色；通知中心浅色场景覆盖为浅色乘车码图标）
        if (AppPrefs.isSimpleTemplate(ctx)) {
            try {
                RemoteViews simple = buildSimpleIslandRv(ctx, s, route, endPi, 330);
                if (light) {
                    simple.setImageViewResource(R.id.islandQrAlipay, R.drawable.qr_alipay_icon_light);
                    simple.setImageViewResource(R.id.islandQrWechat, R.drawable.qr_wechat_icon_light);
                    simple.setImageViewResource(R.id.islandQrSmartCard, R.drawable.qr_smartcard_icon_light);
                }
                return simple;
            } catch (Throwable st) {
                AppLog.e("简洁模板大岛: " + st);
            }
        }
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), layoutRes);

        // v1.7.18：卡片不再设置任何自定义背景（用系统默认渲染），地标建筑放在中部偏右；
        // 图片直接使用 drawable 里的动态 webp（首帧即完整建筑），交给系统解码，能播就播、不能播就是完整静止地标。
        boolean worldLandmark = isWorldLandmark(s);
        try {
            LandmarkLib.Lm lm = LandmarkLib.pickFor(s);
            if (lm == null) {
                rv.setViewVisibility(R.id.islandLandmarkDeco, 8 /* View.GONE */);
            } else {
                rv.setImageViewResource(R.id.islandLandmarkDeco, lm.resStatic);
            }
        } catch (Throwable t) {
            AppLog.e("大岛地标: " + t);
        }

        // 行1：图标 + 标题（首站"上车站"，其余"已到达"，到达终点"已到达 xx 请下车"）+ 副标题
        rv.setImageViewBitmap(R.id.islandIcon, amapIconBmp(ctx));
        String line = emptyTo(s.lineName, "公交地铁");
        String dir = emptyTo(s.direction, "");
        // v470：副标题方向去"往"前缀，腾出空间（coverInfo 标准通道已去，此处同步）
        String dirText = dir.startsWith("往") ? dir.substring(1) : dir;
        String cur = emptyTo(s.curStation, "当前站");
        String next = (s.upcoming != null && s.upcoming.length > 0) ? s.upcoming[0] : "";

        if ("步行".equals(s.lineName)) {
            // v1.1.2：步行状态（进站/换乘）大岛标题=步行文案，替代"第N站·X 已到达"
            // v1.6.11：标题=「步行至 X」（X=步行目的地：下一乘车段上车站/行程目的地，
            //          不再是端口名）；副行优先显示步行摘要「共步行416米，6分钟」
            rv.setTextViewText(R.id.islandTitle,
                    buildMarked("步行至 " + walkDest(s) + " ", "步行"));
            String walkSum = walkSummary(s);
            rv.setTextViewText(R.id.islandSub, walkSum.isEmpty()
                    ? buildLineSub(line, dirText, " · 剩余" + s.remainStations + "站")
                    : walkSum); // v1.6.12：步行副行只给「步行N米 · M分钟」
        } else if (s.boarding) {
            // v1.1.3：进站未上车（刚进站/等车）→ 大岛行1直接显示线路+方向
            rv.setTextViewText(R.id.islandTitle, buildMarked(line + " " + dirText + " ", "进站"));
            rv.setTextViewText(R.id.islandSub, buildLineSub(line, dirText,
                    " · 剩余" + s.remainStations + "站"));
        } else if (s.curIndex == 0) {
            // v1.0：起始站大标题 → "在XX站上车"（v1.1.2：站名已带"站"不重复拼）
            rv.setTextViewText(R.id.islandTitle, buildMarked("在" + cur
                    + (cur.endsWith("站") ? "" : "站") + " ", "上车"));
            rv.setTextViewText(R.id.islandSub, buildLineSub(line, dirText,
                    " · 剩余" + s.remainStations + "站"));
        } else if (s.remainStations <= 0) {
            // 到达终点：大岛提醒"已到达"，随后 5 秒自动结束行程
            String endN = emptyTo(s.endName, "终点");
            rv.setTextViewText(R.id.islandTitle, buildMarked("已到达 " + endN + " ", "请下车"));
            rv.setTextViewText(R.id.islandSub, "请拿好您的随身物品有序下车");
        } else {
            rv.setTextViewText(R.id.islandTitle,
                    buildMarked("第" + (s.curIndex + 1) + "站·" + cur + " ", "已到达"));
            rv.setTextViewText(R.id.islandSub, buildLineSub(line, dirText,
                    " · 剩余" + s.remainStations + "站"));
        }

        // 行2：换乘提示。四态：
        //  a) 到达换乘计划站 → "本站可换乘 X号线 · 在此换乘 Y号线（方向）"
        //  b) 有换乘计划、当前站不可换乘 → "下一站/N站后 X站 换乘 Y号线（方向）"
        //  c) 有换乘计划、当前站可换乘但非换乘站 → "本站可换乘 X号线 · N站后 Y站 换乘 Z号线（方向）"
        //  d) 无换乘计划：本站可换乘 → "本站可换乘 X号线"；否则 "本站无可换乘线路"
        String xferText = "本站无可换乘线路";
        if (s.xferText != null && !s.xferText.isEmpty()
                && !"后续无换乘 · 直达终点".equals(s.xferText)) {
            // 有换乘计划提示（含方向）
            boolean isPlanStation = route != null && route.xferLineAt(s.curIndex) != null;
            String[] curXfs = route != null
                    ? route.xferLinesAtAny(s.curIndex, s.lineName) : null;
            if (isPlanStation) {
                // 到达换乘站：本站可换乘 + 在此换乘几号线及方向
                if (curXfs != null && curXfs.length > 0) {
                    xferText = "本站可换乘 " + joinLines(curXfs) + " · " + s.xferText;
                } else {
                    xferText = s.xferText;
                }
            } else if (curXfs != null && curXfs.length > 0) {
                xferText = "本站可换乘 " + joinLines(curXfs) + " · " + s.xferText;
            } else {
                xferText = s.xferText;
            }
        } else {
            String[] curXfs = route != null
                    ? route.xferLinesAtAny(s.curIndex, s.lineName) : null;
            if (curXfs != null && curXfs.length > 0) {
                xferText = "本站可换乘 " + joinLines(curXfs);
            } else {
                xferText = "本站无可换乘线路";
            }
        }
        rv.setTextViewText(R.id.islandXfer, colorizeLines(xferText));

        // 行3：当前站橙胶囊 + 动态预览胶囊（默认2个，空间足够显示3个）+ 徽标 + 省略号 + 终点胶囊
        rv.setTextViewText(R.id.islandCurChip,
                fitChip(cur, 6));
        // 当前站只要可换乘其它线路（真实换乘网）就显示徽标，最多 2 条
        String[] curXfs = route != null ? route.xferLinesAtAny(s.curIndex, s.lineName) : null;
        setXferChip2(rv, R.id.islandXfChipA, R.id.islandXfChipA2, curXfs);

        // v1.0：按可用宽度动态决定预览站个数（最多 3 个，最少 2 个）
        String endName = emptyTo(s.endName, "");
        int avail = availChipsDp(ctx);
        int used = estChipDp(cur, 12f, 6);
        if (curXfs != null) used += curXfs.length * 24 + 4;
        int endW = estChipDp(endName, 13f, 6);
        if (endW > 120) endW = 120;
        // v1.0：终点站不再显示可换乘徽标（终点胶囊保持干净），宽度估算也不再计入
        int previewCount = 2;
        if (s.upcoming != null && s.upcoming.length >= 3) {
            int need = used;
            for (int i = 0; i < 3; i++) {
                need += estChipDp(s.upcoming[i], 12f, 5) + 6;
                String[] xfs = route != null
                        ? route.xferLinesAtAny(s.curIndex + 1 + i, s.lineName) : null;
                if (xfs != null) need += xfs.length * 24 + 4;
            }
            boolean moreAfter = s.upcoming.length > 3;
            if (need + (moreAfter ? 20 : 0) + endW <= avail) previewCount = 3;
        }

        if (s.upcoming != null) {
            for (int i = 0; i < 3; i++) {
                int chipId = (i == 0) ? R.id.islandChip1
                        : (i == 1) ? R.id.islandChip2 : R.id.islandChip3;
                int xfId1 = (i == 0) ? R.id.islandXfChipB
                        : (i == 1) ? R.id.islandXfChipC : R.id.islandXfChipD;
                int xfId2 = (i == 0) ? R.id.islandXfChipB2
                        : (i == 1) ? R.id.islandXfChipC2 : R.id.islandXfChipD2;
                if (i < previewCount && i < s.upcoming.length
                        && s.upcoming[i] != null && !s.upcoming[i].isEmpty()) {
                    rv.setTextViewText(chipId, fitChip(s.upcoming[i], 5));
                    rv.setViewVisibility(chipId, android.view.View.VISIBLE);
                    String[] xfs = route != null
                            ? route.xferLinesAtAny(s.curIndex + 1 + i, s.lineName) : null;
                    setXferChip2(rv, xfId1, xfId2, xfs);
                } else {
                    rv.setViewVisibility(chipId, android.view.View.GONE);
                    rv.setViewVisibility(xfId1, android.view.View.GONE);
                    rv.setViewVisibility(xfId2, android.view.View.GONE);
                }
            }
        } else {
            rv.setViewVisibility(R.id.islandChip1, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandChip2, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandChip3, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandXfChipB, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandXfChipB2, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandXfChipC, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandXfChipC2, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandXfChipD, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandXfChipD2, android.view.View.GONE);
        }
        // 省略号：预览站之后还有未显示站点 → 显示
        boolean more = s.upcoming != null && s.upcoming.length > previewCount;
        rv.setViewVisibility(R.id.islandMore, more ? android.view.View.VISIBLE : android.view.View.GONE);

        // 终点胶囊：必须保持黄底黑字。
        //  a) 剩余 ≤2 站：终点出现在预览位（endInPreview）→ 把该预览胶囊原位渲染为
        //     黄底黑字终点胶囊（替换白底蓝字预览样式），不再单独显示 islandEndChip，避免重复；
        //  b) 其余（剩余≥3站 / 已到终点）：单独显示 islandEndChip 黄底终点胶囊。
        int endInPreview = -1;
        if (s.upcoming != null && !endName.isEmpty()) {
            for (int i = 0; i < previewCount && i < s.upcoming.length; i++) {
                if (endName.equals(s.upcoming[i])) { endInPreview = i; break; }
            }
        }
        if (!endName.isEmpty() && endInPreview >= 0) {
            // 剩余 ≤2 站：终点以黄底黑字胶囊渲染在预览位
            int chipId = (endInPreview == 0) ? R.id.islandChip1
                    : (endInPreview == 1) ? R.id.islandChip2 : R.id.islandChip3;
            int xfId1 = (endInPreview == 0) ? R.id.islandXfChipB
                    : (endInPreview == 1) ? R.id.islandXfChipC : R.id.islandXfChipD;
            int xfId2 = (endInPreview == 0) ? R.id.islandXfChipB2
                    : (endInPreview == 1) ? R.id.islandXfChipC2 : R.id.islandXfChipD2;
            rv.setTextViewText(chipId, fitChip(endName, 8));
            rv.setInt(chipId, "setBackgroundResource", R.drawable.pill_amber);
            rv.setTextColor(chipId, 0xFF1F0F00);
            rv.setFloat(chipId, "setTextSize", 11.5f);
            rv.setViewVisibility(chipId, android.view.View.VISIBLE);
            // v1.0：终点站不再显示可换乘徽标（保持终点胶囊干净）
            rv.setViewVisibility(xfId1, android.view.View.GONE);
            rv.setViewVisibility(xfId2, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandEndChip, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandEndXfChip, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandEndXfChip2, android.view.View.GONE);
        } else if (!endName.isEmpty()) {
            rv.setTextViewText(R.id.islandEndChip, fitChip(endName, 8));
            rv.setViewVisibility(R.id.islandEndChip, android.view.View.VISIBLE);
            // v1.0：终点站可换乘徽标去掉（终点胶囊保持干净）
            rv.setViewVisibility(R.id.islandEndXfChip, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandEndXfChip2, android.view.View.GONE);
        } else {
            rv.setViewVisibility(R.id.islandEndChip, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandEndXfChip, android.view.View.GONE);
            rv.setViewVisibility(R.id.islandEndXfChip2, android.view.View.GONE);
        }

        // 行4：ETA（到达时间金色）+ 结束按钮
        rv.setTextViewText(R.id.islandEta, buildEta(s, !light));
        if (layoutRes == R.layout.layout_focus_island_expand) {
            // v1.7.11：大岛右上角按模板/开关显示支付宝、微信与小米智能卡按钮
            applyIslandQrButtons(rv, ctx, light, 2000);
        }

        if (endPi != null) {
            rv.setOnClickPendingIntent(R.id.islandEndBtn, endPi);
        }

        // v474：通知中心浅色白底适配（仅 light 版，大岛深色版不受影响）
        if (light) {
            rv.setTextColor(R.id.islandTitle, 0xFF1A1A1A);
            rv.setTextColor(R.id.islandSub, 0x99000000);
            rv.setTextColor(R.id.islandXfer, 0xFF5B4A26);
            rv.setTextColor(R.id.islandMore, 0xFF1A1A1A);
            rv.setTextColor(R.id.islandEta, 0xFFB8860B);
            rv.setTextColor(R.id.islandEndBtn, 0xFFE65100);
            rv.setInt(R.id.islandDivider, "setBackgroundColor", 0x1F000000);
            // 预览胶囊：白底在白卡上看不见 → 浅蓝底
            rv.setInt(R.id.islandChip1, "setBackgroundResource", R.drawable.pill_preview_light);
            rv.setInt(R.id.islandChip2, "setBackgroundResource", R.drawable.pill_preview_light);
            rv.setInt(R.id.islandChip3, "setBackgroundResource", R.drawable.pill_preview_light);
            // v1.7.18：不再设置任何自定义卡底（交给系统默认渲染），只换地标建筑图
            try {
                LandmarkLib.Lm lm = LandmarkLib.pickFor(s);
                if (lm == null) {
                    rv.setViewVisibility(R.id.islandLandmarkDeco, 8 /* View.GONE */);
                } else {
                    rv.setImageViewResource(R.id.islandLandmarkDeco, lm.resStatic);
                }
            } catch (Throwable t) {
                AppLog.e("大岛浅色地标: " + t);
            }
        }
        return rv;
    }

    /** v1.7.15：站点名是否含“世界之窗”（有专属地标素材时优先用它） */
    static boolean isWorldLandmark(NavState s) {
        if (s == null) return false;
        if (containsWorld(s.curStation) || containsWorld(s.endName)) return true;
        if (s.upcoming != null) {
            for (String u : s.upcoming) {
                if (containsWorld(u)) return true;
            }
        }
        return false;
    }

    private static boolean containsWorld(String v) {
        return v != null && v.contains("世界之窗");
    }

    /** v1.0：副标题富文本——线路名按标准色着色 + 方向 + 后缀（RemoteViews 局部变色） */
    static CharSequence buildLineSub(String line, String dir, String suffix) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        String l = (line == null || line.isEmpty()) ? "公交地铁" : line;
        int st = sb.length();
        sb.append(l);
        try {
            int c = CityPalette.colorForCurrent(l);
            if (c != 0) {
                sb.setSpan(new android.text.style.ForegroundColorSpan(c),
                        st, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        } catch (Throwable ignored) {
        }
        if (dir != null && !dir.isEmpty()) sb.append("(").append(dir).append(")");
        if (suffix != null) sb.append(suffix);
        return sb;
    }

    /** 估算文本像素宽→dp：中文字符≈字号，ASCII≈0.55 字号 */
    static int estTextDp(String t, float sp) {
        if (t == null || t.isEmpty()) return 0;
        float w = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            w += (c < 128) ? sp * 0.55f : sp;
        }
        return (int) Math.ceil(w);
    }

    /** 估算胶囊整体宽度（文本 + 左右内边距） */
    static int estChipDp(String t, float sp, int hPadDp) {
        return estTextDp(t, sp) + hPadDp * 2;
    }

    /** 站点序列行可用宽度（屏宽减左右边距，限幅 280–380dp） */
    static int availChipsDp(Context ctx) {
        try {
            float density = ctx.getResources().getDisplayMetrics().density;
            int dp = (int) (ctx.getResources().getDisplayMetrics().widthPixels / density);
            int avail = dp - 32;
            if (avail > 380) avail = 380;
            if (avail < 280) avail = 280;
            return avail;
        } catch (Throwable t) {
            return 320;
        }
    }

    /** 换乘徽标：线路名缩写 + 线路色底（null/空则隐藏） */
    static void setXferChip(RemoteViews rv, int id, String line) {
        if (line == null || line.isEmpty()) {
            rv.setViewVisibility(id, android.view.View.GONE);
            return;
        }
        rv.setTextViewText(id, xfShort(line));
        rv.setInt(id, "setBackgroundResource", xferDrawable(line));
        rv.setViewVisibility(id, android.view.View.VISIBLE);
    }

    /** 线路数组拼接："2号线、10号线"（空返回 ""） */
    static String joinLines(String[] lines) {
        if (lines == null || lines.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append("、");
            sb.append(RouteConfig.shortLine(lines[i]));
        }
        return sb.toString();
    }

    /**
     * 双换乘徽标：站点可换乘多条其它线路时，挂最多 2 个线路色徽标。
     * lines 为 null/空则两个都隐藏。
     */
    static void setXferChip2(RemoteViews rv, int id1, int id2, String[] lines) {
        if (lines == null || lines.length == 0) {
            rv.setViewVisibility(id1, android.view.View.GONE);
            rv.setViewVisibility(id2, android.view.View.GONE);
            return;
        }
        setXferChip(rv, id1, lines[0]);
        if (lines.length > 1) {
            setXferChip(rv, id2, lines[1]);
        } else {
            rv.setViewVisibility(id2, android.view.View.GONE);
        }
    }

    /**
     * 换乘徽标文字：优先官方简称，其次通用截断。
     * "9号线"→"9"、"环线"→"环"；长线名（璧铜线/重庆云巴线/大兴机场线等）
     * 按简称表缩到 ≤2 字，避免徽标过宽换行。
     */
    static String xfShort(String line) {
        if (line == null) return "";
        String s = line.replace("号线", "")
                .replace("轨道交通", "").replace("地铁", "").replace("轻轨", "").trim();
        String s2 = SHORT_NAME.get(s);
        if (s2 != null) return s2;
        if (s.contains("环线")) return "环";
        if (s.endsWith("线") && s.length() > 3) s = s.substring(0, s.length() - 1);
        if (s.length() > 2) s = s.substring(0, 2);
        return s;
    }

    /** 长线名官方/常用简称表（避免徽标过宽） */
    private static final java.util.Map<String, String> SHORT_NAME = new java.util.HashMap<>();
    static {
        SHORT_NAME.put("环线", "环");
        SHORT_NAME.put("璧铜线", "璧铜");
        SHORT_NAME.put("云巴线", "云巴");
        SHORT_NAME.put("重庆云巴线", "云巴");
        SHORT_NAME.put("江跳线", "江跳");
        SHORT_NAME.put("大兴机场线", "大兴");
        SHORT_NAME.put("首都机场线", "机场");
        SHORT_NAME.put("西郊线", "西郊");
        SHORT_NAME.put("燕房线", "燕房");
        SHORT_NAME.put("昌平线", "昌平");
        SHORT_NAME.put("亦庄线", "亦庄");
        SHORT_NAME.put("房山线", "房山");
        SHORT_NAME.put("平谷线", "平谷");
        SHORT_NAME.put("S1线", "S1");
        SHORT_NAME.put("松江有轨电车", "有轨");
        SHORT_NAME.put("张江有轨电车", "有轨");
        SHORT_NAME.put("海珠有轨电车", "有轨");
        SHORT_NAME.put("黄埔有轨电车", "有轨");
        SHORT_NAME.put("天河有轨电车", "有轨");
        SHORT_NAME.put("浦江线", "浦江");
        SHORT_NAME.put("磁浮", "磁浮");
        SHORT_NAME.put("磁悬浮", "磁浮");
    }

    static int xferDrawable(String line) {
        if (line == null) return R.drawable.xfer_gray;
        if (line.contains("环线")) return R.drawable.xfer_gold;
        switch (line) {
            case "1号线": return R.drawable.xfer_red;
            case "2号线": return R.drawable.xfer_green;
            case "3号线": return R.drawable.xfer_blue;
            case "4号线": return R.drawable.xfer_gold;
            case "5号线": return R.drawable.xfer_purple;
            case "6号线": return R.drawable.xfer_red;
            case "9号线": return R.drawable.xfer_gray;
            case "10号线": return R.drawable.xfer_purple;
            case "环线": return R.drawable.xfer_gold;
            default: return R.drawable.xfer_gray;
        }
    }

    /**
     * 换乘提示内「X号线 / 环线 / X路」按对应线路标准色局部着色。
     * 仅改前景色，字号与整条文本宽高完全不变（RemoteViews 富文本局部变色）。
     * 公交线路（X路）无标准色，用默认灰。
     */
    static CharSequence colorizeLines(String text) {
        if (text == null || text.isEmpty()) return text;
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(text);
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d{1,2}号线|环线(?:内环|外环)?|\\d{1,2}路)").matcher(text);
        while (m.find()) {
            sb.setSpan(new android.text.style.ForegroundColorSpan(
                            CityPalette.colorForCurrent(m.group())),
                    m.start(), m.end(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    /** 标题 + 橙色标记（如「已到达」「上车站」），富文本局部变色 */
    static CharSequence buildMarked(String base, String mark) {        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(base);
        if (mark != null && !mark.isEmpty()) {
            int st = sb.length();
            sb.append(mark);
            sb.setSpan(new android.text.style.ForegroundColorSpan(0xFFFBBF24),
                    st, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                    st, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    /** ETA：N分钟 · HH:mm 到达（到达时间金色；night=false 浅色白底用深金） */
    static CharSequence buildEta(NavState s) {
        return buildEta(s, true);
    }

    static CharSequence buildEta(NavState s, boolean night) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        if (s.remainMinutes > 0) sb.append(String.valueOf(s.remainMinutes)).append("分钟 · ");
        String eta = (s.eta == null || s.eta.isEmpty()) ? "" : s.eta;
        if (!eta.isEmpty()) {
            int st = sb.length();
            sb.append(eta).append(" 到达");
            sb.setSpan(new android.text.style.ForegroundColorSpan(
                            night ? 0xFFFBBF24 : 0xFFB8860B),
                    st, st + eta.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

}
