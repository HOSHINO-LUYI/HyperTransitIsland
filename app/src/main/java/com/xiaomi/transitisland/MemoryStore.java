package com.xiaomi.transitisland;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * v1.6.22：小爱码号「多卡片」存储。
 *
 * 旧实现只保留最新一条快照（memory_state/json），手表端只能显示一个码号。
 * 现在改为有序列表（新 → 旧），并额外维护一份「手表侧已删除」指纹集合：
 *
 *  - add()            新增/更新一条码号快照（按业务指纹去重），最新排最前
 *  - removeByFp()     码号被取消（小爱撤岛 / 手表点「已取餐」等）时移除
 *  - hide()           手表端点「删除」→ 只在手表侧隐藏，手机端岛卡不受影响
 *  - visibleList()    下发给手表的列表（已剔除隐藏项）
 *  - clear()          关闭同步开关 / 切免 Root 时清空
 *
 * 列表与隐藏集合都落 SharedPreferences，进程被杀后手表端再连上来仍能拿到完整列表。
 */
public final class MemoryStore {

    private static final String PREFS = "memory_state";
    /** v1.6.22：列表（新 → 旧）；旧版单条键 json 仍保留用于兼容读取 */
    private static final String KEY_LIST = "list";
    private static final String KEY_HIDDEN = "hidden";
    private static final String KEY_LEGACY = "json";
    private static final int MAX_ITEMS = 12;

    private static final Object LOCK = new Object();

    private MemoryStore() {
    }

    // ─────────────────────────── 读 ───────────────────────────

    /** 全部码号（新 → 旧，含手表侧已隐藏项） */
    public static JSONArray all(Context ctx) {
        synchronized (LOCK) {
            try {
                SharedPreferences sp = prefs(ctx);
                if (sp == null) return new JSONArray();
                String raw = sp.getString(KEY_LIST, null);
                if (raw != null && !raw.isEmpty()) {
                    return new JSONArray(raw);
                }
                // 兼容旧版单条快照
                String legacy = sp.getString(KEY_LEGACY, null);
                if (legacy != null && !legacy.isEmpty()) {
                    JSONArray arr = new JSONArray();
                    JSONObject o = new JSONObject(legacy);
                    if (!o.optString("code", "").isEmpty()) {
                        arr.put(withFp(o));
                    }
                    return arr;
                }
            } catch (Throwable t) {
                AppLog.e("MemoryStore.all: " + t);
            }
            return new JSONArray();
        }
    }

