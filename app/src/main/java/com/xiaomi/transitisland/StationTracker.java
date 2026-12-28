package com.xiaomi.transitisland;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 到站判定 + 自适应 ETA（v3.4.0 新增）。
 * 主口径（v526 起，百度/高德统一）：真实轨迹线投影。
 *  - 沿 API 返回的真实路径（polyline）算车辆累计里程，超过下一站里程门限即到站；
 *  - 脏站坐标（地理编码到同名异地）离线超阈值即判脏，由前后站插值补里程；
 *  - 所有阈值按实际站间距自适应（clamp），兼容市中心密线与郊区疏线。
 * 降级口径：无轨迹线时用站距离 + 二次确认（20s 内两次落在站半径内），防 GPS 漂移。
 * 兜底口径（v522）：隧道无 GPS 时按标称区间计时推进；GPS 恢复后按最近站重新对齐。
 * 自适应 ETA：k = 实测区间耗时 ÷ 标称耗时，最近 3 站滑动平均，换乘站后重置。
 */
public final class StationTracker {

    public interface Listener {
        /** index = 已到站下标（0-based） */
        void onArrived(int index, long realSec, int nominalMin);
    }

    private final String[] stations;
    private final Map<String, double[]> coords; // 站名 → [lng, lat]（bd09ll）
    private final int[] legs;                   // 站间标称分钟
    private final Listener listener;
    // v540：全国自适应——所有判定阈值按各站实际间距伸缩，不再用固定米数，
    //       兼容市中心密线（几百米一站）与郊区疏线（几公里一站）。
    // 脏站离线阈值 = clamp(轨迹平均站间距×0.6, 350, 1500)m。
    //   脏数据（错误地理编码到同名异地）通常偏几~几十公里，与正常站偏差（几十~几百m）
    //   有数量级差距，按平均站间距取基准 + clamp 上下限即可稳定区分，且不被个别脏站放大。
    private static final double OFFLINE_RATIO = 0.60;
    private static final double OFFLINE_MIN = 350.0;
    private static final double OFFLINE_MAX = 1500.0;
    private java.util.List<double[]> pathPts;   // v508：车辆轨迹折线（null=无）
    private double[] stationDistOnPath;        // v524：每站在轨迹线上的累计里程（米）
    private double pathTotalLen;                // v524：轨迹线总长度（米）

    private int curIdx = 0;                     // 已确认的站下标（起点=0）
    private long lastArriveMs = 0;              // 上次确认时刻
    private final List<Double> kSamples = new ArrayList<>();
    private double kAvg = 1.0;
    // v522：连续 2 次确认到站（避免单次 GPS 漂移误判）
    private boolean pendingArrive = false;
    private long pendingSinceMs = 0;
    // v1061：里程外推（百度式弱信号兜底）——GPS 停更时按最近速度×时间推算沿线里程。
    // 地下段 GPS 无信号但列车仍在跑，外推让里程持续前进，到站照常刷新。
    private double lastFixDist = -1;            // 最近一次 GPS 投影里程（米）
    private long lastFixMs = 0;                 // 最近一次 GPS 回调时刻
    private double lastSpeed = 0;               // 最近有效速度（m/s，指数平滑）
    private boolean speedValid = false;         // 是否有可用速度
    private long extrapPendingSince = -1;       // v1063：外推里程到站附近"待锚定"起始时刻（-1=不在待锚定）
    // v1064：区间推算里程——GPS 断时的第二信号源（列车沿轨道运行，速度可用实测/标称估计）
    private double segAvgSpeed = 0;             // 本区间 GPS 实测平均速度（m/s）
    private boolean segAvgSpeedValid = false;   // segAvgSpeed 是否有效
    private double reconDist = -1;              // 推算里程（GPS 正常=投影里程；断后按速度推进）
    private long reconMs = 0;                   // reconDist 最近更新时间
    private boolean segMoved = false;           // 本区间是否离开过本站（>30m，判"已上车"）
    private int[] transferAfterIdx;             // 换乘后第一站下标（这些站不做低速外推/时间兜底）
    private MotionSensor motion;                    // v1062：加速度计（停车锚定/外推修正）

    public StationTracker(String[] stations, Map<String, double[]> coords,
                          int[] legs, Listener l) {
        this.stations = stations;
        this.coords = coords;
        this.legs = legs;
        this.listener = l;
        this.lastArriveMs = System.currentTimeMillis();
    }

