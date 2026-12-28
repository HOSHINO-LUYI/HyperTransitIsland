package com.xiaomi.transitisland.hook;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.libxposed.api.XposedInterface;

/**
 * 行程会话状态机：消费高德 103 卡 / 113 计划+实时，推演当前站/剩余站/里程碑，
 * 产出"行程快照 JSON"经 BridgeSender 发回主 App。
 *
 * 快照协议（与主 App LinkedTripAdapter 对应）：
 * {
 *   "v":1, "act":"plan|update|end",
 *   "segments":[{"line":"7号线","dir":"方向","color":"#86B81C","bus":false,
 *                "stations":["大学城南",...],"exit":"B口"}],
 *   "curSeg":0, "curStation":"大学城南", "remain":5,
 *   "status":"wait|next|cur|transfer|walk|arrive|final",
 *   "arrived":false, "endName":"美的大道", "walkText":"步行至 大学城南 · 900m"
 * }
 */
final class TripSession {

    private static volatile XposedInterface sApi;

    private static volatile boolean navigating = false;
    /** 113 type24 计划段（新段在前，最多保留 4 段） */
    private static final List<JSONObject> plans = new ArrayList<>();
    // v1.6.12：计划收到时刻——高德实测 113 type24 先于 103 bizBegin 到达，
    // bizBegin→newTrip 若清空计划，整段行程就只剩胶囊兜底（无站序）→ 岛冻结在首帧
    private static volatile long planAt = 0;
    /** v1.6.11：113 type24 计划根对象（segmentlist 的父级，含 endfootlength/endfoottime/epoi/spoi） */
    private static JSONObject planRoot;
    /** 103 卡胶囊（planData） */
    private static JSONArray capsules;
    private static JSONObject card;
    private static JSONObject live;

    private static String tripId = "";
    /** 当前乘车段索引（全局索引：胶囊计数中的乘车段序号） */
    private static int segNow = -1;
    private static int lastSegNow = -1;
    private static int lastRemain = -1;
    /** v1.1.5：本段 remain 首次减少时间（到站缓冲起点，5 秒内保持"到达当前站"） */
    private static long lastDropAt = 0;
    /** v1.3.3：当前站变化检测基线——高德 curStopName 切换（引擎到站判定）
     *  同样触发 5 秒"到达"缓冲，弥补 remain 更新滞后 */
    private static String lastCurStation = "";
    /** v1.3.3：高德站间进度（location.persent）——>0.005 视为已上车/离站，
     *  提前解除候车态（高德 remainStopNum 含步行段、更新慢，仅靠 remain 会挂住候车） */
    private static double lastPercent = -1.0;
    /** v1.1.5：换乘 hold 结束时间——段切换后 12 秒内保持"正在换乘"，
     *  防止高德提前切段导致"刚换乘就显示下一站" */
    private static long transferUntil = 0;
    private static int holdSeg = -1;

    /** 去重 + 限流 */
    private static String lastJson = "";
    private static long lastEmitAt = 0;
    private static final long MIN_INTERVAL = 5000;

    /** v1.3.2：高德完整原始数据（103 卡 root 原文 / 113 计划+实时 root 原文）——
     *  每次内容变化更新并重置 rawSent，随下一条快照上报（主 App 记入 RAW 日志，
     *  覆盖全部消息种类，不再只记"首次样本"） */
    private static String rawCard = "";
    private static String rawLive = "";
    private static boolean rawSent = true;

    private TripSession() {
    }

    static void init(XposedInterface api) {
        sApi = api;
    }

    static synchronized void channel(int biz, String name, String text) {
        try {
            if (biz == 103) {
                handleCard(name, text);
            } else if (biz == 113) {
                handleLive(text);
            }
        } catch (Throwable t) {
            log("channel fail: " + t);
        }
    }

    // ─────────────────────────── 103 行程卡 ───────────────────────────

    private static void handleCard(String name, String text) {
        try {
            if ("bizEnd".equals(name)) {
                navigating = false;
                emit("end", null);
                return;
            }
            if ("bizBegin".equals(name) || "bizBeginWithData".equals(name)) {
                if (!navigating) {
                    navigating = true;
                    newTrip();
                }
                return;
            }
            // sendMessage(text)
            JSONObject root = new JSONObject(text);
            // v1.3.2：103 行程卡完整原始返回——内容变化即更新并允许下次快照上报
            String rootStr = root.toString();
            if (!rootStr.equals(rawCard)) {
                rawCard = rootStr;
                rawSent = false;
            }
            JSONObject data = root.optJSONObject("cardData");
            if (data == null) return;
            JSONArray caps = data.optJSONArray("planData");
            if (caps != null && caps.length() > 0) {
                capsules = caps;
            }
            String title = data.optString("title");
            if (title.trim().isEmpty()) return;
            card = data;
            emit("update", null);
        } catch (Throwable t) {
            log("card fail: " + t);
        }
    }

    // ─────────────────────────── 113 计划 + 实时 ───────────────────────────

