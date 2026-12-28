package com.xiaomi.transitisland;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * v1.6.28（试验版）：小爱码号 → 手机端「焦点通知（超级岛）」param_v2 标准通道。
 *
 * 目的：验证一条链路 —— 手机端按 HyperOS 焦点通知标准协议（miui.focus.param +
 * param_v2 包装）发通知，经互联/通知同步转到手表后，手表能否用「超级岛」
 * （焦点通知）样式渲染出来。
 *
 * 设计约束（用户明确要求）：
 *  - 只新增，不修改既有链路：导航岛（IslandSender/FocusParamBuilder）、
 *    码号 memory_list 推送、高铁 train_info 推送一律不动；
 *  - 独立通知渠道 + 独立通知 ID + 独立开关，关掉即等于没这功能；
 *  - 只服务「码号提醒」一个场景，其它通知不发焦点参数。
 *
 * 与星途（com.stardawntech.astrorail）对齐的关键点：
 *  - extras["miui.focus.param"] = {"param_v2": {protocol:3, business, baseInfo, picInfo, param_island}}
 *    （缺 param_v2 外层包装会被 SystemUI 判为普通通知，不上岛）
 *  - 图标走 miui.focus.pics Bundle（192×192、圆角 42.24 的方形图标，星途同规格）
 *  - 通知本体 category=STATUS、ongoing、onlyAlertOnce，避免每条码号重复响铃
 */
public final class MemoryFocusSender {

    private static final String TAG = "码号焦点通知";

    /**
     * 独立渠道：与导航岛（transit_island）分开，用户可单独静音/关闭。
     * v1.6.29：换成新渠道 ID（v2）。原因是 v1 建的是「静音渠道」——
     * 小米运动健康同步到手表时会跳过静默通知，所以表端一条都收不到。
     * 渠道建好后声音属性不可改，必须换 ID 才能从静音改成有声。
     */
    public static final String CHANNEL_ID = "memory_focus_v2";
    /** v1.6.48：通知类别标题按用户要求改口径（不再自称「手表超级岛」，改成穿戴设备通用说法） */
    private static final String CHANNEL_NAME = "表端焦点通知（穿戴设备超级岛）";
    /** v1.6.48：类别描述去掉「（试验功能）」 */
    private static final String CHANNEL_DESC = "把超级小爱码号以焦点通知样式同步到手表";

    /** v1.6.48：交互按钮动作（表端/手机端点击后标记「已取餐/已取件/已完成」） */
    public static final String ACTION_DONE = "com.xiaomi.transitisland.action.FOCUS_MEMORY_DONE";
    /** v1.6.48：miui.focus.actions 里按钮的 key（星途同款 Bundle of Notification.Action） */
    private static final String ACTION_KEY = "miui.focus.action_memory_done";

    /** 独立通知 ID：避开导航岛 0x54721 / 震动 0x54722 / 旧提醒 0x54723 */
    public static final int NOTIFY_ID = 0x54730;

    /** param_v2 business 模板（星途同款 train_info，实测表端可渲染；模板切换入口已下线） */
    private static final String BIZ = "train_info";

    /** 焦点图标 key（param_v2 里 pic 字段引用的就是这个名字） */
    private static final String PIC_MAIN = "miui.focus.pic_memory";
    /** v1.6.54：品类渲染图（奶茶杯 / 快递箱 / 寄存柜…）单独占一个 key，卡片与大岛左侧用它 */
    private static final String PIC_KIND = "miui.focus.pic_kind";

    private static volatile String sLastFp = "";
    private static volatile Bitmap sIcon;
    private static volatile Bitmap sBrandTile;
    private static volatile Bitmap sBrandTileSrc;

    private MemoryFocusSender() {
    }

