package com.xiaomi.transitisland;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 行程状态机（v3.4.0 新增）。
 * 流程：选择方案 → start（发初始上岛通知 + 启动定位 + 异步补站坐标）
 * → 定位回调驱动 StationTracker 双确认到站 → 到站更新 NavState + 刷新上岛
 * → 换乘站重置自适应基准 → 终点由 IslandSender 内部 5s/10s 自动结束。
 * 无定位权限 / 定位失败时自动降级：进入"计时模拟"模式（按标称站间时长自动到站），
 * 保证上岛演示在任何环境都能跑。
 */
public final class TripManager {

    public interface TripListener {
        /** 到站更新（UI 刷新用） */
        void onArrived(NavState s, RouteConfig route);
        /** 行程结束（到终点自动 / 用户主动 / 定位不可用降级） */
        void onTripEnded(boolean reachedEnd);
    }

    private static TripManager instance;

    public static TripManager get() {
        if (instance == null) instance = new TripManager();
        return instance;
    }

    private Context appCtx;
    private RouteConfig route;
    private NavState state;
    private TripListener listener;
    private LocationEngine location;
    private StationTracker tracker;
    private boolean locating = false;      // 真实定位模式
    private boolean timerMode = false;     // 计时降级模式
    /** v1.7.13：测试线路完整状态脚本（步行/候车/上车/行程中/换乘/终到） */
    private List<NavState> demoStates;
    private int demoIdx = 0;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable timerTick = new Runnable() {
        @Override public void run() {
            if (timerMode && state != null && state.active && !state.ended) {
                onArrivedAt(true);
                handler.postDelayed(this, demoDelayMs());
            }
        }
    };

    /** v1.5.0：测试线路自动前进间隔（设置页可填，默认 5 秒） */
    private int demoDelayMs() {
        int sec = 5;
        try {
            if (appCtx != null) {
                sec = AppPrefs.demoIntervalSec(appCtx);
            }
        } catch (Throwable ignored) {
        }
        return sec * 1000;
    }
    /** v522：GPS 兜底定时器——每 20s 主动触发到站判定（地铁隧道无 GPS 信号时按时间推进） */
    private long gpsLostSince = 0; // v522：GPS 断开时刻（用于恢复后重新校准）
    private volatile long lastGpsMs = 0;
    private MotionSensor motion;                 // v1062：加速度计（停车锚定/外推修正） // v523：最近一次 GPS 定位时刻（兜底判定参考）
    private final Runnable fallbackTick = new Runnable() {
        @Override public void run() {
            try {
                if (tracker != null && state != null && state.active && !state.ended) {
                    long sinceGps = System.currentTimeMillis() - lastGpsMs;
                    // v1061：先里程外推——GPS 停更>12s 且速度有效时按速度×时间推算里程，
                    // 地下段 GPS 停更但列车在跑，外推持续推进里程、到站照常刷新
                    // （百度式弱信号兜底，替代"等 2×标称才推进"的旧逻辑）。
                    boolean proj = tracker.tickProjection();
                    if (proj) {
                        onArrivedAt(false);
                    } else {
                        // v1063：时间兜底不再被"最近30s有GPS"挡死——弱信号段 GPS 偶发点
                        // 判不到站时（sinceGps 一直被刷新），elapsed 到 90~240s 保守窗口
                        // 即推进（修复"末段 GPS 全断/弱信号，出洞才刷站"的卡死）。
                        // tickTimeout 自身有分钟级保守窗口（含换乘 300s），不会地面误跳。
                        if (tracker.tickTimeout()) {
                            if (gpsLostSince == 0) gpsLostSince = System.currentTimeMillis();
                            onArrivedAt(false);
                        }
                    }
                }
            } catch (Throwable ignored) {}
            // v1063：4s 周期——停车锚定/外推判定更及时（20s 周期导致停稳后最多迟 20s 才判到站）
            handler.postDelayed(this, 4_000);
        }
    };

    private TripManager() {}

    public boolean isActive() {
        return state != null && state.active && !state.ended;
    }

    public NavState currentState() { return state; }
    public RouteConfig currentRoute() { return route; }

    public void setListener(TripListener l) { this.listener = l; }

    