    private static void handleLive(String text) {
        try {
            JSONObject root = new JSONObject(text);
            // v1.3.2：113 完整原始返回——仅当包含计划/实时（type24/25）时更新，
            // 跳过 type=7 等杂项消息（避免记录无关样本）
            // v1.4.10：datas 兼容两种形态——旧版是"JSON 字符串"，若某版改成真数组也能读
            JSONArray datas;
            Object rawDatas = root.opt("datas");
            if (rawDatas instanceof JSONArray) {
                datas = (JSONArray) rawDatas;
            } else {
                datas = new JSONArray(root.optString("datas"));
            }
            for (int i = 0; i < datas.length(); i++) {
                JSONObject e = datas.optJSONObject(i);
                JSONObject d = e == null ? null : e.optJSONObject("data");
                if (d == null) continue;
                int type = e.optInt("type", -1);
                if (type == 24 || type == 25) {
                    String rootStr = root.toString();
                    if (!rootStr.equals(rawLive)) {
                        rawLive = rootStr;
                        rawSent = false;
                    }
                    break;
                }
            }
            for (int i = 0; i < datas.length(); i++) {
                JSONObject e = datas.optJSONObject(i);
                JSONObject d = e == null ? null : e.optJSONObject("data");
                if (d == null) continue;
                int type = e.optInt("type", -1);
                if (type == 24) {
                    // 计划段：替换式（高德同一行程重新规划时重发）
                    JSONArray segs = d.optJSONArray("segmentlist");
                    if (segs != null && segs.length() > 0) {
                        plans.clear();
                        planRoot = d;
                        planAt = System.currentTimeMillis();
                        for (int k = 0; k < segs.length(); k++) {
                            JSONObject seg = segs.optJSONObject(k);
                            if (seg != null && seg.optString("busid").length() > 0) {
                                plans.add(seg);
                            }
                        }
                        if (!plans.isEmpty()) {
                            emit("plan", null);
                            return;
                        }
                    }
                } else if (type == 25) {
                    live = d;
                    emit("update", null);
                }
            }
        } catch (Throwable t) {
            log("live fail: " + t);
        }
    }

    // ─────────────────────────── 会话 ───────────────────────────

    private static void newTrip() {
        tripId = "gd-" + System.currentTimeMillis();
        capsules = null;
        card = null;
        live = null;
        // v1.6.12：10 秒内刚收到的计划保留（type24 先于 bizBegin 的实测时序），
        // 否则清掉后整段行程只剩胶囊兜底段（无站序）→ 主 App「站序为空」冻结首帧
        if (System.currentTimeMillis() - planAt > 10000) {
            plans.clear();
            planRoot = null;
        }
        segNow = -1;
        // v1.6.12：首段不是换乘——lastSegNow 从 0 起，避免行程首帧被误判段切换
        // 而进入 30s「正在换乘」hold（实测首帧小岛显示"换乘"的根因之一）
        lastSegNow = 0;
        lastRemain = -1;
        lastDropAt = 0;
        lastCurStation = "";
        lastPercent = -1.0;
        transferUntil = 0;
        holdSeg = -1;
        lastJson = "";
        rawCard = "";
        rawLive = "";
        rawSent = true;
        log("new trip " + tripId);
    }

    // ─────────────────────────── 快照组装 ───────────────────────────

    private static void emit(String act, String endReason) {
        try {
            JSONObject snap = build(act, endReason);
            if (snap == null) return;
            String json = snap.toString();
            long now = System.currentTimeMillis();
            boolean important = "end".equals(act) || snap.optBoolean("arrived")
                    || "arrive".equals(snap.optString("status")) || "plan".equals(act);
            if (json.equals(lastJson) && !important && now - lastEmitAt < MIN_INTERVAL) {
                return;
            }
            lastJson = json;
            lastEmitAt = now;
            android.content.Context ctx = HookRoot.app();
            if (ctx == null) return;
            if ("end".equals(act)) {
                BridgeSender.end(ctx);
            } else {
                BridgeSender.send(ctx, json);
            }
        } catch (Throwable t) {
            log("emit fail: " + t);
        }
    }