    /** v508：注入轨迹点；v526：轨迹线插值到20m间距 + 站间坐标补全 + 米制投影 */
    public void setPathPts(java.util.List<double[]> pts) {
        // v526：轨迹线插值到 20m 间距（百度地图做法：插值到5m，我们20m够用）
        if (pts != null && pts.size() >= 2) {
            pts = densifyPolyline(pts, 20.0);
        }
        // v527：轨迹线延长——如果轨迹线没覆盖到最后一站，用站间坐标直线延长轨迹线，
        //        确保用户在轨迹线外（两路口之后）的坐标也能正确投影
        if (pts != null && pts.size() >= 2 && coords != null && stations.length >= 2) {
            pts = extendPathToLastStation(pts);
        }
        this.pathPts = pts;
        if (pts == null || pts.size() < 2) { stationDistOnPath = null; pathTotalLen = 0; return; }
        // precompute 轨迹线总长度
        pathTotalLen = 0;
        for (int i = 0; i + 1 < pts.size(); i++) {
            pathTotalLen += haversine(pts.get(i)[0], pts.get(i)[1], pts.get(i+1)[0], pts.get(i+1)[1]);
        }
        // precompute 每站在轨迹线上的累计里程
        stationDistOnPath = new double[stations.length];
        // v540：脏站阈值按轨迹平均站间距自适应（轨迹线是真实路径，脏站坐标不参与，基准可靠）
        double avgLeg = stations.length > 1 ? pathTotalLen / (stations.length - 1) : 1000.0;
        final double offlineMax = clamp(avgLeg * OFFLINE_RATIO, OFFLINE_MIN, OFFLINE_MAX);
        StringBuilder cd = new StringBuilder("各站坐标与投影里程（脏站阈值" + (int) offlineMax + "m）：");
        for (int i = 0; i < stations.length; i++) {
            double[] c = coords == null ? null : coords.get(stations[i]);
            if (c == null) { stationDistOnPath[i] = -1; cd.append("\n  ").append(stations[i]).append(" 无坐标"); continue; }
            double[] pr = projectAlongWithDist(c[0], c[1]);
            // v539：离线距离过大=脏数据，里程置 -1 交给 fillMissing 前后站插值
            if (pr[1] > offlineMax) {
                stationDistOnPath[i] = -1;
                cd.append("\n  [").append(i).append("]").append(stations[i])
                  .append(" coord=").append(String.format(java.util.Locale.US, "%.6f,%.6f", c[0], c[1]))
                  .append(" 离线").append((int) pr[1]).append("m>阈值" + (int) offlineMax + "m，判脏数据->插值");
            } else {
                stationDistOnPath[i] = pr[0];
                cd.append("\n  [").append(i).append("]").append(stations[i])
                  .append(" coord=").append(String.format(java.util.Locale.US, "%.6f,%.6f", c[0], c[1]))
                  .append(" pathDist=").append((int) pr[0]).append("m");
            }
        }
        // v526：站间坐标补全——如果某站不在轨迹线上（stationDistOnPath=-1），
        // 用前后站坐标线性插值补全，确保所有站都有投影里程
        fillMissingStationDist();
        AppLog.tag("[导航]", "轨迹线投影就绪：总长" + (int) pathTotalLen + "m，"
                + stations.length + "站里程已算（脏站阈值" + (int) offlineMax + "m）");
    }

    /** v526：轨迹线插值到 maxStepM 米间距 */
    private static java.util.List<double[]> densifyPolyline(java.util.List<double[]> pts, double maxStepM) {
        java.util.List<double[]> out = new java.util.ArrayList<>();
        for (int i = 0; i + 1 < pts.size(); i++) {
            double[] a = pts.get(i), b = pts.get(i + 1);
            double segLen = haversine(a[0], a[1], b[0], b[1]);
            out.add(a);
            if (segLen > maxStepM) {
                int n = (int) Math.ceil(segLen / maxStepM);
                for (int j = 1; j < n; j++) {
                    double t = (double) j / n;
                    out.add(new double[]{ a[0] + (b[0]-a[0])*t, a[1] + (b[1]-a[1])*t });
                }
            }
        }
        out.add(pts.get(pts.size()-1));
        return out;
    }