    /**
     * 开始行程：发初始上岛通知 + 启动定位（异步补站坐标）。
     * 定位不可用（无权限 / GPS 关闭 / 站坐标检索失败）时【不】自动降级计时模拟——
     * 真实导航中用户不在线路上却 10 秒一换会自动"行进"是严重误导（v3.5.0 修复）：
     * 行程停留在起点等待定位，仅在用户主动使用「测试线路」演示入口时才计时模拟。
     */
    public void start(Context ctx, RouteConfig rc) {
        // 轻量清理旧行程：停引擎、清定时器；不 cancel 通知/不停服务——
        // 避免 stopService 与随后 startForegroundService 的异步竞态
        // （旧服务 onDestroy 的 stopForeground 可能误删新通知）。
        // 新 send 会直接覆盖同 ID 通知、刷新同服务、覆盖静态态与持久化。
        stopEngine();
        handler.removeCallbacks(timerTick);
        appCtx = ctx.getApplicationContext();
        route = rc;
        state = rc.startState();
        locating = false;
        timerMode = false;
        demoStates = null;
        demoIdx = 0;

        IslandSender.send(ctx, state, route);
        handler.removeCallbacks(fallbackTick);
        handler.postDelayed(fallbackTick, 4_000); // v1064：4s 首延迟——开始即进入兜底节奏（原20s）
        AppLog.i("TripManager.start: " + route.label);

        if (!LocationEngine.hasPermission(ctx)) {
            IslandSender.lastNote = "未开启定位权限：行程等待定位中（不会自动行进）";
            AppLog.w("TripManager: 无定位权限，行程等待定位（不降级计时模拟）");
            return;
        }
        locating = true;
        // v1062：启动加速度计状态机（停车锚定/外推速度修正）
        motion = new MotionSensor(appCtx);
        motion.start();
        location = new LocationEngine(appCtx);
        location.setListener(new LocationEngine.Listener() {
            @Override public void onLocation(double lat, double lng, float accuracy) {
                lastGpsMs = System.currentTimeMillis(); // v523：记录最近 GPS 定位
                if (tracker != null && !tracker.isFinished()) {
                    // v469：GPS 原始 WGS84 → 当前数据源坐标系（BD09/GCJ02）后双确认到站
                    double[] sc = ApiClient.toSourceCoord(appCtx, lng, lat);
                    // v522：GPS 断开 ≥2 分钟后恢复 → 重新校准当前站（修正兜底时间累积误差）
                    if (gpsLostSince != 0) {
                        long lostMs = System.currentTimeMillis() - gpsLostSince;
                        if (lostMs > 120_000) {
                            AppLog.tag("[导航]", "GPS 恢复（断开" + (lostMs/1000) + "s），重新校准当前站");
                            tracker.realign(sc[1], sc[0]);
                        }
                        gpsLostSince = 0;
                        lastGpsMs = 0;
                    }
                    tracker.onLocation(sc[1], sc[0], accuracy);
                }
            }
            @Override public void onGpsDisabled() {
                if (state == null || state.ended) return;
                AppLog.w("TripManager: GPS 关闭，行程等待定位（不降级计时模拟）");
                IslandSender.lastNote = "定位不可用：行程等待定位中";
            }
        });
        boolean ok = location.start();
        // 异步补站坐标：成功 → 双确认到站；失败 → 等待定位（不自动行进）
        List<String> names = new ArrayList<>();
        for (String st : rc.stations) names.add(st);
        StationGeocode.fetch(ctx, names, new StationGeocode.Callback() {
            @Override public void onDone(Map<String, double[]> coords) {
                if (state == null || state.ended) return;
                tracker = new StationTracker(rc.stations, coords, rc.legs,
                        new StationTracker.Listener() {
                    @Override public void onArrived(int index, long realSec, int nominalMin) {
                        onArrivedAt(false);
                    }
                });
                tracker.setPathPts(rc.pathPts); // v508
                tracker.setMotionSensor(motion); // v1062
                // v1061：换乘后第一站保护——低速（步行/等车）时不外推、时间兜底放宽，
                // 避免"刚换乘上车就被强制刷新下一站"
                if (rc.xferAt != null && rc.xferAt.length > 0) {
                    int[] after = new int[rc.xferAt.length];
                    for (int i = 0; i < rc.xferAt.length; i++) after[i] = rc.xferAt[i] + 1;
                    tracker.setTransferStops(after);
                }
                // v533：高德没有真实轨迹线时，不用站坐标直线投影（直线和实际弯曲线路偏差太大，
                //        投影算不准），走距离判定（到下一站坐标距离<=500m）
                if (rc.pathPts == null) {
                    AppLog.tag("[导航]", "高德无真实轨迹线，走距离判定（站半径500m）");
                }
                AppLog.i("StationTracker 就绪（坐标 " + coords.size() + "/" + names.size() + " 站）");
            }
            @Override public void onError(String message) {
                AppLog.w("站坐标检索失败，行程等待定位: " + message);
                IslandSender.lastNote = "站点坐标获取失败：行程等待定位中";
            }
        });
        if (!ok) {
            AppLog.w("TripManager: 定位启动失败，行程等待定位（不降级计时模拟）");
            IslandSender.lastNote = "定位启动失败：行程等待定位中";
        }
    }

    

