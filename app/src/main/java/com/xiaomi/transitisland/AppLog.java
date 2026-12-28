package com.xiaomi.transitisland;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** v522：应用内环形日志（logcat + 内存缓存 + SharedPreferences 持久化）。
 *  退出/杀进程不丢失，最多 400 条环形，设置页可查看/导出/清空。
 *  v1.3.1：新增 RAW 独立环形缓存——Hook 层拿到的地图软件完整原始数据
 *  （高德 card/live 原文、百度 OEMGuideData/Bundle/bean 反射 dump），
 *  不进页面实时渲染（体量大），导出时附在主日志后，便于排查字段来源。
 *  v1.3.3：RAW 按来源分流（高德/百度各 80 条），互不挤占。 */
public final class AppLog {
    public static final String TAG = "公交地铁上岛";
    private static final int MAX = 400;
    private static final int MAX_RAW = 80;
    /** 单条 RAW 上限（超长截断标注，防 SharedPreferences 撑爆） */
    private static final int RAW_LIMIT = 32 * 1024;
    private static final String SP = "htisland_log";
    private static final String KEY = "buf";
    private static final String KEY_RAW = "buf_raw";
    private static final List<String> BUF = new ArrayList<>(MAX + 8);
    /** v1.3.3：RAW 按来源分流（key=来源名，如"高德"/"百度"） */
    private static final java.util.LinkedHashMap<String, List<String>> RAW = new java.util.LinkedHashMap<>();
    private static final SimpleDateFormat FMT =
            new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
    private static Context appCtx;
    private static boolean loaded = false;

    private AppLog() {}

    /** Application/首个调用时初始化持久化上下文 */
    public static synchronized void init(Context ctx) {
        if (appCtx == null && ctx != null) {
            appCtx = ctx.getApplicationContext();
            load();
        }
    }

    private static void load() {
        if (loaded || appCtx == null) { loaded = true; return; }
        try {
            SharedPreferences sp = appCtx.getSharedPreferences(SP, Context.MODE_PRIVATE);
            String s = sp.getString(KEY, "");
            if (!s.isEmpty()) {
                JSONArray arr = new JSONArray(s);
                BUF.clear();
                for (int i = 0; i < arr.length(); i++) BUF.add(arr.optString(i));
                while (BUF.size() > MAX) BUF.remove(0);
            }
            String rs = sp.getString(KEY_RAW, "");
            if (!rs.isEmpty()) {
                JSONObject root = new JSONObject(rs);
                RAW.clear();
                java.util.Iterator<String> it = root.keys();
                while (it.hasNext()) {
                    String src = it.next();
                    JSONArray arr = root.optJSONArray(src);
                    if (arr == null) continue;
                    List<String> list = new ArrayList<>(MAX_RAW + 8);
                    for (int i = 0; i < arr.length(); i++) list.add(arr.optString(i));
                    while (list.size() > MAX_RAW) list.remove(0);
                    RAW.put(src, list);
                }
            }
        } catch (Throwable ignored) {}
        loaded = true;
    }

    public static void i(String msg) {
        Log.i(TAG, msg);
        push(msg);
    }

    public static void e(String msg) {
        Log.e(TAG, msg);
        push("E " + msg);
    }

    public static void w(String msg) {
        Log.w(TAG, msg);
        push("W " + msg);
    }

    /** 带分类标签：i("[定位]", "GPS onLocation ...") */
    public static void tag(String tag, String msg) {
        String line = tag + " " + msg;
        Log.i(TAG, line);
        push(line);
    }

    /** v1.3.1：记录 Hook 层完整原始数据（独立环形缓存，导出时附上）。
     *  source 如"高德"/"百度"；单条超 RAW_LIMIT 截断标注；
     *  v1.3.3：按来源分流存储（各 MAX_RAW 条），互不挤占。 */
    public static synchronized void tagRaw(String source, String json) {
        try {
            String body = json == null ? "" : json;
            if (body.length() > RAW_LIMIT) {
                body = body.substring(0, RAW_LIMIT) + "\n...[TRUNCATED " + body.length() + " chars]";
            }
            if (body.isEmpty()) return;
            String line = FMT.format(new Date()) + " [RAW-" + source + "]\n" + body;
            List<String> list = RAW.get(source);
            if (list == null) {
                list = new ArrayList<>(MAX_RAW + 8);
                RAW.put(source, list);
            }
            list.add(line);
            while (list.size() > MAX_RAW) list.remove(0);
            persistRaw();
            Log.i(TAG, "[RAW-" + source + "] " + body.length() + " chars cached");
        } catch (Throwable ignored) {
        }
    }

    private static void push(String msg) {
        String line = FMT.format(new Date()) + " " + msg;
        BUF.add(line);
        while (BUF.size() > MAX) BUF.remove(0);
        persist();
    }

    private static void persist() {
        if (appCtx == null) return;
        try {
            JSONArray arr = new JSONArray();
            synchronized (AppLog.class) {
                for (String s : BUF) arr.put(s);
            }
            appCtx.getSharedPreferences(SP, Context.MODE_PRIVATE)
                    .edit().putString(KEY, arr.toString()).apply();
        } catch (Throwable ignored) {}
    }

    private static void persistRaw() {
        if (appCtx == null) return;
        try {
            JSONObject root = new JSONObject();
            synchronized (AppLog.class) {
                for (java.util.Map.Entry<String, List<String>> e : RAW.entrySet()) {
                    JSONArray arr = new JSONArray();
                    for (String s : e.getValue()) arr.put(s);
                    root.put(e.getKey(), arr);
                }
            }
            appCtx.getSharedPreferences(SP, Context.MODE_PRIVATE)
                    .edit().putString(KEY_RAW, root.toString()).apply();
        } catch (Throwable ignored) {}
    }

    /** 完整日志文本（新 → 旧倒序，最新在最上面） */
    public static synchronized String dump() {
        StringBuilder sb = new StringBuilder(BUF.size() * 90);
        for (int i = BUF.size() - 1; i >= 0; i--) {
            sb.append(BUF.get(i)).append('\n');
        }
        return sb.toString();
    }

    /** v1.3.1：完整 Hook 原始数据（新 → 旧倒序），导出时附在主日志后；
     *  v1.3.3：按来源分段输出 */
    public static synchronized String dumpRaw() {
        StringBuilder sb = new StringBuilder(RAW.size() * 128);
        for (java.util.Map.Entry<String, List<String>> e : RAW.entrySet()) {
            sb.append("──── [").append(e.getKey()).append("] 原始数据 ────\n");
            List<String> list = e.getValue();
            for (int i = list.size() - 1; i >= 0; i--) {
                sb.append(list.get(i)).append('\n');
            }
        }
        return sb.toString();
    }

    public static synchronized void clear() {
        BUF.clear();
        RAW.clear();
        if (appCtx != null) {
            try {
                appCtx.getSharedPreferences(SP, Context.MODE_PRIVATE)
                        .edit().remove(KEY).remove(KEY_RAW).apply();
            } catch (Throwable ignored) {}
        }
    }
}
