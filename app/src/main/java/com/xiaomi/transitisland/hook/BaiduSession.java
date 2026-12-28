package com.xiaomi.transitisland.hook;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * v1.2.1：百度联动模式行程会话（双数据源合并）。
 *
 * 数据源 1（权威推进）：onDoRemind(BusSolutionBindData, RouteCache, gpsWeak)
 *  —— 定位事件驱动，每次推进刷新。提取：
 *      · RouteCache.getBusStationBeanList() → 完整站序（跨段全站）
 *      · BusSolutionBindData.getBindStationBean() → 当前站（定位判定权威）
 *      · getRemainStopCountInStep() → 剩余站数
 *      · isWaitingStatus() / isDeviation() / bindStatus4DuHelper → 状态
 *      · OEMUtil.getInstance() → 线路名/方向/线路色（与百度岛内同源）
 *
 * 数据源 2（展示细节）：onGuide(OEMGuideData)
 *  —— 换乘/步行/出口/候车等 OEMGuideData 细节覆盖（不覆盖权威站序/当前站）。
 *
 * 数据源 3（结束）：onNavEnd() → BridgeSender.end
 *
 * 输出 v=2 精简快照，但站序为完整站序（与高德 v=1 对齐轨道线显示）。
 */
final class BaiduSession {

    private static final String OEM_UTIL = "com.baidu.baidumaps.route.busnavi.util.OEMUtil";

    /** v1.3.9：百度进程 ClassLoader（requestEnd 反射反向控制用） */
    static volatile ClassLoader sCl = null;

    private static volatile boolean navigating = false;
    private static String tripId = "";
    /** 完整站序（routeCache 权威） */
    private static final List<String> stations = new ArrayList<>();
    /** 当前段信息 */
    private static String line = "", dir = "", color = "", endName = "";
    private static boolean isSubway = false;
    /** 权威当前站 / 剩余 / 状态 / GPS */
    private static String curStation = "";
    /** v1.3.3：站序单调推进锚点——百度定位匹配在到站后可能回退到上一站
     *  （虚拟定位快进/弱信号抖动），curStation 只前进不后退 */
    private static int maxCurIdx = -1;
    /** v1.3.5：绑定状态（bindStatus4DuHelper）——NEXT_STATION 时 bindBean=即将到的站
     *  （下一站本身），ARRIVE/NEAR/行进时 bindBean=当前站，willStation 据此区分 */
    private static String bindStatus = "";
    private static int remain = 0;
    private static String status = "wait";
    private static boolean arrived = false;
    private static int gpsSignal = 1;
    /** 展示细节（onGuide 覆盖） */
    private static String exit = "", walkText = "", next = "";
    // v1.6.12：百度步行段里程/耗时（从 routeCache 当前步行 step 反射探测），
    // 供主 App 渲染「步行N米 · M分钟」副行（与高德口径一致）
    private static int walkMeters = 0, walkSeconds = 0;
    /** 去重（内容变化即发；LinkedTripAdapter 另有 8s 兜底） */
    private static String lastKey = "";
    private static long lastEmitAt = 0;
    /** v1.2.2：到站缓冲——到达某站后保持"到达"显示，约 5 秒后变为显示下一站 */
    private static long arriveHoldUntil = 0;
    private static final long ARRIVE_HOLD_MS = 5000;
    /** v1.3.2：百度完整原始数据（bindData/routeCache/guide 显式字段 dump）——
     *  每次内容变化更新并重置 rawSent，随下一条快照上报（覆盖全部消息种类） */
    private static JSONObject rawFull = null;
    private static boolean rawSent = true;

    private BaiduSession() {
    }

    // ─────────────────────────── 数据源 1：定位事件权威推进 ───────────────────────────