    /** v527：用站间坐标直线延长轨迹线到最后一站 */
    private java.util.List<double[]> extendPathToLastStation(java.util.List<double[]> pts) {
        if (pts == null || pts.size() < 2) return pts;
        // 找轨迹线最后一个点投影到哪个站
        double[] lastP = pts.get(pts.size()-1);
        int lastStationOnPath = -1;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < stations.length; i++) {
            double[] c = coords.get(stations[i]);
            if (c == null) continue;
            double d = haversine(lastP[0], lastP[1], c[0], c[1]);
            if (d < bestDist) { bestDist = d; lastStationOnPath = i; }
        }
        if (lastStationOnPath < 0 || lastStationOnPath >= stations.length - 1) return pts;
        // 从 lastStationOnPath+1 开始，把站坐标直线追加到轨迹线末尾
        java.util.List<double[]> out = new java.util.ArrayList<>(pts);
        for (int i = lastStationOnPath + 1; i < stations.length; i++) {
            double[] c = coords.get(stations[i]);
            if (c == null) continue;
            out.add(c);
        }
        AppLog.tag("[导航]", "轨迹线延长：从站" + (lastStationOnPath+1)
                + "直线延长到" + stations[stations.length-1]);
        return out;
    }

    /** v526：补全不在轨迹线上的站的投影里程——用前后站线性插值 */
    private void fillMissingStationDist() {
        // 找第一个和最后一个有效站
        int firstValid = -1, lastValid = -1;
        for (int i = 0; i < stations.length; i++) {
            if (stationDistOnPath[i] >= 0) {
                if (firstValid < 0) firstValid = i;
                lastValid = i;
            }
        }
        if (firstValid < 0) return; // 所有站都不在轨迹线上
        // 前面无效站：用第一个有效站的里程（起点在轨迹线外，直接对齐）
        for (int i = 0; i < firstValid; i++) stationDistOnPath[i] = 0;
        // 中间无效站：前后站线性插值
        for (int i = firstValid + 1; i < lastValid; i++) {
            if (stationDistOnPath[i] >= 0) continue;
            int prev = i - 1, next = i + 1;
            while (prev > firstValid && stationDistOnPath[prev] < 0) prev--;
            while (next < stations.length && stationDistOnPath[next] < 0) next++;
            if (stationDistOnPath[prev] >= 0 && next < stations.length && stationDistOnPath[next] >= 0) {
                stationDistOnPath[i] = (stationDistOnPath[prev] + stationDistOnPath[next]) / 2;
            }
        }
        // 后面无效站：用最后一个有效站的里程 + 站间距离
        for (int i = lastValid + 1; i < stations.length; i++) {
            double[] prevC = coords == null ? null : coords.get(stations[i-1]);
            double[] curC = coords == null ? null : coords.get(stations[i]);
            if (prevC != null && curC != null) {
                double segDist = haversine(prevC[0], prevC[1], curC[0], curC[1]);
                stationDistOnPath[i] = stationDistOnPath[i-1] + segDist;
            } else {
                stationDistOnPath[i] = stationDistOnPath[i-1] + 1000; // 兜底1km
            }
        }
    }

    /** v526：投影到轨迹线，返回该点在轨迹线上的累计里程（米）。
     *  修正：用米制坐标（经度乘 cos(lat)）做向量计算，消除纬度投影误差。 */
    private double projectAlong(double lng, double lat) {
        return projectAlongWithDist(lng, lat)[0];
    }

    /** v539：同 projectAlong，但返回 [累计里程, 到轨迹线最近距离(米)]，用于脏数据判定 */
    private double[] projectAlongWithDist(double lng, double lat) {
        if (pathPts == null || pathPts.size() < 2) return new double[]{-1, Double.MAX_VALUE};
        double bestRatio = 0, bestDist = Double.MAX_VALUE, cumLen = 0;
        double cosLat = Math.cos(Math.toRadians(lat));
        double mPerDeg = 111320.0; // 1度纬度≈111.32km
        for (int i = 0; i + 1 < pathPts.size(); i++) {
            double[] a = pathPts.get(i), b = pathPts.get(i + 1);
            double segLen = haversine(a[0], a[1], b[0], b[1]);
            if (segLen < 1) continue;
            // v526：转米制坐标（以 a 为原点），消除纬度投影误差
            double ax = 0, ay = 0;
            double bx = (b[0] - a[0]) * mPerDeg * cosLat;
            double by = (b[1] - a[1]) * mPerDeg;
            double px = (lng - a[0]) * mPerDeg * cosLat;
            double py = (lat - a[1]) * mPerDeg;
            double dx = bx - ax, dy = by - ay;
            double lenSq = dx*dx + dy*dy;
            if (lenSq < 1) continue;
            double t = ((px - ax) * dx + (py - ay) * dy) / lenSq;
            t = Math.max(0, Math.min(1, t));
            double projX = ax + t * dx, projY = ay + t * dy;
            double d = Math.sqrt((px-projX)*(px-projX) + (py-projY)*(py-projY));
            if (d < bestDist) {
                bestDist = d;
                bestRatio = cumLen + t * segLen;
            }
            cumLen += segLen;
        }
        return new double[]{bestRatio, bestDist};
    }

    /** 是否已到终点 */
    public boolean isFinished() {
        return curIdx >= stations.length - 1;
    }

    /** v522：GPS 恢复后重新校准——算用户到所有站距离，找最近站对齐（≥2 站差才对齐）。
     *  地铁出隧道 GPS 恢复后调用，修正兜底定时器按时间推进的累积误差。 */
    public void realign(double lat, double lng) {
        try {
            int best = curIdx;
            double bestDist = Double.MAX_VALUE;
            for (int i = 0; i < stations.length; i++) {
                double[] c = coords == null ? null : coords.get(stations[i]);
                if (c == null) continue;
                double d = haversine(lng, lat, c[0], c[1]);
                if (d < bestDist) { bestDist = d; best = i; }
            }
            // 只在最近站和当前差 ≥2 站时才对齐（避免正常经过站误对齐）
            if (Math.abs(best - curIdx) >= 2 && bestDist < 500) {
                AppLog.tag("[导航]", "GPS 恢复校准：" + stations[curIdx]
                        + " → " + stations[best] + "（距" + (int) bestDist + "m）");
                curIdx = best;
                lastArriveMs = System.currentTimeMillis();
                resetExtrap(); // v1064：校准后区间统计清零（避免旧区间状态污染）
            }
        } catch (Throwable ignored) {}
    }

    /** v522：GPS 无信号兜底——按时间主动判定到站（地铁隧道场景）。
     *  由 TripManager 兜底定时器每 20s 调用：时间够了就推进，不依赖 GPS 坐标。 */
    public boolean tickTimeout() {
        if (isFinished()) return false;
        int next = curIdx + 1;
        long now = System.currentTimeMillis();
        double elapsedSec = (now - lastArriveMs) / 1000.0;
        int nominalMin = nominalMinutes(curIdx);
        // v1064：时间兜底仅对"已上车"生效——等车/未上车（从未离开本站且无持续运行）
        // 不得因时间到点被推进（"还没上车就显示到下一站"的根因修复）。
        boolean hasMotionT = motion != null && motion.available() && motion.isRunning();
        boolean onBoardT = segMoved
                || (hasMotionT && motion.runningDurationMs(now) > 30_000);
        if (!onBoardT) return false;
        // v1061：换乘后第一站通常含步行+等车+上新车，时间兜底放宽到 2.5× 标称，
        // 避免"刚换乘上车就因时间到点被强制刷新下一站"。
        double mult = isTransferGuard(next) ? 2.5 : 2.0;
        // v1063：兜底窗口收敛到 [90s,240s]（换乘段 300s）——API 标称偏大（重庆两站标称 6min
        // 实际 1-2min），2× 标称会导致坐标/轨迹全丢时 12min 才兜底一站（"从一开始就不刷新"）。
        double cap = isTransferGuard(next) ? 300.0 : 240.0;
        double fallbackSec = Math.max(90.0, Math.min(mult * nominalMin * 60, cap));
        // v523：比 GPS 判定更宽松：时间到标称倍数才推进（0.75 太低导致地面误跳站）
        if (elapsedSec < fallbackSec) return false;
        curIdx = next;
        lastArriveMs = now;
        resetExtrap(); // v1061：兜底推进同样重置外推状态
        updateK(elapsedSec, nominalMin);
        AppLog.tag("[导航]", "兜底到站 " + stations[curIdx]
                + "（无GPS，时间" + (long) elapsedSec + "s/标称" + nominalMin + "min）");
        if (listener != null) listener.onArrived(curIdx, (long) elapsedSec, nominalMin);
        return true;
    }

    /** 定位回调：判定是否到下一站 */
    public void onLocation(double lat, double lng, float accuracy) {
        if (isFinished()) return;
        int next = curIdx + 1;
        long now = System.currentTimeMillis();
        double elapsedSec = (now - lastArriveMs) / 1000.0;
        int nominalMin = nominalMinutes(curIdx);
        double[] cEarly = coords == null ? null : coords.get(stations[next]);
        // v526：轨迹线投影定位（百度地图做法）——用户在轨迹线上移动时，按累计里程推进。
        // 提前计算，门限只对距离判定（无轨迹线）生效。
        boolean useProjection = stationDistOnPath != null && stationDistOnPath[next] >= 0
                && pathTotalLen > 0;
        // v537：时间门限只对距离判定生效。投影定位已把GPS位置约束在轨迹线上、
        // 过滤了垂直轨迹方向的漂移，沿轨迹里程可靠，应像百度地图一样实时投影，
        // 不被 45s 门限挡住（修复"导航前45s投影里程不增长/快速移动漏站"）。
        if (!useProjection) {
            double minGateSec = Math.max(45, nominalMin * 0.35 * 60);
            if (elapsedSec < minGateSec) {
                // v536：门限内若已极度接近下一站（真实快速到站/短站距）放行；
                // v540：该接近阈值按站间距自适应 clamp(leg×0.2,120,250)，挡住刚离站的GPS漂移
                if (cEarly == null) return;
                double earlyGate = clamp(legMeterAt(curIdx) * 0.20, 120.0, 250.0);
                double earlyDist = haversine(lng, lat, cEarly[0], cEarly[1]);
                if (earlyDist >= earlyGate) return;
            }
        }

        boolean arrived;
        double[] c = cEarly;
        if (useProjection) {
            double userDist = projectAlong(lng, lat);
            if (userDist >= 0) {
                // v1063：开局吸附——百度 path 起点可能不从起点站开始（起点偏移），
                // 开始导航时投影里程超上界但实际在起点站附近(<500m) → 归位到起点站里程，
                // 修复"百度源从一开始就不刷新"（开局防飞跃锁死）。
                if (curIdx == 0 && userDist > stationDistOnPath[1]
                        + Math.max(300.0, (stationDistOnPath[1] - stationDistOnPath[0]) * 0.5)) {
                    double[] c0 = coords == null ? null : coords.get(stations[0]);
                    if (c0 != null && haversine(lng, lat, c0[0], c0[1]) < 500.0) {
                        AppLog.tag("[导航]", "开局吸附起点站 userDist=" + (int) userDist
                                + "m → " + (int) stationDistOnPath[0] + "m（距起点站<500m）");
                        userDist = stationDistOnPath[0];
                    }
                }
                // v1064：区间统计——GPS 实测平均速度 + 是否已离开本站（判"已上车"）
                double curDistSeg = stationDistOnPath[curIdx];
                long segElapsedMs = now - lastArriveMs;
                if (segElapsedMs > 5000) {
                    double avg = (userDist - curDistSeg) / (segElapsedMs / 1000.0);
                    if (avg >= 1.0 && avg <= 45.0) { segAvgSpeed = avg; segAvgSpeedValid = true; }
                }
                if (userDist - curDistSeg > 30.0) segMoved = true;
                reconDist = userDist;
                reconMs = now;
                // v1061：更新里程外推状态（速度估计）
                updateExtrap(userDist, now);
                arrived = checkProjectionArrive(userDist, now, elapsedSec, false);
            } else {
                arrived = false;
            }
        } else if (c != null) {
            double dist = haversine(lng, lat, c[0], c[1]);
            // v540：到站半径按站间距自适应 clamp(leg×0.40,150,500)。
            //  密线（leg~500）半径收至~200，避免在两站中间就提前判到下一站；
            //  疏线（leg≥1250）半径放到上限500，保证到站能判到。
            double dynRadius = clamp(legMeterAt(curIdx) * 0.40, 150.0, 500.0);
            if (pathPts != null && !pathPts.isEmpty()) {
                double dPath = distToPolyline(lng, lat, pathPts);
                arrived = dist <= dynRadius && dPath <= dynRadius * 0.8;
            } else {
                arrived = dist <= dynRadius;
            }
            if (arrived) {
                AppLog.tag("[导航]", "距离判定到站 " + stations[next]
                        + " dist=" + (int) dist + "m 半径=" + (int) dynRadius + "m");
            }
        } else {
            arrived = elapsedSec >= nominalMin * 0.8 * 60;
        }
        // v528：投影定位时不用二次确认——投影本身已过滤GPS漂移，第一次满足就到站
        //        只有距离判定（无轨迹线）时才用二次确认防GPS漂移
        if (!arrived) {
            pendingArrive = false;
            return;
        }
        if (useProjection) {
            // 投影定位：直接到站，不用二次确认
            pendingArrive = false;
            AppLog.tag("[导航]", "投影到站通过 " + stations[next]);
        } else {
            // 距离判定：二次确认防GPS漂移
            if (!pendingArrive) {
                pendingArrive = true;
                pendingSinceMs = now;
                AppLog.tag("[导航]", "到站预确认 " + stations[next] + "（待二次确认）");
                return;
            }
            if (now - pendingSinceMs < 20000) {
                pendingArrive = false;
                AppLog.tag("[导航]", "到站二次确认通过 " + stations[next]);
            } else {
                pendingArrive = false;
                return;
            }
        }

        // 确认到站
        curIdx = next;
        lastArriveMs = now;
        resetExtrap(); // v1061：到站后重置外推状态（停车/下车，速度归零等新速度）
        updateK(elapsedSec, nominalMin);
        if (listener != null) listener.onArrived(curIdx, (long) elapsedSec, nominalMin);
    }

    /** v1061：投影到站判定（GPS 与外推共用）。fromExtrap=true 表示里程来自外推推算。 */
    private boolean checkProjectionArrive(double userDist, long now, double elapsedSec, boolean fromExtrap) {
        int next = curIdx + 1;
        double nextDist = stationDistOnPath[next];
        double curDist = curIdx >= 0 && curIdx < stationDistOnPath.length
                ? stationDistOnPath[curIdx] : 0;
        boolean isLastStation = (next == stations.length - 1);
        double leg = Math.max(1.0, nextDist - curDist);
        // v1061：最小到站时间门限——25s 内不可能完成一个地铁区间，
        // 挡住"刚离站 GPS 漂移/外推过冲导致的提前刷新"。终点放宽到 10s 便于及时收尾。
        if (elapsedSec < (isLastStation ? 10.0 : 25.0)) {
            return false;
        }
        // v526：用户累计里程超过下一站里程的 90% → 判定到站（更宽松，容忍投影误差）
        // v539：终点站放宽到 70%（至少 300m 容差），中间站保持 90% 防提前。
        double backoff = isLastStation
                ? clamp(leg * 0.30, 200.0, 600.0)
                : Math.max(leg * 0.10, 50.0);
        double threshold = nextDist - backoff;
        // v539：开局防飞跃——仅 curIdx==0 时生效，防止开始导航瞬间连跳多站
        double upper = (curIdx == 0)
                ? nextDist + Math.max(300.0, (nextDist - curDist) * 0.5)
                : Double.MAX_VALUE;
        if (userDist >= threshold && userDist <= upper) {
            AppLog.tag("[导航]", (fromExtrap ? "外推到站 " : "投影到站 ") + stations[next]
                    + " userDist=" + (int) userDist + "m nextDist=" + (int) nextDist + "m");
            return true;
        }
        if (userDist > upper && !fromExtrap) {
            AppLog.tag("[导航]", "开局位置偏离暂不推进 " + stations[next]
                    + " userDist=" + (int) userDist + "m 上限=" + (int) upper
                    + "m（请确认是否在起点附近）");
        }
        return false;
    }

    /** v1061：GPS 回调时更新里程外推状态——算平滑速度，供地下段弱信号外推 */
    private void updateExtrap(double userDist, long now) {
        if (lastFixMs > 0) {
            double dt = (now - lastFixMs) / 1000.0;
            if (dt >= 2.0) {
                double inst = (userDist - lastFixDist) / dt;
                if (inst < 0) inst = 0;                       // 投影回退不反向
                if (inst < 0.5) {                              // 低速/静止（站内/停车/换乘）
                    lastSpeed = lastSpeed * 0.5;
                    if (lastSpeed < 0.3) { lastSpeed = 0; speedValid = false; }
                } else if (inst <= 40.0) {                     // 地铁最高约 30m/s，40 滤异常
                    lastSpeed = speedValid ? lastSpeed * 0.4 + inst * 0.6 : inst;
                    speedValid = true;
                }
            }
        }
        lastFixDist = userDist;
        lastFixMs = now;
    }

    /** v1063：到站/重置后清速度但保留最后已知位置——
     *  隧道段 GPS 断后，停车锚定仍可用 lastFixDist 判站（此前清零导致隧道段锚定永不触发） */
    private void resetExtrap() {
        lastFixMs = 0;      // 清时间：避免 updateExtrap 用大 dt 稀释速度
        lastSpeed = 0;
        speedValid = false;
        // v1064：同时清区间统计/推算里程——新区间重新积累
        segAvgSpeed = 0;
        segAvgSpeedValid = false;
        segMoved = false;
        reconDist = -1;
        reconMs = 0;
        // lastFixDist 保留（最后已知里程位置），不清 -1
    }

    /** v1061：换乘后第一站下标注入（TripManager 传入 rc.xferAt+1 的集合） */
    public void setTransferStops(int[] afterIdx) {
        if (afterIdx == null) { transferAfterIdx = null; return; }
        java.util.List<Integer> ok = new java.util.ArrayList<>();
        for (int a : afterIdx) if (a > 0 && a < stations.length) ok.add(a);
        transferAfterIdx = new int[ok.size()];
        for (int i = 0; i < ok.size(); i++) transferAfterIdx[i] = ok.get(i);
    }

    /** v1062：注入加速度计（TripManager 导航开始/恢复时设置） */
    public void setMotionSensor(MotionSensor ms) { motion = ms; }

    private boolean isTransferGuard(int idx) {
        if (transferAfterIdx == null) return false;
        for (int a : transferAfterIdx) if (a == idx) return true;
        return false;
    }

    /**
     * v1064：GPS 弱信号/停更时的里程推进判定（百度式弱信号兜底）。
     * 由 TripManager 兜底定时器每 4s 调用，三级信号源：
     *  1) GPS 正常 → onLocation 投影（实时）
     *  2) GPS 停更但速度有效 → 最近速度×时间外推（v1061）
     *  3) GPS 断且已上车 → 区间推算：区间实测平均速度/标称速度÷k 持续推里程（v1064）
     * 到站判定统一走"停车锚定（停稳≥5s）+ 待锚定超时 45s 放行"，抑制外推速度偏差
     * 导致的提前刷新；等车/未上车（从未离开本站且无持续运行）不推——等车不计入行程。
     */
    public boolean tickProjection() {
        if (isFinished()) return false;
        if (stationDistOnPath == null) return false;   // 无轨迹线不外推
        long now = System.currentTimeMillis();
        int next = curIdx + 1;
        double nextDist = stationDistOnPath[next];
        double curDist = curIdx >= 0 && curIdx < stationDistOnPath.length
                ? stationDistOnPath[curIdx] : 0;
        double leg = Math.max(1.0, nextDist - curDist);
        boolean lastStation = (next == stations.length - 1);
        double backoff = lastStation
                ? clamp(leg * 0.30, 200.0, 600.0)
                : Math.max(leg * 0.10, 50.0);
        double threshold = nextDist - backoff;
        boolean hasMotion = motion != null && motion.available() && motion.isRunning();

        // —— v1063 停车锚定：停稳 ≥5s 且里程已接近下一站 → 直接锚定到站 ——
        // 地铁到站必然停 20-40s；停稳+里程达标是 GPS 无信号时最可靠的到站信号。
        // 里程下限优先用推算里程 reconDist（GPS 断时唯一前进的里程源），否则最后 GPS 位置。
        // 5s 门限 = 用户要求的"到站缓冲 5 秒"：列车真正停稳 5s 后才确认，防提前。
        if (hasMotion && motion.isStopped() && motion.stopDurationMs(now) >= 5_000) {
            double anchorDist = reconDist > 0 ? reconDist : lastFixDist;
            if (anchorDist >= threshold) {
                double elapsedSec = (now - lastArriveMs) / 1000.0;
                int nominalMin = nominalMinutes(curIdx);
                AppLog.tag("[导航]", "停车锚定到站 " + stations[next]
                        + "（停稳" + (motion.stopDurationMs(now) / 1000) + "s, 里程≈"
                        + (int) anchorDist + "m）");
                curIdx = next;
                lastArriveMs = now;
                resetExtrap();
                updateK(elapsedSec, nominalMin);
                if (listener != null) listener.onArrived(curIdx, (long) elapsedSec, nominalMin);
                return true;
            }
            // 停稳但里程未到下一站（区间内停车/等车）：车没动，速度归零不外推
            lastSpeed *= 0.5;
            if (lastSpeed < 0.5) { lastSpeed = 0; speedValid = false; }
            return false;
        }

        // —— 常规外推（GPS 停更 ≥12s 且速度有效）——
        if (lastFixMs > 0 && speedValid && lastSpeed >= 1.0) {
            long sinceFix = now - lastFixMs;
            if (sinceFix >= 12_000) {
                // 换乘后第一站：低速（步行/等车）时不做外推，等 GPS 恢复（换乘站通常有信号）
                if (!isTransferGuard(next) || lastSpeed >= 3.0) {
                    // v1062 加速度计修正外推速度：出站加速爬升、进站减速衰减
                    if (hasMotion && motion.rms() > 0.45) {
                        double prog = leg <= 0 ? 0 : (lastFixDist - curDist) / leg;
                        if (prog < 0.30 && lastSpeed < 15) {
                            lastSpeed = Math.min(15, lastSpeed * 1.04 + 0.1);
                        } else if (prog > 0.55 && lastSpeed > 6) {
                            lastSpeed *= 0.92;
                        }
                    }
                    double extrap = lastFixDist + lastSpeed * (sinceFix / 1000.0);
                    if (extrap > nextDist + leg * 0.5) extrap = nextDist + leg * 0.5;
                    if (extrap < curDist - leg * 0.2) { extrapPendingSince = -1; return false; }
                    double elapsedSec = (now - lastArriveMs) / 1000.0;
                    int nominalMin = nominalMinutes(curIdx);
                    if (elapsedSec < (lastStation ? 10.0 : 25.0)) return false;
                    boolean arrived;
                    if (extrap >= threshold) {
                        if (hasMotion) {
                            if (motion.isStopped() && motion.stopDurationMs(now) >= 5_000) {
                                arrived = true;
                                extrapPendingSince = -1;
                                AppLog.tag("[导航]", "停车锚定到站 " + stations[next]
                                        + "（外推区 停稳" + (motion.stopDurationMs(now) / 1000) + "s, 里程≈"
                                        + (int) extrap + "m）");
                            } else {
                                if (extrapPendingSince < 0) extrapPendingSince = now;
                                if (now - extrapPendingSince < 45_000) return false;
                                extrapPendingSince = -1;
                                arrived = true;
                                AppLog.tag("[导航]", "外推到站 " + stations[next]
                                        + "（待锚定超时45s, 里程≈" + (int) extrap + "m）");
                            }
                        } else {
                            arrived = checkProjectionArrive(extrap, now, elapsedSec, true);
                        }
                    } else {
                        extrapPendingSince = -1;
                        arrived = false;
                    }
                    if (arrived) {
                        curIdx = next;
                        lastArriveMs = now;
                        resetExtrap();
                        updateK(elapsedSec, nominalMin);
                        if (listener != null) listener.onArrived(curIdx, (long) elapsedSec, nominalMin);
                    }
                    return arrived;
                }
            }
        }

        // —— v1064 区间推算外推（GPS 断/速度无效）——
        // 闸门"已上车"：GPS 时离开过本站（>30m），或传感器连续运行 >30s。
        // 等车/未上车（从未离开本站且无持续运行）→ 不推 → 等车时间不计入行程。
        if (reconDist < 0 || reconMs <= 0) return false;
        long sinceRecon = now - reconMs;
        if (sinceRecon < 12_000) return false;           // 最近有 GPS 更新，交给 GPS 判定
        boolean onBoard = segMoved
                || (hasMotion && motion.runningDurationMs(now) > 30_000);
        if (!onBoard) return false;
        double speed;
        if (isTransferGuard(next)) {
            // 换乘段：慢速（步行/等车），速度封顶 1.5m/s；无实测速度不推（等 GPS 恢复）
            if (!segAvgSpeedValid) return false;
            speed = Math.min(segAvgSpeed, 1.5);
        } else if (segAvgSpeedValid) {
            speed = segAvgSpeed;                         // GPS 实测区间平均速度（最准）
        } else {
            // 无实测速度：API 标称速度 ÷ 自适应校准 k（k=实测/标称 → 实际速度=标称/k。
            // 重庆 9 号线标称 5min/1.3km=4.3m/s，实测 k≈0.48 → ≈9m/s，与真实区间速度吻合）
            double nomMin = nominalMinutes(curIdx);
            double nomSpeed = leg / Math.max(30.0, nomMin * 60.0);
            double kk = clamp(kAvg, 0.4, 2.0);
            speed = nomSpeed / kk;
        }
        if (speed < 1.0) return false;
        double extrap = reconDist + speed * (sinceRecon / 1000.0);
        if (extrap > nextDist + leg * 0.5) extrap = nextDist + leg * 0.5;
        if (extrap < curDist - leg * 0.2) return false;
        reconDist = extrap;
        reconMs = now;
        double elapsedSec = (now - lastArriveMs) / 1000.0;
        int nominalMin = nominalMinutes(curIdx);
        if (elapsedSec < (lastStation ? 10.0 : 25.0)) return false;
        boolean arrived;
        if (extrap >= threshold) {
            if (hasMotion) {
                if (motion.isStopped() && motion.stopDurationMs(now) >= 5_000) {
                    arrived = true;
                    extrapPendingSince = -1;
                    AppLog.tag("[导航]", "停车锚定到站 " + stations[next]
                            + "（推算区 停稳" + (motion.stopDurationMs(now) / 1000) + "s, 里程≈"
                            + (int) extrap + "m）");
                } else {
                    if (extrapPendingSince < 0) extrapPendingSince = now;
                    if (now - extrapPendingSince < 45_000) return false;
                    extrapPendingSince = -1;
                    arrived = true;
                    AppLog.tag("[导航]", "推算外推到站 " + stations[next]
                            + "（待锚定超时45s, 里程≈" + (int) extrap + "m）");
                }
            } else {
                arrived = checkProjectionArrive(extrap, now, elapsedSec, true);
            }
        } else {
            extrapPendingSince = -1;
            arrived = false;
        }
        if (arrived) {
            curIdx = next;
            lastArriveMs = now;
            resetExtrap();
            updateK(elapsedSec, nominalMin);
            if (listener != null) listener.onArrived(curIdx, (long) elapsedSec, nominalMin);
        }
        return arrived;
    }

    /** 到达换乘站后重置自适应基准（新线路节奏不同） */
    public void resetK() {
        kSamples.clear();
        kAvg = 1.0;
    }

    private void updateK(double realSec, int nominalMin) {
        if (nominalMin <= 0) return;
        double nominalSec = nominalMin * 60.0;
        double k = realSec / nominalSec;
        kSamples.add(k);
        while (kSamples.size() > 3) kSamples.remove(0);
        double sum = 0;
        for (double v : kSamples) sum += v;
        kAvg = Math.max(0.6, Math.min(2.0, sum / kSamples.size()));
        AppLog.i("StationTracker: 到站 " + stations[curIdx]
                + " 实测" + (long) realSec + "s/标称" + nominalMin + "min k="
                + String.format(java.util.Locale.US, "%.2f", k)
                + " 平均k=" + String.format(java.util.Locale.US, "%.2f", kAvg));
    }

    /** 剩余分钟（自适应 k 修正） */
    public int estimatedRemainMinutes() {
        if (isFinished()) return 0;
        double total = 0;
        for (int i = curIdx; i < legs.length; i++) {
            total += nominalMinutes(i) * kAvg;
        }
        return Math.max(1, (int) Math.round(total));
    }

    /** 到下一站标称分钟 */
    private int nominalMinutes(int idx) {
        if (idx < 0 || idx >= legs.length) return 2;
        return Math.max(1, legs[idx]);
    }

    /** v508：点到折线最近距离（米） */
    private static double distToPolyline(double lng, double lat, java.util.List<double[]> pts) {
        double best = Double.MAX_VALUE;
        for (int i = 0; i + 1 < pts.size(); i++) {
            double[] a = pts.get(i), b = pts.get(i + 1);
            double d1 = haversine(lng, lat, a[0], a[1]);
            double d2 = haversine(lng, lat, b[0], b[1]);
            double dm = haversine(lng, lat, (a[0]+b[0])/2, (a[1]+b[1])/2);
            double m = Math.min(Math.min(d1, d2), dm);
            if (m < best) best = m;
        }
        return best;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private double[] legMeterCache;
    /** 站 i → 站 i+1 的实际球面距离（米）；无坐标兜底 1000m。
     *  供距离判定半径 / 门限内快速到站阈值自适应。 */
    private double legMeterAt(int i) {
        if (i < 0 || i >= stations.length - 1) return 1000.0;
        if (legMeterCache == null) {
            legMeterCache = new double[stations.length - 1];
            for (int k = 0; k < stations.length - 1; k++) {
                double[] a = coords == null ? null : coords.get(stations[k]);
                double[] b = coords == null ? null : coords.get(stations[k + 1]);
                legMeterCache[k] = (a != null && b != null)
                        ? haversine(a[0], a[1], b[0], b[1]) : 1000.0;
            }
        }
        return legMeterCache[i] > 0 ? legMeterCache[i] : 1000.0;
    }

    /** 球面距离（米），输入均为度 */
    static double haversine(double lng1, double lat1, double lng2, double lat2) {
        double R = 6371000;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * R * Math.asin(Math.sqrt(a));
    }
}
