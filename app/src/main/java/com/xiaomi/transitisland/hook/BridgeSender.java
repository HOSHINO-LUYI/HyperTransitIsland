package com.xiaomi.transitisland.hook;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

/**
 * 高德进程 → 主 App 的跨进程桥：ContentProvider.call。
 * authority：com.xiaomi.transitisland.hookbridge（主 App HookBridgeProvider 校验调用方为高德）。
 */
final class BridgeSender {

    private static final String AUTHORITY = "com.xiaomi.transitisland.hookbridge";
    private static volatile long lastSentAt = 0;
    private static volatile String lastJson = "";

    private BridgeSender() {
    }

    static void send(Context ctx, String json) {
        try {
            if (json.equals(lastJson) && System.currentTimeMillis() - lastSentAt < 5000) {
                return;
            }
            lastJson = json;
            lastSentAt = System.currentTimeMillis();
            ctx.getContentResolver().call(Uri.parse("content://" + AUTHORITY), "trip", json, null);
        } catch (Throwable t) {
            HookRoot.log("ipc fail: " + t);
        }
    }

    static void end(Context ctx) {
        try {
            ctx.getContentResolver().call(Uri.parse("content://" + AUTHORITY), "end", null, null);
        } catch (Throwable t) {
            HookRoot.log("ipc end fail: " + t);
        }
    }

    /** 小爱码号上岛取证帧：首版只回主 App 落日志，不推送手表。 */
    static void sendMemory(Context ctx, String json) {
        try {
            if (ctx == null || json == null) return;
            ctx.getContentResolver().call(Uri.parse("content://" + AUTHORITY), "memory", json, null);
        } catch (Throwable t) {
            HookRoot.log("ipc memory fail: " + t);
        }
    }

    /** 小爱码号取消取证帧。 */
    static void sendMemoryClear(Context ctx, String id) {
        sendMemoryClear(ctx, id, null);
    }

    /** 小爱码号取消取证帧；snapshot 为 Hook 侧保留的岛卡快照，便于取消时关联具体卡片。 */
    static void sendMemoryClear(Context ctx, String id, String snapshot) {
        try {
            if (ctx == null || id == null) return;
            Bundle extras = new Bundle();
            extras.putString("id", id);
            if (snapshot != null) extras.putString("snapshot", snapshot);
            ctx.getContentResolver().call(Uri.parse("content://" + AUTHORITY), "memory_clear", id, extras);
        } catch (Throwable t) {
            HookRoot.log("ipc memory_clear fail: " + t);
        }
    }

    /** v1.6.25：智能助理高铁行程取证帧（验证版只落主 App 日志，不推手表）。 */
    static void sendTrain(Context ctx, String json) {
        try {
            if (ctx == null || json == null) return;
            ctx.getContentResolver().call(Uri.parse("content://" + AUTHORITY), "sa_train", json, null);
        } catch (Throwable t) {
            android.util.Log.w("HTI-SA", "ipc sa_train fail: " + t);
        }
    }

    /** v1.6.25：智能助理高铁链路事件帧（push/save/sync/bind/repo）。 */
    static void sendSaEvent(Context ctx, String json) {
        try {
            if (ctx == null || json == null) return;
            ctx.getContentResolver().call(Uri.parse("content://" + AUTHORITY), "sa_event", json, null);
        } catch (Throwable t) {
            android.util.Log.w("HTI-SA", "ipc sa_event fail: " + t);
        }
    }
}
