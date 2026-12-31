package com.xiaomi.transitisland;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 应用配置与数据缓存（v3.5.8 新增）。
 * 统一管理：数据源（百度/高德）与双 AK、定位城市、站名坐标缓存、
 * 行程方案缓存、历史行程记录。
 * 缓存全部落 SharedPreferences("htisland_cfg")，避免重复请求 API 消耗每日配额。
 */
public final class AppPrefs {

    public static final String SRC_BAIDU = "baidu";
    public static final String SRC_AMAP = "amap";

    /** 焦点通知白名单绕过方式（v1.0）：模块解锁白名单（默认） / Shizuku 授权。 */
    public static final String BYPASS_MODULE = "module";
    public static final String BYPASS_SHIZUKU = "shizuku";

    /** v490：大岛模板（自定义通道）——详细信息模板（默认，行程全览）/ 简洁信息模板（小组件样式）/ 自定义模板。 */
    public static final String TPL_DETAIL = "detail";
    public static final String TPL_SIMPLE = "simple";
    public static final String TPL_CUSTOM = "custom";

    /** v1.1.0：行程数据源——自驱动（默认，App 内规划+GPS 判定） / 高德联动（hook 高德，无需 AK）。 */
    public static final String TRIP_SELF = "self";
    public static final String TRIP_LINKED = "amap_link";

    private static final String SP = "htisland_cfg";
    private static final String K_SOURCE = "source";
    private static final String K_GD_AK = "gd_ak";
    private static final String K_LOCATED = "located_city";
    private static final String K_HISTORY = "history_v1";
    private static final String K_BYPASS = "bypass_mode";
    private static final String K_TEMPLATE = "island_template";
    private static final String K_TRIP_SOURCE = "trip_source";
    private static final String K_MEMORY_SYNC = "memory_sync_enabled";
    private static final String K_TRAIN_SYNC = "train_sync_enabled";
    /** v1.6.28（试验）：码号焦点通知（param_v2 → 表端超级岛样式） */
    private static final String K_MEMORY_FOCUS = "memory_focus_enabled";
    /** v1.7.11：手机/手表同步与查询间隔（秒，1~5，默认 1） */
    private static final String K_WATCH_SYNC_SEC = "watch_sync_query_sec";
    /** v1.7.11：大岛/小组件乘车码按钮与小米智能卡按钮显示偏好 */
    private static final String K_QR_ALIPAY = "island_qr_alipay";
    private static final String K_QR_WECHAT = "island_qr_wechat";
    private static final String K_SMART_CARD = "island_smart_card";
    /** v1.7.13：首次安装/升级后一次性确保乘车码按钮默认开启 */
    private static final String K_QR_DEFAULTS_V2 = "island_qr_defaults_v2";

    private AppPrefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    // ── 数据源 ────────────────────────────────────────────
    public static String source(Context c) {
        String s = sp(c).getString(K_SOURCE, SRC_BAIDU);
        return SRC_AMAP.equals(s) ? SRC_AMAP : SRC_BAIDU;
    }

    public static void setSource(Context c, String src) {
        sp(c).edit().putString(K_SOURCE, src).apply();
    }

    public static boolean isAmap(Context c) {
        return SRC_AMAP.equals(source(c));
    }

    public static String sourceLabel(Context c) {
        return isAmap(c) ? "高德地图" : "百度地图";
    }

    /** 当前数据源对应的图标资源（大岛/小岛/小组件/通知用） */
    public static int sourceIcon(Context c) {
        return isAmap(c) ? R.drawable.amap_icon : R.drawable.ic_baidu_source;
    }

    // ── 上岛方式（v1.0 起为「白名单绕过方式」，模块/Shizuku 双通道） ──────
    /** 默认：模块解锁白名单（root + LSPosed，v1.6.16 起内置移除白名单） */
    public static String bypassMode(Context c) {
        String s = sp(c).getString(K_BYPASS, BYPASS_MODULE);
        return BYPASS_SHIZUKU.equals(s) ? BYPASS_SHIZUKU : BYPASS_MODULE;
    }