    /**
     * v1.0：测试线路「发送」——重置为起点并发送一次（不自动推进），
     * 状态写入 TripManager（主页行程卡同步显示）。不启动定位，任何环境可用。
     */
    public void sendDemo(Context ctx, RouteConfig rc) {
        if (ctx == null || rc == null) return;
        appCtx = ctx.getApplicationContext();
        handler.removeCallbacks(timerTick);
        if (location != null) { try { location.stop(); } catch (Throwable ignored) {} location = null; }
        tracker = null;
        locating = false;
        timerMode = false;
        route = rc;
        demoStates = buildDemoStates(rc);
        demoIdx = 0;
        state = demoStates.get(0);
        IslandSender.current = state;
        IslandSender.send(appCtx, state, rc);
        if (listener != null) {
            try { listener.onArrived(state, rc); } catch (Throwable ignored) {}
        }
    }

    /** v1.5.0：开启测试自动演示（间隔读设置页，默认 5 秒一站） */
    public void startDemoAuto() {
        if (state == null || route == null || state.ended) return;
        timerMode = true;
        handler.removeCallbacks(timerTick);
        handler.postDelayed(timerTick, demoDelayMs());
    }

    /** v1.5.0：间隔改动后按新秒数重新计时（不推进站，只重排下一次） */
    public void rescheduleDemoAuto() {
        if (!timerMode || state == null || state.ended) return;
        handler.removeCallbacks(timerTick);
        handler.postDelayed(timerTick, demoDelayMs());
    }

    /** v1.0：停止测试自动演示（仅停定时器，行程状态保留） */
    public void stopDemoAuto() {
        handler.removeCallbacks(timerTick);
        timerMode = false;
    }

    /** v1.7.13：测试手动「下一步演示」 */
    public void advanceDemo() {
        if (state == null || route == null || state.ended) return;
        onArrivedAt(true);
    }

    /** 到站（真实定位或计时降级均汇聚于此） */
    private void onArrivedAt(boolean fromTimer) {
        if (state == null || route == null || state.ended) return;
        if (demoStates != null) {
            advanceDemoState();
            return;
        }
        boolean wasEnd = state.remainStations <= 0;
        route.advance(state);
        // 换乘站：重置自适应 ETA 基准（新线路节奏不同）
        if (route.xferLineAt(state.curIndex) != null && tracker != null) {
            tracker.resetK();
        }
        // 自适应 ETA：有 tracker 用 k 修正值，否则用标称
        if (tracker != null && !tracker.isFinished()) {
            state.remainMinutes = tracker.estimatedRemainMinutes();
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.add(java.util.Calendar.MINUTE, state.remainMinutes);
            state.eta = String.format(java.util.Locale.US, "%02d:%02d",
                    c.get(java.util.Calendar.HOUR_OF_DAY),
                    c.get(java.util.Calendar.MINUTE));
        }
        IslandSender.send(appCtx, state, route);
        if (listener != null) listener.onArrived(state, route);
        if (state.ended && listener != null) {
            listener.onTripEnded(true);
            stopEngine();
        }
    }