    static synchronized void onDoRemind(Object bindData, Object routeCache, boolean gpsWeak) {
        try {
            if (bindData == null || routeCache == null) return;

            // v1.3.2：完整原始数据——bindData/routeCache 显式 dump，每次变化更新
            if (rawFull == null) rawFull = new JSONObject();
            rawFull.put("bindData", bindDataDump(bindData));
            rawFull.put("routeCache", routeCacheDump(routeCache));
            rawSent = false;

            // 1) 完整站序
            List<String> names = stationList(routeCache);
            if (names.isEmpty()) return;
            stations.clear();
            stations.addAll(names);
            endName = names.get(names.size() - 1);

            // 2) 当前绑定站（等车时用 waitingStationBean，否则 bindStationBean）
            boolean waiting = boolField(bindData, "isWaitingStatus", false);
            Object bindBean = waiting ? invoke(bindData, "getWaitingStationBean")
                    : invoke(bindData, "getBindStationBean");
            if (bindBean == null) {
                // v1.3.4：步行段兜底——百度在步行期无绑定站（未进站），
                // stepType==5 时从 routeCache 解析步行目的地 → walk 态，
                // 不依赖百度 START 卡的 stepIndex==0 条件（虚拟定位/换乘场景也适用）
                if (intField(bindData, "getStepType", -1) == 5) {
                    probeWalkMetrics(bindData, routeCache);
                    onWalkStep(walkTarget(bindData, routeCache));
                }
                return;
            }
            String curName = strField(bindBean, "getName", "");
            if (curName.length() > 0) {
                // v1.3.3：站序单调前进——到站后百度定位匹配可能回退到上一站，
                // 保持已到达的最远站（避免"刚过站又显示下一站=上一站后一位"）
                int idx = stations.indexOf(curName);
                if (idx >= 0 && idx < maxCurIdx) {
                    // 回退：保持最远站
                    curStation = stations.get(maxCurIdx);
                } else {
                    curStation = curName;
                    if (idx >= 0) maxCurIdx = idx;
                }
            }

            // 3) 剩余站数（本段）
            // v1.6.73：百度「起点候车」帧的 getRemainStopCountInStep 恒为 0（还没上车，
            // 本段尚未消耗任何站），直接采信会让主 App 判成"已到达终点"→ 岛 5 秒后
            // 自动收起（真机日志：wait cur=四公里站 idx=0 remain=0 → 到达终点 5 秒后
            // 收起）。站序已是权威全序时，用站序剩余（size-1-idx）兜底纠正。
            int remainNow = intField(bindData, "getRemainStopCountInStep", -1);
            if (remainNow > 0) {
                remain = remainNow;
            } else if (remainNow == 0 || remain <= 0) {
                int idxNow = curStation.length() == 0 ? -1 : stations.indexOf(curStation);
                int remainByStations = (idxNow >= 0 && idxNow < stations.size() - 1)
                        ? stations.size() - 1 - idxNow : 0;
                remain = Math.max(remainNow, remainByStations);
                if (remainByStations > 0 && remainNow <= 0) {
                    log("remain 修正：百度字段=" + remainNow + " 站序剩余=" + remainByStations
                            + " cur=" + curStation + " idx=" + idxNow + "/" + stations.size());
                }
            }

            // 4) 状态（等车 > 偏航 > bindStatus；v1.2.2 加到站 5 秒缓冲）
            String st = "next";
            boolean dev = boolField(bindData, "isDeviation", false);
            if (dev) {
                // 偏航：保持上一状态（百度会在偏航时也调 doRemind）
            } else if (waiting) {
                st = "wait";
            } else {
                String bs = enumName(invoke(bindBean, "getBindStatus4DuHelper"));
                bindStatus = bs;
                long now = System.currentTimeMillis();
                if ("ARRIVE_STATION".equals(bs) || "ARRIVE_STATION_BY_POSITION".equals(bs)) {
                    // 到站：显示"到达X站"，并开启 5 秒缓冲
                    st = remain <= 0 ? "final" : "arrive";
                    arrived = remain <= 0;
                    arriveHoldUntil = now + ARRIVE_HOLD_MS;
                } else if (now < arriveHoldUntil) {
                    // 车已离开本站但缓冲未结束：继续显示"到达X站"
                    st = remain <= 0 ? "final" : "arrive";
                    arrived = remain <= 0;
                } else if ("NEAR_STATION".equals(bs) || "NEAR_STATION_BY_POSITION".equals(bs)
                        || "NEXT_STATION".equals(bs) || "NEXT_STATION_BY_POSITION".equals(bs)) {
                    // 缓冲结束/行进中：显示"下一站"信息（willStation 提供）
                    st = "next";
                } else {
                    st = "next";
                }
            }
            status = st;

            // 5) GPS 弱信号（百度导航引擎判定，权威）
            gpsSignal = gpsWeak ? 0 : 1;

            // 6) 线路/方向/颜色（OEMUtil 与百度岛内同源）
            Object oem = invokeStatic(OEM_UTIL, "getInstance");
            if (oem != null) {
                String l = strField2(oem, "getLineNameDesc", bindBean, routeCache);
                String d = strField2(oem, "getDirectionDesc", bindBean, routeCache);
                String c = strField2(oem, "getLineColorDesc", bindBean, routeCache);
                if (l.length() > 0) line = l;
                if (d.length() > 0) dir = d;
                String nc = normColor(c);
                if (nc.length() > 0) color = nc;
                isSubway = boolField2(oem, "isSubWayType", bindBean, routeCache, isSubway);
            }

            emit("update");
        } catch (Throwable t) {
            log("onDoRemind fail: " + t);
        }
    }