    public static boolean isShizukuBypass(Context c) {
        return BYPASS_SHIZUKU.equals(bypassMode(c));
    }

    // ── v1.6.16：内置焦点白名单移除开关（Root 模式生效） ──────
    /** 默认开启：模块解锁不再依赖 HyperCeiler 等外部白名单模块 */
    public static boolean unlockFocusWhitelist(Context c) {
        return sp(c).getBoolean("unlock_focus_whitelist", true);
    }

    public static void setUnlockFocusWhitelist(Context c, boolean on) {
        sp(c).edit().putBoolean("unlock_focus_whitelist", on).apply();
        syncUnlockFocusGlobal(c, on);
    }

    /**
     * hook 进程（SystemUI/XMSF）读不到本 App 的 SP：经 su 写 Settings.Global，
     * 任意进程可读；hook 在 intercept 内实时读取，切换立即生效。
     */
    public static void syncUnlockFocusGlobal(Context c, boolean on) {
        final String cmd = "settings put global "
                + com.xiaomi.transitisland.hook.FocusWhitelistHook.GLOBAL_KEY
                + " " + (on ? 1 : 0);
        new Thread(() -> {
            try {
                Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                p.waitFor();
            } catch (Throwable ignored) {
            }
        }, "hti-unlock-sync").start();
    }

    // ── v1.6.51：表端焦点通知放行（Hook 小米运动健康，Root 模式生效） ──────
    /**
     * 开启后第三方应用（含本应用）的焦点通知可在手表/手环上以焦点通知样式显示。
     * 默认开启：与内置白名单移除同属 Root 通道能力。
     */
    public static boolean unlockWatchFocus(Context c) {
        return sp(c).getBoolean("unlock_watch_focus", true);
    }

    public static void setUnlockWatchFocus(Context c, boolean on) {
        sp(c).edit().putBoolean("unlock_watch_focus", on).apply();
        syncWatchFocusGlobal(c, on);
    }

    /** 同 syncUnlockFocusGlobal：hook 运行在运动健康进程，读 Settings.Global 实时判定 */
    public static void syncWatchFocusGlobal(Context c, boolean on) {
        final String cmd = "settings put global "
                + com.xiaomi.transitisland.hook.FocusWhitelistHook.GLOBAL_KEY_WATCH
                + " " + (on ? 1 : 0);
        new Thread(() -> {
            try {
                Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                p.waitFor();
            } catch (Throwable ignored) {
            }
        }, "hti-watch-focus-sync").start();
    }

    // ── 超级小爱码号同步（仅 Root 模式开放，默认开启） ──────
    public static boolean memorySyncEnabled(Context c) {
        return sp(c).getBoolean(K_MEMORY_SYNC, true);
    }

    public static void setMemorySyncEnabled(Context c, boolean on) {
        sp(c).edit().putBoolean(K_MEMORY_SYNC, on).apply();
    }

    // ── 智能助理高铁行程同步（仅 Root 模式开放，默认开启） ──────
    public static boolean trainSyncEnabled(Context c) {
        return sp(c).getBoolean(K_TRAIN_SYNC, true);
    }

    public static void setTrainSyncEnabled(Context c, boolean on) {
        sp(c).edit().putBoolean(K_TRAIN_SYNC, on).apply();
    }

    // ── v1.6.28（试验）：码号焦点通知（表端超级岛样式） ──────
    /**
     * 码号额外发一条手机端 param_v2 焦点通知，由互联转发到手表，
     * 验证手表端能否按超级岛（焦点通知）样式渲染。
     * 与「同步超级小爱码号」开关独立：关掉不影响手表码号页原有推送。
     */
    public static boolean memoryFocusEnabled(Context c) {
        return sp(c).getBoolean(K_MEMORY_FOCUS, true);
    }

    public static void setMemoryFocusEnabled(Context c, boolean on) {
        sp(c).edit().putBoolean(K_MEMORY_FOCUS, on).apply();
    }