    /** 下发给手表的列表（新 → 旧，已剔除手表侧删除项） */
    public static JSONArray visibleList(Context ctx) {
        JSONArray all = all(ctx);
        Set<String> hidden = hidden(ctx);
        JSONArray out = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            JSONObject o = all.optJSONObject(i);
            if (o == null) continue;
            String fp = o.optString("fp", "");
            if (!fp.isEmpty() && hidden.contains(fp)) continue;
            if (o.optString("code", "").isEmpty()) continue;
            out.put(o);
        }
        return out;
    }

    

    /** 兼容旧版手表端（1.7.7 及更早）：最新一条可见码号（无则 null） */
    public static JSONObject newestVisible(Context ctx) {
        try {
            JSONArray list = visibleList(ctx);
            return list.length() > 0 ? list.optJSONObject(0) : null;
        } catch (Throwable t) {
            AppLog.e("MemoryStore.newestVisible: " + t);
            return null;
        }
    }

    public static Set<String> hidden(Context ctx) {
        Set<String> out = new LinkedHashSet<>();
        try {
            SharedPreferences sp = prefs(ctx);
            if (sp == null) return out;
            String raw = sp.getString(KEY_HIDDEN, null);
            if (raw == null || raw.isEmpty()) return out;
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "");
                if (!v.isEmpty()) out.add(v);
            }
        } catch (Throwable t) {
            AppLog.e("MemoryStore.hidden: " + t);
        }
        return out;
    }

    // ─────────────────────────── 写 ───────────────────────────

    /**
     * 新增/更新一条码号快照。相同业务指纹视为同一条（只更新时间与顺序）。
     *
     * @return 该条的指纹；失败返回空串
     */
    public static String add(Context ctx, String json) {
        synchronized (LOCK) {
            try {
                if (ctx == null || json == null || json.trim().isEmpty()) return "";
                JSONObject item = withFp(new JSONObject(json));
                String fp = item.optString("fp", "");
                if (item.optString("code", "").isEmpty() || fp.isEmpty()) return "";

                JSONArray old = all(ctx);
                JSONArray next = new JSONArray();
                next.put(item);
                for (int i = 0; i < old.length(); i++) {
                    JSONObject o = old.optJSONObject(i);
                    if (o == null) continue;
                    if (fp.equals(o.optString("fp", ""))) continue; // 去重
                    if (next.length() >= MAX_ITEMS) break;
                    next.put(o);
                }
                // 新码号重新出现时解除旧的手表侧隐藏（用户重新发起取餐等）
                Set<String> hidden = hidden(ctx);
                if (hidden.remove(fp)) {
                    writeHidden(ctx, hidden);
                }
                writeList(ctx, next);
                return fp;
            } catch (Throwable t) {
                AppLog.e("MemoryStore.add: " + t);
                return "";
            }
        }
    }

    /** 按指纹移除（码号被取消 / 手表点动作按钮关闭） */
    public static boolean removeByFp(Context ctx, String fp) {
        synchronized (LOCK) {
            try {
                if (fp == null || fp.isEmpty()) return false;
                JSONArray old = all(ctx);
                JSONArray next = new JSONArray();
                boolean hit = false;
                for (int i = 0; i < old.length(); i++) {
                    JSONObject o = old.optJSONObject(i);
                    if (o == null) continue;
                    if (fp.equals(o.optString("fp", ""))) {
                        hit = true;
                        continue;
                    }
                    next.put(o);
                }
                if (hit) writeList(ctx, next);
                return hit;
            } catch (Throwable t) {
                AppLog.e("MemoryStore.removeByFp: " + t);
                return false;
            }
        }
    }

    /** 按码号 + 场景移除（指纹对不上时的兜底匹配） */
    public static boolean removeByCode(Context ctx, String code, String scene) {
        synchronized (LOCK) {
            try {
                if (code == null || code.isEmpty()) return false;
                JSONArray old = all(ctx);
                JSONArray next = new JSONArray();
                boolean hit = false;
                for (int i = 0; i < old.length(); i++) {
                    JSONObject o = old.optJSONObject(i);
                    if (o == null) continue;
                    boolean same = code.equals(o.optString("code", ""))
                            && (scene == null || scene.isEmpty()
                            || scene.equals(o.optString("scene", "")));
                    if (same && !hit) {
                        hit = true;
                        continue;
                    }
                    next.put(o);
                }
                if (hit) writeList(ctx, next);
                return hit;
            } catch (Throwable t) {
                AppLog.e("MemoryStore.removeByCode: " + t);
                return false;
            }
        }
    }

    /**
     * v1.6.57：手表 / 焦点通知「完成」动作的统一删除匹配，返回被删条目（未命中返回 null）。
     *
     * 旧链路只做 fp 精确匹配 + code/scene 精确匹配，任一环节口径不一致就删不掉：
     *  - 撤卡回传快照可能由通知重新解析，actionText / productNames 等字段与入库时不同 → fp 变；
     *  - 手机焦点通知按钮回传的是中文 sceneLabel（「取餐码」），库里存的是英文 scene（pickup_food）。
     *
     * 匹配优先级（code 始终是强锚点，避免跨码误删）：
     *  1) fp 精确；
     *  2) code 相同且场景同族（中英文归一，一方未给场景时不阻拦）；
     *  3) code 相同且品牌 / 副标题 / 文案任一实质命中；
     *  4) 请求只给了 code（旧手表 / 旧按钮）→ 删除该 code 的第一条。
     */
    public static JSONObject removeByMatch(Context ctx, String fp, String code, String scene,
                                           String label, String brandName, String subtitle) {
        synchronized (LOCK) {
            try {
                JSONArray old = all(ctx);
                int hit = -1;
                String by = "";

                // 1) fp 精确
                if (fp != null && !fp.isEmpty()) {
                    for (int i = 0; i < old.length(); i++) {
                        JSONObject o = old.optJSONObject(i);
                        if (o != null && fp.equals(o.optString("fp", ""))) {
                            hit = i;
                            by = "fp";
                            break;
                        }
                    }
                }

                // 2)~4) 以 code 为锚点
                if (hit < 0 && code != null && !code.isEmpty()) {
                    int codeScene = -1;
                    int codeAux = -1;
                    int codeFirst = -1;
                    for (int i = 0; i < old.length(); i++) {
                        JSONObject o = old.optJSONObject(i);
                        if (o == null || !code.equals(o.optString("code", ""))) continue;
                        if (codeFirst < 0) codeFirst = i;
                        if (codeScene < 0 && sceneMatches(scene, o)) {
                            codeScene = i;
                        }
                        if (codeAux < 0 && auxMatches(label, brandName, subtitle, o)) {
                            codeAux = i;
                        }
                    }
                    if (codeScene >= 0) {
                        hit = codeScene;
                        by = "code+scene";
                    } else if (codeAux >= 0) {
                        hit = codeAux;
                        by = "code+aux";
                    } else if (isBlank(scene) && isBlank(label) && isBlank(brandName)
                            && isBlank(subtitle) && codeFirst >= 0) {
                        hit = codeFirst;
                        by = "code";
                    }
                }

                if (hit < 0) return null;

                JSONArray next = new JSONArray();
                JSONObject removed = null;
                for (int i = 0; i < old.length(); i++) {
                    if (i == hit) {
                        removed = old.optJSONObject(i);
                        continue;
                    }
                    next.put(old.optJSONObject(i));
                }
                writeList(ctx, next);
                AppLog.i("MemoryStore.removeByMatch 命中(" + by + ") code=" + code
                        + " 剩余=" + next.length());
                return removed;
            } catch (Throwable t) {
                AppLog.e("MemoryStore.removeByMatch: " + t);
                return null;
            }
        }
    }

    /** 请求场景（英文枚举或中文标签）是否与库内条目的 scene / sceneLabel 同族。 */
    private static boolean sceneMatches(String reqScene, JSONObject item) {
        if (isBlank(reqScene)) return true; // 请求未带场景：不阻拦 code 匹配
        String g = sceneGroup(reqScene);
        String[] candidates = {
                item.optString("scene", ""),
                item.optString("sceneLabel", "")
        };
        for (String c : candidates) {
            if (isBlank(c)) continue;
            if (reqScene.trim().equalsIgnoreCase(c.trim())) return true;
            String cg = sceneGroup(c);
            if (g != null && !g.isEmpty() && g.equals(cg)) return true;
        }
        return false;
    }

    /** 码号场景归一到同族 key；未知值返回小写原文（不会把两个未知场景误并）。 */
    private static String sceneGroup(String s) {
        if (s == null) return "";
        String x = s.toLowerCase(Locale.ROOT).trim();
        if (x.contains("drink") || x.contains("food") || x.contains("meal")
                || x.contains("餐") || x.contains("饮") || x.contains("咖啡") || x.contains("奶茶")) {
            return "food";
        }
        if (x.contains("queue") || x.contains("排队")) return "queue";
        if (x.contains("deliver") || x.contains("express") || x.contains("takeout")
                || x.contains("外卖") || x.contains("配送") || x.contains("快递")) {
            return "delivery";
        }
        if (x.contains("locker") || x.contains("寄存")) return "locker";
        if (x.contains("calendar") || x.contains("train") || x.contains("trip")
                || x.contains("高铁") || x.contains("火车") || x.contains("行程")) {
            return "trip";
        }
        return x;
    }

    /** 品牌 / 副标题 / 文案任一与库内条目实质一致（短于 2 字符的通用词不参与）。 */
    private static boolean auxMatches(String label, String brand, String subtitle, JSONObject o) {
        return textMatches(brand, o.optString("brandName", ""))
                || textMatches(subtitle, o.optString("subtitle", ""))
                || textMatches(label, o.optString("label", ""))
                || textMatches(label, o.optString("title", ""));
    }

    private static boolean textMatches(String req, String cur) {
        if (isBlank(req) || isBlank(cur)) return false;
        String a = req.trim();
        String b = cur.trim();
        if (a.length() < 2 || b.length() < 2) return false;
        return b.equals(a) || b.contains(a) || a.contains(b);
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    /** 手表侧删除：只在手表端隐藏，手机端岛卡不受影响 */
    public static void hide(Context ctx, String fp) {
        synchronized (LOCK) {
            try {
                if (fp == null || fp.isEmpty()) return;
                Set<String> hidden = hidden(ctx);
                if (hidden.add(fp)) writeHidden(ctx, hidden);
            } catch (Throwable t) {
                AppLog.e("MemoryStore.hide: " + t);
            }
        }
    }

    /** 清空列表（关闭同步开关 / 切免 Root / 小爱整体撤岛且无法定位具体卡片） */
    public static void clear(Context ctx) {
        synchronized (LOCK) {
            try {
                SharedPreferences sp = prefs(ctx);
                if (sp == null) return;
                sp.edit().remove(KEY_LIST).remove(KEY_LEGACY).apply();
            } catch (Throwable t) {
                AppLog.e("MemoryStore.clear: " + t);
            }
        }
    }

    /** 清空手表侧隐藏集合（重新打开同步开关时调用，避免历史隐藏项永久不可见） */
    public static void clearHidden(Context ctx) {
        synchronized (LOCK) {
            try {
                SharedPreferences sp = prefs(ctx);
                if (sp == null) return;
                sp.edit().remove(KEY_HIDDEN).apply();
            } catch (Throwable t) {
                AppLog.e("MemoryStore.clearHidden: " + t);
            }
        }
    }

    // ─────────────────────────── 工具 ───────────────────────────

    /** 业务指纹：与 MemorySceneAdapter / Hook 侧口径一致 */
    public static String fingerprint(JSONObject root) {
        if (root == null) return "";
        return root.optString("scene", "") + "|"
                + root.optString("code", "") + "|"
                + root.optString("label", root.optString("title", "")) + "|"
                + root.optString("subtitle", "") + "|"
                + root.optString("brandName", "") + "|"
                + joinArray(root.optJSONArray("productNames")) + "|"
                + root.optString("actionText", "");
    }

    /** 给快照补 fp / capturedAt 字段后返回（不改动入参语义） */
    private static JSONObject withFp(JSONObject src) throws Exception {
        JSONObject o = new JSONObject(src.toString());
        o.put("fp", fingerprint(o));
        if (o.optLong("capturedAt", 0L) <= 0L) {
            o.put("capturedAt", System.currentTimeMillis());
        }
        return o;
    }

    private static void writeList(Context ctx, JSONArray arr) {
        try {
            SharedPreferences sp = prefs(ctx);
            if (sp == null) return;
            sp.edit().putString(KEY_LIST, arr.toString()).remove(KEY_LEGACY).apply();
        } catch (Throwable t) {
            AppLog.e("MemoryStore.writeList: " + t);
        }
    }

    private static void writeHidden(Context ctx, Set<String> hidden) {
        try {
            SharedPreferences sp = prefs(ctx);
            if (sp == null) return;
            JSONArray arr = new JSONArray();
            for (String s : hidden) arr.put(s);
            sp.edit().putString(KEY_HIDDEN, arr.toString()).apply();
        } catch (Throwable t) {
            AppLog.e("MemoryStore.writeHidden: " + t);
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        if (ctx == null) return null;
        return ctx.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String joinArray(JSONArray arr) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            String v = arr.optString(i, "");
            if (v.isEmpty()) continue;
            if (sb.length() > 0) sb.append(",");
            sb.append(v);
        }
        return sb.toString();
    }

    /** 便于日志：把列表压成一行 */
    public static String debugLine(Context ctx) {
        try {
            JSONArray arr = visibleList(ctx);
            List<String> parts = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                parts.add(o.optString("sceneLabel", o.optString("scene", "")) + ":" + o.optString("code", ""));
            }
            return parts.toString();
        } catch (Throwable t) {
            return "";
        }
    }
}