    // ─────────────────────────── 数据源 2：OEMGuideData 展示细节 ───────────────────────────

    static synchronized void onGuide(Object data) {
        try {
            int st = intField(data, "getStatus", -1);
            if (st < 0) return;
            // v1.3.2：完整原始数据——OEMGuideData 显式 24 字段 dump，每次变化更新
            if (rawFull == null) rawFull = new JSONObject();
            rawFull.put("guide", guideDump(data));
            rawSent = false;
            // 结束（OEMGuideData status=0，与 onNavEnd 双保险）
            if (st == 0) {
                if (navigating) {
                    navigating = false;
                    BridgeSender.end(HookRoot.app());
                    log("oem end (status=0)");
                }
                return;
            }
            // 开始导航（v1.3.4：首段步行——naviStartDesc="步行至xxx" 时进入 walk 态，
            // 对齐高德"步行至 X（1号口）"；无步行描述才候车）
            if (st == 1) {
                newTrip();
                navigating = true;
                String startDesc = strField(data, "getNaviStartDesc", "");
                if (startDesc.contains("步行至")) {
                    walkText = startDesc;
                    status = "walk";
                    curStation = startDesc.replace("步行至", "").trim();
                    if (curStation.length() == 0) curStation = startDesc;
                } else {
                    status = "wait";
                }
                // lineNameDesc="乘轨道交通3号线"/"乘坐轨道交通3号线" → 存线路名
                // （START 卡的 getLineName 字段为空，线路名只在 lineNameDesc）
                String ld = strField(data, "getLineNameDesc", "")
                        .replace("乘坐", "").replace("乘", "").trim();
                if (ld.length() > 0 && line.length() == 0) line = ld;
                emit("plan");
                return;
            }
            if (!navigating) {
                newTrip();
                navigating = true;
                emit("plan");
            }
            // v1.2.2：OEMGuideData 覆盖线路名/方向/线路色（百度岛内同源，最可靠）
            //         ——doRemind 里 OEMUtil 反射失败的兜底，地铁公交通用
            try {
                String ln = strField(data, "getLineName", "");
                if (ln.length() > 0) line = ln;
                String dc = strField(data, "getDirectionDesc", "");
                if (dc.length() > 0) dir = dc;
                String lc = normColor(strField(data, "getLineNameColor", ""));
                if (lc.length() > 0) color = lc;
            } catch (Throwable ignored) {
            }
            // 展示细节（不覆盖权威站序/当前站/剩余）
            switch (st) {
                case 2: // 换乘
                    String trans = strField(data, "getTransferNameDesc", "");
                    if (trans.length() > 0) walkText = "换乘 " + trans;
                    status = "transfer";
                    emit("update");
                    break;
                case 3: // 即将到站（will 由站序提供，此处仅留痕）
                    break;
                case 4: // 步行
                    String walkEnd = strField(data, "getWalkToEndDesc", "");
                    String port = strField(data, "getmExitPort", "");
                    walkText = buildWalk(walkEnd, port);
                    status = "walk";
                    emit("update");
                    break;
                case 5: // 终点站
                    arrived = true;
                    status = remain <= 0 ? "final" : "arrive";
                    String p = cleanExit(strField(data, "getmExitPort", ""));
                    if (p.length() > 0) exit = p;
                    emit("update");
                    break;
                case 7: // 候车
                    String wt = strField(data, "getWaiteTime", "");
                    if (wt.length() > 0) next = wt;
                    emit("update");
                    break;
                default: // 6 行进中 / 8 偏航：权威以 doRemind 为准
                    break;
            }
        } catch (Throwable t) {
            log("onGuide fail: " + t);
        }
    }

