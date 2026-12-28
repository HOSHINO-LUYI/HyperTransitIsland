package com.xiaomi.transitisland;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 小爱码号上岛取证适配器。
 *
 * 首版只做字段落日志：不写 memory_state、不触发行程上岛、不推送手表。
 * 后续联调确认字段后，再在这里持久化并接入 WatchBridge。
 */
public final class MemorySceneAdapter {

    /** 双 Hook 锚点会在 1–3ms 内重复上报，按业务指纹在 1.5s 窗口内去重。 */
    private static final long DUP_WINDOW_MS = 1500;
    private static final Object DUP_LOCK = new Object();
    private static volatile String lastFingerprint = "";
    private static volatile long lastFingerprintAt = 0L;

    private MemorySceneAdapter() {
    }

    static void onMemory(Context ctx, String json) {
        try {
            if (json == null || json.trim().isEmpty()) return;
            JSONObject root = new JSONObject(json);
            if (isDuplicate(root)) return;

            String sceneLabel = root.optString("sceneLabel", "");
            String code = root.optString("code", "");
            String label = root.optString("label", root.optString("title", ""));
            String brand = root.optString("brandName", "");
            String subtitle = root.optString("subtitle", "");
            String products = joinArray(root.optJSONArray("productNames"));
            String actionText = root.optString("actionText", "");
            String actions = joinActions(root.optJSONArray("actions"));
            String action = actionText.isEmpty() ? actions : actionText;

            StringBuilder sb = new StringBuilder("小爱码号上岛 [")
                    .append(sceneLabel).append(":").append(root.optString("scene", ""))
                    .append("] ").append(code);
            appendPart(sb, "品牌", brand);
            appendPart(sb, "文案", label);
            appendPart(sb, "副标题", subtitle);
            appendPart(sb, "商品", products);
            appendPart(sb, "动作", action);

            AppLog.tag("小爱", sb.toString());
            AppLog.tagRaw("小爱", json);

            // v1.6.22：多卡片列表（新 → 旧）由 MemoryStore 统一维护
            com.xiaomi.transitisland.MemoryStore.add(ctx, json);
            AppLog.i("MemoryScene: 列表=" + com.xiaomi.transitisland.MemoryStore.debugLine(ctx));

            if (com.xiaomi.transitisland.watch.WatchBridge.shouldPushMemory()) {
                com.xiaomi.transitisland.watch.WatchBridge.notifyMemory(json);
            }
        } catch (Throwable t) {
            AppLog.e("MemorySceneAdapter: " + t);
        }
    }

    static void onMemoryClear(Context ctx, String id, String snapshot) {
        try {
            JSONObject root = new JSONObject();
            root.put("type", "memory_clear");
            root.put("id", id);
            String matched = "";
            String code = "";
            String scene = "";
            if (snapshot != null && !snapshot.isEmpty()) {
                JSONObject matchedJson = new JSONObject(snapshot);
                code = matchedJson.optString("code", "");
                scene = matchedJson.optString("scene", "");
                String fp = com.xiaomi.transitisland.MemoryStore.fingerprint(matchedJson);
                // v1.6.57：撤卡快照由通知重新解析，fp 可能与入库时不一致；
                // fp 失败时按 code+场景（中英文归一）/品牌/副标题兜底删除，避免焦点通知残留。
                JSONObject removed = com.xiaomi.transitisland.MemoryStore.removeByMatch(
                        ctx, fp, code, scene,
                        matchedJson.optString("label", matchedJson.optString("title", "")),
                        matchedJson.optString("brandName", ""),
                        matchedJson.optString("subtitle", ""));
                AppLog.i("MemoryScene: 撤卡删除 code=" + code + " hit=" + (removed != null));
                matched = formatMatched(matchedJson);
            } else if (id != null && id.startsWith("notification:")) {
                // 通知被取消但拿不到快照：无法定位具体卡片，保留列表避免误删其它码号
                AppLog.w("MemoryScene: 取消帧无快照，保留列表 id=" + id);
            } else {
                // 小爱整体撤岛（memory:xxx 等）→ 清空
                com.xiaomi.transitisland.MemoryStore.clear(ctx);
            }
            if (!matched.isEmpty()) {
                root.put("matched", matched);
                AppLog.tag("小爱", "小爱码号上岛取消 id=" + id + " | " + matched);
            } else {
                AppLog.tag("小爱", "小爱码号上岛取消 id=" + id);
            }
            AppLog.tagRaw("小爱", root.toString());
            com.xiaomi.transitisland.watch.WatchBridge.notifyMemoryClear(id, snapshot, code, scene);
        } catch (Throwable t) {
            AppLog.e("MemorySceneAdapter clear: " + t);
        }
    }

    private static boolean isDuplicate(JSONObject root) {
        String fp = fingerprint(root);
        long now = System.currentTimeMillis();
        synchronized (DUP_LOCK) {
            if (fp.equals(lastFingerprint) && now - lastFingerprintAt < DUP_WINDOW_MS) {
                return true;
            }
            lastFingerprint = fp;
            lastFingerprintAt = now;
            return false;
        }
    }

    private static String fingerprint(JSONObject root) {
        return root.optString("scene", "") + ""
                + root.optString("code", "") + ""
                + root.optString("label", root.optString("title", "")) + ""
                + root.optString("subtitle", "") + ""
                + root.optString("brandName", "") + ""
                + joinArray(root.optJSONArray("productNames")) + ""
                + root.optString("actionText", "") + ""
                + joinActions(root.optJSONArray("actions"));
    }

    private static String joinArray(JSONArray arr) {
        StringBuilder sb = new StringBuilder();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "");
                if (v.isEmpty()) continue;
                if (sb.length() > 0) sb.append(",");
                sb.append(v);
            }
        }
        return sb.toString();
    }

    private static String joinActions(JSONArray arr) {
        StringBuilder sb = new StringBuilder();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject a = arr.optJSONObject(i);
                if (a == null) continue;
                String label = a.optString("label", "");
                String key = a.optString("key", "");
                String v = label.isEmpty() ? key : label;
                if (v.isEmpty()) continue;
                if (sb.length() > 0) sb.append(",");
                sb.append(v);
            }
        }
        return sb.toString();
    }

    private static String formatMatched(JSONObject o) {
        StringBuilder sb = new StringBuilder();
        appendPart(sb, "场景", o.optString("sceneLabel", o.optString("scene", "")));
        appendPart(sb, "码号", o.optString("code", ""));
        appendPart(sb, "副标题", o.optString("subtitle", ""));
        appendPart(sb, "品牌", o.optString("brandName", ""));
        appendPart(sb, "商品", joinArray(o.optJSONArray("productNames")));
        return sb.toString().trim();
    }

    private static void appendPart(StringBuilder sb, String name, String value) {
        if (value == null || value.isEmpty()) return;
        sb.append(" | ").append(name).append(":").append(value);
    }
}