    // ── 大岛模板（v490） ────────────────────────────────
    public static String islandTemplate(Context c) {
        String s = sp(c).getString(K_TEMPLATE, TPL_DETAIL);
        // v1.7.12：取消独立“自定义模板”，历史保存的 custom 回落到详细信息模板；
        // 乘车码/智能卡显示偏好同时作用于详细与简洁两种模板。
        if (TPL_SIMPLE.equals(s)) return TPL_SIMPLE;
        return TPL_DETAIL;
    }

    public static void setIslandTemplate(Context c, String tpl) {
        if (!TPL_SIMPLE.equals(tpl)) tpl = TPL_DETAIL;
        sp(c).edit().putString(K_TEMPLATE, tpl).apply();
    }

    public static boolean isSimpleTemplate(Context c) {
        return TPL_SIMPLE.equals(islandTemplate(c));
    }

    public static boolean isCustomTemplate(Context c) {
        return false;
    }

    // ── v1.7.11：同步/查询间隔与乘车码按钮显示偏好 ────────────────
    public static int watchSyncSec(Context c) {
        int v;
        try {
            v = sp(c).getInt(K_WATCH_SYNC_SEC, 1);
        } catch (Throwable t) {
            v = 1;
        }
        if (v < 1) v = 1;
        if (v > 5) v = 5;
        return v;
    }

    public static void setWatchSyncSec(Context c, int sec) {
        if (sec < 1) sec = 1;
        if (sec > 5) sec = 5;
        sp(c).edit().putInt(K_WATCH_SYNC_SEC, sec).apply();
    }

    /**
     * v1.7.13：首次安装或从旧版升级后，默认同时显示支付宝/微信乘车码按钮。
     * 只执行一次，之后用户手动关闭不会再次被重置。
     */
    public static void ensureQrDefaultsOnFirstRun(Context c) {
        SharedPreferences s = sp(c);
        if (s.getBoolean(K_QR_DEFAULTS_V2, false)) return;
        s.edit()
                .putBoolean(K_QR_ALIPAY, true)
                .putBoolean(K_QR_WECHAT, true)
                .putBoolean(K_QR_DEFAULTS_V2, true)
                .apply();
    }

    public static boolean alipayQrPref(Context c) {
        return sp(c).getBoolean(K_QR_ALIPAY, true);
    }

    public static boolean wechatQrPref(Context c) {
        return sp(c).getBoolean(K_QR_WECHAT, true);
    }

    public static boolean showAlipayQr(Context c) {
        // v1.7.12：详细/简洁模板统一按用户勾选显示
        return alipayQrPref(c);
    }

    public static boolean showWechatQr(Context c) {
        return wechatQrPref(c);
    }

    public static void setShowAlipayQr(Context c, boolean on) {
        sp(c).edit().putBoolean(K_QR_ALIPAY, on).apply();
    }

    public static void setShowWechatQr(Context c, boolean on) {
        sp(c).edit().putBoolean(K_QR_WECHAT, on).apply();
    }

    public static boolean showSmartCardButton(Context c) {
        return sp(c).getBoolean(K_SMART_CARD, false);
    }

    public static void setShowSmartCardButton(Context c, boolean on) {
        sp(c).edit().putBoolean(K_SMART_CARD, on).apply();
    }

    // ── 行程数据源（v1.1.0：自驱动 / 高德联动） ─────────────────
    /** v1.6.0：首次安装默认 Root 模式（地图联动）；用户手动切过则以存储值为准。
     *  v1.1.0 原默认是自驱动（TRIP_SELF），对 Root 用户每次都要手动切一次。 */
    public static String tripSource(Context c) {
        String s = sp(c).getString(K_TRIP_SOURCE, TRIP_LINKED);
        return TRIP_SELF.equals(s) ? TRIP_SELF : TRIP_LINKED;
    }

    public static boolean isLinkedMode(Context c) {
        return TRIP_LINKED.equals(tripSource(c));
    }