    /** v1.7.13：测试演示按状态脚本逐步推进（每按一次/每个定时步进一个状态） */
    private void advanceDemoState() {
        if (demoStates == null || demoStates.isEmpty()
                || demoIdx >= demoStates.size() - 1) {
            return;
        }
        demoIdx++;
        state = demoStates.get(demoIdx);
        IslandSender.current = state;
        IslandSender.send(appCtx, state, route);
        if (listener != null) {
            try { listener.onArrived(state, route); } catch (Throwable ignored) {}
        }
        if (state.ended) {
            stopDemoAuto();
            if (listener != null) {
                try { listener.onTripEnded(true); } catch (Throwable ignored) {}
            }
        }
    }

    /**
     * v1.7.13：为测试线路构造完整演示状态：
     * 步行进站 → 候车 → 上车 → 行程中 → 到达换乘站 → 换乘 → 换乘步行
     * → 换乘候车 → 换乘上车 → 行程中 → 终到。
     */
    private List<NavState> buildDemoStates(RouteConfig rc) {
        List<NavState> out = new ArrayList<>();
        if (rc == null || rc.stations == null || rc.stations.length == 0) return out;
        int total = rc.stations.length;
        int xAt = (rc.xferAt != null && rc.xferAt.length > 0) ? rc.xferAt[0] : -1;
        int endRide = xAt >= 0 ? xAt : total - 1;

        NavState start = rc.startState();
        // 1. 步行进站
        NavState walk = copyNav(start);
        walk.lineName = "步行";
        walk.milestone = "walk";
        walk.boarding = true;
        walk.curStation = rc.stations[0];
        walk.walkTo = rc.stations[0];
        walk.walkMeters = 320;
        walk.walkSeconds = 240;
        walk.walkPort = "4号口";
        walk.xferText = "步行至 " + rc.stations[0];
        out.add(walk);

        // 2. 候车
        NavState wait = copyNav(start);
        wait.milestone = "wait";
        wait.boarding = true;
        wait.next = "3分钟";
        wait.next2 = "8分钟";
        out.add(wait);

        // 3. 上车（刚上车，下一站预告）
        NavState board = copyNav(start);
        board.milestone = "next";
        board.boarding = false;
        out.add(board);

        // 4. 行程中（首段逐站推进）
        NavState cur = copyNav(start);
        for (int idx = 1; idx < endRide; idx++) {
            rc.advance(cur);
            NavState frame = copyNav(cur);
            frame.boarding = false;
            frame.milestone = (idx == endRide - 1) ? "next" : "cur";
            out.add(frame);
        }

        if (xAt >= 0) {
            while (cur.curIndex < xAt) rc.advance(cur);
            String xLine = rc.xferLineAt(xAt);
            String xDir = (rc.xferDir != null && rc.xferDir.length > 0) ? rc.xferDir[0] : "";

            // 5. 到达换乘站（当前段到站，不是终到）
            NavState arr = copyNav(cur);
            arr.milestone = "arrive";
            arr.segmentArrived = true;
            arr.nextLine = xLine == null ? "" : xLine;
            arr.xferText = "到达 " + rc.stations[xAt] + "，准备换乘 "
                    + (xLine == null ? "" : xLine);
            out.add(arr);

            // 6. 换乘 hold
            NavState xfer = copyNav(arr);
            xfer.milestone = "transfer";
            xfer.xferText = "正在换乘 " + (xLine == null ? "" : xLine);
            out.add(xfer);

            // 7. 换乘步行
            NavState xwalk = copyNav(arr);
            xwalk.lineName = "步行";
            xwalk.milestone = "walk";
            xwalk.boarding = true;
            xwalk.curStation = rc.stations[xAt];
            xwalk.walkTo = rc.stations[xAt] + "站";
            xwalk.walkMeters = 160;
            xwalk.walkSeconds = 120;
            xwalk.walkPort = "";
            xwalk.xferText = "步行至 " + (xLine == null ? "换乘站" : xLine) + " 候车";
            out.add(xwalk);

            // 8. 换乘候车
            NavState xwait = copyNav(arr);
            xwait.lineName = xLine == null ? rc.line : xLine;
            xwait.direction = xDir == null ? "" : xDir;
            xwait.milestone = "wait";
            xwait.boarding = true;
            xwait.segmentArrived = false;
            xwait.nextLine = "";
            xwait.next = "2分钟";
            xwait.next2 = "6分钟";
            xwait.xferText = "在此换乘 " + xwait.lineName
                    + (xDir == null || xDir.isEmpty() ? "" : "（" + xDir + "）");
            out.add(xwait);

            // 9. 换乘上车
            NavState xboard = copyNav(xwait);
            xboard.milestone = "next";
            xboard.boarding = false;
            xboard.next = "";
            xboard.next2 = "";
            out.add(xboard);

            // 10. 换乘后行程中
            NavState after = copyNav(cur);
            while (after.curIndex < total - 1) {
                rc.advance(after);
                if (after.curIndex >= total - 1) break;
                NavState frame = copyNav(after);
                frame.boarding = false;
                frame.segmentArrived = false;
                frame.nextLine = "";
                frame.milestone = "cur";
                out.add(frame);
            }
            // 11. 终到
            NavState fin = copyNav(after);
            fin.ended = true;
            fin.milestone = "final";
            fin.boarding = false;
            fin.segmentArrived = false;
            fin.nextLine = "";
            fin.remainStations = 0;
            fin.upcoming = new String[0];
            fin.xferText = "已到达终点站 " + fin.endName;
            out.add(fin);
        } else {
            // 无换乘直达线路兜底
            NavState after = copyNav(cur);
            while (after.curIndex < total - 1) {
                rc.advance(after);
                if (after.curIndex >= total - 1) break;
                NavState frame = copyNav(after);
                frame.boarding = false;
                frame.milestone = "cur";
                out.add(frame);
            }
            NavState fin = copyNav(after);
            fin.ended = true;
            fin.milestone = "final";
            fin.boarding = false;
            fin.remainStations = 0;
            fin.upcoming = new String[0];
            fin.xferText = "已到达终点站 " + fin.endName;
            out.add(fin);
        }
        return out;
    }

