package com.xiaomi.transitisland;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/**
 * 站坐标检索（v3.4.0 新增）。
 * 百度 transit 方案只返回站名不返回坐标，本类按站名批量调用地点检索
 * 获取 bd09ll 坐标（去重、串行、内存缓存），供 StationTracker 站半径判定。
 */
public final class StationGeocode {

    public interface Callback {
        void onDone(Map<String, double[]> coords);
        void onError(String message);
    }

    private static final Map<String, double[]> CACHE = new ConcurrentHashMap<>();

    private StationGeocode() {}

    /** v539：统一内存缓存 key。数据源与站名之间用 NUL 分隔，
     *  避免不同数据源（BD09/GCJ02）坐标串用导致站半径误判。 */
    private static String key(String src, String name) {
        return src + "\u0000" + name;
    }

    /** v531：预填站坐标（高德 API 直接返回 location，不用重新搜索）。
     *  v539：修复 key 与 fetch 不一致（原为 src+""+name），否则预填不命中、又被重新搜索 */
    public static void prefill(String src, String name, double[] coord) {
        if (src != null && name != null && coord != null) {
            CACHE.put(key(src, name), coord);
        }
    }

    /** 异步批量检索（子线程检索，主线程回调）；结果只含成功项 */
    // v498：CACHE key 加数据源前缀——BD09 与 GCJ02 坐标系不同，跨源复用会导致
    // 250m 站半径判定大面积误判（提前/滞后到站）。结果 map 只回本次数据源的坐标。
    public static void fetch(final Context ctx, final List<String> names, final Callback cb) {
        final Handler h = new Handler(Looper.getMainLooper());
        final String src = AppPrefs.source(ctx);
        new Thread(() -> {
            try {
                List<String> missing = new ArrayList<>();
                for (String n : names) {
                    if (!CACHE.containsKey(key(src, n))) missing.add(n);
                }
                for (String n : missing) {
                    try {
                        double[] c = ApiClient.searchStation(ctx, n);
                        // v507：第一次失败 → 变体站名重试（去"地铁站/公交站/站"后缀）
                        if (c == null) {
                            String v = n.replace("地铁站", "").replace("公交站", "").replace("站", "");
                            if (!v.isEmpty() && !v.equals(n)) {
                                try { c = ApiClient.searchStation(ctx, v); } catch (Throwable ignored) {}
                            }
                        }
                        if (c != null) CACHE.put(key(src, n), c);
                    } catch (Throwable t) {
                        AppLog.w("geocode " + n + ": " + t);
                    }
                    Thread.sleep(80); // v507：30→80ms 降频控失败
                }
                Map<String, double[]> out = new HashMap<>();
                for (String n : names) {
                    double[] c = CACHE.get(key(src, n));
                    if (c != null) out.put(n, c);
                }
                // v507：不惜一切代价——对仍无坐标的站做线性插值，确保每站都有坐标走距离判定
                interpolateMissing(names, out);
                int got = out.size();
                AppLog.i("StationGeocode: 坐标补全 " + got + "/" + names.size() + " 站（含插值）");
                h.post(() -> cb.onDone(out));
            } catch (Throwable t) {
                AppLog.e("StationGeocode.fetch: " + t);
                h.post(() -> cb.onError(t.getMessage() == null ? t.toString() : t.getMessage()));
            }
        }).start();
    }

    /** v507：无坐标站线性插值——用前后有坐标站坐标按比例补全；只有单侧有坐标则复制邻站 */
    private static void interpolateMissing(List<String> names, Map<String, double[]> out) {
        int n = names.size();
        if (n < 2) return;
        for (int i = 0; i < n; i++) {
            if (out.containsKey(names.get(i))) continue;
            Integer prev = null, next = null;
            for (int j = i - 1; j >= 0; j--) {
                if (out.containsKey(names.get(j))) { prev = j; break; }
            }
            for (int j = i + 1; j < n; j++) {
                if (out.containsKey(names.get(j))) { next = j; break; }
            }
            try {
                if (prev != null && next != null) {
                    double[] p = out.get(names.get(prev));
                    double[] q = out.get(names.get(next));
                    double ratio = (double) (i - prev) / (next - prev);
                    double lng = p[0] + (q[0] - p[0]) * ratio;
                    double lat = p[1] + (q[1] - p[1]) * ratio;
                    out.put(names.get(i), new double[]{lng, lat});
                    AppLog.i("StationGeocode: 插值补全 " + names.get(i));
                } else if (prev != null) {
                    out.put(names.get(i), out.get(names.get(prev)).clone());
                    AppLog.i("StationGeocode: 复制前站 " + names.get(i));
                } else if (next != null) {
                    out.put(names.get(i), out.get(names.get(next)).clone());
                    AppLog.i("StationGeocode: 复制后站 " + names.get(i));
                }
            } catch (Throwable ignored) {}
        }
    }
}