    // ─────────────────────────── 数据源 3：结束 ───────────────────────────

    /** v1.6.14：OEMUtil 返回值钩（百度自绘岛同源）——线路名/方向/线路色/地铁判定。
     *  反射直调签名失配时的权威兜底：百度 UI 每次渲染都会调这些 getter。 */
    static synchronized void onOemDesc(String method, Object out) {
        try {
            if (out == null || method == null) return;
            if ("isSubWayType".equals(method)) {
                if (out instanceof Boolean) isSubway = (Boolean) out;
                return;
            }
            String v = String.valueOf(out).trim();
            if (v.length() == 0 || "null".equals(v)) return;
            if ("getLineNameDesc".equals(method)) {
                String l = v.replace("乘坐", "").replace("乘", "").trim();
                if (l.length() > 0) line = l;
            } else if ("getDirectionDesc".equals(method)) {
                dir = v;
            } else if ("getLineColorDesc".equals(method)) {
                String nc = normColor(v);
                if (nc.length() > 0) color = nc;
            }
        } catch (Throwable ignored) {
        }
    }

    /** v1.3.4：百度步行段事件（START 卡 / OEMUtil hook / doRemind 兜底三路汇总）
     *  → walk 态：小岛左"步行至"右"站名"，对齐高德步行段显示 */
    static synchronized void onWalkStep(String text) {
        try {
            if (text == null || text.length() == 0) return;
            if (!navigating) {
                // 轻量初始化：不调 newTrip()（会清空站序）——doRemind 步行兜底
                // 路径已先填充完整站序，这里只补会话标识
                navigating = true;
                if (tripId.length() == 0) tripId = "bd-" + System.currentTimeMillis();
            }
            walkText = text;
            status = "walk";
            String pure = text.replace("步行至", "").trim();
            if (pure.length() > 0) curStation = pure;
            emit("update");
        } catch (Throwable t) {
            log("onWalkStep fail: " + t);
        }
    }

    /** v1.3.4：步行目的地文案——OEMUtil.getFirstStepRemind/getSecondStepRemind
     *  优先（与百度 START 卡同源，首段/换乘步行），失败则从 routeCache 解析
     *  下一公交 step 的起点站（"步行至X"） */
    private static String walkTarget(Object bindData, Object routeCache) {
        Object oem = invokeStatic(OEM_UTIL, "getInstance");
        if (oem != null) {
            String s = strField2(oem, "getFirstStepRemind", bindData, routeCache);
            if (s.length() == 0) s = strField2(oem, "getSecondStepRemind", bindData, routeCache);
            if (s.length() > 0) return s;
        }
        try {
            Object route = invoke(routeCache, "getRoute");
            if (route == null) return "步行中";
            Object legs = invoke1(route, "getLegs", 0);
            if (legs == null) return "步行中";
            int stepCount = intField(legs, "getStepsCount", -1);
            int idx = intField(bindData, "getStepIndex", -1);
            if (stepCount <= 0 || idx < 0 || idx + 1 >= stepCount) return "步行中";
            Object steps = invoke1(legs, "getSteps", idx + 1);
            if (steps == null) return "步行中";
            Object step = invoke1(steps, "getStep", 0);
            if (step == null) return "步行中";
            Object vehicle = invoke(step, "getVehicle");
            String startName = vehicle == null ? "" : strField(vehicle, "getStartName", "");
            if (startName.length() > 0) return "步行至" + startName;
            String stepName = strField(step, "getName", "");
            if (stepName.length() > 0) return stepName;
        } catch (Throwable t) {
            log("walkTarget fail: " + t);
        }
        return "步行中";
    }