    private static NotificationManager nm(Context c) {
        return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    /**
     * 渠道：IMPORTANCE_HIGH（焦点通知要求）。
     * v1.6.29：不再设成静音——运动健康同步手表时会过滤静默通知。
     * 码号本身是低频事件（取餐/排队），响一声可接受；onlyAlertOnce 保证
     * 同一条码号的后续更新（比如进度变化）不会再响。
     */
    public static void ensureChannel(Context c) {
        try {
            NotificationManager m = nm(c);
            if (m == null) return;
            // 清掉试验期遗留的渠道，避免通知管理里出现一堆同名/无用的「通知类别」
            purgeLegacyChannels(m);
            // v1.6.48：渠道已存在也要重建一次——系统允许用同一 ID 更新「名称/描述」，
            // 这样老用户升级后「通知类别」里的标题与描述才会跟着新文案走（否则永久保留旧名）。
            NotificationChannel old = m.getNotificationChannel(CHANNEL_ID);
            if (old != null) {
                CharSequence on = old.getName();
                CharSequence od = old.getDescription();
                boolean sameName = on != null && CHANNEL_NAME.contentEquals(on);
                boolean sameDesc = od != null && CHANNEL_DESC.contentEquals(od);
                if (sameName && sameDesc) return;
            }
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription(CHANNEL_DESC);
            ch.enableLights(false);
            ch.enableVibration(true);
            ch.setVibrationPattern(new long[]{0, 120, 120, 120});
            ch.setShowBadge(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            m.createNotificationChannel(ch);
        } catch (Throwable t) {
            AppLog.e(TAG + " ensureChannel: " + t);
        }
    }

    /**
     * 启动时调用一次：只清理遗留渠道，不创建新渠道。
     * 功能开关关着时也要清，否则「通知类别」里会一直留着几条没用的入口。
     */
    public static void purgeChannels(Context c) {
        try {
            NotificationManager m = nm(c);
            if (m != null) purgeLegacyChannels(m);
        } catch (Throwable t) {
            AppLog.e(TAG + " purgeChannels: " + t);
        }
    }

    /**
     * v1.6.46：清理试验期建过、现已不用的通知渠道。
     * 渠道一旦建出来就会常驻在「设置 → 通知 → 通知类别」里，用户会看到一堆没用的类别。
     * 这里按 ID + 名称双保险删掉：ID 覆盖 1.6.28~1.6.45 用过的，
     * 名称兜底早期版本可能用过的其它 ID。
     */
    private static void purgeLegacyChannels(NotificationManager m) {
        try {
            for (String id : new String[]{"memory_focus", "memory_focus_quiet", "watch_probe"}) {
                if (m.getNotificationChannel(id) != null) m.deleteNotificationChannel(id);
            }
            java.util.List<NotificationChannel> all = m.getNotificationChannels();
            if (all == null) return;
            for (NotificationChannel ch : all) {
                if (ch == null || CHANNEL_ID.equals(ch.getId())) continue;
                CharSequence cs = ch.getName();
                String n = cs == null ? "" : cs.toString();
                if (n.contains("手机端静默") || n.contains("手机端隐藏") || n.contains("联调探针")) {
                    m.deleteNotificationChannel(ch.getId());
                }
            }
        } catch (Throwable t) {
            AppLog.e(TAG + " purgeLegacyChannels: " + t);
        }
    }

    /**
     * 门控：Root 模式 + 码号同步开着 + 本功能开关开着 + 有通知权限
     */
    public static boolean enabled(Context c) {
        try {
            return c != null
                    && AppPrefs.isRootMode(c)
                    && AppPrefs.memorySyncEnabled(c)
                    && AppPrefs.memoryFocusEnabled(c)
                    && IslandSender.hasPerm(c);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 码号列表变化后调用：有码号就更新焦点通知，没有就撤掉 */
    public static void sync(Context ctx) {
        if (ctx == null) return;
        final Context c = ctx.getApplicationContext();
        try {
            if (!enabled(c)) {
                cancel(c);
                return;
            }
            JSONArray list = MemoryStore.visibleList(c);
            JSONObject item = list.length() > 0 ? list.optJSONObject(0) : null;
            if (item == null || item.optString("code", "").isEmpty()) {
                cancel(c);
                return;
            }
            String fp = fingerprint(list);
            if (fp.equals(sLastFp)) return; // 内容没变：不重复更新，避免反复弹岛
            ensureChannel(c);
            // v1.6.33：内容变化时先撤再发，产生一次干净的 post 事件——
            // 运动健康镜像对「同一 ID 的内容更新」很可能直接忽略（日志已实测）。
            try {
                nm(c).cancel(NOTIFY_ID);
            } catch (Throwable ignored) {
            }
            Notification n = build(c, item, list.length());
            nm(c).notify(NOTIFY_ID, n);
            sLastFp = fp;
            // v1.6.36：notify 后立即查 isPosted 会误报「在栏✗」（系统还没落库），延迟 400ms 再自检
            final String logMsg = TAG + " 已发送 code=" + item.optString("code", "")
                    + " 共" + list.length() + "条";
            final Context fc = c;
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    () -> AppLog.i(logMsg + " 自检[" + diag(fc) + "]"), 400);
        } catch (Throwable t) {
            AppLog.e(TAG + " sync: " + t);
        }
    }

    /** 强制重发（切换模板 / 重新打开开关时用，绕过去重指纹） */
    public static void forceSync(Context c) {
        sLastFp = "";
        sync(c);
    }

    /** 撤掉焦点通知（列表清空 / 关闭开关 / 退出 Root 模式） */
    public static void cancel(Context ctx) {
        if (ctx == null) return;
        try {
            sLastFp = "";
            nm(ctx.getApplicationContext()).cancel(NOTIFY_ID);
        } catch (Throwable t) {
            AppLog.e(TAG + " cancel: " + t);
        }
    }

    // ─────────────────────────── 自检 / 引导 ───────────────────────────

    /**
     * v1.6.29：表端收不到通知时的三个前置条件自检。
     * 手表通知不是我们直连的，而是「小米运动健康」把手机通知镜像到手表：
     *  1) 运动健康里必须勾选本应用（设备 → 消息通知 → 应用列表）；
     *  2) 运动健康要有通知使用权（读取手机通知的权限）；
     *  3) 我们自己确实把通知挂在了通知栏上。
     * 任何一条不满足，表端就是「一条都没有」。
     */
    public static String diag(Context c) {
        if (c == null) return "自检不可用";
        StringBuilder sb = new StringBuilder();
        // v1.6.33：不再用固定包名判定（那样恒为 ✗，误导了三轮排查），
        // 改为枚举本机启动器应用、按真实包名匹配。
        sb.append(findFitnessPkg(c) != null ? "运动健康✓" : "运动健康✗");
        sb.append(" · 在栏").append(isPosted(c) ? "✓" : "✗");
        sb.append(" · 渠道").append(hasChannel(c) ? "✓" : "✗");
        return sb.toString();
    }

    // ───────────── 运动健康包名发现（v1.6.33）─────────────

    private static volatile String sFitnessPkg = null;
    private static volatile boolean sFitnessScanned = false;

    /**
     * 本机「运动健康」的真实包名。HyperOS 各版本包名不一致，且被系统隐藏时
     * getPackageInfo 一律失败；这里声明了 LAUNCHER 可见性，直接枚举可启动应用
     * 按关键词匹配，命中即返回并把结果写日志。
     */
    public static String findFitnessPkg(Context c) {
        if (sFitnessScanned) return sFitnessPkg;
        synchronized (MemoryFocusSender.class) {
            if (sFitnessScanned) return sFitnessPkg;
            String found = null;
            StringBuilder hits = new StringBuilder();
            try {
                Intent main = new Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_LAUNCHER);
                java.util.List<android.content.pm.ResolveInfo> ris =
                        c.getPackageManager().queryIntentActivities(main, 0);
                if (ris != null) {
                    for (android.content.pm.ResolveInfo ri : ris) {
                        if (ri == null || ri.activityInfo == null) continue;
                        String p = ri.activityInfo.packageName;
                        if (p == null) continue;
                        String l = p.toLowerCase(java.util.Locale.ROOT);
                        boolean match = l.contains("hm.health") || l.contains("wearable")
                                || l.contains("fitness") || l.contains("mi.health");
                        if (!match) continue;
                        if (hits.length() > 0) hits.append(',');
                        hits.append(p);
                        if (found == null) found = p;
                    }
                }
                AppLog.i(TAG + " 运动健康候选包=" + (hits.length() == 0 ? "无" : hits.toString()));
            } catch (Throwable t) {
                AppLog.e(TAG + " findFitnessPkg: " + t);
            }
            sFitnessPkg = found;
            sFitnessScanned = true;
            return found;
        }
    }

    /** 焦点渠道是否已建（建过说明至少发过一次，且没被用户在通知管理里删掉） */
    public static boolean hasChannel(Context c) {
        try {
            NotificationManager m = nm(c);
            if (m == null) return false;
            return m.getNotificationChannel(CHANNEL_ID) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 本条码号焦点通知当前是否真的在通知栏（没被系统丢掉/被渠道关闭） */
    public static boolean isPosted(Context c) {
        try {
            NotificationManager m = nm(c);
            if (m == null) return false;
            for (android.service.notification.StatusBarNotification sbn : m.getActiveNotifications()) {
                if (sbn != null && sbn.getId() == NOTIFY_ID) return true;
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    // ─────────────────────────── 构建 ───────────────────────────

    private static Notification build(Context c, JSONObject item, int count) throws Exception {
        String code = str(item, "code");
        String brand = str(item, "brandName");
        String scene = str(item, "sceneLabel");
        if (scene.isEmpty()) scene = str(item, "scene");
        String label = str(item, "label");
        if (label.isEmpty()) label = str(item, "title");
        String subtitle = str(item, "subtitle");
        String action = str(item, "actionText");
        String products = joinArray(item.optJSONArray("productNames"));

        String head = brand.isEmpty() ? (scene.isEmpty() ? "码号" : scene) : brand;

        StringBuilder big = new StringBuilder();
        big.append("码号 ").append(code);
        if (!head.isEmpty()) big.append("\n").append(head);
        if (!label.isEmpty()) big.append("\n").append(label);
        if (!subtitle.isEmpty()) big.append("\n").append(subtitle);
        if (!products.isEmpty()) big.append("\n").append(products);
        if (!action.isEmpty()) big.append("\n可回复「").append(action).append("」关闭");
        if (count > 1) big.append("\n另有 ").append(count - 1).append(" 个码号，见手表码号页");

        // v1.6.47：必须非常驻。运动健康 3.62.0 的 BaseNotifySyncService.handleNotificationPosted
        // 在凌晨焦点分支之前有一段过滤：sbn.isOngoing() && 非微信/QQ/其它来电 → report("ongoingNotification")
        // 后静默 return，正式版 reportFilterData 是空实现，所以表现为「手机端正常、表端什么都不显示」。
        // 实测：非常驻通知（com.android.shell tagA）全链路通到 BLE；常驻通知（本应用/Scene/MiFan）四行日志后即止。
        // 手机端上岛靠 miui.focus.param + HIGH 渠道，不依赖常驻，故这里固定非常驻。
        final boolean ongoing = false;
        final String chId = CHANNEL_ID;
        // v1.6.36：标准通知字段与 baseInfo 两槽保持一致（表侧无论读哪条路径都看到同样的 packed 内容）
        String goods = label.isEmpty() ? products : label;
        if (!products.isEmpty() && products.equals(label)) products = "";
        String store = subtitle;
        if (!store.isEmpty() && !brand.isEmpty() && store.startsWith(brand)) {
            String s = store.substring(brand.length()).trim();
            if (s.startsWith("·") || s.startsWith("-")) s = s.substring(1).trim();
            if (!s.isEmpty()) store = s;
        }
        String extraCnt = count > 1 ? ("另有 " + (count - 1) + " 个") : "";
        String[] pc = packTexts(head, goods, store, extraCnt);

        // v1.6.49：四处图标统一换成品牌 logo（手机超级岛、手机焦点卡、表端小岛、表端焦点卡），
        // 焦点通知只有一个图形槽（miui.focus.pics 的 PIC_MAIN + largeIcon），换掉它四处同时生效。
        Bitmap logo = BrandIcons.resolve(c, brand, scene);
        if (logo == null) logo = roundIcon(c);
        // v1.6.55：左侧大图用高清品类渲染图（商品专属杯图 > 品牌默认杯图 > 场景通用图），
        // 原生宽高比、不裁形；品牌 logo 只负责右上角小方槽。
        Bitmap kindIcon = BrandIcons.resolveKindHD(c, brand, scene, label + " " + products);
        if (kindIcon == null) kindIcon = logo;

        Notification.Builder b = new Notification.Builder(c, chId)
                .setSmallIcon(R.drawable.ic_arrow)
                .setContentTitle(pc[0])
                .setContentText(pc[1])
                .setContentIntent(openPi(c))
                .setOngoing(ongoing)
                .setAutoCancel(!ongoing)
                .setOnlyAlertOnce(true)
                // v1.6.38：隐藏模式改用 PUBLIC。之前用 SECRET 会让表端详情页按「隐私通知」
                // 把正文整页涂黑（只剩图标+收起/忽略）。手机端不上岛靠的是 MIN 幽灵渠道 +
                // 不带 promoted ongoing，与 visibility 无关，所以这里放开不影响手机隐藏。
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_STATUS)
                .setWhen(System.currentTimeMillis());
        try {
            b.setLargeIcon(Icon.createWithBitmap(logo));
        } catch (Throwable ignored) {
        }
        try {
            b.setStyle(new Notification.BigTextStyle().bigText(big.toString()));
        } catch (Throwable ignored) {
        }

        Notification n = b.build();
        try {
            Bundle ex = new Bundle();
            ex.putString("miui.focus.param", buildParam(c, item, count).toString());
            ex.putBundle("miui.focus.pics", buildPics(c, logo, kindIcon));
            // v1.6.48：交互按钮。星途同款做法——miui.focus.actions 是 Bundle of Notification.Action，
            // PendingIntent 走广播回本应用；点击后把该码号标记完成（与手表端「已取餐」按钮同一条链路）。
            try {
                ex.putBundle("miui.focus.actions", buildActions(c, item));
            } catch (Throwable t) {
                AppLog.e(TAG + " 构造交互按钮失败: " + t);
            }
            // v1.6.41：不再带 android.requestPromotedOngoing / shortCriticalText。
            // 用户实测：隐藏开关关闭（走 HIGH + promoted ongoing）时手表端焦点通知消失，
            // 打开（ghost、非 promoted）才上表 → 运动健康镜像会丢弃 promoted ongoing 类通知。
            // 手机端上岛靠 miui.focus.param + 渠道优先级即可，不需要 promoted ongoing。
            n.extras.putAll(ex);
        } catch (Throwable t) {
            AppLog.e(TAG + " 注入焦点参数失败（降级为普通通知）: " + t);
        }
        return n;
    }

    /**
     * param_v2 焦点 JSON（标准通道）。字段集对齐星途 train_info 模板：
     * baseInfo（文本组件2）+ picInfo（识别图形1）+ param_island（大/小岛）。
     */
    private static JSONObject buildParam(Context c, JSONObject item, int count) throws Exception {
        String code = str(item, "code");
        String brand = str(item, "brandName");
        String scene = str(item, "sceneLabel");
        if (scene.isEmpty()) scene = str(item, "scene");
        String label = str(item, "label");
        if (label.isEmpty()) label = str(item, "title");
        String subtitle = str(item, "subtitle");
        String action = str(item, "actionText");
        String products = joinArray(item.optJSONArray("productNames"));

        // v1.6.42：小爱原始数据只给「顺丰」，但 subtitle 是「顺丰速运·财富广场」——
        // 品牌全称被截断时，从 subtitle 的前缀段（到 · / - / （ 等分隔符为止）补全，
        // 例如 顺丰 → 顺丰速运、京东 → 京东物流。补全后 store 去前缀才不会留下「速运·」。
        if (!brand.isEmpty() && !subtitle.isEmpty() && subtitle.startsWith(brand)) {
            int cut = -1;
            for (String sep : new String[]{"·", "-", "（", "(", " ", "\u3000", "/"}) {
                int i = subtitle.indexOf(sep);
                if (i > 0 && (cut < 0 || i < cut)) cut = i;
            }
            if (cut > brand.length()) {
                String full = subtitle.substring(0, cut).trim();
                if (!full.isEmpty() && full.length() <= 12) brand = full;
            }
        }

        // v1.6.44：品牌为空（寄存柜 / 排队号 / 充电宝这类场景小爱不给品牌）时，用副标题当店名，
        // 否则第一行只能退回场景名（「寄存柜」），和底行类型小字一模一样、整张卡重复。
        // 「家家福自助火锅·观音桥步行街店」→ 标题=家家福自助火锅、门店=观音桥步行街店。
        if (brand.isEmpty() && !subtitle.isEmpty()) {
            int dot = subtitle.indexOf('·');
            if (dot > 0) {
                brand = subtitle.substring(0, dot).trim();
                subtitle = subtitle.substring(dot + 1).trim();
            } else {
                brand = subtitle;
                subtitle = "";
            }
        }

        String head = brand.isEmpty() ? (scene.isEmpty() ? "码号" : scene) : brand;

        // v1.6.34 去重：小爱给过来的 label 与 productNames 常常是同一个词（如「冰美式」），
        // 1.6.33 直接拼成「冰美式 · 冰美式」。这里一旦重复就只留一个，避免表端卡片被废话占位。
        if (!products.isEmpty() && products.equals(label)) products = "";
        if (!subtitle.isEmpty() && subtitle.equals(label)) subtitle = "";
        if (!subtitle.isEmpty() && subtitle.equals(products)) subtitle = "";

        // v1.6.48：把「码号类型」标签提前算出来——ticker 与底行都要用它。
        String kind = scene.isEmpty() ? "" : scene;          // 码类型：取餐码 / 取件码 …
        String hintLabel = kind;
        int slash = hintLabel.indexOf('/');
        if (slash > 0) hintLabel = hintLabel.substring(0, slash).trim();
        if (hintLabel.isEmpty()) hintLabel = label.isEmpty() ? "码号" : label;

        JSONObject param = new JSONObject();
        param.put("protocol", 3);
        param.put("business", BIZ);
        param.put("updatable", true);
        // v1.6.48：表端小岛第二行读的就是 ticker（实测「极兔速递 6-2-5779」= head + code）。
        // 按用户要求改成「取件码 6-2-5779」这种「类型 + 码号」格式，小岛里不再重复品牌名。
        param.put("ticker", clip(hintLabel + " " + code, 32));
        param.put("aodTitle", clip(code, 32));
        // v1.6.50：状态栏 ticker 图标与息屏 AOD 图标也指向品牌图（官方要求和不传则用应用图标）
        param.put("tickerPic", PIC_MAIN);
        param.put("tickerPicDark", PIC_MAIN);
        param.put("aodPic", PIC_MAIN);
        param.put("enableFloat", true);
        param.put("isShowNotification", true);
        param.put("islandFirstFloat", true);
        param.put("reopen", "reopen");
        param.put("showSmallIcon", true);
        param.put("timeout", 720);

        // 展开态：表端通知卡片实测只稳定渲染三个位置——
        // v1.6.35 排版实验：官方模板库确认 baseInfo 有 6 个文本槽，且「主要文本1/2 + 补充文本 +
        // 特殊标签」在同一行、「次要文本1/2 + 功能图标」在第二行。手表端能画几行取决于表侧模板，
        // 打车卡（3 行文字 + 底部图标行）证明表端不止两行，所以这版按「谁占哪个槽 + 用什么组件」
        // 分了 4 个可切换方案，实测挑最好看的一组做默认。
        String store = subtitle;                             // 门店：蜜雪冰城·万盛子如广场店
        // v1.6.35：门店名常常是「品牌·分店」，品牌已经在第一行，表屏窄，去掉重复前缀只留分店名
        if (!store.isEmpty() && !brand.isEmpty() && store.startsWith(brand)) {
            String s = store.substring(brand.length()).trim();
            if (s.startsWith("·") || s.startsWith("-")) s = s.substring(1).trim();
            if (!s.isEmpty()) store = s;
        }
        String goods = label.isEmpty() ? products : label;    // 品类：蜜桃四季春
        // v1.6.44：品类若本身就是「类型词」（取件码 / 排队码 / 寄存柜…，以「码」「号」「柜」结尾），
        // 它和底行的类型标签是同义重复，直接不显示。
        if (!goods.isEmpty()) {
            String g = goods.replace(" ", "");
            String k = kind.replace(" ", "");
            boolean dupKind = !k.isEmpty() && (k.contains(g) || g.contains(k));
            boolean typeWord = g.endsWith("码") || g.endsWith("号") || g.endsWith("柜");
            if (dupKind || typeWord || (!store.isEmpty() && goods.equals(store))) {
                goods = "";
            }
        }
        // v1.6.43：底行小字必须是「码号类型」（取餐码/取件码），不是品类（hintLabel 已在上面算好）。
        String extraCnt = count > 1 ? ("另有 " + (count - 1) + " 个") : "";

        // v1.6.37 修正结论（1.6.35 表端实拍推翻 1.6.36 假设）：表端通用焦点卡其实渲染三区——
        //   ① baseInfo.title（第一行大字）② baseInfo.content（第二行，可自动换行）
        //   ③ 分隔线下 hintInfo 左列：content（小字标签）+ title（大字值）。
        // 被忽略的只有：baseInfo.subTitle/subContent/extraTitle/specialTitle、hintInfo 右列
        // (subContent/subTitle)、以及 type 变体。所以码号放 hintInfo 底行、品牌/品类/门店放上面两行，
        // 就能把 5 个字段干净铺满，不再留白。
        String bc = brandColor(head);

        // v1.6.55：两行文本重排（用户实拍反馈）——
        //   第一行 = 品牌｜品类（竖线隔开），第二行 = 地址单独一栏。
        //   品类为空就只剩品牌；地址为空就把品类放第二行，避免空行。
        String titleLine;
        String addrLine;
        if (!goods.isEmpty() && !store.isEmpty()) {
            titleLine = head + "｜" + goods;
            addrLine = store;
        } else if (!goods.isEmpty()) {
            titleLine = head;
            addrLine = goods;
        } else {
            titleLine = head;
            addrLine = store;
        }
        if (!extraCnt.isEmpty()) {
            addrLine = addrLine.isEmpty() ? extraCnt : addrLine + " · " + extraCnt;
        }

        // v1.6.53：卡片版式换成票灵阁 3.0.2（dex 反编译核对）与马铃 1.2.0 同一套「图文组件」：
        //   iconTextInfo = 左侧大图（animIconInfo 取 miui.focus.pics 里的 PIC_KIND）
        //                + 右两行文本（title 品牌 / content 门店｜品类）
        //   hintInfo     = 底部一行：title 码号（大字）+ content 码号类型（胶囊）
        //                + actionInfo 圆角按钮（已取餐 / 已取件）
        //   picInfo      = type 1 + pic_app（右上角应用图标槽），type 3 会把品牌图硬塞进小方槽，很难看。
        // v1.6.54：左侧大图改用品类渲染图（奶茶杯 / 快递箱…），右上角小方槽才放品牌 logo。
        JSONObject iconText = new JSONObject();
        JSONObject animIcon = new JSONObject();
        animIcon.put("type", 0);
        animIcon.put("src", PIC_KIND);
        animIcon.put("srcDark", PIC_KIND);
        iconText.put("animIconInfo", animIcon);
        iconText.put("title", clip(titleLine, 20));
        iconText.put("content", clip(addrLine, 24));
        iconText.put("subContent", "");
        // 品牌主标题按品牌上色（蜜雪红、星巴克绿、瑞幸蓝…），无匹配走主题默认黑白。
        iconText.put("colorTitle", bc.isEmpty() ? "#000000" : bc);
        iconText.put("colorTitleDark", bc.isEmpty() ? "#FFFFFF" : bc);
        param.put("iconTextInfo", iconText);

        // v1.6.54：baseInfo 必须补回来 —— 运动健康 3.62.0 的镜像模型
        // （com.xiaomi.fitness.notify.data.FocusNotificationParamV2）只有
        // baseInfo / hintInfo / picInfo / bgInfo 四个字段，压根不认识 iconTextInfo。
        // 1.6.53 把它删了之后表端直接不投递（手机端正常），所以这里重新下发一份：
        //   · 手机端渲染优先取图文组件（iconTextInfo），这份只在表端卡片上出现；
        //   · 表端卡片读的就是 baseInfo.title（品牌）+ baseInfo.content（门店｜品类）。
        JSONObject base = new JSONObject();
        base.put("type", 2);
        base.put("title", clip(titleLine, 20));
        base.put("content", clip(addrLine, 24));
        base.put("showDivider", false);
        base.put("showContentDivider", false);
        base.put("colorTitle", bc.isEmpty() ? "#000000" : bc);
        base.put("colorTitleDark", bc.isEmpty() ? "#FFFFFF" : bc);
        param.put("baseInfo", base);

        // 底行（v1.6.53）：type 1 = 横向一行的「码号 + 类型胶囊 + 按钮」；
        // type 2 是纵向堆叠（小字在上、大字在下），就是 1.6.52 那张不好看的样子。
        JSONObject hint = new JSONObject();
        hint.put("type", 1);
        hint.put("title", clip(code, 24));                                // 大字：码号
        hint.put("content", clip(hintLabel, 10));                         // 胶囊：取餐码 / 取件码
        hint.put("showDivider", false);
        // v1.6.54：narrowFont 关掉 —— 它是「窄字体」压缩，数字会被挤瘦显得小；
        // 关掉后码号按默认字宽渲染，视觉上更饱满（表端模板没有开放字号参数）。
        hint.put("narrowFont", false);
        hint.put("colorTitle", bc);
        hint.put("colorTitleDark", bc);
        // v1.6.55：类型小字不能两种模式都设白 —— 表端卡片是白底且不渲染胶囊底色，
        // 白字直接隐形（用户实拍「取餐码」看不清）。浅色模式给深灰、深色模式给白。
        hint.put("colorContent", "#666666");
        hint.put("colorContentDark", "#FFFFFF");
        hint.put("colorContentBg", bc.isEmpty() ? "#FF6A00" : bc);
        JSONObject actInfo = new JSONObject();
        // action 必须等于 miui.focus.actions 里的 key（见 buildActions），否则按钮点了没反应。
        actInfo.put("action", ACTION_KEY);
        actInfo.put("actionTitle", doneText(kind));
        actInfo.put("actionTitleColor", "#FFFFFF");
        // v1.6.55：按钮底色跟随品牌主题色（无品牌默认橙）。
        actInfo.put("actionBgColor", bc.isEmpty() ? "#FF6A00" : bc);
        actInfo.put("actionIntentType", 1);
        hint.put("actionInfo", actInfo);
        param.put("hintInfo", hint);

        // 识别图形组件（v1.6.53）：右上角走「应用图标」槽，品牌图交给 iconTextInfo 的大图位。
        JSONObject picInfo = new JSONObject();
        picInfo.put("type", 1);
        picInfo.put("pic", "miui.focus.pic_app");
        picInfo.put("picDark", "miui.focus.pic_app");
        picInfo.put("loop", false);
        picInfo.put("autoplay", false);
        picInfo.put("number", 0);
        param.put("picInfo", picInfo);

        // 岛（大岛/小岛）
        JSONObject island = new JSONObject();
        island.put("islandProperty", 1);
        island.put("islandPriority", 2);
        island.put("dismissIsland", false);
        island.put("needCloseAnimation", true);
        island.put("expandedTime", 2500);

        // v1.6.54：拖拽分享（官方《开发指南》4.3 岛的 shareData）。用户要求码号岛也能拖出来分享。
        // pic 必须是 miui.focus.pics 里存在的 key；title/content/shareContent 三项官方标必传。
        JSONObject share = new JSONObject();
        share.put("pic", PIC_MAIN);
        share.put("title", clip(head, 16));
        share.put("content", clip(addrLine, 24));
        share.put("shareContent", clip(hintLabel + " " + code + " · " + titleLine + " " + addrLine, 60));
        island.put("shareData", share);

        // v1.6.52：大岛版式对齐马铃（SiberiaApp/Maling-Island 1.2.0）PICKUP_TEMPLATE 的 bigIslandArea：
        //   imageTextInfoLeft = 图(info.picInfo) + 文(textInfo) 合体块 → 品牌图标 + 码号类型（取餐码）
        //   textInfo          = 右侧主文本     → 只剩码号数字
        // 版式要点（照抄马铃，别自行加字段）：
        //   · 左侧 textInfo 只放 title（类型），content 留空，narrowFont=true 让窄槽不被挤换行；
        //   · 右侧 textInfo 的 frontTitle / content 都留空，只有 title = 码号；
        //   · 右侧不设 colorTitle —— 岛是深色底，品牌色里的「顺丰黑 #000000」会直接看不见，
        //     走默认（深底白字）才是全品牌通吃的做法；
        //   · showHighlightColor=false，避免系统把码号染成强调色破坏品牌观感。
        JSONObject bigArea = new JSONObject();
        JSONObject left = new JSONObject();
        left.put("type", 1);
        JSONObject leftPic = new JSONObject();
        leftPic.put("type", 1);
        // v1.6.54：大岛左侧图标也用品类图（和手机焦点卡、手表码号卡左侧保持一致）
        leftPic.put("pic", PIC_KIND);
        left.put("picInfo", leftPic);
        JSONObject leftText = new JSONObject();
        leftText.put("title", clip(hintLabel, 8));
        leftText.put("content", "");
        leftText.put("showHighlightColor", false);
        leftText.put("narrowFont", true);
        left.put("textInfo", leftText);
        bigArea.put("imageTextInfoLeft", left);

        JSONObject capsule = new JSONObject();
        capsule.put("frontTitle", "");
        capsule.put("title", clip(code, 24));
        capsule.put("content", "");
        capsule.put("showHighlightColor", false);
        capsule.put("narrowFont", true);
        bigArea.put("textInfo", capsule);
        island.put("bigIslandArea", bigArea);

        JSONObject smallArea = new JSONObject();
        JSONObject smallPic = new JSONObject();
        smallPic.put("type", 1);
        smallPic.put("pic", PIC_MAIN);
        smallArea.put("picInfo", smallPic);
        JSONObject smallText = new JSONObject();
        // v1.6.48：小岛文案按用户要求改成「类型 + 码号」（取件码 / 6-2-5779）两行，
        // 不再只塞码号、也不再靠品牌名占一行。
        smallText.put("title", clip(hintLabel, 8));
        smallText.put("content", clip(code, 16));
        smallText.put("showHighlightColor", false);
        smallText.put("narrowFont", false);
        smallArea.put("textInfo", smallText);
        island.put("smallIslandArea", smallArea);

        param.put("param_island", island);

        JSONObject root = new JSONObject();
        root.put("param_v2", param);
        // v1.6.41：实测表端详情只读旧版顶层文本组件（加顶层 hintInfo 后详情才出现蓝色码号），
        // 所以顶层再放一份 baseInfo/hintInfo 喂详情渲染路径；不放 param_island，避免干扰手机大岛。
        // v1.6.53：卡片侧 hintInfo 已改成 type 1（横向 + 胶囊 + 按钮），表端详情还是吃「小字上、
        // 大字下」的 type 2 竖排，所以这里单独键一份 type 2 的，两处互不影响。
        JSONObject rootHint = new JSONObject();
        rootHint.put("type", 2);
        rootHint.put("content", clip(hintLabel, 10));
        rootHint.put("title", clip(code, 24));
        rootHint.put("showDivider", false);
        rootHint.put("narrowFont", true);
        rootHint.put("colorTitle", bc);
        rootHint.put("colorTitleDark", bc);
        root.put("hintInfo", rootHint);
        // v1.6.44：表端详情的正文块「多行 → 左对齐，单行 → 居中」（系统日历通知实测居中）。
        // 所以顶层这份 baseInfo 换成单行「门店·品类」，卡片仍读 param_v2 里的两行版本，互不影响。
        JSONObject topBase = new JSONObject();
        topBase.put("type", 2);
        topBase.put("title", clip(titleLine, 20));
        topBase.put("content", clip(addrLine, 20));
        topBase.put("showDivider", false);
        topBase.put("showContentDivider", false);
        topBase.put("colorTitle", bc.isEmpty() ? "#000000" : bc);
        topBase.put("colorTitleDark", bc.isEmpty() ? "#FFFFFF" : bc);
        root.put("baseInfo", topBase);
        // v1.6.42：详情页现在能显示码号、但仍缺品牌/地址/类型。模板库里 hintInfo 之外还有
        // highlightInfoV3（primaryText + secondaryText + highLightText 三槽，正好对上官方菜鸟
        // 详情页那三行），只放在顶层试，不影响手机大岛与通知中心卡片。
        // v1.6.43：上一版实测它在表端详情页完全没渲染（详情只有品牌 + 码号两行），撤掉减少干扰。
        return root;
    }

    /** v1.6.42/43/45：品牌主色（品牌大标题 + 码号大字都用它）。表里没有的品牌 / 无品牌场景统一默认橙色。 */
    private static String brandColor(String brand) {
        if (brand == null || brand.isEmpty()) return "";
        String b = brand;
        // 茶饮 / 餐饮
        if (b.contains("蜜雪") || b.contains("甜啦啦")) return "#E02B2B";
        if (b.contains("瑞幸")) return "#1D4FBF";
        if (b.contains("库迪")) return "#C8102E";
        if (b.contains("星巴克")) return "#00754A";
        if (b.contains("麦当劳") || b.contains("肯德基") || b.contains("汉堡王")
                || b.contains("塔斯汀")) return "#DA291C";
        if (b.contains("华莱士")) return "#E60012";
        if (b.contains("茶百道")) return "#2F6BFF";
        if (b.contains("古茗")) return "#0F9D58";
        // 快递物流（各家 VI 主色）
        if (b.contains("韵达")) return "#FFB700";      // 黄
        if (b.contains("申通")) return "#F39800";      // 橙
        if (b.contains("圆通")) return "#6A2C91";      // 紫
        if (b.contains("中通")) return "#003DA5";      // 蓝
        if (b.contains("极兔")) return "#FF6A00";      // 橙红
        if (b.contains("德邦")) return "#003B8F";      // 深蓝
        if (b.contains("顺丰")) return "#231916";      // 黑（VI 主色，深色模式仍可读）
        if (b.contains("京东")) return "#E1251B";      // 红
        if (b.contains("菜鸟")) return "#1B62E5";      // 蓝
        if (b.contains("邮政") || b.contains("EMS")) return "#007A33";  // 绿
        // 外卖
        if (b.contains("美团")) return "#FFB000";
        if (b.contains("饿了么")) return "#0095FF";
        // v1.6.45：没收录的品牌（含排队码、寄存柜这类压根没品牌名的场景）统一默认橙色。
        return "#FF6A00";
    }

    /**
     * v1.6.49 定稿：第一行品牌；第二行「品类 ｜ 地址」（按用户要求左品类、右地址，
     * 品类缺失就只显示地址），由表端/手机端自动折行。返回 {title, content}。
     */
    private static String[] packTexts(String head, String goods, String store, String extraCnt) {
        String content;
        if (goods.isEmpty()) {
            content = store;
        } else if (store.isEmpty()) {
            content = goods;
        } else {
            content = goods + " | " + store;
        }
        if (!extraCnt.isEmpty()) content = content + "（" + extraCnt + "）";
        return new String[]{head, content};
    }

    /**
     * v1.6.48：交互按钮文字（按码号类型挑一个「完成态」动词）。
     */
    private static String doneText(String kind) {
        String k = kind == null ? "" : kind;
        if (k.contains("取餐")) return "已取餐";
        if (k.contains("取件")) return "已取件";
        if (k.contains("寄存")) return "已取出";
        if (k.contains("排队")) return "已完成";
        return "已完成";
    }

    /**
     * v1.6.48：焦点卡片交互按钮（星途同款 miui.focus.actions：
     * Bundle of Notification.Action，PendingIntent 为显式广播回本应用）。
     * 点击 → FocusActionReceiver → 与手表端「已取餐」按钮同一条完成链路。
     */
    private static Bundle buildActions(Context c, JSONObject item) {
        String code = str(item, "code");
        String scene = str(item, "sceneLabel");
        if (scene.isEmpty()) scene = str(item, "scene");
        Intent i = new Intent(c, FocusActionReceiver.class)
                .setAction(ACTION_DONE)
                // 官方《开发指南》附录：触发广播的 PendingIntent 需要 FLAG_RECEIVER_FOREGROUND
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("fp", str(item, "fp"))
                .putExtra("code", code)
                .putExtra("scene", scene)
                .putExtra("label", str(item, "label"))
                .putExtra("brandName", str(item, "brandName"))
                .putExtra("subtitle", str(item, "subtitle"));
        PendingIntent pi = PendingIntent.getBroadcast(c, NOTIFY_ID + 1, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Action act = new Notification.Action.Builder(
                // v1.6.55：Icon 传 null（马铃同款做法）—— 透明 1×1 图仍会占住图标位，
                // 按钮左边留一大块空白；null 才是纯文字按钮，文字居中。
                (Icon) null, doneText(scene), pi).build();
        Bundle acts = new Bundle();
        acts.putParcelable(ACTION_KEY, act);
        return acts;
    }

    /** 岛图标 Bundle：主图 + 兼容 key 全部指向同一张图（v1.6.49：传入品牌 logo） */
    private static Bundle buildPics(Context c, Bitmap logo, Bitmap kindIcon) {
        Bundle b = new Bundle();
        try {
            Icon icon = Icon.createWithBitmap(logo);
            b.putParcelable(PIC_MAIN, icon);
            b.putParcelable("miui.focus.pic_icon_main", icon);
            b.putParcelable("miui.focus.pic_icon_light", icon);
            b.putParcelable("miui.focus.pic_icon_light_secondary", icon);
            b.putParcelable("miui.focus.pic_icon_dark", icon);
            // v1.6.54：右上角小方槽（识别图形组件1）放「品牌 logo 圆角方片」，
            // 不再是应用自己的图标；圆角取边长 1/4（官方建议），避免品牌圆标被硬切。
            b.putParcelable("miui.focus.pic_app", Icon.createWithBitmap(brandTile(logo)));
            b.putParcelable("miui.focus.pic_ticker", icon);
            b.putParcelable("miui.focus.pic_aod", icon);
            // v1.6.54：品类渲染图（卡片与大岛左侧大图）
            b.putParcelable(PIC_KIND, Icon.createWithBitmap(kindIcon));
        } catch (Throwable t) {
            AppLog.e(TAG + " buildPics: " + t);
        }
        return b;
    }

    /** 把品牌 logo 铺进 192×192、圆角 48 的方片（官方建议圆角=边长 1/4） */
    private static Bitmap brandTile(Bitmap src) {
        Bitmap cached = sBrandTile;
        // v1.6.55：缓存按源图区分，换品牌时不能继续用上一家的方片
        if (cached != null && sBrandTileSrc == src) return cached;
        final int size = 192;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setFilterBitmap(true);
        canvas.drawRoundRect(new RectF(0f, 0f, size, size), 48f, 48f, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        if (src != null && src.getWidth() > 0 && src.getHeight() > 0) {
            float f = Math.min(size / (float) src.getWidth(), size / (float) src.getHeight());
            float w = src.getWidth() * f;
            float h = src.getHeight() * f;
            canvas.drawBitmap(src, null,
                    new RectF((size - w) / 2f, (size - h) / 2f,
                            (size + w) / 2f, (size + h) / 2f), paint);
        }
        sBrandTile = out;
        sBrandTileSrc = src;
        return out;
    }


    /** 192×192、圆角 42.24 的方形应用图标（星途同规格；超采样干净边缘） */
    private static Bitmap roundIcon(Context c) {
        Bitmap cached = sIcon;
        if (cached != null) return cached;
        final int size = 192;
        Bitmap src = null;
        try {
            Drawable d = c.getResources().getDrawable(R.mipmap.ic_launcher, c.getTheme());
            if (d instanceof BitmapDrawable) {
                src = ((BitmapDrawable) d).getBitmap();
            } else if (d != null) {
                int w = Math.max(1, d.getIntrinsicWidth());
                int h = Math.max(1, d.getIntrinsicHeight());
                Bitmap tmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas cv = new Canvas(tmp);
                d.setBounds(0, 0, w, h);
                d.draw(cv);
                src = tmp;
            }
        } catch (Throwable t) {
            AppLog.e(TAG + " load launcher icon: " + t);
        }
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setFilterBitmap(true);
        canvas.drawRoundRect(new RectF(0f, 0f, size, size), 42.24f, 42.24f, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        if (src != null && src.getWidth() > 0 && src.getHeight() > 0) {
            float f = Math.min(size / (float) src.getWidth(), size / (float) src.getHeight());
            float w = src.getWidth() * f;
            float h = src.getHeight() * f;
            canvas.drawBitmap(src, null,
                    new RectF((size - w) / 2f, (size - h) / 2f,
                            (size + w) / 2f, (size + h) / 2f), paint);
        }
        sIcon = out;
        return out;
    }

    private static PendingIntent openPi(Context c) {
        Intent i = new Intent(c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c, NOTIFY_ID, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    // ─────────────────────────── 工具 ───────────────────────────

    private static String fingerprint(JSONArray list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null) continue;
            sb.append(o.optString("fp", o.optString("code", ""))).append('#');
        }
        return sb.toString();
    }

    private static String str(JSONObject o, String key) {
        String v = o.optString(key, "");
        return v == null ? "" : v.trim();
    }

    private static String joinArray(JSONArray arr) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            String v = arr.optString(i, "");
            if (v == null || v.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(v);
        }
        return sb.toString();
    }

    private static String joinDot(String a, String b) {
        if (a == null) a = "";
        if (b == null) b = "";
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        return a + " · " + b;
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}