    /**
     * v1.5.0：运行模式 = Root 模式（地图联动）/ 免 Root 模式（本机自驱）。
     * 两者功能互斥：Root 模式依赖 LSPosed 联动高德/百度，免 Root 模式只用
     * App 内规划 + GPS + Shizuku 白名单绕过。UI 与功能都按此开关二选一。
     */
    public static boolean isRootMode(Context c) {
        return isLinkedMode(c);
    }

    /**
     * 切换运行模式，并同步互斥的上岛通道：
     *  - Root 模式 → 模块解锁白名单（root + HyperCeiler）
     *  - 免 Root 模式 → Shizuku 授权（无 root 环境）
     */
    public static void setRootMode(Context c, boolean root) {
        sp(c).edit()
                .putString(K_TRIP_SOURCE, root ? TRIP_LINKED : TRIP_SELF)
                .putString(K_BYPASS, root ? BYPASS_MODULE : BYPASS_SHIZUKU)
                .apply();
    }

    

    // ── 行程来源包（v1.6.72：进程重启后仍能结束正确的地图 App） ─────────
    private static final String K_TRIP_ORIGIN = "trip_origin_pkg";

    /** 最近一次行程快照来自哪个地图包名（空 = 未知） */
    public static String tripOriginPkg(Context c) {
        String s = sp(c).getString(K_TRIP_ORIGIN, "");
        return s == null ? "" : s;
    }

    public static void setTripOriginPkg(Context c, String pkg) {
        sp(c).edit().putString(K_TRIP_ORIGIN, pkg == null ? "" : pkg).apply();
    }

    public static void clearTripOriginPkg(Context c) {
        sp(c).edit().remove(K_TRIP_ORIGIN).apply();
    }

    // ── 测试线路自动演示间隔（v1.5.0） ─────────────────────
    private static final String K_DEMO_SEC = "demo_sec";
    /** 自动演示间隔秒数，默认 5 秒，限定 1~120 秒（防止 0 定时器风暴/超长无反馈） */
    public static int demoIntervalSec(Context c) {
        int v;
        try {
            v = sp(c).getInt(K_DEMO_SEC, 5);
        } catch (Throwable t) {
            v = 5;
        }
        if (v < 1) v = 1;
        if (v > 120) v = 120;
        return v;
    }

    public static void setDemoIntervalSec(Context c, int sec) {
        if (sec < 1) sec = 1;
        if (sec > 120) sec = 120;
        sp(c).edit().putInt(K_DEMO_SEC, sec).apply();
    }

    // ── 高德 AK ───────────────────────────────────────────
    public static String amapAk(Context c) {
        String s = sp(c).getString(K_GD_AK, "");
        return s == null ? "" : s.trim();
    }

    public static void setAmapAk(Context c, String ak) {
        sp(c).edit().putString(K_GD_AK, ak == null ? "" : ak.trim()).apply();
    }

    // ── 定位识别的城市（区别于手动选择） ─────────────────────
    public static String locatedCity(Context c) {
        return sp(c).getString(K_LOCATED, "");
    }

    public static void setLocatedCity(Context c, String cityId) {
        sp(c).edit().putString(K_LOCATED, cityId == null ? "" : cityId).apply();
    }

    // ── 站名坐标缓存（按数据源分 key，坐标系不同不混用） ──────
    // v3.5.9：key 升级 v2——高德站名解析由 geocode 改为 POI 搜索优先，
    // 旧缓存里可能存着 geocode 错解的坐标，必须让它们自然失效。
    private static String coordKey(String src, String cityId, String name) {
        // v539：v4->v5——清除历史错误地理编码写入的脏坐标（如百度"两路口"被编码到30km外），
        // 配合百度 place 城市限定，重新编码得到正确坐标
        return "coord_v5_" + src + "_" + cityId + "_" + (name == null ? "" : name);
    }

    public static double[] coord(Context c, String cityId, String name) {
        return coordBySource(c, source(c), cityId, name);
    }