    /**
     * v1.6.12：百度步行段里程/耗时——当前步行 step（stepType==5 时的 stepIndex）
     * 反射探测距离/时间 getter（百度各版本命名不一，逐个试，取第一个正数）。
     * 探测不到保持 0：主 App 副行回退原文案，不会显示假数字。
     */
    private static void probeWalkMetrics(Object bindData, Object routeCache) {
        try {
            Object route = invoke(routeCache, "getRoute");
            if (route == null) return;
            Object legs = invoke1(route, "getLegs", 0);
            if (legs == null) return;
            int idx = intField(bindData, "getStepIndex", -1);
            if (idx < 0) return;
            Object steps = invoke1(legs, "getSteps", idx);
            if (steps == null) return;
            Object step = invoke1(steps, "getStep", 0);
            if (step == null) return;
            int m = probeInt(step, "getDistance", "getDist", "getLength", "getFootLength");
            int s = probeInt(step, "getTime", "getDuration", "getCost", "getFootTime", "getSeconds");
            //  sanity：步行段不可能超过 20km / 2h，超出视为取错字段（如时间戳）
            if (m > 0 && m <= 20000) walkMeters = m;
            if (s > 0 && s <= 7200) walkSeconds = s;
            // 只有距离没有时间：按步行 80 米/分钟推算（标注为约，主 App 渲染"步行约N分钟"）
            if (walkMeters > 0 && walkSeconds <= 0) {
                walkSeconds = Math.max(60, (int) Math.ceil(walkMeters / 80d) * 60);
            }
            log("walk metrics: m=" + walkMeters + " s=" + walkSeconds);
        } catch (Throwable t) {
            log("probeWalkMetrics fail: " + t);
        }
    }

    /** 逐个试无参 int getter，返回第一个正数；都没有返回 0 */
    private static int probeInt(Object o, String... names) {
        for (String n : names) {
            int v = intField(o, n, -1);
            if (v > 0) return v;
        }
        return 0;
    }