    private static JSONObject build(String act, String endReason) {
        JSONObject o = new JSONObject();
        try {
            o.put("v", 1);
            o.put("act", act);
            o.put("tripId", tripId);
            o.put("endName", endName());
            // v1.3.2：完整原始返回随快照上报（内容变化即带下一次快照，
            // 主 App 记入 RAW 日志；覆盖 103 卡/计划/实时各消息种类）
            if (!rawSent && (!rawCard.isEmpty() || !rawLive.isEmpty())) {
                if (!rawCard.isEmpty()) o.put("rawCard", rawCard);
                if (!rawLive.isEmpty()) o.put("rawLive", rawLive);
                rawSent = true;
            }
            if ("end".equals(act)) {
                o.put("reason", endReason == null ? "navi end" : endReason);
                return o;
            }

            JSONArray segs = new JSONArray();
            List<Map<String, Object>> segList = new ArrayList<>();
            // v1.6.12：103 卡未到时按计划合成胶囊序列（步行/乘车/步行…），
            // 使 groupIndex→isWalk→walk 态在首帧就成立（否则首帧误判换乘/候车）
            if (capsules == null && !plans.isEmpty()) {
                capsules = synthCapsules();
            }
            int capIdx = currentCapsuleIndex();
            int rideIdx = capsuleToRide(capIdx); // 当前乘车段索引
            if (rideIdx >= 0) {
                segNow = rideIdx;
            }
            int curSeg = Math.max(0, segNow);
            if (curSeg > lastSegNow) {
                // v1.1.5：段切换（换乘）——重置本段 remain/缓冲状态，
                // 并进入换乘 hold（防"刚换乘就显示下一站"）；v1.3.0：12s→30s
                // （对齐 HMC AmapTransitMilestones DWELL_MS，与到站缓冲同量级）
                lastRemain = -1;
                lastDropAt = 0;
                transferUntil = System.currentTimeMillis() + 30000;
                holdSeg = curSeg;
                lastSegNow = curSeg;
            } else if (curSeg < lastSegNow) {
                // 高德回退段（罕见）——重置本段状态
                lastRemain = -1;
                lastDropAt = 0;
            }

            // 1) 乘车段（来自 113 type24 计划；缺失时用胶囊兜底 → 无站序文本模式）
            boolean fromPlan = !plans.isEmpty();
            int rideCount = countRideCapsules();
            int used = 0;
            for (int i = 0; i < rideCount; i++) {
                JSONObject seg = fromPlan && i < plans.size() ? plans.get(i) : null;
                JSONObject cap = rideCapsule(i);
                JSONObject out = new JSONObject();
                if (seg != null) {
                    out.put("line", seg.optString("bus_key_name"));
                    // v1.1.8：段 busid（HMC nextArrivals 用 live.subway[].lineId 匹配它）
                    out.put("busid", seg.optString("busid", ""));
                    String dir = seg.optString("directionName");
                    // v1.1.5：计划段无方向时用卡 subTitleItems 的方向文本兜底
                    // （HMC direction()：如"（美的大道方向）"→"美的大道方向"）
                    if (dir.isEmpty()) dir = cardDir();
                    out.put("dir", dir);
                    out.put("bus", seg.optInt("bustype", 2) != 2);
                    JSONArray st = new JSONArray();
                    JSONObject on = seg.optJSONObject("on_station");
                    JSONObject off = seg.optJSONObject("off_station");
                    JSONArray via = seg.optJSONArray("via_st_list");
                    if (on != null) st.put(on.optString("name"));
                    if (via != null) {
                        for (int k = 0; k < via.length(); k++) {
                            String v = via.optJSONObject(k) == null ? "" : via.optJSONObject(k).optString("name");
                            if (v.length() > 0) st.put(v);
                        }
                    }
                    if (off != null) st.put(off.optString("name"));
                    out.put("stations", st);
                    JSONObject outport = seg.optJSONObject("outport");
                    if (outport != null && outport.optString("name").length() > 0) {
                        out.put("exit", outport.optString("name"));
                    }
                    // v1.1.4：inport=本段进站口（如"支G口"/"4号口"），步行段小岛右侧显示
                    JSONObject inport = seg.optJSONObject("inport");
                    if (inport != null && inport.optString("name").length() > 0) {
                        out.put("enter", inport.optString("name"));
                    }
                } else if (cap != null) {
                    // 胶囊兜底：文本模式（线路名/方向已知，无站序）
                    out.put("line", cap.optString("text"));
                    out.put("dir", cap.optString("subText"));
                    out.put("bus", isWalk(cap)); // 兜底段按胶囊类型
                    out.put("stations", new JSONArray());
                } else {
                    continue;
                }
                String color = cap != null ? cap.optString("bgColor", "") : "";
                if (color.length() > 0) out.put("color", color);
                segs.put(out);
                segList.add(mapOf(out));
                used++;
            }
            if (segs.length() == 0) return null; // 无任何乘车段 → 不上岛
            o.put("segments", segs);

            // 2) 当前段 / 当前站 / 剩余站
            int safeSeg = Math.min(curSeg, segs.length() - 1);
            o.put("curSeg", safeSeg);
            // v1.3.9：tipType=16（即将到达/到站附近）时 curStopName=预告目标站
            // （终点前一站"即将到达 终点站"提醒期间 curStopName 已切到终点），
            // 若推进当前站，arrive 缓冲窗口内会显示"到达 终点站"（用户实测
            // 高德/百度在弹"即将到达"提醒后小岛"到达站"变下一站名）；
            // 预告不推进当前站——保持"到达 华新街"，驶出后真正到站数据再推进
            int arrivingTip = 0;
            if (live != null) {
                JSONObject ar2 = live.optJSONObject("arriveRemind");
                if (ar2 != null) arrivingTip = ar2.optInt("tipType", -1);
            }
            String curStation = currentStation();
            if (arrivingTip == 16 && lastCurStation != null && !lastCurStation.isEmpty()) {
                curStation = lastCurStation;
            }
            if (curStation != null && curStation.length() > 0) o.put("curStation", curStation);
            int remain = remaining();
            o.put("remain", Math.max(0, remain));
            // v1.1.5：remain 首次减少 = 列车离开上一站 → 记录缓冲起点；
            // 5 秒内 status 保持"到达当前站"，防高德提前减 remain 导致"提前刷新下一站"
            if (lastRemain >= 0 && remain < lastRemain && lastDropAt == 0) {
                lastDropAt = System.currentTimeMillis();
            }
            lastRemain = remain;
            // v1.3.3：当前站切换（引擎到站判定）同样触发 5 秒"到达"缓冲——
            // 高德 remainStopNum 更新滞后时（含步行段/弱信号），站名切换是更及时
            // 的到站信号，避免"已到站却直接显示下一站"
            // v1.3.7：无条件重置——高德 remain 可能提前减（车还没到站 remain 已减），
            // 缓冲被 remain 消耗后到站切换时已过期 → 直接跳"下一站"（用户实测
            // 高德到站无"到达"提示）；到站切换必须重新计时
            // v1.3.8：tipType=16（即将到达）是预告不是到站——预告不重置缓冲
            // v1.3.9：tipType=16 时 curStation 已回退为 lastCurStation（见上），
            // 此处重置判断自然失效（curStation==lastCurStation 不触发重置）
            if (curStation != null && curStation.length() > 0) {
                if (!curStation.equals(lastCurStation) && !lastCurStation.isEmpty()
                        && arrivingTip != 16) {
                    lastDropAt = System.currentTimeMillis();
                }
                lastCurStation = curStation;
            }
            // v1.3.3：站间进度基线（候车判定用，见 statusOf）
            if (card != null) {
                JSONObject loc = card.optJSONObject("location");
                if (loc != null && loc.has("persent")) {
                    lastPercent = loc.optDouble("persent", -1.0);
                }
            }

            // 3) 里程碑状态
            o.put("status", statusOf(segs, safeSeg, curStation, remain));
            o.put("arrived", arrived());
            // v1.1.5：高德 GPS 信号状态（0=弱信号，地下段定位差时用于岛上提示）
            if (card != null && card.has("gpsSignalStatus")) {
                o.put("gpsSignal", card.optInt("gpsSignalStatus", -1));
            }
            // v1.1.5：高德当前段进度（location.persent，0..1）
            if (card != null) {
                JSONObject loc = card.optJSONObject("location");
                if (loc != null && loc.has("persent")) o.put("percent", loc.optDouble("persent", -1.0));
            }
            // v1.1.4：卡层权威到达标记——高德卡 title"已到达"即行程结束，
            // 不受实时 remain 滞后影响（实测 remain 停在 5 但卡已"已到达四公里"）
            o.put("cardArrived", cardArrived());
            String walkText = walkText(segList, safeSeg);
            if (walkText != null) o.put("walkText", walkText);
            // v1.6.11：步行段权威信息（目的地 / 里程 / 耗时）——主 App 据此渲染
            // 「步行至 X」「共步行N米，M分钟」（对齐 HMC AmapTransitEntity.walk + walkTo）
            putWalkInfo(o, capIdx);
            // v1.1.8：候车态下一班车时刻；v1.3.0：多辆班次 + 公交 realtime.buses
            // （对齐 HMC AmapTransitShare.arrivals + waitingCard p()/q()）
            String[] ns = nextTrains(segs, safeSeg);
            if (ns[0].length() > 0) o.put("next", ns[0]);
            if (ns[1].length() > 0) o.put("next2", ns[1]);
            // v1.1.2：调试字段——高德原始关键值原样上报，主 App 打印，
            // 便于定位"当前站/剩余站/状态"被哪个字段污染
            try {
                JSONObject dbg = new JSONObject();
                if (live != null) {
                    JSONObject ar = live.optJSONObject("arriveRemind");
                    if (ar != null) {
                        dbg.put("curStopName", ar.optString("curStopName"));
                        dbg.put("remainStopNum", ar.optInt("remainStopNum", -1));
                        dbg.put("tipType", ar.optInt("tipType", -1));
                    }
                    JSONObject ld = live.optJSONObject("locationData");
                    if (ld != null) dbg.put("groupIndex", ld.optInt("groupIndex", -1));
                }
                if (card != null) {
                    JSONObject loc = card.optJSONObject("location");
                    if (loc != null) {
                        dbg.put("cardIndex", loc.optInt("index", -1));
                        dbg.put("cardRemain", loc.optInt("remainStations", -1));
                    }
                    dbg.put("cardTitle", card.optString("title"));
                }
                if (capsules != null && capsules.length() > 0
                        && capIdx >= 0 && capIdx < capsules.length()) {
                    JSONObject cap = capsules.optJSONObject(capIdx);
                    if (cap != null) {
                        dbg.put("capType", cap.optString("capsuleType"));
                        dbg.put("capText", cap.optString("text"));
                        dbg.put("capSub", cap.optString("subText"));
                    }
                }
                // v1.1.4：当前乘车段进站口（inport）——验证步行段入口显示
                if (segs.length() > 0 && safeSeg >= 0 && safeSeg < segs.length()) {
                    JSONObject segNow = segs.optJSONObject(safeSeg);
                    if (segNow != null) dbg.put("segEnter", segNow.optString("enter", ""));
                }
                o.put("dbg", dbg);
            } catch (Throwable ignored) {
            }
            return o;
        } catch (Throwable t) {
            log("build fail: " + t);
            return null;
        }
    }