    /** 指定数据源的坐标缓存（历史按源查询用） */
    public static double[] coordBySource(Context c, String src, String cityId, String name) {
        try {
            String s = sp(c).getString(coordKey(src, cityId, name), "");
            if (s.isEmpty()) return null;
            String[] p = s.split(",");
            if (p.length < 2) return null;
            return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1])};
        } catch (Throwable t) {
            return null;
        }
    }

    public static void putCoordBySource(Context c, String src, String cityId, String name,
                                        double lng, double lat) {
        try {
            sp(c).edit().putString(coordKey(src, cityId, name),
                    String.format(java.util.Locale.US, "%.6f,%.6f", lng, lat)).apply();
        } catch (Throwable ignored) {
        }
    }

    // ── 行程方案缓存（源|城市|起点|终点 → 方案 JSON） ─────────
    public static String planKey(String source, String cityId, String start, String end) {
        return "v5_" + source + "|" + cityId + "|" + (start == null ? "" : start)
                + "|" + (end == null ? "" : end); // v540：清旧方案缓存（高德补 polyline 轨迹）
    }

    public static List<RoutePlan> cachedPlans(Context c, String key) {
        try {
            String s = sp(c).getString("plans_" + key, "");
            if (s.isEmpty()) return null;
            List<RoutePlan> out = new ArrayList<>();
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                RoutePlan p = RoutePlan.fromJson(arr.optJSONObject(i));
                if (p != null) out.add(p);
            }
            return out.isEmpty() ? null : out;
        } catch (Throwable t) {
            return null;
        }
    }

    public static void putPlans(Context c, String key, List<RoutePlan> plans) {
        try {
            JSONArray arr = new JSONArray();
            for (RoutePlan p : plans) {
                JSONObject o = RoutePlan.toJson(p);
                if (o != null) arr.put(o);
            }
            sp(c).edit().putString("plans_" + key, arr.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    // ── 历史行程（最近 10 条） ─────────────────────────────
    public static class HistoryEntry {
        public String source;
        public String cityId;
        public String start;
        public String end;
        public long ts;
    }

    public static List<HistoryEntry> history(Context c) {
        List<HistoryEntry> out = new ArrayList<>();
        try {
            String s = sp(c).getString(K_HISTORY, "");
            if (s.isEmpty()) return out;
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                HistoryEntry e = new HistoryEntry();
                e.source = o.optString("s", SRC_BAIDU);
                e.cityId = o.optString("c", CityPalette.currentCityId);
                e.start = o.optString("a", "");
                e.end = o.optString("b", "");
                e.ts = o.optLong("t", 0);
                if (!e.start.isEmpty() && !e.end.isEmpty()) out.add(e);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** 清空全部历史行程记录（主页面"清空历史"按钮） */
    public static void clearHistory(Context c) {
        try {
            sp(c).edit().remove(K_HISTORY).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 新增/置顶历史；同 源+城市+起点+终点 去重置顶 */
    public static void addHistory(Context c, String source, String cityId,
                                  String start, String end) {
        try {
            List<HistoryEntry> list = history(c);
            list.removeIf(e -> e.source.equals(source)
                    && e.cityId.equals(cityId)
                    && e.start.equals(start) && e.end.equals(end));
            HistoryEntry e = new HistoryEntry();
            e.source = source;
            e.cityId = cityId;
            e.start = start;
            e.end = end;
            e.ts = System.currentTimeMillis();
            list.add(0, e);
            while (list.size() > 10) list.remove(list.size() - 1);
            JSONArray arr = new JSONArray();
            for (HistoryEntry h : list) {
                JSONObject o = new JSONObject();
                o.put("s", h.source);
                o.put("c", h.cityId);
                o.put("a", h.start);
                o.put("b", h.end);
                o.put("t", h.ts);
                arr.put(o);
            }
            sp(c).edit().putString(K_HISTORY, arr.toString()).apply();
        } catch (Throwable ignored) {
        }
    }
}
