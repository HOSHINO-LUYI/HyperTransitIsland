package com.xiaomi.transitisland;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 路线规划结果模型（v3.4.0 新增）。
 * 由 RoutePlanner 解析地图 Web API（默认百度 direction/v1/transit）生成，
 * 再转换为现有 RouteConfig 驱动上岛。
 */
public class RoutePlan {
    /** 一段交通（一条地铁/公交线路的连续乘坐段） */
    public static class Segment {
        public String lineName = "";      // 轨道交通9号线 / 601路
        public String[] stations = new String[0]; // 该段完整途经站名（含起终点）
        public int durationSec = 0;       // 该段预计时长（秒）
        public boolean isBus = false;     // 是否公交（公交不加"地铁"前缀）
        public int stopNum = 0;           // 该段途经站数（lite 接口提供，含起终点）
        public int lineColor = -1;        // 该段线路色 ARGB（接口返回，-1 未知）
        /** v508：该段车辆轨迹点串 "lng,lat;lng,lat;…"（API 免费返回，原被丢弃） */
        public String pathRaw = "";
    }

    /**
     * 有序行程步骤（v3.4.7 新增，全程预览数据源）：
     * 按出行顺序排列，type=1 步行段 / type=2 公交地铁段。
     */
    public static class Step {
        public int type = 0;              // 1=步行 2=公交/地铁
        public String lineName = "";      // 线路名（type=2）
        public String from = "";          // 上车站（type=2）/ 步行起点（type=1）
        public String to = "";            // 下车站（type=2）/ 步行终点（type=1）
        public int stopNum = 0;           // 途经站数（type=2）
        public int durationSec = 0;       // 该步骤时长（秒）
        public int walkDistance = 0;      // 步行距离（米，type=1）
        public int lineColor = -1;        // 线路色 ARGB（type=2，-1 未知）
    }

    public int durationSec = 0;           // 全程总时长（秒）
    public int price = 0;                 // 全程票价（元）
    public int walkDistance = 0;          // 全程步行距离（米）
    public List<Segment> segments = new ArrayList<>(); // 交通段（不含步行段）
    public List<Step> steps = new ArrayList<>();      // 有序步骤（含步行段，全程预览用）

    

    /** 真实途经站数：各段 stop_num 累加、换乘站去重；未知则返回 0 */
    public int realStationCount() {
        int n = 0;
        boolean known = true;
        for (int i = 0; i < segments.size(); i++) {
            int sn = segments.get(i).stopNum;
            if (sn <= 0) { known = false; break; }
            n += sn;
        }
        if (!known) return 0;
        return Math.max(2, n - (segments.size() - 1)); // 换乘站重复计数
    }

    /** 完整站名序列（各段拼接，换乘站去重） */
    public List<String> allStations() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < segments.size(); i++) {
            Segment seg = segments.get(i);
            for (int j = 0; j < seg.stations.length; j++) {
                String st = seg.stations[j];
                if (j == 0 && !out.isEmpty()
                        && out.get(out.size() - 1).equals(st)) {
                    continue; // 换乘站与前一段末站相同，去重
                }
                out.add(st);
            }
        }
        return out;
    }

    // ── 序列化（v3.5.8 方案缓存用） ─────────────────────────
    public static JSONObject toJson(RoutePlan p) {
        try {
            JSONObject o = new JSONObject();
            o.put("dur", p.durationSec);
            o.put("price", p.price);
            o.put("walk", p.walkDistance);
            JSONArray segs = new JSONArray();
            for (Segment sg : p.segments) {
                JSONObject so = new JSONObject();
                so.put("n", sg.lineName);
                so.put("d", sg.durationSec);
                so.put("b", sg.isBus);
                so.put("sn", sg.stopNum);
                so.put("c", sg.lineColor);
                so.put("p", sg.pathRaw);
                JSONArray sts = new JSONArray();
                for (String st : sg.stations) sts.put(st);
                so.put("st", sts);
                segs.put(so);
            }
            o.put("segs", segs);
            JSONArray steps = new JSONArray();
            for (Step sp : p.steps) {
                JSONObject so = new JSONObject();
                so.put("t", sp.type);
                so.put("n", sp.lineName);
                so.put("f", sp.from);
                so.put("to", sp.to);
                so.put("sn", sp.stopNum);
                so.put("d", sp.durationSec);
                so.put("w", sp.walkDistance);
                so.put("c", sp.lineColor);
                steps.put(so);
            }
            o.put("steps", steps);
            return o;
        } catch (Throwable t) {
            return null;
        }
    }

    public static RoutePlan fromJson(JSONObject o) {
        try {
            RoutePlan p = new RoutePlan();
            p.durationSec = o.optInt("dur");
            p.price = o.optInt("price");
            p.walkDistance = o.optInt("walk");
            JSONArray segs = o.optJSONArray("segs");
            if (segs != null) {
                for (int i = 0; i < segs.length(); i++) {
                    JSONObject so = segs.optJSONObject(i);
                    Segment sg = new Segment();
                    sg.lineName = ApiClient.normLineName(so.optString("n", ""));
                    sg.durationSec = so.optInt("d");
                    sg.isBus = so.optBoolean("b");
                    sg.stopNum = so.optInt("sn");
                    sg.lineColor = so.optInt("c", -1);
                    sg.pathRaw = so.optString("p", "");
                    JSONArray sts = so.optJSONArray("st");
                    List<String> ss = new ArrayList<>();
                    if (sts != null) {
                        for (int k = 0; k < sts.length(); k++) ss.add(sts.optString(k, ""));
                    }
                    sg.stations = ss.toArray(new String[0]);
                    if (sg.lineName.isEmpty() || sg.stations.length < 2) continue;
                    p.segments.add(sg);
                }
            }
            JSONArray steps = o.optJSONArray("steps");
            if (steps != null) {
                for (int i = 0; i < steps.length(); i++) {
                    JSONObject so = steps.optJSONObject(i);
                    Step sp = new Step();
                    sp.type = so.optInt("t");
                    sp.lineName = ApiClient.normLineName(so.optString("n", ""));
                    sp.from = so.optString("f", "");
                    sp.to = so.optString("to", "");
                    sp.stopNum = so.optInt("sn");
                    sp.durationSec = so.optInt("d");
                    sp.walkDistance = so.optInt("w");
                    sp.lineColor = so.optInt("c", -1);
                    p.steps.add(sp);
                }
            }
            return p.segments.isEmpty() ? null : p;
        } catch (Throwable t) {
            return null;
        }
    }
}