    private static NavState copyNav(NavState s) {
        NavState d = new NavState();
        if (s == null) return d;
        d.active = s.active;
        d.ended = s.ended;
        d.curStation = s.curStation;
        d.curIndex = s.curIndex;
        d.totalStations = s.totalStations;
        d.remainStations = s.remainStations;
        d.lineName = s.lineName;
        d.direction = s.direction;
        d.upcoming = s.upcoming == null ? new String[0] : s.upcoming.clone();
        d.xferText = s.xferText;
        d.remainMinutes = s.remainMinutes;
        d.eta = s.eta;
        d.fare = s.fare;
        d.signalWeak = s.signalWeak;
        d.endName = s.endName;
        d.isBus = s.isBus;
        d.boarding = s.boarding;
        d.milestone = s.milestone;
        d.next = s.next;
        d.next2 = s.next2;
        d.exit = s.exit;
        d.segmentArrived = s.segmentArrived;
        d.nextLine = s.nextLine;
        d.nextLineBus = s.nextLineBus;
        d.walkTo = s.walkTo;
        d.walkMeters = s.walkMeters;
        d.walkSeconds = s.walkSeconds;
        d.walkPort = s.walkPort;
        return d;
    }

    /** 用户手动结束行程 */
    public void end(Context ctx) {
        handler.removeCallbacks(timerTick);
        if (location != null) { location.stop(); location = null; }
        if (motion != null) { motion.stop(); motion = null; } // v1062
        tracker = null;
        timerMode = false;
        locating = false;
        demoStates = null;
        demoIdx = 0;
        if (ctx != null) {
            // v1.6.67：联动模式——点「结束行程」时按本次行程的真实来源（TripOrigin）
            // 路由结束指令到对应地图进程：
            //  1) 高德/百度进程内动态接收器（EndRemote）收到后直接结束导航
            //     （高德走界面兜底点击退导航，百度先走内部 BusOemGuideManager）；
            //  2) 百度额外保留旧的 GalaxyProvider 显式广播，兼容未装新版 hook 的环境；
            //  3) 乐观收岛 + 12s 内抑制同一来源的旧快照，避免地图帧把岛又顶回来。
            try {
                if (AppPrefs.isLinkedMode(ctx)) {
                    String pkg = TripOrigin.recorded();
                    // v1.6.72：三级判定——内存来源 → 落盘来源（进程重启后仍有效）→
                    // 用户偏好兜底。旧版只靠内存，App 被回收后会把百度行程当成高德
                    // 去结束，百度侧完全无反应（真机现象）。
                    if (!TripOrigin.PKG_AMAP.equals(pkg) && !TripOrigin.PKG_BAIDU.equals(pkg)) {
                        pkg = AppPrefs.tripOriginPkg(ctx);
                    }
                    if (!TripOrigin.PKG_AMAP.equals(pkg) && !TripOrigin.PKG_BAIDU.equals(pkg)) {
                        pkg = AppPrefs.isAmap(ctx) ? TripOrigin.PKG_AMAP : TripOrigin.PKG_BAIDU;
                    }
                    AppLog.i("end(): 来源判定 pkg=" + pkg
                            + " mem=" + TripOrigin.recorded()
                            + " prefs=" + AppPrefs.tripOriginPkg(ctx));
                    LinkedTripAdapter.suppressAfterManualEnd(pkg);
                    android.content.Intent i = new android.content.Intent(
                            com.xiaomi.transitisland.hook.EndRemote.ACTION_END_MAP_NAVI);
                    i.setPackage(pkg);
                    i.putExtra(com.xiaomi.transitisland.hook.EndRemote.EXTRA_SOURCE,
                            ctx.getPackageName());
                    ctx.sendBroadcast(i);
                    AppLog.i("end(): 已请求 " + TripOrigin.label(pkg) + " 结束导航");
                    if (TripOrigin.PKG_BAIDU.equals(pkg)) {
                        // 旧通道兜底：百度主进程 GalaxyProvider（BaiduHook 拦截）
                        try {
                            android.content.Intent old = new android.content.Intent(
                                    "com.xiaomi.transitisland.END_NAVI");
                            old.setComponent(new android.content.ComponentName("com.baidu.BaiduMap",
                                    "com.baidu.android.common.util.GalaxyProvider"));
                            ctx.sendBroadcast(old);
                        } catch (Throwable t) {
                            AppLog.w("end(): 百度旧结束通道发送失败 " + t);
                        }
                    }
                }
            } catch (Throwable t) {
                AppLog.e("end(): 请求地图结束导航失败 " + t);
            }
            IslandSender.cancel(ctx);
        }
        if (state != null && state.active && !state.ended && listener != null) {
            listener.onTripEnded(false);
        }
        state = null;
        route = null;
    }

