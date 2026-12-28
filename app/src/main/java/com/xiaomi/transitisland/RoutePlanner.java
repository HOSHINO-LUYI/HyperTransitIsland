package com.xiaomi.transitisland;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * 路线规划协调器（v3.4.0 新增，v3.5.8 增强）。
 * 流程：起点站名 + 终点站名 → 地点检索拿坐标（带本地缓存）→ 公交/地铁多方案
 * → 排序（耗时短、票价低优先）→ 转 RouteConfig 列表。
 * v3.5.8：行程方案缓存（同源同城同起终点直接复用，不再消耗 API 配额），
 * 并自动记录历史行程；支持按历史记录的指定数据源查询。
 * 无 Key / 网络失败 / 无方案 → 抛异常，调用方降级到内置测试线路。
 */
public final class RoutePlanner {

    public interface Callback {
        void onSuccess(List<RouteConfig> plans, List<RoutePlan> raw);
        void onError(String message);
    }

    private RoutePlanner() {}

    /** 异步规划（主线程回调，使用当前数据源） */
    public static void plan(final Context ctx, final String startName,
                            final String endName, final Callback cb) {
        planWithSource(ctx, startName, endName, null, cb);
    }

    /** 异步规划（主线程回调；source 为 null 时用当前数据源；指定源用于历史行程点击） */
    public static void planWithSource(final Context ctx, final String startName,
                                      final String endName, final String source,
                                      final Callback cb) {
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                final String src = (source == null) ? AppPrefs.source(ctx) : source;
                final String cityId = CityPalette.currentCityId;
                // 1) 方案缓存优先：同源同城同起终点 → 直接复用，零配额消耗
                final String key = AppPrefs.planKey(src, cityId, startName, endName);
                final List<RoutePlan> cached = AppPrefs.cachedPlans(ctx, key);
                final List<RouteConfig> cachedConfigs = (cached != null && !cached.isEmpty())
                        ? toConfigs(cached, startName, endName) : null;
                if (cachedConfigs != null && !cachedConfigs.isEmpty()) {
                    AppLog.i("RoutePlanner: 命中方案缓存 key=" + key);
                    AppPrefs.addHistory(ctx, src, cityId, startName, endName);
                    h.post(() -> cb.onSuccess(cachedConfigs, cached));
                    return;
                }
                // 2) API 查询（按指定源；站名→坐标带本地缓存）
                if (src.equals(AppPrefs.SRC_AMAP) && ApiClient.akBySource(ctx, src).isEmpty()) {
                    throw new Exception("未配置高德地图 AK，请先在「设置 → 路线数据」中填写");
                }
                if (src.equals(AppPrefs.SRC_BAIDU) && ApiClient.akBySource(ctx, src).isEmpty()) {
                    throw new Exception("未配置地图 API Key，请在「设置 → 路线数据」中填写");
                }
                double[] from = searchStationBy(ctx, src, startName);
                if (from == null) throw new Exception("找不到起点站：" + startName);
                double[] to = searchStationBy(ctx, src, endName);
                if (to == null) throw new Exception("找不到终点站：" + endName);
                final List<RoutePlan> plans = planTransitBy(ctx, src, from, to);
                if (plans.isEmpty()) throw new Exception("没有找到可行方案，请检查站名");
                final List<RouteConfig> configs = toConfigs(plans, startName, endName);
                if (configs.isEmpty()) throw new Exception("方案解析失败");
                AppPrefs.putPlans(ctx, key, plans);      // 写方案缓存
                AppPrefs.addHistory(ctx, src, cityId, startName, endName); // 记历史
                h.post(() -> cb.onSuccess(configs, plans));
            } catch (Throwable t) {
                AppLog.e("RoutePlanner.plan: " + t);
                h.post(() -> cb.onError(t.getMessage() == null ? t.toString() : t.getMessage()));
            }
        }).start();
    }

    /** 按指定源查询站名坐标（ApiClient 内部已带缓存） */
    private static double[] searchStationBy(Context ctx, String src, String name)
            throws Exception {
        return ApiClient.searchStationBySource(ctx, name, src);
    }

    private static List<RoutePlan> planTransitBy(Context ctx, String src,
                                                 double[] from, double[] to)
            throws Exception {
        return ApiClient.planTransitBySource(ctx, from, to, src);
    }

    private static List<RouteConfig> toConfigs(List<RoutePlan> plans,
                                               String startName, String endName) {
        List<RouteConfig> configs = new ArrayList<>();
        for (RoutePlan p : plans) {
            RouteConfig rc = RouteConfig.fromPlan(p, startName, endName);
            if (rc != null) configs.add(rc);
        }
        return configs;
    }
}
