package com.xiaomi.transitisland;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;

/**
 * 前台定位引擎（v3.4.0 新增）。
 * 行程期间请求 GPS + 网络定位（10 秒 / 10 米更新，前台定位即可，
 * 不申请后台定位权限，息屏后系统自动降频，到站判定略有延迟可接受）。
 */
public final class LocationEngine {

    public interface Listener {
        void onLocation(double lat, double lng, float accuracy);
        void onGpsDisabled();
    }

    private final Context ctx;
    private final LocationManager lm;
    private final LocationListener gpsListener;
    private final LocationListener netListener;
    private Listener listener;
    private boolean running = false;
    // v522：定位平滑——最近 3 次有效定位加权平均（最新权重高），减少地铁 GPS 漂移
    private double[] lastSmooth = null;  // [lng, lat]
    private int smoothCount = 0;

    public LocationEngine(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.lm = (LocationManager) this.ctx.getSystemService(Context.LOCATION_SERVICE);
        gpsListener = new L();
        netListener = new L();
    }

    public static boolean hasPermission(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    public void setListener(Listener l) { this.listener = l; }

    public boolean isRunning() { return running; }

    /** 开始定位；权限缺失返回 false */
    public boolean start() {
        if (running) return true;
        if (!hasPermission(ctx) || lm == null) return false;
        try {
            // v1061：前台服务（location 类型）保护下，2s/5m 高频请求，
            // 缓解 HyperOS 后台/息屏对 10s/10m 的进一步节流（后台"回前台才刷新"根因）
            long minTime = 2_000;
            float minDist = 5f;
            long netTime = 5_000;
            boolean any = false;
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, minTime, minDist, gpsListener);
                any = true;
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, netTime, 10f, netListener);
                any = true;
            }
            if (!any) {
                AppLog.w("LocationEngine: 无可用定位提供方（GPS/网络均关闭）");
                if (listener != null) listener.onGpsDisabled();
                return false;
            }
            running = true;
            AppLog.i("LocationEngine: 定位已启动（GPS 2s/5m + 网络 5s/10m）");
            return true;
        } catch (Throwable t) {
            AppLog.e("LocationEngine.start: " + t);
            return false;
        }
    }

    public void stop() {
        if (!running) return;
        try {
            lm.removeUpdates(gpsListener);
            lm.removeUpdates(netListener);
        } catch (Throwable ignored) {}
        running = false;
        lastSmooth = null;
        smoothCount = 0;
        AppLog.i("LocationEngine: 定位已停止");
    }


    /** v502：一次性获取位置——先读 lastKnown，为空则主动监听等待 timeoutMs（毫秒）。 */
    public static android.location.Location getOnce(android.content.Context ctx, long timeoutMs) {
        try {
            android.content.Context app = ctx.getApplicationContext();
            if (!hasPermission(app)) return null;
            LocationManager lm = (LocationManager) app.getSystemService(android.content.Context.LOCATION_SERVICE);
            if (lm == null) return null;
            Location l = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (l == null) l = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            if (l != null) return l;
            final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
            final Location[] holder = new Location[1];
            LocationListener li = new LocationListener() {
                @Override public void onLocationChanged(Location loc) {
                    if (loc != null) { holder[0] = loc; latch.countDown(); }
                }
                @Override public void onProviderDisabled(String p) {}
                @Override public void onStatusChanged(String p, int s, Bundle e) {}
            };
            // v534：加 Looper.getMainLooper()——子线程里没有 Looper，
            //        requestLocationUpdates 的回调会创建 Handler 失败
            android.os.Looper mainLooper = android.os.Looper.getMainLooper();
            boolean any = false;
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0, 0, li, mainLooper);
                any = true;
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0, 0, li, mainLooper);
                any = true;
            }
            if (!any) return null;
            try {
                latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
            } finally {
                lm.removeUpdates(li);
            }
            if (holder[0] != null) return holder[0];
            l = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (l == null) l = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            return l;
        } catch (Throwable tr) {
            AppLog.e("LocationEngine.getOnce: " + tr);
            return null;
        }
    }

    /** 获取最近一次已知位置（可空） */
    public Location lastKnown() {
        try {
            Location l = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (l == null) l = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            return l;
        } catch (Throwable t) { return null; }
    }

    private class L implements LocationListener {
        @Override public void onLocationChanged(Location loc) {
            if (listener != null && loc != null) {
                // v529：accuracy >1000m 才丢弃（500m 把虚拟定位 550m 精度全丢了）
                float acc = loc.getAccuracy();
                if (acc > 1000f) {
                    AppLog.tag("[定位]", "丢弃漂移点 accuracy=" + (int) acc + "m");
                    return;
                }
                double lng = loc.getLongitude(), lat = loc.getLatitude();
                // v522：3 次加权平滑（0.5 新 + 0.3 中 + 0.2 旧）
                if (lastSmooth != null && smoothCount > 0) {
                    double w = smoothCount >= 2 ? 0.5 : 0.7;
                    lng = lastSmooth[0] * (1 - w) + lng * w;
                    lat = lastSmooth[1] * (1 - w) + lat * w;
                }
                lastSmooth = new double[]{lng, lat};
                smoothCount++;
                listener.onLocation(lat, lng, acc);
            }
        }
        @Override public void onProviderDisabled(String provider) {
            if (listener != null && provider.equals(LocationManager.GPS_PROVIDER)
                    && !lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                listener.onGpsDisabled();
            }
        }
        @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    }
}
