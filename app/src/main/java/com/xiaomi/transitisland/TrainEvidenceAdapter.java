package com.xiaomi.transitisland;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * v1.6.25：智能助理高铁行程取证适配器（验证版）。
 *
 * 只做字段落日志：不持久化行程、不触发上岛、不推送手表。
 * 实机验证字段与链路可行后，再在这里接入 WatchBridge 下发 train_info。
 */
public final class TrainEvidenceAdapter {

    /** d() 读库与 bean 解密兜底会在毫秒级内重复上报，按内容指纹 3s 窗口去重。 */
    private static final long DUP_WINDOW_MS = 3000;
    private static final Object DUP_LOCK = new Object();
    private static volatile String lastFingerprint = "";
    private static volatile long lastFingerprintAt = 0L;
    /** bind/repo/sync 事件随每次读库高频触发，按类型 10s 窗口节流，避免挤掉取证日志 */
    private static final java.util.HashMap<String, Long> EVENT_LAST = new java.util.HashMap<>();
    private static final long EVENT_WINDOW_MS = 10_000L;

    private TrainEvidenceAdapter() {
    }

    static void onTrain(Context ctx, String json) {
        try {
            if (json == null || json.trim().isEmpty()) return;
            JSONObject root = new JSONObject(json);
            String type = root.optString("type", "list");
            JSONArray items;
            if ("item".equals(type)) {
                items = new JSONArray();
                JSONObject one = root.optJSONObject("item");
                if (one != null) items.put(one);
            } else {
                items = root.optJSONArray("items");
                if (items == null) items = new JSONArray();
            }
            String fp = fingerprint(items);
            long now = System.currentTimeMillis();
            synchronized (DUP_LOCK) {
                if (fp.equals(lastFingerprint) && now - lastFingerprintAt < DUP_WINDOW_MS) {
                    return;
                }
                lastFingerprint = fp;
                lastFingerprintAt = now;
            }

            StringBuilder sb = new StringBuilder("智能助理高铁取证 [")
                    .append(root.optString("source", type)).append("] ")
                    .append(items.length()).append("条");
            for (int i = 0; i < items.length(); i++) {
                JSONObject o = items.optJSONObject(i);
                if (o == null) continue;
                sb.append("\n").append(i + 1).append(". ")
                        .append(o.optString("trainNo")).append(" ")
                        .append(o.optString("depStation")).append("→")
                        .append(o.optString("arrStation")).append(" ")
                        .append(o.optString("depTime")).append(" 发 / ")
                        .append(o.optString("arrTime")).append(" 到")
                        .append(" | 状态:").append(o.optString("statusName"))
                        .append("(").append(o.optString("statusId")).append(")")
                        .append(" | 检票口:").append(emptyDash(o.optString("gate")))
                        .append(" | 候车室:").append(emptyDash(o.optString("waitingRoom")))
                        .append(" | 站台:").append(emptyDash(o.optString("platform")))
                        .append(" | 座位:").append(emptyDash(o.optString("seatNumber")))
                        .append(" | 晚点:").append(emptyDash(o.optString("delayDesc")))
                        .append(" | encodeFlag:").append(o.optInt("encodeFlag", -1));
            }
            AppLog.tag("高铁", sb.toString());
            AppLog.tagRaw("高铁", json);
            // v1.6.26：验证通过，取证帧转 WatchBridge 归一化下发手表 train_info
            com.xiaomi.transitisland.watch.WatchBridge.onTrainEvidence(json);
        } catch (Throwable t) {
            AppLog.e("TrainEvidenceAdapter: " + t);
        }
    }

    static void onEvent(Context ctx, String json) {
        try {
            if (json == null || json.trim().isEmpty()) return;
            JSONObject root = new JSONObject(json);
            String type = root.optString("type", "");
            if ("bind".equals(type) || "repo".equals(type) || "sync".equals(type)) {
                String key = type + ":" + root.optString("entry", "");
                long now = System.currentTimeMillis();
                synchronized (EVENT_LAST) {
                    Long last = EVENT_LAST.get(key);
                    if (last != null && now - last < EVENT_WINDOW_MS) return;
                    EVENT_LAST.put(key, now);
                }
            }
            String line;
            switch (type) {
                case "push":
                    line = "12306推送 deal12306Push eventId=" + root.optString("eventId")
                            + " statusId=" + root.optString("statusId")
                            + " detailId=" + root.optString("detailId")
                            + " end=" + root.optString("eventEndTime");
                    break;
                case "save":
                    line = "写库 saveTravelToDb count=" + root.optInt("count", 0);
                    break;
                case "sync":
                    line = "云同步 syncPushMessage 触发（/cpa/travel/schedule/list）";
                    break;
                case "bind":
                    line = "12306绑定状态 " + root.optJSONObject("info");
                    break;
                case "repo":
                    line = "仓库入口 " + root.optString("entry") + " 被调用";
                    break;
                default:
                    line = "事件 " + json;
            }
            AppLog.tag("高铁", line);
            AppLog.tagRaw("高铁事件", json);
        } catch (Throwable t) {
            AppLog.e("TrainEvidenceAdapter event: " + t);
        }
    }

    private static String fingerprint(JSONArray items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o == null) continue;
            sb.append(o.optString("eventId")).append('|')
                    .append(o.optString("statusId")).append('|')
                    .append(o.optString("gate")).append('|')
                    .append(o.optString("seatNumber")).append('|')
                    .append(o.optString("depTime")).append('|')
                    .append(o.optString("arrTime")).append('|')
                    .append(o.optString("delayDesc")).append(';');
        }
        return sb.toString();
    }

    private static String emptyDash(String v) {
        return v == null || v.isEmpty() ? "--" : v;
    }
}