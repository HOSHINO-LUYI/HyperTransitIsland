package com.xiaomi.transitisland;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 地图 Web API 客户端（v3.4.0 新增）。
 * 默认使用百度地图 Web 服务 API：
 *  - place/v2/search       站名 → 坐标（bd09ll）
 *  - direction/v1/transit  起终点坐标 → 公交/地铁多方案（含完整途经站名）
 * 选百度而非高德的原因：高德 transit 接口只返回段级起终点站名和途经数，
 * 不返回完整途经站名序列；而大岛站点序列胶囊需要逐站名称。
 * Key 优先读取设置页保存的 SharedPreferences("bd_ak")，其次 BuildConfig。
 */
public final class ApiClient {

    private static final int TIMEOUT = 9000;

    private ApiClient() {}

    public static String ak(Context ctx) {
        return akBySource(ctx, AppPrefs.source(ctx));
    }

    /** 按数据源取 AK（历史行程按指定源查询用） */
    public static String akBySource(Context ctx, String src) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences("htisland_cfg", Context.MODE_PRIVATE);
            if (AppPrefs.SRC_AMAP.equals(src)) {
                String gd = sp.getString("gd_ak", "");
                if (gd != null && !gd.trim().isEmpty()) return gd.trim();
                return BuildConfig.AMAP_AK;
            }
            String saved = sp.getString("bd_ak", "");
            if (saved != null && !saved.trim().isEmpty()) return saved.trim();
        } catch (Throwable ignored) {}
        return BuildConfig.BAIDU_AK;
    }

    /** GET + UTF-8 读全文；失败抛异常 */
    private static String get(String urlStr) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(TIMEOUT);
        c.setReadTimeout(TIMEOUT);
        c.setUseCaches(false);
        c.setRequestProperty("Accept-Charset", "UTF-8");
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) throw new Exception("HTTP " + code);
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            if (code >= 400) throw new Exception("HTTP " + code + ": " + sb);
            return sb.toString();
        } finally {
            try { c.disconnect(); } catch (Throwable ignored) {}
        }
    }

    /** 站名 → 坐标（当前数据源坐标系；带本地缓存，节省每日配额）。返回 null 表示未找到。 */
    public static double[] searchStation(Context ctx, String name) throws Exception {
        return searchStationBySource(ctx, name, AppPrefs.source(ctx));
    }

    /** 站名 → 坐标（指定数据源，历史行程按源查询用） */
    public static double[] searchStationBySource(Context ctx, String name, String src)
            throws Exception {
        double[] cached = AppPrefs.coordBySource(ctx, src, CityPalette.currentCityId, name);
        if (cached != null) return cached;
        double[] r = AppPrefs.SRC_AMAP.equals(src)
                ? amapGeocode(ctx, name, src) : baiduSearch(ctx, name, src);
        if (r != null) {
            AppPrefs.putCoordBySource(ctx, src, CityPalette.currentCityId, name, r[0], r[1]);
        }
        return r;
    }

    /** 百度 站名 → 坐标（bd09ll）。
     *  v523：不含"站"时先搜"name+地铁站"，和高德统一逻辑。 */
    private static double[] baiduSearch(Context ctx, String name, String src) throws Exception {
        if (name != null && !name.contains("站")) {
            double[] metro = baiduSearchRaw(ctx, name + "地铁站", src);
            if (metro != null) return metro;
            metro = baiduSearchRaw(ctx, name + " 地铁站", src);
            if (metro != null) return metro;
        }
        return baiduSearchRaw(ctx, name, src);
    }

    private static double[] baiduSearchRaw(Context ctx, String name, String src) throws Exception {
        String url = "https://api.map.baidu.com/place/v2/search?"
                + "query=" + URLEncoder.encode(name, "UTF-8")
                + "&region=" + URLEncoder.encode(CityPalette.cityName(CityPalette.currentCityId), "UTF-8")
                + "&city_limit=true"
                + "&output=json&scope=2&ak=" + akBySource(ctx, src);
        String body = get(url);
        logResp(ctx, "baidu_place", body);
        JSONObject j = new JSONObject(body);
        if (j.optInt("status") != 0) {
            throw new Exception("place search status=" + j.optInt("status"));
        }
        JSONArray rs = j.optJSONArray("results");
        if (rs == null || rs.length() == 0) return null;
        // v522：地铁站优先——看 type 分类（地铁/轨道交通），再看 name 含"站"，最后首条兜底。
        JSONObject metroPick = null, stationPick = null, exactPick = null, best = null;
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.optJSONObject(i);
            if (r == null) continue;
            if (best == null) best = r;
            String nm = r.optString("name", "");
            String tp = r.optString("type", "");
            boolean isMetro = tp.contains("地铁站") || tp.contains("地铁")
                    || tp.contains("轨道交通") || tp.contains("轻轨")
                    || nm.contains("地铁站") || nm.contains("轨道交通") || nm.contains("轻轨");
            if (isMetro && metroPick == null) metroPick = r;
            if (nm.endsWith("站") && stationPick == null) stationPick = r;
            if (nm.equals(name) && exactPick == null) exactPick = r;
        }
        JSONObject pick = metroPick != null ? metroPick
                : (exactPick != null ? exactPick
                : (stationPick != null ? stationPick : best));
        if (pick == null) return null;
        JSONObject loc = pick.optJSONObject("location");
        if (loc == null) return null;
        return new double[]{loc.optDouble("lng", 0), loc.optDouble("lat", 0)};
    }

    /**
     * 高德 站名 → 坐标（GCJ02）。
     * v3.5.9：先走 POI 文本搜索（place/text + citylimit=true，站名匹配优先），
     * 找不到再回退 geocode——geocode 是"地址编码"，对地铁/公交站名经常错解到
     * 其他城市或商圈，是"高德只有公交没地铁"的主要根源。
     */
    private static double[] amapGeocode(Context ctx, String name, String src) throws Exception {
        double[] poi = amapPlaceSearch(ctx, name, src);
        if (poi != null) return poi;
        String url = "https://restapi.amap.com/v3/geocode/geo?"
                + "key=" + akBySource(ctx, src)
                + "&address=" + URLEncoder.encode(name, "UTF-8")
                + "&city=" + URLEncoder.encode(CityPalette.cityName(CityPalette.currentCityId), "UTF-8")
                + "&output=json";
        JSONObject j = new JSONObject(get(url));
        if (!"1".equals(j.optString("status"))) {
            throw new Exception("高德 geocode: " + j.optString("info"));
        }
        JSONArray gc = j.optJSONArray("geocodes");
        if (gc == null || gc.length() == 0) return null;
        String loc = gc.optJSONObject(0).optString("location", "");
        String[] p = loc.split(",");
        if (p.length < 2) return null;
        try {
            return new double[]{Double.parseDouble(p[0].trim()), Double.parseDouble(p[1].trim())};
        } catch (Throwable t) {
            return null;
        }
    }

    /** 高德 POI 文本搜索：城市限定 + 地铁站优先。
     *  v522：用户输入不含"站"时先搜"name+地铁站"，避免"体育公园"识别成公园 POI。 */
    private static double[] amapPlaceSearch(Context ctx, String name, String src) throws Exception {
        // 先尝试追加"地铁站"关键词
        if (name != null && !name.contains("站")) {
            double[] metro = amapPlaceSearchRaw(ctx, name + "地铁站", src);
            if (metro != null) return metro;
            metro = amapPlaceSearchRaw(ctx, name + " 地铁站", src);
            if (metro != null) return metro;
        }
        return amapPlaceSearchRaw(ctx, name, src);
    }

    private static double[] amapPlaceSearchRaw(Context ctx, String name, String src) throws Exception {
        String city = CityPalette.cityName(CityPalette.currentCityId);
        String url = "https://restapi.amap.com/v3/place/text?"
                + "key=" + akBySource(ctx, src)
                + "&keywords=" + URLEncoder.encode(name, "UTF-8")
                + "&city=" + URLEncoder.encode(city, "UTF-8")
                + "&citylimit=true&offset=10&page=1&output=json";
        String body = get(url);
        logResp(ctx, "amap_place", body);
        JSONObject j = new JSONObject(body);
        if (!"1".equals(j.optString("status"))) return null;
        JSONArray pois = j.optJSONArray("pois");
        if (pois == null || pois.length() == 0) return null;
        // v522：地铁站 type 最高优先级（避免公园 POI 被选中），再精确同名，再公交站，最后首条
        JSONObject metroPick = null, exactPick = null, busPick = null, fallback = null;
        for (int i = 0; i < pois.length(); i++) {
            JSONObject po = pois.optJSONObject(i);
            if (po == null) continue;
            String pn = po.optString("name", "");
            String pt = po.optString("type", "");
            if (fallback == null) fallback = po;
            boolean isMetro = pt.contains("地铁站") || pt.contains("轻轨站") || pt.contains("轨道交通");
            if (isMetro && metroPick == null) metroPick = po;
            if (pn.equals(name) && exactPick == null) exactPick = po;
            if (pn.contains(name) && (pt.contains("公交站") || pn.endsWith("站")) && busPick == null) busPick = po;
        }
        if (metroPick != null) return coordOfPoi(metroPick);
        if (exactPick != null) return coordOfPoi(exactPick);
        if (busPick != null) return coordOfPoi(busPick);
        return fallback == null ? null : coordOfPoi(fallback);
    }

    private static double[] coordOfPoi(JSONObject po) {
        if (po == null) return null;
        String loc = po.optString("location", "");
        String[] p = loc.split(",");
        if (p.length < 2) return null;
        try {
            return new double[]{Double.parseDouble(p[0].trim()), Double.parseDouble(p[1].trim())};
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * v471：定位坐标周边最近的轨道交通站（当前数据源；WGS84 输入）。
     * 返回站名；失败/未找到返回 null。百度用 place/v2/search 半径检索，
     * 高德用 place/around。位置参数先转换到数据源坐标系。
     */
    public static String nearMetroStation(Context ctx, double lat, double lng) throws Exception {
        String src = AppPrefs.source(ctx);
        double[] sc = toSourceCoord(ctx, lng, lat);          // [lng, lat]（数据源坐标系）
        if (AppPrefs.SRC_AMAP.equals(src)) {
            String url = "https://restapi.amap.com/v3/place/around?key=" + akBySource(ctx, src)
                    + "&location=" + String.format(java.util.Locale.US, "%.6f,%.6f", sc[0], sc[1])
                    + "&keywords=" + URLEncoder.encode("地铁站", "UTF-8")
                    + "&radius=2500&sortrule=distance&output=json";
            JSONObject j = new JSONObject(get(url));
            if (j.optInt("status") != 1) return null;
            JSONArray pois = j.optJSONArray("pois");
            if (pois == null || pois.length() == 0) return null;
            String nm = pois.optJSONObject(0).optString("name", "");
            return nm.isEmpty() ? null : nm;
        }
        String url = "https://api.map.baidu.com/place/v2/search?query="
                + URLEncoder.encode("地铁站", "UTF-8")
                + "&location=" + String.format(java.util.Locale.US, "%.6f,%.6f", sc[1], sc[0])
                + "&radius=2500&output=json&scope=2&filter=sort_name:distance|sort_rule:1&ak="
                + akBySource(ctx, src);
        JSONObject j = new JSONObject(get(url));
        if (j.optInt("status") != 0) return null;
        JSONArray rs = j.optJSONArray("results");
        if (rs == null || rs.length() == 0) return null;
        String nm = rs.optJSONObject(0).optString("name", "");
        return nm.isEmpty() ? null : nm;
    }

    /** 坐标 → 城市名（百度逆地理编码）；返回 null 表示识别失败 */
    public static String reverseCity(Context ctx, double lat, double lng) throws Exception {
        String url = "https://api.map.baidu.com/reverse_geocoding/v3/?ak="
                + akBySource(ctx, AppPrefs.SRC_BAIDU)
                + "&output=json&coordtype=wgs84ll&extensions_poi=0"
                + "&location=" + lat + "," + lng;
        JSONObject j = new JSONObject(get(url));
        if (j.optInt("status") != 0) return null;
        JSONObject res = j.optJSONObject("result");
        if (res == null) return null;
        String city = res.optString("city", "");
        if (city == null || city.isEmpty()) {
            JSONObject addr = res.optJSONObject("addressComponent");
            if (addr != null) city = addr.optString("city", "");
        }
        if (city == null || city.isEmpty()) return null;
        return city; // 如 "重庆市"
    }

    

    /** 公交/地铁线路规划（指定数据源） */
    public static java.util.List<RoutePlan> planTransitBySource(
            Context ctx, double[] from, double[] to, String src) throws Exception {
        return AppPrefs.SRC_AMAP.equals(src)
                ? amapTransit(ctx, from, to, src) : baiduPlanTransit(ctx, from, to, src);
    }

    /** 百度公交/地铁路线规划：返回全部方案（已排序：耗时短、票价低优先）。 */
    public static java.util.List<RoutePlan> baiduPlanTransit(
            Context ctx, double[] from, double[] to, String src) throws Exception {
        String ak = akBySource(ctx, src);
        String o = String.format(java.util.Locale.US, "%.6f,%.6f", from[1], from[0]);
        String d = String.format(java.util.Locale.US, "%.6f,%.6f", to[1], to[0]);

        String[] urls = new String[]{
                // lite 已实测可用（v3.4.3 日志 status=0），结构最稳定，优先
                "https://api.map.baidu.com/directionlite/v1/transit?"
                        + "origin=" + o + "&destination=" + d
                        + "&output=json&ak=" + ak,
                "https://api.map.baidu.com/direction/v2/transit?"
                        + "origin=" + o + "&destination=" + d
                        + "&tactics_incity=0&output=json&ak=" + ak,
                // v1 完整版：city 参数（可能需 citycode，多个变体兜底）
                "https://api.map.baidu.com/direction/v1/transit?"
                        + "origin=" + o + "&destination=" + d
                        + "&city=" + URLEncoder.encode("重庆", "UTF-8")
                        + "&output=json&ak=" + ak,
                "https://api.map.baidu.com/direction/v1/transit?"
                        + "origin=" + o + "&destination=" + d
                        + "&city=194&cityd=194&output=json&ak=" + ak
        };
        Exception last = null;
        for (String url : urls) {
            String tag = url.contains("/v2/") ? "v2"
                    : (url.contains("directionlite") ? "lite" : "v1");
            try {
                String body = get(url);
                logUrl(ctx, url, ak);
                logResp(ctx, tag, body);
                JSONObject j = new JSONObject(body);
                int status = j.optInt("status");
                if (status == 0) {
                    java.util.List<RoutePlan> plans = parseRoutes(j);
                    if (!plans.isEmpty()) {
                        AppLog.i("transit 方案数=" + plans.size() + " url=" + tag);
                        // 排序：总时长升序 → 票价升序（耗时最短、花钱最少排最前）
                        plans.sort((a, b) -> {
                            if (a.durationSec != b.durationSec) return a.durationSec - b.durationSec;
                            return a.price - b.price;
                        });
                        return plans;
                    }
                    last = new Exception("无可行公交方案（status=0 但 routes 为空）");
                } else {
                    last = new Exception("transit status=" + status
                            + " msg=" + j.optString("message"));
                    AppLog.w("transit 失败 status=" + status
                            + " msg=" + j.optString("message") + " url=" + tag);
                }
            } catch (Exception e) {
                last = e;
                AppLog.w("transit 请求异常: " + e);
            }
        }
        throw last;
    }

    /** 高德公交/地铁路线规划（transit integrated，GCJ02 坐标） */
    private static java.util.List<RoutePlan> amapTransit(
            Context ctx, double[] from, double[] to, String src) throws Exception {
        String city = CityPalette.cityName(CityPalette.currentCityId);
        String o = String.format(java.util.Locale.US, "%.6f,%.6f", from[0], from[1]);
        String d = String.format(java.util.Locale.US, "%.6f,%.6f", to[0], to[1]);
        String url = "https://restapi.amap.com/v3/direction/transit/integrated?"
                + "key=" + akBySource(ctx, src)
                + "&origin=" + o + "&destination=" + d
                + "&city=" + URLEncoder.encode(city, "UTF-8")
                + "&cityd=" + URLEncoder.encode(city, "UTF-8")
                + "&strategy=0&output=json";
        String body = get(url);
        logUrl(ctx, url, akBySource(ctx, src));
        logResp(ctx, "amap", body);
        JSONObject j = new JSONObject(body);
        if (!"1".equals(j.optString("status"))) {
            throw new Exception("高德 transit: " + j.optString("info"));
        }
        JSONObject route = j.optJSONObject("route");
        JSONArray transits = route == null ? null : route.optJSONArray("transits");
        java.util.List<RoutePlan> plans = new java.util.ArrayList<>();
        if (transits == null) return plans;
        for (int i = 0; i < transits.length(); i++) {
            JSONObject tr = transits.optJSONObject(i);
            RoutePlan p = parseAmapTransit(tr);
            if (p != null && !p.segments.isEmpty()) {
                plans.add(p);
                AppLog.i("amap plan[" + i + "]: dur=" + p.durationSec + " price=" + p.price
                        + " seg=" + p.segments.size() + " realStations=" + p.realStationCount());
            }
        }
        plans.sort((a, b) -> {
            if (a.durationSec != b.durationSec) return a.durationSec - b.durationSec;
            return a.price - b.price;
        });
        return plans;
    }

    /** 解析高德 transit 单方案（segments[] → 公交/地铁段 + 步行步） */
    private static RoutePlan parseAmapTransit(JSONObject tr) {
        if (tr == null) return null;
        try {
            RoutePlan p = new RoutePlan();
            p.durationSec = tr.optInt("duration");
            p.price = tr.optInt("cost");
            p.walkDistance = tr.optInt("walking_distance");
            JSONArray segments = tr.optJSONArray("segments");
            if (segments == null) return null;
            for (int i = 0; i < segments.length(); i++) {
                JSONObject sg = segments.optJSONObject(i);
                if (sg == null) continue;
                JSONObject bus = sg.optJSONObject("bus");
                if (bus != null) {
                    JSONArray lines = bus.optJSONArray("buslines");
                    if (lines != null) {
                        for (int k = 0; k < lines.length(); k++) {
                            JSONObject bl = lines.optJSONObject(k);
                            String name = bl == null ? "" : bl.optString("name", "");
                            if (name.isEmpty()) continue;
                            RoutePlan.Segment seg = new RoutePlan.Segment();
                            seg.lineName = normLineName(name);
                            seg.isBus = !name.contains("地铁") && !name.contains("轨道")
                                    && !name.contains("号线") && !name.contains("轻轨");
                            seg.durationSec = bl.optInt("time") * 60;
                            seg.stopNum = bl.optInt("stopnum");
                            seg.lineColor = parseColor(bl.optString("line_color", ""));
                            // v540：高德 busline 自带 polyline（明文 GCJ02，分号分隔 lng,lat），
                            // 赋给 pathRaw → RouteConfig 拼成 rc.pathPts → StationTracker 走轨迹投影
                            // （与百度一致、一次到位），不再退化为"距离判定+二次确认"，
                            // 解决短停站/地下 GPS 稀疏时凑不齐二次确认而漏站、到下站才刷上一站。
                            seg.pathRaw = bl.optString("polyline", "");
                            java.util.List<String> sts = new java.util.ArrayList<>();
                            JSONObject dep = bl.optJSONObject("departure_stop");
                            String depName = dep == null ? "" : dep.optString("name", "");
                            String depLoc = dep == null ? "" : dep.optString("location", "");
                            JSONObject arr = bl.optJSONObject("arrival_stop");
                            String arrName = arr == null ? "" : arr.optString("name", "");
                            String arrLoc = arr == null ? "" : arr.optString("location", "");
                            if (depName.isEmpty() || arrName.isEmpty()) continue;
                            // v531：高德 API 直接返回 location，预填坐标缓存（GCJ02）
                            double[] depC = parseLngLat(depLoc);
                            if (depC != null) StationGeocode.prefill("amap", depName, depC);
                            double[] arrC = parseLngLat(arrLoc);
                            if (arrC != null) StationGeocode.prefill("amap", arrName, arrC);
                            sts.add(depName);
                            JSONArray via = bl.optJSONArray("via_stops");
                            if (via != null) {
                                for (int v = 0; v < via.length(); v++) {
                                    JSONObject vo = via.optJSONObject(v);
                                    String vn = vo == null ? "" : vo.optString("name", "");
                                    if (!vn.isEmpty() && !vn.equals(sts.get(sts.size() - 1))) {
                                        // v531：高德 via_stops 也带 location
                                        double[] vc = parseLngLat(vo.optString("location", ""));
                                        if (vc != null) StationGeocode.prefill("amap", vn, vc);
                                        sts.add(vn);
                                    }
                                }
                            }
                            if (!arrName.equals(sts.get(sts.size() - 1))) sts.add(arrName);
                            seg.stations = sts.toArray(new String[0]);
                            if (seg.stations.length < 2) continue;
                            // v532：统计所有站坐标是否完整
                            int totalStops = 1 + (via == null ? 0 : via.length()) + 1;
                            int withLoc = (depC != null ? 1 : 0) + (arrC != null ? 1 : 0);
                            int viaWithLoc = 0;
                            if (via != null) {
                                for (int vv = 0; vv < via.length(); vv++) {
                                    JSONObject vo2 = via.optJSONObject(vv);
                                    if (vo2 != null && parseLngLat(vo2.optString("location", "")) != null)
                                        viaWithLoc++;
                                }
                            }
                            withLoc += viaWithLoc;
                            AppLog.tag("[高德坐标]", seg.lineName + "：总站" + totalStops
                                    + " 有坐标" + withLoc
                                    + "（起点" + (depC != null ? "有" : "无")
                                    + " 途经" + viaWithLoc + "/" + (via == null ? 0 : via.length())
                                    + " 终点" + (arrC != null ? "有" : "无") + "）");
                            p.segments.add(seg);
                            // 同步有序步骤
                            RoutePlan.Step vs = new RoutePlan.Step();
                            vs.type = 2;
                            vs.lineName = seg.lineName;
                            vs.from = depName;
                            vs.to = arrName;
                            vs.stopNum = seg.stopNum;
                            vs.durationSec = seg.durationSec;
                            vs.lineColor = seg.lineColor;
                            p.steps.add(vs);
                        }
                    }
                }
                JSONObject walk = sg.optJSONObject("walking");
                if (walk != null) {
                    RoutePlan.Step ws = new RoutePlan.Step();
                    ws.type = 1;
                    ws.walkDistance = walk.optInt("distance");
                    ws.durationSec = walk.optInt("duration");
                    ws.from = walk.optString("origin", "");
                    ws.to = walk.optString("destination", "");
                    if (ws.walkDistance > 0 || ws.durationSec > 0) p.steps.add(ws);
                }
            }
            return p;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 高德线路名规整："轨道交通1号线/地铁1号线/1号线" → "1号线" */
    public static String normLineName(String name) {
        if (name == null) return "";
        String s = name.trim();
        if (s.contains("/")) s = s.substring(0, s.indexOf('/'));
        s = s.replace("轨道交通", "").replace("地铁", "").replace("轻轨", "").trim();
        // v504：去掉括号内首站--尾站（如"1路(四惠枢纽站--首钢园公交场站)"→"1路"）
        s = s.replaceAll("[\\(\\uff08].*?[\\)\\uff09]", "").trim();
        return s;
    }

    private static void logUrl(Context ctx, String url, String ak) {
        try {
            String safe = ak == null || ak.isEmpty() ? url : url.replace(ak, "***");
            AppLog.i("transit url: " + safe);
        } catch (Throwable ignored) {}
    }

    private static void logResp(Context ctx, String tag, String body) {
        try {
            String b = body == null ? "" : body;
            // 剔除冗长的 path 坐标串，聚焦车辆/站点等核心字段
            b = b.replaceAll("\"path\":\\s*\"[^\"]*\"", "\"path\":\"…\"");
            if (b.length() > 2500) b = b.substring(0, 2500) + "…(截断)";
            AppLog.i("transit resp[" + tag + "]: " + b.replace("\n", " "));
        } catch (Throwable ignored) {}
    }

    private static java.util.List<RoutePlan> parseRoutes(JSONObject j) throws Exception {
        JSONObject result = j.optJSONObject("result");
        JSONArray routes = result == null ? null : result.optJSONArray("routes");
        java.util.List<RoutePlan> plans = new java.util.ArrayList<>();
        if (routes == null) return plans;
        for (int i = 0; i < routes.length(); i++) {
            JSONObject r = routes.optJSONObject(i);
            RoutePlan p = parseRoute(r);
            // v1/lite 结构无公交段时，尝试 v2 结构（steps[].schemes[].vehicle_info）
            if (p == null || p.segments.isEmpty()) {
                p = parseV2Route(r);
            } else if (p.realStationCount() == 0) {
                // lite 有段但缺 stop_num（站数）时，用 v2 补充（若 v2 有站数）
                RoutePlan p2 = parseV2Route(r);
                if (p2 != null && p2.realStationCount() > 0) p = p2;
            }
            if (p != null && !p.segments.isEmpty()) {
                plans.add(p);
                StringBuilder sb = new StringBuilder("plan[" + i + "]: dur=" + p.durationSec
                        + " price=" + p.price + " seg=" + p.segments.size()
                        + " realStations=" + p.realStationCount() + " steps=" + p.steps.size());
                for (RoutePlan.Segment sg : p.segments) {
                    sb.append(" | ").append(sg.lineName).append(":").append(sg.stopNum)
                      .append("(").append(sg.stations.length).append("站)");
                }
                AppLog.i("parseRoutes: " + sb);
            }
        }
        return plans;
    }

    /** v2 结构解析：routes[].steps[][].{vehicle_info{type,detail(JSON字符串)}} */
    private static RoutePlan parseV2Route(JSONObject r) {
        if (r == null) return null;
        RoutePlan p = new RoutePlan();
        p.durationSec = r.optInt("duration");
        p.price = r.optInt("price");
        p.walkDistance = r.optInt("distance");
        JSONArray steps = r.optJSONArray("steps");
        if (steps == null) return null;
        for (int i = 0; i < steps.length(); i++) {
            JSONArray group = steps.optJSONArray(i);
            if (group == null) {
                JSONObject st0 = steps.optJSONObject(i);
                if (st0 != null) { JSONArray tmp = new JSONArray(); tmp.put(st0); group = tmp; }
            }
            if (group == null) continue;
            for (int k = 0; k < group.length(); k++) {
                JSONObject st = group.optJSONObject(k);
                if (st == null) continue;
                JSONObject vi = st.optJSONObject("vehicle_info");
                if (vi == null) continue;
                int vtype = vi.optInt("type");
                if (vtype != 3) continue; // 只取公交段（3=公交；1=火车 2=飞机）
                String detailStr = vi.optString("detail", "");
                if (detailStr.isEmpty()) continue;
                try {
                    JSONObject dt = new JSONObject(detailStr);
                    RoutePlan.Segment seg = new RoutePlan.Segment();
                    seg.lineName = normLineName(dt.optString("name", ""));
                    if (seg.lineName.isEmpty()) continue;
                    seg.durationSec = st.optInt("duration");
                    String on = dt.optString("on_station", "");
                    String off = dt.optString("off_station", "");
                    if (on.isEmpty() || off.isEmpty()) continue;
                    seg.stations = new String[]{on, off};
                    int dtype = dt.optInt("type", -1);
                    seg.isBus = dtype != 1; // detail.type=1 表示地铁/轻轨
                    seg.stopNum = optStopNum(dt, "stop_num");
                    seg.lineColor = parseColor(dt.optString("line_color", ""));
                    p.segments.add(seg);
                    // 同步记入有序步骤（全程预览）
                    RoutePlan.Step vs = new RoutePlan.Step();
                    vs.type = 2;
                    vs.lineName = seg.lineName;
                    vs.from = on;
                    vs.to = off;
                    vs.stopNum = seg.stopNum;
                    vs.durationSec = seg.durationSec;
                    vs.lineColor = seg.lineColor;
                    p.steps.add(vs);
                } catch (Throwable ignored) {}
            }
        }
        return p;
    }

    /**
     * v1/lite 结构解析。百度实际返回的 steps 是二维数组：
     * steps:[ [ {步行/公交step}, ... ], [ ... ] ]，每组内可含多个并列 step。
     * step 字段：{type, instruction/instructions, vehicle{name,line_id,start_name,
     * end_name,stop_num,line_color,stations[]}, path}。
     * 只取公交/地铁段（vehicle.name 非空且有站点信息），步行段跳过。
     */
    private static RoutePlan parseRoute(JSONObject r) {
        if (r == null) return null;
        RoutePlan p = new RoutePlan();
        p.durationSec = r.optInt("duration");
        p.price = r.optInt("price");
        p.walkDistance = r.optInt("distance");
        JSONArray steps = r.optJSONArray("steps");
        if (steps == null) return null;
        for (int i = 0; i < steps.length(); i++) {
            JSONArray group = steps.optJSONArray(i);
            if (group == null) {
                JSONObject st0 = steps.optJSONObject(i);
                if (st0 != null) { JSONArray tmp = new JSONArray(); tmp.put(st0); group = tmp; }
            }
            if (group == null) continue;
            for (int k = 0; k < group.length(); k++) {
                JSONObject st = group.optJSONObject(k);
                if (st == null) continue;
                int stType = st.optInt("type", -1);
                JSONObject vh = st.optJSONObject("vehicle");
                // 步行段：无 vehicle、type=2 或含 distance 或指令含"步行"→ 记入有序步骤
                if (vh == null && (stType == 2 || st.has("distance")
                        || st.optString("instructions", "").contains("步行")
                        || st.optString("instruction", "").contains("步行"))) {
                    RoutePlan.Step ws = new RoutePlan.Step();
                    ws.type = 1;
                    ws.walkDistance = st.optInt("distance", 0);
                    ws.durationSec = st.optInt("duration", 0);
                    p.steps.add(ws);
                    continue;
                }
                if (vh == null) continue;
                String name = vh.optString("name", "");
                if (name.isEmpty()) continue;
                RoutePlan.Segment seg = new RoutePlan.Segment();
                seg.lineName = normLineName(name);
                seg.durationSec = st.optInt("duration");
                // 完整站名（v1 完整版才有），否则用上下车站（lite）
                JSONArray stations = vh.optJSONArray("stations");
                java.util.List<String> names = new java.util.ArrayList<>();
                if (stations != null) {
                    for (int m = 0; m < stations.length(); m++) {
                        JSONObject s = stations.optJSONObject(m);
                        if (s != null) names.add(s.optString("name", ""));
                    }
                }
                if (names.isEmpty()) {
                    String on = vh.optString("start_name", "");
                    String off = vh.optString("end_name", "");
                    if (on.isEmpty() || off.isEmpty()) continue;
                    names.add(on);
                    names.add(off);
                }
                if (names.isEmpty()) continue;
                seg.stations = names.toArray(new String[0]);
                // 公交/地铁判定：地铁线名常见"轨道交通X号线""X号线""地铁X号线"
                boolean metroLike = name.contains("轨道交通") || name.contains("地铁")
                        || name.contains("轻轨")
                        || name.matches(".*[0-9一二三四五六七八九十]+号线.*");
                seg.isBus = !metroLike;
                seg.stopNum = optStopNum(vh, "stop_num");
                seg.lineColor = parseColor(vh.optString("line_color", ""));
                seg.pathRaw = st.optString("path", ""); // v508：保留车辆轨迹点串
                p.segments.add(seg);

                // 同步记入有序步骤（全程预览）
                RoutePlan.Step vs = new RoutePlan.Step();
                vs.type = 2;
                vs.lineName = name;
                vs.from = names.get(0);
                vs.to = names.get(names.size() - 1);
                vs.stopNum = seg.stopNum;
                vs.durationSec = seg.durationSec;
                vs.lineColor = seg.lineColor;
                p.steps.add(vs);
            }
        }
        return p;
    }

    /**
     * 健壮解析站数：兼容数字 / 字符串 / 浮点字符串（"20" / 20 / "20.0"）。
     * 找不到或非法返回 0。
     */
    private static int optStopNum(JSONObject o, String key) {
        try {
            if (o == null || !o.has(key)) return 0;
            Object v = o.get(key);
            if (v instanceof Number) return ((Number) v).intValue();
            String s = String.valueOf(v).trim();
            if (s.isEmpty()) return 0;
            int dot = s.indexOf('.');
            if (dot > 0) s = s.substring(0, dot);
            if (s.isEmpty()) return 0;
            return (int) Double.parseDouble(s);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 解析线路色字符串（"862041" / "#862041"）→ ARGB；失败返回 -1 */
    private static int parseColor(String s) {
        try {
            if (s == null) return -1;
            s = s.trim();
            if (s.isEmpty()) return -1;
            if (s.startsWith("#")) s = s.substring(1);
            // 去掉小数（部分接口返回 "862041.0"）
            int dot = s.indexOf('.');
            if (dot > 0) s = s.substring(0, dot);
            if (s.length() != 6 && s.length() != 8) return -1;
            long v = Long.parseLong(s, 16);
            if (s.length() == 6) return (int) (0xFF000000L | v);
            return (int) v;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** v531：解析 "lng,lat" 字符串为 [lng, lat]，失败返回 null */
    private static double[] parseLngLat(String s) {
        try {
            if (s == null || s.isEmpty()) return null;
            String[] xy = s.split(",");
            if (xy.length < 2) return null;
            double lng = Double.parseDouble(xy[0].trim());
            double lat = Double.parseDouble(xy[1].trim());
            if (Math.abs(lng) > 180 || Math.abs(lat) > 90) return null;
            return new double[]{lng, lat};
        } catch (Throwable t) {
            return null;
        }
    }

    /** 供设置页校验 Key：尝试一次地点检索 */
    public static String testAk(Context ctx) {
        try {
            double[] c = searchStation(ctx, "观音桥");
            return c != null ? "OK" : "未找到站点";
        } catch (Throwable t) {
            return "失败: " + t.getMessage();
        }
    }

    

    // ── 坐标转换（v3.5.8 开始导航起点判定用） ────────────────
    // 定位返回 WGS84；百度坐标 bd09ll、高德坐标 GCJ02。
    // 统一转为当前数据源坐标系后比较，避免 300~600m 系统偏差。

    private static final double PI = Math.PI;
    private static final double A = 6378245.0;
    private static final double EE = 0.00669342162296594323;

    /** WGS84 → GCJ02 */
    private static double[] wgs2gcj(double lng, double lat) {
        if (outOfChina(lng, lat)) return new double[]{lng, lat};
        double dLat = transformLat(lng - 105.0, lat - 35.0);
        double dLng = transformLng(lng - 105.0, lat - 35.0);
        double radLat = lat / 180.0 * PI;
        double magic = Math.sin(radLat);
        magic = 1 - EE * magic * magic;
        double sqrtMagic = Math.sqrt(magic);
        dLat = (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * PI);
        dLng = (dLng * 180.0) / (A / sqrtMagic * Math.cos(radLat) * PI);
        return new double[]{lng + dLng, lat + dLat};
    }

    /** GCJ02 → BD09 */
    private static double[] gcj2bd(double lng, double lat) {
        double z = Math.sqrt(lng * lng + lat * lat) + 0.00002 * Math.sin(lat * PI * 3000.0 / 180.0);
        double theta = Math.atan2(lat, lng) + 0.000003 * Math.cos(lng * PI * 3000.0 / 180.0);
        return new double[]{z * Math.cos(theta) + 0.0065, z * Math.sin(theta) + 0.006};
    }

    private static boolean outOfChina(double lng, double lat) {
        return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271;
    }

    private static double transformLat(double x, double y) {
        double r = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y
                + 0.2 * Math.sqrt(Math.abs(x));
        r += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0;
        r += (20.0 * Math.sin(y * PI) + 40.0 * Math.sin(y / 3.0 * PI)) * 2.0 / 3.0;
        r += (160.0 * Math.sin(y / 12.0 * PI) + 320 * Math.sin(y * PI / 30.0)) * 2.0 / 3.0;
        return r;
    }

    private static double transformLng(double x, double y) {
        double r = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y
                + 0.1 * Math.sqrt(Math.abs(x));
        r += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0;
        r += (20.0 * Math.sin(x * PI) + 40.0 * Math.sin(x / 3.0 * PI)) * 2.0 / 3.0;
        r += (150.0 * Math.sin(x / 12.0 * PI) + 300.0 * Math.sin(x / 30.0 * PI)) * 2.0 / 3.0;
        return r;
    }

    /** WGS84 → 当前数据源坐标系（高德 GCJ02 / 百度 BD09） */
    public static double[] toSourceCoord(Context ctx, double lng, double lat) {
        double[] g = wgs2gcj(lng, lat);
        if (AppPrefs.isAmap(ctx)) return g;
        return gcj2bd(g[0], g[1]);
    }

    /** 两点球面距离（米） */
    public static double distanceM(double lng1, double lat1, double lng2, double lat2) {
        double rad = PI / 180.0;
        double dLng = (lng2 - lng1) * rad;
        double dLat = (lat2 - lat1) * rad;
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1 * rad) * Math.cos(lat2 * rad)
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 6371000.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