    static synchronized void onNavEnd() {
        try {
            if (navigating) {
                navigating = false;
                // v1.3.9：对齐高德——高德到终点后岛保持"已到达"约 5 秒（autoEndRunnable）
                // 才自动收起；百度 onNavEnd 若立即 end 会瞬间消失（用户实测）。
                // 延迟 5 秒再发结束，期间岛保持最后快照（已到达/最后站点）。
                final android.os.Handler h = new android.os.Handler(
                        android.os.Looper.getMainLooper());
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            BridgeSender.end(HookRoot.app());
                            log("nav end (onNavEnd, delayed 5s)");
                        } catch (Throwable t) {
                            log("onNavEnd delayed end fail: " + t);
                        }
                    }
                }, 5000);
            }
        } catch (Throwable t) {
            log("onNavEnd fail: " + t);
        }
    }

    /**
     * v1.3.9：反向结束百度导航——主 App 点岛上"结束行程"→ 显式广播到百度主进程
     * exported receiver（GalaxyProvider，BaiduHook.hookEndEntry 拦截）→ 调用这里。
     * 优先权威结束：BusOemGuideManager.INSTANCE.onNavEndUpdate(USER_CANCEL)
     * （百度"用户取消导航"路径，会触发 r1.a.onNavEnd → 我们的 hook 收结束 →
     * 延迟 5 秒收岛，与地图 APP 同步）；失败兜底 OEMUtil.stopBusNaviOrRemind()。
     */
    static boolean requestEnd() {
        try {
            ClassLoader cl = sCl;
            if (cl == null) {
                log("requestEnd: no classloader");
                return false;
            }
            try {
                Class<?> mgr = Class.forName(
                        "com.baidu.baidumaps.route.busnavi.oem.BusOemGuideManager", false, cl);
                Object inst = mgr.getField("INSTANCE").get(null);
                Class<?> reason = Class.forName(
                        "com.baidu.baidumaps.route.busnavi.oem.NaviEndReason", false, cl);
                Object uc = reason.getField("USER_CANCEL").get(null);
                mgr.getMethod("onNavEndUpdate", reason).invoke(inst, uc);
                log("requestEnd: BusOemGuideManager.onNavEndUpdate(USER_CANCEL) ok");
                return true;
            } catch (Throwable t) {
                log("requestEnd OEM guide fail: " + t);
            }
            try {
                Class<?> u = Class.forName(OEM_UTIL, false, cl);
                u.getMethod("stopBusNaviOrRemind").invoke(null);
                log("requestEnd fallback: OEMUtil.stopBusNaviOrRemind ok");
                return true;
            } catch (Throwable t2) {
                log("requestEnd fallback fail: " + t2);
            }
        } catch (Throwable t3) {
            log("requestEnd fail: " + t3);
        }
        return false;
    }

    // ─────────────────────────── 快照 ───────────────────────────

    private static void emit(String act) {
        try {
            JSONObject o = new JSONObject();
            o.put("v", 2);
            o.put("act", act);
            o.put("tripId", tripId);
            o.put("endName", endName);

            JSONObject seg = new JSONObject();
            seg.put("line", line);
            seg.put("dir", dir);
            if (color.length() > 0) seg.put("color", color);
            seg.put("bus", !isSubway);
            JSONArray sts = new JSONArray();
            for (String s : stations) {
                if (s.length() > 0) sts.put(s);
            }
            if (sts.length() == 0 && curStation.length() > 0) sts.put(curStation);
            seg.put("stations", sts);
            JSONArray segs = new JSONArray();
            segs.put(seg);
            o.put("segments", segs);

            o.put("curSeg", 0);
            if (curStation.length() > 0) o.put("curStation", curStation);
            o.put("will", willStation());
            o.put("remain", Math.max(0, remain));
            o.put("status", status);
            o.put("arrived", arrived);
            if (exit.length() > 0) o.put("exit", exit);
            if (walkText.length() > 0) o.put("walkText", walkText);
            // v1.6.12：步行段里程/耗时随快照下发（主 App 渲染「步行N米 · M分钟」）
            if ("walk".equals(status)) {
                if (walkMeters > 0) o.put("walkLen", String.valueOf(walkMeters));
                if (walkSeconds > 0) o.put("walkTime", String.valueOf(walkSeconds));
            }
            if (next.length() > 0) o.put("next", next);
            o.put("gpsSignal", gpsSignal);

            // v1.3.2：完整原始数据随快照上报（内容变化即带下一次快照，
            // 主 App 记 RAW 日志；覆盖 bindData/routeCache/guide 各消息种类）
            if (!rawSent && rawFull != null) {
                o.put("rawFull", rawFull.toString());
                rawSent = true;
            }

            String json = o.toString();
            long now = System.currentTimeMillis();
            boolean important = "final".equals(status) || "arrive".equals(status)
                    || "transfer".equals(status) || "walk".equals(status) || "wait".equals(status)
                    || "plan".equals(act);
            String key = curStation + "|" + remain + "|" + status + "|" + stations.size();
            if (json.equals(lastKey) && !important && now - lastEmitAt < 5000) {
                return;
            }
            lastKey = json;
            lastEmitAt = now;
            android.content.Context ctx = HookRoot.app();
            if (ctx == null) return;
            BridgeSender.send(ctx, json);
            log("send: " + status + " cur=" + curStation + " will=" + willStation()
                    + " remain=" + remain + " stations=" + stations.size()
                    + " line=" + line + " dir=" + dir + " gps=" + gpsSignal);
        } catch (Throwable t) {
            log("emit fail: " + t);
        }
    }

    /** 下一站（v1.3.7：回滚状态感知——百度 NEXT_STATION/NEAR_STATION/ARRIVE_STATION
     *  的 bindBean 都是"当前定位匹配站"（RAW 证实：NEXT 南坪时 bindBean=南坪=当前站），
     *  下一站一律=站序中 bindBean 后一位） */
    private static String willStation() {
        if (curStation.length() == 0) return "";
        int i = stations.indexOf(curStation);
        if (i >= 0 && i + 1 < stations.size()) return stations.get(i + 1);
        return "";
    }

    private static void newTrip() {
        tripId = "bd-" + System.currentTimeMillis();
        stations.clear();
        line = "";
        dir = "";
        color = "";
        endName = "";
        isSubway = false;
        curStation = "";
        maxCurIdx = -1;
        bindStatus = "";
        remain = 0;
        status = "wait";
        arrived = false;
        gpsSignal = 1;
        exit = "";
        walkText = "";
        walkMeters = 0;
        walkSeconds = 0;
        next = "";
        lastKey = "";
        lastEmitAt = 0;
        arriveHoldUntil = 0;
        rawFull = null;
        rawSent = true;
    }

    // ─────────────────────────── 反射工具 ───────────────────────────

    /** v1.3.2：OEMGuideData 显式 24 字段 dump（逆向确认的完整字段表，
     *  逐字段提取，比通用反射枚举更可靠——部分 getter 在无状态下会抛异常被跳过） */
    private static JSONObject guideDump(Object data) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("status", intField(data, "getStatus", -1));
        o.put("isVibrate", boolField(data, "getIsVibrate", false));
        o.put("naviStartDesc", strField(data, "getNaviStartDesc", ""));
        o.put("lineNameDesc", strField(data, "getLineNameDesc", ""));
        o.put("isTransfer", boolField(data, "getIsTransfer", false));
        o.put("isSubWay", boolField(data, "getIsSubWay", false));
        o.put("stationName", strField(data, "getStationName", ""));
        o.put("lineName", strField(data, "getLineName", ""));
        o.put("lineNameColor", strField(data, "getLineNameColor", ""));
        o.put("transferNameDesc", strField(data, "getTransferNameDesc", ""));
        o.put("directionDesc", strField(data, "getDirectionDesc", ""));
        o.put("willDesc", strField(data, "getWillDesc", ""));
        o.put("willStationNameDesc", strField(data, "getWillStationNameDesc", ""));
        o.put("mExitPort", strField(data, "getmExitPort", ""));
        o.put("walkToEndDesc", strField(data, "getWalkToEndDesc", ""));
        o.put("remainStopCount", intField(data, "getRemainStopCount", -1));
        o.put("lastLineName", strField(data, "getLastLineName", ""));
        o.put("lastStationLineColor", strField(data, "getLastStationLineColor", ""));
        o.put("lastStationType", strField(data, "getLastStationType", ""));
        o.put("lastLastLineName", strField(data, "getLastLastLineName", ""));
        o.put("lastLastStationLineColor", strField(data, "getLastLastStationLineColor", ""));
        o.put("lastLastStationType", strField(data, "getLastLastStationType", ""));
        o.put("waiteTime", strField(data, "getWaiteTime", ""));
        Object bean = invoke(data, "getBusStationBean");
        if (bean != null) o.put("busStationBean", beanDump(bean));
        return o;
    }

    /** BusSolutionBindData 显式 dump（定位推进权威字段） */
    private static JSONObject bindDataDump(Object b) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("isWaitingStatus", boolField(b, "isWaitingStatus", false));
        o.put("isDeviation", boolField(b, "isDeviation", false));
        o.put("remainStopCountInStep", intField(b, "getRemainStopCountInStep", -1));
        Object bind = invoke(b, "getBindStationBean");
        if (bind != null) o.put("bindStationBean", beanDump(bind));
        Object wait = invoke(b, "getWaitingStationBean");
        if (wait != null) o.put("waitingStationBean", beanDump(wait));
        return o;
    }

    /** RouteCache 显式 dump（完整站序权威来源） */
    private static JSONObject routeCacheDump(Object rc) throws JSONException {
        JSONObject o = new JSONObject();
        List<String> names = stationList(rc);
        JSONArray a = new JSONArray();
        for (String n : names) a.put(n);
        o.put("busStationBeanList", a);
        return o;
    }

    /** 站点 bean 一层展开（站名 + 绑定状态） */
    private static JSONObject beanDump(Object bean) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("name", strField(bean, "getName", ""));
        o.put("bindStatus4DuHelper", enumName(invoke(bean, "getBindStatus4DuHelper")));
        return o;
    }

    /** routeCache.getBusStationBeanList() → 站名列表（有序去重） */
    private static List<String> stationList(Object routeCache) {
        List<String> out = new ArrayList<>();
        try {
            Object list = invoke(routeCache, "getBusStationBeanList");
            if (list instanceof List) {
                for (Object b : (List<?>) list) {
                    if (b == null) continue;
                    String n = strField(b, "getName", "");
                    if (n.length() == 0) continue;
                    if (out.isEmpty() || !out.get(out.size() - 1).equals(n)) out.add(n);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String enumName(Object e) {
        if (e == null) return "";
        try {
            Method m = e.getClass().getMethod("name");
            Object v = m.invoke(e);
            return v == null ? "" : String.valueOf(v);
        } catch (Throwable t) {
            return "";
        }
    }

    private static Object invokeStatic(String cls, String method) {
        try {
            Class<?> c = Class.forName(cls);
            Method m = c.getMethod(method);
            return m.invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object invoke(Object o, String name) {
        try {
            Method m = o.getClass().getMethod(name);
            return m.invoke(o);
        } catch (Throwable t) {
            return null;
        }
    }

    /** v1.3.4：带 int 参数方法调用（getLegs(0)/getSteps(n)/getStep(n)） */
    private static Object invoke1(Object o, String name, int arg) {
        try {
            for (Method m : o.getClass().getMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != 1) continue;
                Class<?> p = m.getParameterTypes()[0];
                if (p == int.class || p == Integer.class) return m.invoke(o, arg);
            }
        } catch (Throwable t) {
        }
        return null;
    }

    private static int intField(Object o, String name, int def) {
        try {
            Object v = invoke(o, name);
            return v instanceof Number ? ((Number) v).intValue() : def;
        } catch (Throwable t) {
            return def;
        }
    }

    private static String strField(Object o, String name, String def) {
        try {
            Object v = invoke(o, name);
            return v == null ? def : String.valueOf(v);
        } catch (Throwable t) {
            return def;
        }
    }

    private static boolean boolField(Object o, String name, boolean def) {
        try {
            Object v = invoke(o, name);
            return v instanceof Boolean ? (Boolean) v : def;
        } catch (Throwable t) {
            return def;
        }
    }

    /** v1.2.2：宽松双参方法调用——按方法名+参数个数匹配（避免参数类型不匹配失败） */
    private static String strField2(Object o, String name, Object a, Object b) {
        try {
            for (Method m : o.getClass().getMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != 2) continue;
                Object v = m.invoke(o, a, b);
                return v == null ? "" : String.valueOf(v);
            }
        } catch (Throwable t) {
        }
        return "";
    }

    private static boolean boolField2(Object o, String name, Object a, Object b, boolean def) {
        try {
            for (Method m : o.getClass().getMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != 2) continue;
                Object v = m.invoke(o, a, b);
                if (v instanceof Boolean) return (Boolean) v;
            }
        } catch (Throwable t) {
        }
        return def;
    }

    /** 出口清理：百度 "(X口出)" / "X口出" → "X号口" */
    private static String cleanExit(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        s = s.replace("(", "").replace(")", "").replace("出", "").trim();
        if (s.length() == 0) return "";
        if (s.matches("\\d+")) s = s + "号口";
        return s;
    }

    /** 步行文案："步行至" + 出口（几号口），无出口用 walkToEndDesc */
    private static String buildWalk(String walkEnd, String exitPort) {
        String e = cleanExit(exitPort);
        if (e.length() > 0) return "步行至 " + e;
        if (walkEnd != null && walkEnd.length() > 0) return walkEnd;
        return "步行中";
    }

    /** 线路色归一化：FF8C00 / 0xFF8C00 / #FF8C00 → #FF8C00 */
    private static String normColor(String c) {
        if (c == null) return "";
        String s = c.trim();
        if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        if (s.startsWith("#")) s = s.substring(1);
        if (s.length() == 6 || s.length() == 8) return "#" + s;
        return "";
    }

    private static void log(String msg) {
        HookRoot.log(msg);
    }
}