    /**
     * 从持久化恢复行程（v3.4.6）：进程被系统回收后 App 重新进入时调用。
     * 恢复内存态 → 重新 send 一次（通知/小岛/小组件全链路恢复）→ 行程未结束则
     * 重启定位引擎与站坐标补全（失败自动降级计时模拟），保证恢复后继续实时到站。
     * v1.1.1：高德联动模式下行程由 hook 通道实时推送，禁止恢复自驱持久化行程；
     * 恢复时对脏数据（lineName/curStation/curIndex）按 route 校正。
     */
    public void restore(Context ctx, NavState s, RouteConfig rc) {
        if (ctx == null) return;
        // v1.1.1：联动模式双保险（MainActivity 已检查，此处防御其他调用方）
        if (AppPrefs.isLinkedMode(ctx)) {
            AppLog.i("TripManager.restore: 联动模式，忽略自驱行程恢复");
            return;
        }
        appCtx = ctx.getApplicationContext();
        stopEngine();
        // v1.1.1：脏数据兜底——旧持久化 state 可能残留异常字段
        // （lineName="步行"、curStation=序号、curIndex 越界等），按 route 校正，
        // 避免轨道线渲染"步行"、站名显示索引号
        if (rc != null && s != null) {
            if (s.lineName == null || s.lineName.isEmpty() || "步行".equals(s.lineName)) {
                s.lineName = rc.line;
            }
            if (s.direction == null || s.direction.isEmpty()) {
                s.direction = rc.dir;
            }
            if (rc.stations != null && rc.stations.length > 0) {
                if (s.curIndex < 0 || s.curIndex >= rc.stations.length) s.curIndex = 0;
                boolean found = false;
                if (s.curStation != null) {
                    for (String st : rc.stations) {
                        if (st.equals(s.curStation)) { found = true; break; }
                    }
                }
                if (!found) s.curStation = rc.stations[s.curIndex];
                if (s.endName == null || s.endName.isEmpty()) {
                    s.endName = rc.stations[rc.stations.length - 1];
                }
            }
        }
        route = rc;
        state = s;
        demoStates = null;
        demoIdx = 0;
        IslandSender.current = s;
        IslandSender.currentRoute = rc;
        AppLog.i("TripManager.restore: 恢复行程 " + rc.label + " 第" + (s.curIndex + 1) + "/" + s.totalStations + "站");
        // 重新发布焦点通知（若通知被系统清理则恢复上岛；存在则静默更新不打扰）
        IslandSender.send(appCtx, s, rc);
        if (s == null || s.ended || s.remainStations <= 0) return;
        // v1064：恢复行程必须重新进入兜底节奏——此前缺失导致后台恢复后
        // 既无 4s 兜底 tick 也无传感器，"要进主页面才刷新"的主因之一
        handler.removeCallbacks(fallbackTick);
        handler.postDelayed(fallbackTick, 4_000);
        // 继续实时到站：真实定位（不自动降级计时模拟）
        if (LocationEngine.hasPermission(appCtx)) {
            locating = true;
            // v1064：恢复行程必须重启加速度计——此前缺失导致后台恢复后停车锚定失效
            motion = new MotionSensor(appCtx);
            motion.start();
            location = new LocationEngine(appCtx);
            location.setListener(new LocationEngine.Listener() {
                @Override public void onLocation(double lat, double lng, float accuracy) {
                    lastGpsMs = System.currentTimeMillis(); // v1064：restore 也记录 GPS 时刻
                    if (tracker != null && !tracker.isFinished()) {
                        // v469：GPS 原始 WGS84 → 当前数据源坐标系（BD09/GCJ02）后双确认到站
                        double[] sc = ApiClient.toSourceCoord(appCtx, lng, lat);
                        tracker.onLocation(sc[1], sc[0], accuracy);
                    }
                }
                @Override public void onGpsDisabled() {
                    if (state == null || state.ended) return;
                    AppLog.w("TripManager.restore: GPS 关闭，行程等待定位");
                    IslandSender.lastNote = "定位不可用：行程等待定位中";
                }
            });
            boolean ok = location.start();
            List<String> names = new ArrayList<>();
            for (String st : rc.stations) names.add(st);
            StationGeocode.fetch(appCtx, names, new StationGeocode.Callback() {
                @Override public void onDone(Map<String, double[]> coords) {
                    if (state == null || state.ended) return;
                    tracker = new StationTracker(rc.stations, coords, rc.legs,
                            new StationTracker.Listener() {
                        @Override public void onArrived(int index, long realSec, int nominalMin) {
                            onArrivedAt(false);
                        }
                    });
                    tracker.setPathPts(rc.pathPts);
                    tracker.setMotionSensor(motion); // v1062
                    // v1061：换乘后第一站保护（同 start）
                    if (rc.xferAt != null && rc.xferAt.length > 0) {
                        int[] after = new int[rc.xferAt.length];
                        for (int i = 0; i < rc.xferAt.length; i++) after[i] = rc.xferAt[i] + 1;
                        tracker.setTransferStops(after);
                    }
                    AppLog.i("restore: StationTracker 就绪（坐标 " + coords.size() + "/" + names.size() + " 站）");
                }
                @Override public void onError(String message) {
                    AppLog.w("restore: 站坐标检索失败，行程等待定位: " + message);
                    IslandSender.lastNote = "站点坐标获取失败：行程等待定位中";
                }
            });
            if (!ok) {
                AppLog.w("restore: 定位启动失败，行程等待定位");
                IslandSender.lastNote = "定位启动失败：行程等待定位中";
            }
        } else {
            IslandSender.lastNote = "未开启定位权限：行程等待定位中";
        }
    }

    private void stopEngine() {
        handler.removeCallbacks(timerTick);
        handler.removeCallbacks(fallbackTick);
        gpsLostSince = 0;
        if (location != null) { location.stop(); location = null; }
        if (motion != null) { motion.stop(); motion = null; } // v1062
        tracker = null;
        timerMode = false;
        locating = false;
    }
}
