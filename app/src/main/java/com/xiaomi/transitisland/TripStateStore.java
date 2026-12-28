package com.xiaomi.transitisland;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * v3.4.6：行程状态持久化。
 *
 * 问题背景：开始导航后 App 退后台，进程可能被系统回收（内存压力/缓存清理），
 * IslandSender.current / TripManager 的进程级静态数据随之丢失——
 * 通知是系统服务持久的所以小岛还在，但桌面小组件（AppWidgetProvider 读静态
 * 数据）会变成"无行程信息"，重新进 App 后小组件不显示。
 *
 * 解决：每次 send() 更新行程时把 NavState + RouteConfig 重建所需数据写入
 * SharedPreferences；App 启动（onResume）与小组件刷新时若内存态缺失则从
 * 持久化恢复，保证行程展示在进程重启后依然完整。
 */
public final class TripStateStore {
    private static final String PREFS = "trip_state";
    private static final String KEY = "json";

    private TripStateStore() {}

    /** 恢复对象：内存态重建所需的状态与线路配置 */
    public static class Restore {
        public NavState state;
        public RouteConfig route;
    }

    /** 保存当前行程状态（send() 成功后调用） */
    public static void save(Context ctx, NavState s, RouteConfig rc) {
        try {
            JSONObject o = new JSONObject();

            JSONObject st = new JSONObject();
            st.put("active", s.active);
            st.put("ended", s.ended);
            st.put("curStation", s.curStation);
            st.put("curIndex", s.curIndex);
            st.put("totalStations", s.totalStations);
            st.put("remainStations", s.remainStations);
            st.put("lineName", s.lineName);
            st.put("direction", s.direction);
            st.put("upcoming", strArr(s.upcoming));
            st.put("xferText", s.xferText);
            st.put("remainMinutes", s.remainMinutes);
            st.put("eta", s.eta);
            st.put("fare", s.fare);
            st.put("signalWeak", s.signalWeak);
            st.put("endName", s.endName);
            st.put("isBus", s.isBus);
            o.put("state", st);

            JSONObject r = new JSONObject();
            r.put("label", rc.label);
            r.put("line", rc.line);
            r.put("dir", rc.dir);
            r.put("stations", strArr(rc.stations));
            r.put("legs", intArr(rc.legs));
            r.put("fare", rc.fare);
            r.put("endName", rc.endName);
            r.put("isBus", rc.isBus);
            r.put("xferAt", intArr(rc.xferAt));
            r.put("xferLine", strArr(rc.xferLine));
            r.put("xferDir", strArr(rc.xferDir));
            r.put("xferIsBus", boolArr(rc.xferIsBus));
            r.put("planStations", rc.planStations);
            r.put("planLineColors", intArr(rc.planLineColors));
            o.put("route", r);

            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            sp.edit().putString(KEY, o.toString()).apply();
        } catch (Throwable t) {
            AppLog.e("TripStateStore.save: " + t);
        }
    }

    /** 读取持久化行程；无有效行程返回 null */
    public static Restore load(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String json = sp.getString(KEY, null);
            if (json == null || json.isEmpty()) return null;
            JSONObject o = new JSONObject(json);
            JSONObject st = o.getJSONObject("state");
            NavState s = new NavState();
            s.active = st.optBoolean("active", false);
            s.ended = st.optBoolean("ended", false);
            s.curStation = st.optString("curStation", "");
            s.curIndex = st.optInt("curIndex", 0);
            s.totalStations = st.optInt("totalStations", 0);
            s.remainStations = st.optInt("remainStations", 0);
            s.lineName = st.optString("lineName", "");
            s.direction = st.optString("direction", "");
            s.upcoming = strArr(st.optJSONArray("upcoming"));
            s.xferText = st.optString("xferText", "");
            s.remainMinutes = st.optInt("remainMinutes", 0);
            s.eta = st.optString("eta", "");
            s.fare = st.optInt("fare", 0);
            s.signalWeak = st.optBoolean("signalWeak", false);
            s.endName = st.optString("endName", "");
            s.isBus = st.optBoolean("isBus", false);
            if (!s.active || s.ended) return null;

            JSONObject r = o.getJSONObject("route");
            String label = r.optString("label", "");
            String line = r.optString("line", "");
            String dir = r.optString("dir", "");
            String[] stations = strArr(r.optJSONArray("stations"));
            int[] legs = intArr(r.optJSONArray("legs"));
            int fare = r.optInt("fare", 0);
            String endName = r.optString("endName", "");
            boolean isBus = r.optBoolean("isBus", false);
            int[] xferAt = intArr(r.optJSONArray("xferAt"));
            String[] xferLine = strArr(r.optJSONArray("xferLine"));
            String[] xferDir = strArr(r.optJSONArray("xferDir"));
            boolean[] xferIsBus = boolArr(r.optJSONArray("xferIsBus"));

            RouteConfig rc = new RouteConfig(
                    label, line, dir, stations, legs, fare, -1, endName, isBus,
                    xferAt, xferLine, xferDir, xferIsBus);
            rc.planStations = r.optInt("planStations", 0);
            rc.planLineColors = intArr(r.optJSONArray("planLineColors"));

            Restore res = new Restore();
            res.state = s;
            res.route = rc;
            return res;
        } catch (Throwable t) {
            AppLog.e("TripStateStore.load: " + t);
            return null;
        }
    }

    /** 清空持久化行程（行程结束/用户主动结束时） */
    public static void clear(Context ctx) {
        try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().remove(KEY).apply();
        } catch (Throwable t) {
            AppLog.e("TripStateStore.clear: " + t);
        }
    }

    private static JSONArray strArr(String[] a) {
        JSONArray ja = new JSONArray();
        if (a != null) for (String x : a) ja.put(x == null ? "" : x);
        return ja;
    }

    private static String[] strArr(JSONArray ja) {
        if (ja == null) return new String[0];
        String[] out = new String[ja.length()];
        for (int i = 0; i < ja.length(); i++) out[i] = ja.optString(i, "");
        return out;
    }

    private static JSONArray intArr(int[] a) {
        JSONArray ja = new JSONArray();
        if (a != null) for (int x : a) ja.put(x);
        return ja;
    }

    private static int[] intArr(JSONArray ja) {
        if (ja == null) return new int[0];
        int[] out = new int[ja.length()];
        for (int i = 0; i < ja.length(); i++) out[i] = ja.optInt(i, 0);
        return out;
    }

    private static JSONArray boolArr(boolean[] a) {
        JSONArray ja = new JSONArray();
        if (a != null) for (boolean x : a) ja.put(x);
        return ja;
    }

    private static boolean[] boolArr(JSONArray ja) {
        if (ja == null) return new boolean[0];
        boolean[] out = new boolean[ja.length()];
        for (int i = 0; i < ja.length(); i++) out[i] = ja.optBoolean(i, false);
        return out;
    }
}
