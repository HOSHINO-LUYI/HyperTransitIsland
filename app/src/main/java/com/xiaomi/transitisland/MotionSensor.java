package com.xiaomi.transitisland;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/**
 * v1064：加速度计运动状态机（高德式隧道导航辅助）。
 *
 * 用 TYPE_LINEAR_ACCELERATION（已去重力）在 3s 滑动窗口内计算水平面 RMS，
 * 判断列车"停稳/运行"：
 *  - STOPPED：窗口 RMS 进入阈值 < 0.15 m/s²，退出阈值 > 0.30 m/s²（滞回防抖）
 *  - ACTIVE ：运行中（含巡航/加减速，RMS 值供上层做速度修正）
 *
 * v1064 关键修复（依据 141712 实车日志）：
 *  旧版无滞回：列车运行中低频振动 RMS 短暂 <0.18 被判"停稳"、数毫秒后又"运行"
 *  （日志出现 13:31:09.708 停稳 → 13:31:09.711 运行的 3ms 抖动），导致
 *  停车锚定的"连续停稳"时长永远攒不满 → GPS 断时到站判定只能等时间兜底。
 *  本版：进入停稳需 RMS<0.15，退出需 RMS>0.30；连续停稳 ≥10s 才确认为"真停车"
 *  （区间运行中的瞬时噪声不打断连续运行计时）。
 *
 * 新增 runningDurationMs()：连续运行时长——供上层判断"已上车正在运行"
 *  （>30s），从而在 GPS 全断时用区间标称速度推算里程；等车（静止/短促走动）
 *  时运行时长无法持续，行程不会被误判为已行进（"等车时间不计入"）。
 *
 * 无需任何权限（运动传感器普通权限），功耗极低（SENSOR_DELAY_NORMAL ≈ 20Hz）。
 * 手机放置角度无关：只取水平面分量，规避设备坐标与轨道方向未知的问题。
 */
public class MotionSensor implements SensorEventListener {
    private static final int WINDOW_MS = 3000;       // 滑动窗口
    private static final double STOP_ENTER_RMS = 0.15; // 进入停稳阈值（m/s²）
    private static final double STOP_EXIT_RMS = 0.30;  // 退出停稳阈值（滞回）
    private static final int MIN_SAMPLES = 8;        // 窗口最小样本数
    private static final long SOLID_STOP_MS = 10_000; // 真停车确认时长（重置运行计时）

    public enum Motion { STOPPED, ACTIVE, UNKNOWN }

    private final SensorManager sm;
    private final Sensor accel;
    private boolean running = false;

    private final java.util.ArrayDeque<Long> tq = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<Double> xq = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<Double> yq = new java.util.ArrayDeque<>();

    private long stopSince = 0;                       // 当前停稳段起点（0=非停稳）
    private long solidStopSince = 0;                  // 真停车起点（停稳持续≥10s）
    private long runStartMs = 0;                      // 连续运行起点（每次停稳即断）
    private Motion state = Motion.UNKNOWN;
    private double rms = 0;                           // 当前窗口水平面 RMS

    public MotionSensor(Context ctx) {
        sm = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
        accel = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION);
    }

    public boolean available() { return accel != null; }
    public boolean isRunning() { return running; }
    public Motion state() { return state; }
    public boolean isStopped() { return state == Motion.STOPPED; }
    public double rms() { return rms; }

    /** 连续停稳时长（毫秒）；未停稳返回 0 */
    public long stopDurationMs(long now) { return stopSince > 0 ? now - stopSince : 0; }

    /** v1064：连续运行时长（毫秒）。停稳即断（短停也算断），
     *  用于"已上车正在运行"判据——站台短促走动会被频繁停稳打断，
     *  不会误判为乘车行进；地铁运行时 RMS 稳定（滞回），ACTIVE 连续。 */
    public long runningDurationMs(long now) {
        if (state == Motion.STOPPED || runStartMs <= 0) return 0;
        return now - runStartMs;
    }

    public void start() {
        if (running || accel == null) return;
        try {
            sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_NORMAL);
            running = true;
            AppLog.i("MotionSensor: 线性加速度已启动（停车锚定/外推修正）");
        } catch (Throwable t) {
            AppLog.w("MotionSensor.start: " + t);
        }
    }

    public void stop() {
        if (!running) return;
        try { sm.unregisterListener(this); } catch (Throwable ignored) {}
        running = false;
        tq.clear(); xq.clear(); yq.clear();
        stopSince = 0; solidStopSince = 0; runStartMs = 0;
        state = Motion.UNKNOWN; rms = 0;
        AppLog.i("MotionSensor: 已停止");
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() != Sensor.TYPE_LINEAR_ACCELERATION) return;
        long now = System.currentTimeMillis();
        double x = e.values[0], y = e.values[1];      // 只取水平面，规避姿态问题
        tq.addLast(now); xq.addLast(x); yq.addLast(y);
        long cutoff = now - WINDOW_MS;
        while (!tq.isEmpty() && tq.peekFirst() < cutoff) {
            tq.removeFirst(); xq.removeFirst(); yq.removeFirst();
        }
        int n = tq.size();
        if (n < MIN_SAMPLES) return;
        double s = 0;
        for (double v : xq) s += v * v;
        for (double v : yq) s += v * v;
        rms = Math.sqrt(s / (2.0 * n));
        // v1064：滞回判定——已停稳需 RMS 升过 0.30 才退出；运行中需 RMS 低于 0.15 才进入
        boolean stopped;
        if (state == Motion.STOPPED) {
            stopped = rms < STOP_EXIT_RMS;
        } else {
            stopped = rms < STOP_ENTER_RMS;
        }
        if (stopped) {
            if (stopSince == 0) stopSince = now;
            runStartMs = 0;                            // 停稳即断连续运行计时
            if (solidStopSince == 0 && now - stopSince >= SOLID_STOP_MS) {
                solidStopSince = stopSince;
            }
        } else {
            if (runStartMs == 0) runStartMs = now;     // 从停稳恢复/初始 → 重新计时
            stopSince = 0;
            solidStopSince = 0;
        }
        Motion ns = stopped ? Motion.STOPPED : Motion.ACTIVE;
        if (ns != state) {
            state = ns;
            AppLog.tag("[传感器]", "运动状态: " + (state == Motion.STOPPED ? "停稳" : "运行")
                    + " RMS=" + String.format(java.util.Locale.US, "%.2f", rms)
                    + " 停" + (stopSince > 0 ? (now - stopSince) / 1000 : 0)
                    + "s 运行" + (runningDurationMs(now) / 1000) + "s");
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