    // ─────────────────────────── 推演 ───────────────────────────

    /** 当前胶囊索引：live.locationData.groupIndex（新版）→ 卡 location.index */
    private static int currentCapsuleIndex() {
        try {
            if (live != null) {
                JSONObject ld = live.optJSONObject("locationData");
                if (ld != null && ld.optInt("groupIndex", -1) >= 0) {
                    return ld.optInt("groupIndex");
                }
            }
            if (card != null) {
                JSONObject loc = card.optJSONObject("location");
                if (loc != null && loc.optInt("index", -1) >= 0) {
                    return loc.optInt("index");
                }
            }
            // v1.1.5：双源失效时用卡 mainText 匹配胶囊线路名（HMC index() 兜底）
            if (card != null && capsules != null) {
                String line = card.optString("mainText").trim();
                if (!line.isEmpty() && !card.optString("title").contains("步行")) {
                    for (int i = 0; i < capsules.length(); i++) {
                        JSONObject cap = capsules.optJSONObject(i);
                        if (cap != null && !isWalk(cap)
                                && line.equals(cap.optString("text").trim())) {
                            return i;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static int countRideCapsules() {
        if (capsules == null || capsules.length() == 0) return plans.isEmpty() ? 0 : plans.size();
        int n = 0;
        for (int i = 0; i < capsules.length(); i++) {
            if (!isWalk(capsules.optJSONObject(i))) n++;
        }
        return n;
    }

    /**
     * v1.6.12：103 卡缺席时按 113 计划合成胶囊序列，顺序与高德 planData 一致：
     * [首段步行?] + 乘车1 + [换乘步行?] + 乘车2 + … + [末段步行?]。
     * 步行胶囊 capsuleType="0"、subText=分钟数（与真实卡同口径），
     * 乘车胶囊 capsuleType="1"、text=bus_key_name。
     */
    private static JSONArray synthCapsules() {
        JSONArray arr = new JSONArray();
        try {
            for (int i = 0; i < plans.size(); i++) {
                JSONObject seg = plans.get(i);
                int foot = parseIntSafe(seg.optString("footlength", ""));
                int footSec = parseIntSafe(seg.optString("foottime", ""));
                if (foot > 0) {
                    JSONObject w = new JSONObject();
                    w.put("capsuleType", "0");
                    w.put("icon", "bus_foot_a");
                    w.put("text", "");
                    w.put("subText", String.valueOf(Math.max(1, (int) Math.ceil(footSec / 60d))));
                    arr.put(w);
                }
                JSONObject r = new JSONObject();
                r.put("capsuleType", "1");
                r.put("text", seg.optString("bus_key_name"));
                arr.put(r);
            }
            if (planRoot != null) {
                int endFoot = parseIntSafe(planRoot.optString("endfootlength", ""));
                if (endFoot > 0) {
                    JSONObject w = new JSONObject();
                    w.put("capsuleType", "0");
                    w.put("icon", "bus_foot_a");
                    w.put("text", "");
                    w.put("subText", String.valueOf(Math.max(1,
                            (int) Math.ceil(parseIntSafe(planRoot.optString("endfoottime", "")) / 60d))));
                    arr.put(w);
                }
            }
        } catch (Throwable t) {
            log("synthCapsules fail: " + t);
        }
        return arr;
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    private static JSONObject rideCapsule(int rideIdx) {
        if (capsules == null) return null;
        int n = -1;
        for (int i = 0; i < capsules.length(); i++) {
            JSONObject cap = capsules.optJSONObject(i);
            if (cap == null || isWalk(cap)) continue;
            n++;
            if (n == rideIdx) return cap;
        }
        return null;
    }

    /** 胶囊索引（含步行）→ 乘车段索引；-1 = 未知 */
    private static int capsuleToRide(int capIdx) {
        if (capIdx < 0 || capsules == null) return -1;
        int n = -1;
        for (int i = 0; i <= Math.min(capIdx, capsules.length() - 1); i++) {
            JSONObject cap = capsules.optJSONObject(i);
            if (cap == null || isWalk(cap)) continue;
            n++;
        }
        return n;
    }

    /** 步行胶囊识别：capsuleType "0" 或 icon 含 foot 或 text 含"步行" */
    private static boolean isWalk(JSONObject cap) {
        if (cap == null) return false;
        String type = cap.optString("capsuleType", "");
        if ("0".equals(type)) return true;
        String icon = cap.optString("icon", "");
        if (icon.contains("foot")) return true;
        String text = cap.optString("text", "");
        return text.contains("步行") || text.contains("走");
    }

    /** 当前站：live.arriveRemind.curStopName → 卡 titleItems */
    private static String currentStation() {
        try {
            if (live != null) {
                JSONObject ar = live.optJSONObject("arriveRemind");
                if (ar != null) {
                    String n = ar.optString("curStopName");
                    if (n.length() > 0) {
                        // v1.1.2：纯数字 = 站序而非站名（字段错位保护，实测高德偶发推"3"）
                        if (n.matches("\\d+")) {
                            log("curStopName 疑似站序: " + n + "，忽略");
                        } else {
                            return n;
                        }
                    }
                }
            }
            if (card != null) {
                JSONArray items = card.optJSONArray("titleItems");
                if (items != null && items.length() > 0) {
                    // v1.1.8：titleItems 是 RichText 对象数组 [{"text":"大学城南"}...]
                    // （高德 amap-transit-island.md 样例）——必须取 .text，
                    // optString(i) 会把对象 toString 成 JSON 乱码（实测小岛右侧
                    // 显示 {"text":"7站","color":"@C..."}）
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject it = items.optJSONObject(i);
                        String s = it == null ? "" : it.optString("text", "").trim();
                        if (s.length() == 0 || s.matches("\\d+")) continue;
                        // v1.6.14：候车/乘车初期 titleItems 是剩余站数播报
                        // （["7站","后"," · ","观音桥","出站"]），首项"N站"不是站名——
                        // 整组跳过，回退站序定位（上车站），修复"上车站 7站"
                        if (s.matches("\\d+站")) break;
                        if (s.equals("后") || s.equals("出站") || s.equals("下车")
                                || s.contains("·")) continue;
                        return s;
                    }
                }
                String t = card.optString("title");
                if (t.contains("下一站")) {
                    int p = t.indexOf("下一站");
                    if (p >= 0 && t.length() > p + 3) return t.substring(p + 3).trim();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * v1.3.0：当前乘车段下一班/第二班车时刻（对齐 HMC AmapTransitShare.arrivals）：
     *  - 地铁：live.subway[].lineId 匹配当前段 busid → tripTime[]（取前两辆）
     *  - 公交：live.realtime.buses[].line 匹配 busid → trip[].grade_words（sub_status 兜底）
     * 纯数字补"分钟"（HMC S()/u() 同逻辑）。
     * 返回 [第一辆, 第二辆]，无数据返回空串。
     */
    private static String[] nextTrains(JSONArray segs, int rideIdx) {
        String[] out = {"", ""};
        try {
            if (live == null || segs == null) return out;
            if (rideIdx < 0 || rideIdx >= segs.length()) return out;
            JSONObject segNow = segs.optJSONObject(rideIdx);
            String busid = segNow == null ? "" : segNow.optString("busid", "").trim();
            if (busid.isEmpty()) return out;
            boolean bus = segNow != null && segNow.optBoolean("bus", false);
            if (!bus) {
                JSONArray lines = live.optJSONArray("subway");
                if (lines == null) return out;
                for (int i = 0; i < lines.length(); i++) {
                    JSONObject line = lines.optJSONObject(i);
                    if (line == null) continue;
                    if (!busid.equals(line.optString("lineId", "").trim())) continue;
                    JSONArray times = line.optJSONArray("tripTime");
                    if (times == null || times.length() == 0) return out;
                    out[0] = fmtTime(times.optJSONObject(0), "mainTitle");
                    if (times.length() > 1) out[1] = fmtTime(times.optJSONObject(1), "mainTitle");
                    return out;
                }
            } else {
                JSONObject rt = live.optJSONObject("realtime");
                JSONArray buses = rt == null ? null : rt.optJSONArray("buses");
                if (buses == null) return out;
                for (int i = 0; i < buses.length(); i++) {
                    JSONObject b = buses.optJSONObject(i);
                    if (b == null) continue;
                    if (!busid.equals(b.optString("line", "").trim())) continue;
                    JSONArray trips = b.optJSONArray("trip");
                    if (trips == null || trips.length() == 0) {
                        // 无 trip 明细时用线路整体状态（如"即将进站"）
                        String st = b.optString("sub_status", "").trim();
                        if (!st.isEmpty()) out[0] = st;
                        return out;
                    }
                    out[0] = fmtTime(trips.optJSONObject(0), "grade_words");
                    if (trips.length() > 1) out[1] = fmtTime(trips.optJSONObject(1), "grade_words");
                    return out;
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** 班次文案：grade_words 空时 sub_status 兜底；纯数字补"分钟" */
    private static String fmtTime(JSONObject t, String key) {
        if (t == null) return "";
        String v = t.optString(key, "").trim();
        if (v.isEmpty()) v = t.optString("sub_status", "").trim();
        if (v.isEmpty()) return "";
        if (v.matches("\\d+")) v = v + "分钟";
        return v;
    }

    /** 剩余站数：地铁 prefer 卡 remainStations；公交 prefer live remainStopNum */
    private static int remaining() {
        try {
            if (live != null) {
                JSONObject ar = live.optJSONObject("arriveRemind");
                if (ar != null && ar.optInt("remainStopNum", -1) >= 0) {
                    return ar.optInt("remainStopNum");
                }
            }
            if (card != null) {
                JSONObject loc = card.optJSONObject("location");
                if (loc != null && loc.optInt("remainStations", -1) >= 0) {
                    return loc.optInt("remainStations");
                }
            }
            // 兜底：从"还有X站"/"X站"句子提取
            if (card != null) {
                String t = card.optString("title");
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*站").matcher(t);
                if (m.find()) return Integer.parseInt(m.group(1));
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static boolean arrived() {
        try {
            if (card != null && card.optBoolean("arrived")) return true;
            if (card != null) {
                String t = card.optString("title");
                if (t.contains("已到达") || t.contains("到达终点")) return true;
            }
            if (live != null) {
                JSONObject ar = live.optJSONObject("arriveRemind");
                // v1.1.2：tipType=48 需配合 remainStopNum<=0 才判到达——
                // 实测高德在行程早期偶发推 tipType=48，仅靠 tipType 会把
                // "刚发起行程"误判成"已到终点"（28 秒内 final 的根因）
                if (ar != null && ar.optInt("tipType", -1) == 48
                        && ar.optInt("remainStopNum", -1) <= 0) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** v1.1.4：卡层权威到达——card.arrived 或卡 title 含"已到达/到达终点"。
     * 与 arrived() 的区别：不要求实时 remain<=0（到站瞬间实时数据可能滞后）。 */
    private static boolean cardArrived() {
        try {
            if (card != null && card.optBoolean("arrived")) return true;
            if (card != null) {
                String t = card.optString("title");
                if (t.contains("已到达") || t.contains("到达终点")) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** 里程碑状态推演（v1.1.5：对齐 HMC 里程碑——候车/到站缓冲/换乘hold；
     *  v1.3.3：到站缓冲输出独立 "arrive" 态——小岛显示"到达 X"，行进 cur 才转 next） */
    private static String statusOf(JSONArray segs, int curSeg, String curStation, int remain) {
        if (arrived()) return "final";
        // 步行段（乘车段前导/换乘间步行）
        if (capsules != null) {
            int capIdx = currentCapsuleIndex();
            // v1.6.12：行程首帧双源都缺时按胶囊 0 判定（计划首段是步行就走 walk），
            // 不再落到 wait/transfer（实测首帧小岛"换乘"的另一根因）
            if (capIdx < 0 && segNow <= 0
                    && (lastCurStation == null || lastCurStation.isEmpty())) {
                capIdx = 0;
            }
            if (capIdx >= 0 && capIdx < capsules.length() && isWalk(capsules.optJSONObject(capIdx))) {
                return "walk";
            }
        }
        long now = System.currentTimeMillis();
        // 换乘 hold：段切换后 30 秒内保持"正在换乘"
        // （防"刚换乘上新车却已显示下一站"——高德段切换可能早于实际发车）
        if (curSeg == holdSeg && now < transferUntil) return "transfer";
        if (remain <= 0) return "arrive";
        // 候车态：本段 remain 从未减少 且 站间进度未推进 = 还没离开起点站（等车中）。
        // v1.3.3：站间进度 persent>0.005（已上车/离站）即使 remain 未减也算行进，
        // 避免高德 remainStopNum 更新慢导致"上车后一直显示候车"
        if (lastDropAt == 0) {
            if (lastPercent >= 0 && lastPercent <= 0.005) return "wait";
            if (lastPercent < 0) return "wait";
        }
        // 到站缓冲：remain 刚减少 / 当前站刚切换 5 秒内保持"到达当前站"，
        // 防高德提前减 remain 导致"还没到站就刷新下一站"
        if (now - lastDropAt < 5000) return "arrive";
        if (remain == 1) return "next";
        return "cur";
    }

    /** v1.1.5：卡 subTitleItems 中的方向文本（如"（美的大道方向）"）→"美的大道方向" */
    private static String cardDir() {
        try {
            if (card != null) {
                JSONArray items = card.optJSONArray("subTitleItems");
                if (items != null) {
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject it = items.optJSONObject(i);
                        if (it == null) continue;
                        String t = it.optString("text").trim();
                        if (t.contains("方向")) {
                            return t.replace("（", "").replace("）", "")
                                    .replace("(", "").replace(")", "");
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String endName() {
        try {
            if (plans != null && !plans.isEmpty()) {
                JSONObject last = plans.get(plans.size() - 1);
                JSONObject off = last.optJSONObject("off_station");
                if (off != null && off.optString("name").length() > 0) return off.optString("name");
            }
            if (card != null) {
                String t = card.optString("title");
                int p = t.indexOf("到达");
                if (p >= 0 && t.length() > p + 2) {
                    String tail = t.substring(p + 2).replaceAll("[，。\\s]", "");
                    if (tail.length() > 0) return tail;
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** 步行提示文案：当前步行胶囊的 subText（如 "步行至大学城南 · 900m"） */
    private static String walkText(List<Map<String, Object>> segList, int curSeg) {
        try {
            if (capsules != null) {
                int capIdx = currentCapsuleIndex();
                if (capIdx >= 0 && capIdx < capsules.length() && isWalk(capsules.optJSONObject(capIdx))) {
                    JSONObject cap = capsules.optJSONObject(capIdx);
                    String sub = cap.optString("subText", "");
                    String text = cap.optString("text", "");
                    // v1.1.2：步行胶囊 subText/text 可能是纯数字/极短占位（实测为"3"），
                    // 直接当站名会渲染成"当前站 3"。有效文案要求 ≥2 字且非纯数字。
                    String raw = sub.length() >= 2 && !sub.matches("[\\d\\s]+") ? sub
                            : (text.length() >= 2 && !text.matches("[\\d\\s]+") ? text : "");
                    if (raw.length() > 0) {
                        if (raw.length() > 20) raw = raw.substring(0, 20);
                        return raw;
                    }
                    log("步行胶囊文案无效（subText=" + sub + " text=" + text + "），回退「步行中」");
                    return "步行中";
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * v1.6.11：步行段权威信息（对齐 HMC AmapTransitEntity.walk / AmapTransitCard.walkTo）。
     *
     * walkSeg  该步行段之后的第一个乘车段下标；-1 = 末段步行（步行去目的地）；-2 = 无计划未知
     * walkTo   步行目的地：下一乘车段上车站（on_station.name）；末段为行程目的地（epoi.name）
     * walkLen  步行里程（米）——乘车段的 footlength；末段取计划 endfootlength
     * walkTime 步行耗时（秒）——乘车段的 foottime；末段取计划 endfoottime；
     *          两者都缺时用步行胶囊 subText 的分钟数 ×60 兜底
     *
     * 只有当前胶囊确实是步行胶囊时才上报；其它状态不下发这三个字段。
     */
    private static void putWalkInfo(JSONObject o, int capIdx) {
        try {
            if (capsules == null || capIdx < 0 || capIdx >= capsules.length()) return;
            JSONObject cap = capsules.optJSONObject(capIdx);
            if (cap == null || !isWalk(cap)) return;

            int nextRide = capsuleToRide(capIdx) + 1;
            String to = "";
            String len = "";
            String time = "";
            int walkSeg;
            if (plans.isEmpty()) {
                // 无 113 计划：上车站/里程都拿不到，只能从卡标题或胶囊文案里取地名
                walkSeg = -2;
                to = placeFromWalkText(card == null ? "" : card.optString("title"));
                if (to.isEmpty()) to = placeFromWalkText(cap.optString("text", ""));
                if (to.isEmpty()) to = placeFromWalkText(cap.optString("subText", ""));
            } else if (nextRide >= 0 && nextRide < plans.size()) {
                JSONObject seg = plans.get(nextRide);
                walkSeg = nextRide;
                len = clean(seg.optString("footlength", ""));
                time = clean(seg.optString("foottime", ""));
                JSONObject on = seg.optJSONObject("on_station");
                if (on != null) to = clean(on.optString("name", ""));
            } else {
                // 末段步行：目的地 = 计划 epoi（无 epoi 时回退卡标题里的地名）
                walkSeg = -1;
                if (planRoot != null) {
                    len = clean(planRoot.optString("endfootlength", ""));
                    time = clean(planRoot.optString("endfoottime", ""));
                    JSONObject epoi = planRoot.optJSONObject("epoi");
                    if (epoi != null) to = clean(epoi.optString("name", ""));
                }
                if (to.trim().isEmpty()) {
                    to = placeFromWalkText(card == null ? "" : card.optString("title"));
                }
            }
            // v1.6.12：步行进行中优先用实时剩余步行距离/耗时（locationData 的
            // groupRemainDistance/groupRemainTime，仅当前 group 就是该步行胶囊时），
            // 比计划全程 footlength 更贴近"还要走多少"；实测 434 米 / 361 秒
            if (live != null) {
                JSONObject ld = live.optJSONObject("locationData");
                if (ld != null && ld.optInt("groupIndex", -1) == capIdx) {
                    int rd = ld.optInt("groupRemainDistance", 0);
                    int rt = ld.optInt("groupRemainTime", 0);
                    if (rd > 0 && rd <= 20000) len = String.valueOf(rd);
                    if (rt > 0 && rt <= 7200) time = String.valueOf(rt);
                }
            }
            // 胶囊 subText 是分钟数（如"13"）时兜底耗时
            String sub = clean(cap.optString("subText", ""));
            if (time.trim().isEmpty() && sub.matches("\\d+")) {
                time = String.valueOf(Integer.parseInt(sub) * 60);
            }
            o.put("walkSeg", walkSeg);
            o.put("walkTo", clean(to));
            o.put("walkLen", clean(len));
            o.put("walkTime", clean(time));
        } catch (Throwable t) {
            log("putWalkInfo fail: " + t);
        }
    }

    /** org.json 的 optString 遇到 JSON null 会返回字符串 "null"，这里统一当空值处理 */
    private static String clean(String s) {
        if (s == null) return "";
        String t = s.trim();
        return "null".equalsIgnoreCase(t) ? "" : t;
    }

    /** 从「步行至 X」「已到达 X」文案里取地名（无计划时的兜底），去掉「· 900m」之类的尾巴 */
    private static String placeFromWalkText(String t) {
        if (t == null) return "";
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(?:已到达|步行至)\\s*(.+)$").matcher(t.trim());
            if (!m.find()) return "";
            String v = m.group(1).trim();
            int dot = v.indexOf('·');
            if (dot > 0) v = v.substring(0, dot).trim();
            int sep = v.indexOf('，');
            if (sep > 0) v = v.substring(0, sep).trim();
            // 纯数字（站序/分钟数）不是地名
            return v.matches("[\\d\\s]+") ? "" : v;
        } catch (Throwable ignored) {
            return "";
        }
    }

    // ─────────────────────────── 工具 ───────────────────────────

    private static Map<String, Object> mapOf(JSONObject o) {
        Map<String, Object> m = new LinkedHashMap<>();
        try {
            for (String k : new String[]{"line", "dir", "color", "bus", "exit", "enter"}) {
                if (o.has(k)) m.put(k, o.opt(k));
            }
        } catch (Throwable ignored) {
        }
        return m;
    }

    private static void log(String msg) {
        HookRoot.log(msg);
    }
}
