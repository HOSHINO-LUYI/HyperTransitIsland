package com.xiaomi.transitisland;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * v1.1.0：高德联动模式 → 上岛适配器。
 * 把 hook 层发来的"行程快照 JSON"翻译为主 App 的 NavState + RouteConfig，
 * 直接复用 IslandSender.send() 完整上岛链路（焦点通知/大岛/小组件/换乘提示/自动结束）。
 *
 * 快照 → 模型的关键映射：
 *  - 全程站序 = 各乘车段站序拼接（换乘站去重）
 *  - curIndex（0-based）= 当前段起始全局索引 + 段内当前站位置
 *  - remainStations = 当前段剩余 + 后续段全部站数（高德只给当前段实时）
 *  - xferAt/xferLine/xferDir = 段边界（复用既有换乘提示/弹大岛逻辑）
 *  - planLineColors = 各段高德线路色（胶囊 bgColor）
 */
public final class LinkedTripAdapter {

    private static volatile String lastKey = "";
    private static volatile long lastSendAt = 0;
    /** v1.3.1：RAW 日志去重基线（同一份原始数据只记一次，防兜底轮询重复记录）；
     *  v1.3.3：按来源（高德/百度）分别去重与节流，双源互不干扰 */
    private static volatile String lastRawKeyGd = "", lastRawKeyBd = "";
    private static volatile long lastRawTsGd = 0, lastRawTsBd = 0;

    // v1.6.13：联动静默看门狗——地图进程内结束/被杀后 hook 不再推快照，
    // 60s 无新快照且岛仍挂着 → 自动 onEnd 收岛（撤通知/小组件/手表），
    // 兜底"百度内结束行程后岛不消失"（结束 hook 多路失效时的最后保险）
    private static final android.os.Handler silenceHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private static volatile Context silenceCtx;
    private static volatile long lastSnapAt = 0;
    // v1.6.73：看门狗超时按状态区分。百度在「起点/换乘站候车」且位置不动时
    // 不会周期性推帧（真机：wait 帧后 60s 无新帧 → 岛被判"行程已结束"自动收起，
    // 乘客在站台等车超过 1 分钟时必然误杀）。候车/未上车态放宽到 10 分钟。
    private static final long SILENCE_MS = 60000L;
    private static final long SILENCE_WAIT_MS = 600000L;

    private static long silenceTimeoutMs() {
        NavState cur = IslandSender.current;
        boolean waiting = cur != null && ("wait".equals(cur.milestone) || cur.boarding);
        return waiting ? SILENCE_WAIT_MS : SILENCE_MS;
    }

    private static final Runnable silenceRunnable = new Runnable() {
        @Override
        public void run() {
            try {
                Context c = silenceCtx;
                NavState cur = IslandSender.current;
                if (c == null || cur == null || !cur.active || cur.ended) return;
                long limit = silenceTimeoutMs();
                long idle = System.currentTimeMillis() - lastSnapAt;
                if (idle < limit) {
                    // 状态变了（如候车 → 行驶中）就按新的更短/更长阈值重新计时
                    silenceHandler.removeCallbacks(this);
                    silenceHandler.postDelayed(this, Math.min(limit - idle, SILENCE_MS));
                    return;
                }
                AppLog.w("LinkedTrip: " + (limit / 1000) + "s 无地图快照（milestone="
                        + cur.milestone + " boarding=" + cur.boarding + "），判定行程已结束，自动收岛");
                onEnd(c);
            } catch (Throwable t) {
                AppLog.e("silence watchdog: " + t);
            }
        }
    };

    private static void armSilence(Context ctx) {
        silenceCtx = ctx.getApplicationContext();
        lastSnapAt = System.currentTimeMillis();
        silenceHandler.removeCallbacks(silenceRunnable);
        silenceHandler.postDelayed(silenceRunnable, SILENCE_MS);
    }

    // v1.6.67：用户手动点「结束行程」后的抑制窗口——主 App 已乐观收岛并向地图
    // 进程发了结束指令，但地图里的旧帧可能还在路上（1~3s 一帧），
    // 若不抑制会把岛重新顶出来（表现为"点了结束又自己回来"）。
    // 窗口内丢弃同一来源的行程帧（act=end 除外），窗口过后仍收到帧则视为
    // 地图内导航没结束成功，卡片自动恢复，用户可再点一次。
    private static volatile long suppressUntil = 0;
    private static volatile String suppressPkg = "";
    private static final long SUPPRESS_MS = 12000;

    static void suppressAfterManualEnd(String pkg) {
        suppressUntil = System.currentTimeMillis() + SUPPRESS_MS;
        suppressPkg = pkg == null ? "" : pkg;
        lastKey = "";
        AppLog.i("LinkedTrip: 手动结束 → 抑制 " + suppressPkg + " 旧快照 12s");
    }

    private LinkedTripAdapter() {
    }

    /** 行程快照（act=plan/update）→ 上岛 */
    static void onTrip(Context ctx, String json) {
        try {
            if (!AppPrefs.isLinkedMode(ctx)) {
                AppLog.i("LinkedTrip: 非联动模式，忽略地图快照");
                return;
            }
            try {
                if (suppressUntil > 0 && System.currentTimeMillis() < suppressUntil) {
                    String act = "";
                    boolean baidu = json != null && json.contains("\"v\":2");
                    try {
                        act = new JSONObject(json).optString("act", "");
                    } catch (Throwable ignored) {
                    }
                    if (!"end".equals(act)) {
                        AppLog.i("LinkedTrip: 抑制窗口内丢弃快照 act=" + act
                                + " src=" + suppressPkg + " baidu=" + baidu);
                        return;
                    }
                }
            } catch (Throwable ignored) {
            }
            armSilence(ctx); // v1.6.13：每帧快照重置静默看门狗
            JSONObject o = new JSONObject(json);
            // v1.2.0：百度精简快照（v=2）走独立分支——百度只给当前站/下一站/剩余站，
            // 无完整站序，不适用高德的"站序拼接+换乘边界"推演
            if (o.optInt("v", 1) == 2) {
                TripOrigin.set(TripOrigin.PKG_BAIDU);
                // v1.6.72：来源持久化——App 进程被系统回收后 TripOrigin 内存态丢失，
                // 「结束行程」会退回"默认高德"从而发错广播（真机出现过百度行程却去结束
                // 高德）。落盘后进程重启也能按正确包名路由。
                AppPrefs.setTripOriginPkg(ctx, TripOrigin.PKG_BAIDU);
                handleBaidu(ctx, o);
                return;
            }
            TripOrigin.set(TripOrigin.PKG_AMAP);
            AppPrefs.setTripOriginPkg(ctx, TripOrigin.PKG_AMAP);
            String act = o.optString("act", "update");
            // v1.1.1：高德中途重新规划（新计划）→ 清去重基线，新快照必然发送，
            // 避免 plans 整体替换后因 key 相同被误丢弃（行程跳变/不刷新）
            if ("plan".equals(act)) {
                lastKey = "";
                lastSendAt = 0;
            }
            // v1.3.1：完整原始返回（仅首条快照携带）→ RAW 日志（同内容只记一次 + 10s 节流）
            String rawCard = o.optString("rawCard", "");
            String rawLive = o.optString("rawLive", "");
            if (!rawCard.isEmpty() || !rawLive.isEmpty()) {
                String rawKey = rawCard + "|" + rawLive;
                long now2 = System.currentTimeMillis();
                if (!rawKey.equals(lastRawKeyGd) && now2 - lastRawTsGd >= 10000) {
                    AppLog.tagRaw("高德",
                            "=== 103 行程卡 root ===\n" + rawCard
                                    + "\n=== 113 计划+实时 root ===\n" + rawLive);
                    lastRawKeyGd = rawKey;
                    lastRawTsGd = now2;
                }
            }
            JSONArray segs = o.optJSONArray("segments");
            if (segs == null || segs.length() == 0) {
                AppLog.w("LinkedTrip: 无乘车段快照 act=" + act);
                return;
            }

            // ── 1) 拼全程站序 + 段边界 + 线路色 ──
            List<String> stations = new ArrayList<>();
            List<Integer> xAt = new ArrayList<>();
            List<String> xLine = new ArrayList<>();
            List<String> xDir = new ArrayList<>();
            List<Boolean> xBus = new ArrayList<>();
            int[] colors = new int[segs.length()];
            int[] segStarts = new int[segs.length()];
            int[] segLens = new int[segs.length()];

            for (int i = 0; i < segs.length(); i++) {
                JSONObject seg = segs.optJSONObject(i);
                JSONArray st = seg.optJSONArray("stations");
                colors[i] = parseColor(seg.optString("color", ""));
                int segStart = stations.size();
                boolean firstStationRecorded = false;
                if (st != null) {
                    for (int k = 0; k < st.length(); k++) {
                        String name = st.optString(k).trim();
                        if (name.isEmpty()) continue;
                        if (stations.isEmpty() || !stations.get(stations.size() - 1).equals(name)) {
                            stations.add(name);
                        }
                        if (!firstStationRecorded) {
                            // 相邻乘车段的换乘站同名，去重后不会重复 add；
                            // 该段真实起点仍是当前最后一个站（换乘站），不能用去重前 size。
                            segStart = stations.size() - 1;
                            firstStationRecorded = true;
                        }
                    }
                }
                segStarts[i] = segStart;
                segLens[i] = st == null ? 0 : st.length();
                if (i < segs.length() - 1) {
                    JSONObject next = segs.optJSONObject(i + 1);
                    int xIdx = stations.size() - 1;
                    if (xIdx >= 0) {
                        xAt.add(xIdx);
                        xLine.add(next == null ? "" : next.optString("line"));
                        xDir.add(next == null ? "" : next.optString("dir"));
                        xBus.add(next != null && next.optBoolean("bus"));
                    }
                }
            }
            if (stations.isEmpty()) {
                AppLog.w("LinkedTrip: 站序为空（计划未就绪）");
                return;
            }
            String[] all = stations.toArray(new String[0]);

            // 当前段 / 当前站 / 剩余
            int curSeg = Math.min(Math.max(0, o.optInt("curSeg", 0)), segs.length() - 1);
            String curStation = o.optString("curStation", "");
            int remain = Math.max(0, o.optInt("remain", 0));
            int curIndex = locate(stations, segStarts, segLens, curSeg, curStation, remain);

            // 剩余站数 = 当前段剩余（含当前站？高德 remain = 到本段终点剩余站数）+ 后续段站数
            JSONObject curSegObj = segs.optJSONObject(curSeg);
            boolean curBus = curSegObj != null && curSegObj.optBoolean("bus");
            int remainToEnd = remain + tailStations(segs, curSeg);
            remainToEnd = Math.min(Math.max(0, remainToEnd), all.length - 1 - curIndex);

            // ── 2) RouteConfig ──
            int[] xAtArr = new int[xAt.size()];
            String[] xLineArr = new String[xAt.size()];
            String[] xDirArr = new String[xAt.size()];
            boolean[] xBusArr = new boolean[xAt.size()];
            for (int i = 0; i < xAt.size(); i++) {
                xAtArr[i] = xAt.get(i);
                xDirArr[i] = xDir.get(i);
                xLineArr[i] = RouteConfig.displayLine(xLine.get(i), xDirArr[i]);
                xBusArr[i] = xBus.get(i);
            }
            JSONObject curSegJ = segs.optJSONObject(curSeg);
            String rawCurLine = curSegJ == null ? "" : curSegJ.optString("line");
            String curDir = curSegJ == null ? "" : curSegJ.optString("dir");
            String curLine = RouteConfig.displayLine(rawCurLine, curDir);
            String endName = all[all.length - 1];
            RouteConfig route = new RouteConfig(
                    curLine + " → " + endName,
                    curLine, curDir, all,
                    defaultLegs(all.length), 0, -1, endName, curBus,
                    xAtArr, xLineArr, xDirArr, xBusArr);
            route.planLineColors = colors;

            // ── 3) NavState ──
            NavState s = new NavState();
            s.active = true;
            s.lineName = curLine;
            s.direction = curDir;
            s.isBus = curBus;
            s.curStation = curStation.isEmpty() ? (curIndex < all.length ? all[curIndex] : all[0]) : curStation;
            s.curIndex = curIndex;
            s.totalStations = all.length;
            s.remainStations = remainToEnd;
            s.upcoming = slice(all, curIndex + 1);
            s.remainMinutes = Math.max(1, remainToEnd * 2);
            s.eta = etaFromNow(s.remainMinutes);
            s.fare = 0;
            // v1.1.5：高德 gpsSignalStatus==0 = 弱信号（地下段定位差），
            // 岛上显示"信号弱"标记（FocusParamBuilder 渲染）
            s.signalWeak = o.optInt("gpsSignal", -1) == 0;
            // v1.1.8：候车态下一班车时刻（高德 live.subway tripTime）；v1.3.0：第二班
            s.next = o.optString("next", "");
            s.next2 = o.optString("next2", "");
            // v1.1.8：当前段出站口（到站卡出口 chip，HMC arrivalCard）
            s.exit = curSegJ == null ? "" : curSegJ.optString("exit", "");
            s.endName = endName;
            // v1.1.9：下一段线路（换乘卡右槽 chip）——联动快照 segments[curSeg+1].line
            if (curSeg + 1 < segs.length()) {
                JSONObject nsSeg = segs.optJSONObject(curSeg + 1);
                String nsLine = nsSeg == null ? "" : nsSeg.optString("line", "");
                String nsDir = nsSeg == null ? "" : nsSeg.optString("dir", "");
                s.nextLine = RouteConfig.displayLine(nsLine, nsDir);
                s.nextLineBus = nsSeg != null && nsSeg.optBoolean("bus", false);
            }
            // 换乘 hold/段切换瞬间 curSeg 可能已经是换入段，segments[curSeg+1] 不再是本次
            // 换入线；此时按当前换乘点的 xferLine 回填右槽线路。
            if ((s.nextLine == null || s.nextLine.isEmpty()) && xAtArr != null) {
                for (int i = 0; i < xAtArr.length; i++) {
                    if (xAtArr[i] == curIndex && i < xLineArr.length) {
                        s.nextLine = xLineArr[i];
                        if (i < xBusArr.length) s.nextLineBus = xBusArr[i];
                        break;
                    }
                }
            }
            s.xferText = buildXferText(xAtArr, xLineArr, xDirArr, all, curIndex);

            String status = o.optString("status", "cur");
            // v1.1.6：HMC 式里程碑（wait/next/cur/transfer/arrive/final/walk）
            //  → 小岛左侧状态词与 ticker 据此决策
            // v1.3.3：行进态（cur）统一为 next——小岛"到站→到达X（5秒缓冲）→
            //  下一站+站名"，与百度联动显示逻辑一致（用户明确要求）
            //  v1.3.3b：到站缓冲独立"arrive"态保留——5 秒内显示"到达 X"，
            //  只有"行进中的 cur"转 next，不再把到站缓冲也吞成"下一站"
            if ("cur".equals(status)) status = "next";
            boolean rawArrived = o.optBoolean("arrived", false);
            boolean cardArrived = o.optBoolean("cardArrived", false);
            int rawRemain = o.optInt("remain", 0);
            boolean lastRideSeg = curSeg >= segs.length() - 1;
            // 换乘站到站时高德卡 title/arrived 也可能是“已到达 X”。
            // 只有最后一个乘车段允许进入终到；中间段归一化为到站，随后由步行/换乘帧接管。
            if (!lastRideSeg
                    && ("final".equals(status) || rawArrived)
                    && (cardArrived || rawRemain <= 0)) {
                status = "arrive";
                // 全程剩余仍包含换乘后区间（如南湖→四公里），不能清零；
                // 用显式标记告诉渲染层这是“当前乘车段到站/换乘站到达”，而非全程终到。
                s.segmentArrived = true;
            }
            s.milestone = status;
            String walkText = o.optString("walkText", "");
            // v1.1.4：卡层权威到达（cardArrived）不要求 remain<=0——高德实时数据
            // 在到站瞬间可能滞后（实测 remain 停在 5 但卡 title 已"已到达四公里"），
            // 仅靠 remain 会把终点卡在上一站；实时 tipType=48 仍需 remain 双确认
            boolean finalFlag = lastRideSeg
                    && ("final".equals(status) || rawArrived)
                    && (cardArrived || rawRemain <= 0);
            if (finalFlag) {
                s.remainStations = 0;
                s.curIndex = all.length - 1;
                s.curStation = endName;
                s.upcoming = new String[0];
                // v1.1.4：终点段 outport（出站口）尽量用上——"已到达X，请从Y口出站"
                String exitHint = curSegJ == null ? "" : curSegJ.optString("exit", "");
                s.xferText = exitHint.isEmpty()
                        ? "已到达终点站 " + endName
                        : "已到达终点站 " + endName + "，请从" + exitHint + "出站";
                s.boarding = false;
                // v1.1.8：终点卡左槽="" 右槽="已到达"（HMC finalCard）；exit 供出口提示
                s.milestone = "final";
                if (!s.exit.isEmpty()) s.exit = exitHint;
            } else if ("walk".equals(status)) {
                // 步行（进站/换乘/末段）：未在车上，位置=该步行段之后的乘车段起点，
                // 剩余=该起点到终点全程站数——不再依赖高德 remain 倒推（实测
                // remain 在步行期与真实位置错位，导致"刚发起就显示过了几站"）
                //
                // v1.6.11：步行目的地与里程改为对齐 HMC（AmapTransitCard.walkTo / walkSummary）：
                //  - 目的地 = 该步行段之后的第一个乘车段上车站（hook walkTo），
                //    末段步行 = 行程目的地（epoi）；不再把进/出站口当目的地
                //    （此前把 type24 的 enter/outport 名当目的地，公交站会显示成"中"）
                //  - 里程/耗时 = 该乘车段的 footlength/foottime（末段 endfoot*）
                int walkSeg = o.optInt("walkSeg", -2);
                boolean finalWalk = walkSeg == -1;
                // 没有任何乘车段（无 113 计划）时按末段步行处理，避免 segStarts 越界
                boolean noSegs = segStarts.length == 0;
                int walkIdx = (walkSeg >= 0 && walkSeg < segStarts.length) ? walkSeg : Math.max(0, curSeg);
                int segStart = (finalWalk || noSegs)
                        ? Math.max(0, all.length - 1)
                        : segStarts[Math.min(walkIdx, segStarts.length - 1)];
                String walkTo = o.optString("walkTo", "").trim();
                s.lineName = "步行";
                // 目的地优先级：hook 权威值 → 该乘车段上车站 → 步行文案纯站名
                String dest = walkTo;
                if (dest.isEmpty() && !finalWalk && !noSegs && segStart >= 0 && segStart < all.length) {
                    dest = all[segStart];
                }
                if (dest.isEmpty()) {
                    String pure = walkText.replace("步行至", "").replace("步行", "").trim();
                    // 纯数字/单字/纯端口名不是可读目的地
                    dest = (pure.isEmpty() || pure.length() < 2 || pure.matches("[\\d\\s]+"))
                            ? "步行中" : pure;
                }
                s.curStation = dest;
                s.walkTo = dest;
                s.walkMeters = parseIntSafe(o.optString("walkLen", ""));
                s.walkSeconds = parseIntSafe(o.optString("walkTime", ""));
                // 进站口只作为副行补充提示，且必须是"X口"形态（公交的"中/中门"不算）
                String port = curSegJ == null ? "" : curSegJ.optString("enter", "");
                if (!port.matches("(\\d+号口|支?[A-Za-z]{1,2}口)")) port = parseExit(walkText);
                s.walkPort = port;
                s.curIndex = segStart;
                s.remainStations = (finalWalk || noSegs) ? 0 : Math.max(0, all.length - 1 - segStart);
                s.upcoming = (finalWalk || noSegs) ? new String[0] : slice(all, segStart + 1);
                s.xferText = walkText.isEmpty() ? "步行中" : walkText;
                s.boarding = true;
            } else if ("transfer".equals(status)) {
                String transferLine = s.nextLine;
                if ((transferLine == null || transferLine.isEmpty()) && curSeg + 1 < segs.length()) {
                    JSONObject nextSeg = segs.optJSONObject(curSeg + 1);
                    transferLine = RouteConfig.displayLine(
                            nextSeg == null ? "" : nextSeg.optString("line"),
                            nextSeg == null ? "" : nextSeg.optString("dir"));
                }
                s.xferText = "正在换乘 " + (transferLine == null ? "" : transferLine);
            }
            // v1.1.3：进站未上车态——当前站=乘车段起点（刚进站/等车），
            // 小岛右/大岛行1显示"线路+方向"；高德站名推进后自动退出
            // v1.1.6：wait（候车）= remain 从未减少，显式 boarding
            // v1.3.8：boarding 仅 wait 态——起点站 NEXT/行进中 curIndex==segStart
            // 不再误判候车（高德/百度在起点站 NEXT 时显示"方向+起点站"像没上车，
            // 应显示"下一站 Y"；候车观感只由 wait 态表达）
            if (!finalFlag && !"walk".equals(status)) {
                s.boarding = "wait".equals(status);
            }

            // 去重：同 key 且 8 秒内跳过——停车等待/弱信号期高德可能连续推相同
            // 快照，直接按 key 丢弃会把"到站后不刷新"复现成常态；
            // 到站/换乘/结束/新计划等关键状态不受时间窗限制，强制发送
            String key = s.curIndex + "|" + s.curStation + "|" + s.remainStations + "|" + status;
            long now = System.currentTimeMillis();
            boolean important = "final".equals(status) || "arrive".equals(status)
                    || "transfer".equals(status) || "plan".equals(act);
            if (key.equals(lastKey) && !important && now - lastSendAt < 8000) return;
            lastKey = key;
            lastSendAt = now;

            AppLog.i("LinkedTrip: " + status + " seg=" + curSeg + " cur=" + s.curStation
                    + " idx=" + curIndex + "/" + all.length + " remain=" + s.remainStations
                    + " line=" + curLine + " rawLine=" + rawCurLine
                    + " nextLine=" + s.nextLine + " dir=" + curDir);
            // v1.1.2：打印高德原始关键字段（诊断"当前站/剩余站/状态"数据污染）
            JSONObject dbg = o.optJSONObject("dbg");
            if (dbg != null) {
                AppLog.i("LinkedTrip-dbg: " + dbg.toString());
            }
            IslandSender.send(ctx, s, route);
        } catch (Throwable t) {
            AppLog.e("LinkedTripAdapter.onTrip: " + t);
        }
    }

    /** 行程结束（act=end）→ 收起大岛 */
    static void onEnd(Context ctx) {
        try {
            if (!AppPrefs.isLinkedMode(ctx)) return;
            silenceHandler.removeCallbacks(silenceRunnable); // v1.6.13
            lastKey = "";
            TripOrigin.clear();
            // v1.6.72：行程结束清掉来源包（下一条行程由新快照重新标记）
            AppPrefs.clearTripOriginPkg(ctx);
            IslandSender.cancel(ctx);
            AppLog.i("LinkedTrip: 行程结束，已收起大岛");
        } catch (Throwable t) {
            AppLog.e("LinkedTripAdapter.onEnd: " + t);
        }
    }

    // ─────────────────────────── 百度精简快照（v=2） ───────────────────────────

    /**
     * v1.2.0：百度公交地铁导航 → 上岛。
     * 百度 OEM 通道只给"当前站/下一站/剩余站数/线路/方向/换乘/步行/出口"等权威字段，
     * 没有完整站序。因此：
     *  - 站序 = hook 侧动态观测序（尽力而为，可只有 1~2 站）；
     *  - 当前位置/剩余 一律以百度权威字段为准（不做"终点倒推"）；
     *  - 里程碑（wait/cur/next/transfer/walk/arrive/final）直接采用百度 status 语义。
     */
    private static void handleBaidu(Context ctx, JSONObject o) {
        // v1.3.1：完整原始返回（仅首条快照携带）→ RAW 日志（同内容只记一次 + 10s 节流）
        String rawFull = o.optString("rawFull", "");
        if (!rawFull.isEmpty() && !rawFull.equals(lastRawKeyBd)) {
            long now2 = System.currentTimeMillis();
            if (now2 - lastRawTsBd >= 10000) {
                AppLog.tagRaw("百度", rawFull);
                lastRawKeyBd = rawFull;
                lastRawTsBd = now2;
            }
        }
        JSONArray segs = o.optJSONArray("segments");
        if (segs == null || segs.length() == 0) {
            AppLog.w("LinkedTrip-bd: 无段快照");
            return;
        }
        JSONObject seg0 = segs.optJSONObject(0);
        String line = seg0 == null ? "" : seg0.optString("line", "");
        String dir = seg0 == null ? "" : seg0.optString("dir", "");
        int color = seg0 == null ? 0xFF666666 : parseColor(seg0.optString("color", ""));
        boolean curBus = seg0 != null && seg0.optBoolean("bus", false);

        // 站序（观测序，可能不全）
        List<String> stations = new ArrayList<>();
        JSONArray st = seg0 == null ? null : seg0.optJSONArray("stations");
        if (st != null) {
            for (int k = 0; k < st.length(); k++) {
                String name = st.optString(k).trim();
                if (name.isEmpty()) continue;
                if (stations.isEmpty() || !stations.get(stations.size() - 1).equals(name)) {
                    stations.add(name);
                }
            }
        }
        String curStation = o.optString("curStation", "");
        String will = o.optString("will", "");
        if (stations.isEmpty()) {
            if (!curStation.isEmpty()) stations.add(curStation);
            if (!will.isEmpty()) stations.add(will);
        }
        if (stations.isEmpty()) {
            AppLog.w("LinkedTrip-bd: 站序为空（行程刚发起）");
            return;
        }
        String[] all = stations.toArray(new String[0]);

        // v1.6.0：百度快照不带线路名（RAW 只有 bindData + busStationBeanList），
        // 用内置站表按站序反推，避免把"百度行程 → 终点"整串当线路名下发；
        // 仍推不出来时给中性名，绝不使用路线标题兜底。
        String cityId = "";
        try {
            cityId = AppPrefs.locatedCity(ctx);
        } catch (Throwable ignored) {
        }
        if (cityId == null || cityId.length() == 0) {
            cityId = CityPalette.currentCityId;
        }
        if (line.isEmpty() && all.length >= 2) {
            String det = CityStations.detectLine(cityId, all);
            if (!det.isEmpty()) {
                line = det;
                int pal = CityPalette.color(cityId, det);
                if (pal != 0xFF666666) color = pal;
            }
        }
        if (line.isEmpty()) {
            line = curBus ? "公交" : "地铁";
        }

        int remain = Math.max(0, o.optInt("remain", 0));
        String status = o.optString("status", "cur");
        String endName = o.optString("endName", "");
        boolean arrived = o.optBoolean("arrived", false);
        String exit = o.optString("exit", "");
        String walkText = o.optString("walkText", "");
        String next = o.optString("next", "");
        int gps = o.optInt("gpsSignal", -1);

        // v1.2.1：百度站序已升级为完整站序（routeCache 全站），站名匹配定位；
        // 匹配失败才用"终点倒推"（total-1-remain）兜底
        int total = all.length;
        int curIndex = indexOf(all, curStation);
        if (curIndex < 0) curIndex = Math.max(0, total - 1 - remain);

        RouteConfig route = new RouteConfig(
                (line.isEmpty() ? "百度行程" : line) + " → " + (endName.isEmpty() ? (all[all.length - 1]) : endName),
                line, dir, all,
                defaultLegs(all.length), 0, -1,
                endName.isEmpty() ? all[all.length - 1] : endName, curBus,
                new int[0], new String[0], new String[0], new boolean[0]);
        route.planLineColors = new int[]{color};

        NavState s = new NavState();
        s.active = true;
        s.lineName = line;
        s.direction = dir;
        s.isBus = curBus;
        s.curStation = curStation.isEmpty() ? all[curIndex] : curStation;
        s.curIndex = curIndex;
        s.totalStations = total;
        s.remainStations = Math.min(remain, total - 1 - curIndex);
        // v1.6.73：伪 0 兜底——百度在起点/换乘站候车时字段给 0，但站序里当前站不是终点，
        // 真实剩余=total-1-curIndex。不纠正会让 IslandSender 判成"到达终点"→ 5 秒自动收岛。
        if (s.remainStations <= 0 && curIndex < total - 1
                && !"final".equals(status) && !arrived) {
            s.remainStations = total - 1 - curIndex;
            AppLog.w("LinkedTrip-bd: remain=0 但未到终点（idx=" + curIndex + "/" + (total - 1)
                    + " status=" + status + "）→ 修正为 " + s.remainStations);
        }
        // v1.3.7：upcoming=站序中当前站后一位（回滚 v1.3.6 的 NEXT 特判——
        // 百度 NEXT/NEAR 的 bindBean 是当前站，下一站=后一位；
        // 小岛 next 态右槽=upcoming[0] → "下一站+下一站名"）
        s.upcoming = slice(all, curIndex + 1);
        s.remainMinutes = Math.max(1, s.remainStations * 2);
        s.eta = etaFromNow(s.remainMinutes);
        s.fare = 0;
        s.signalWeak = gps == 0;
        s.next = next;
        s.next2 = o.optString("next2", "");
        s.exit = exit;
        s.endName = endName.isEmpty() ? all[all.length - 1] : endName;
        s.milestone = status;
        s.xferText = "后续直达终点 " + s.endName;

        boolean finalFlag = ("final".equals(status) || arrived) && remain <= 0;
        if (finalFlag) {
            s.remainStations = 0;
            s.curIndex = total - 1;
            s.curStation = s.endName;
            s.upcoming = new String[0];
            s.xferText = exit.isEmpty()
                    ? "已到达终点站 " + s.endName
                    : "已到达终点站 " + s.endName + "，请从" + exit + "出站";
            s.boarding = false;
            s.milestone = "final";
        } else if ("walk".equals(status)) {
            // v1.6.11：百度步行目的地 = 步行文案里的地名（hook 从路线"下一公交 step 起点站"
            // 解析而来，权威）；文案只剩出口名（如"中"/"3号口"）或过短时回退当前段上车站
            // all[0]——不再把出站口（outport.name）当目的地。
            // 百度无步行里程/耗时接口，摘要行不显示。
            s.lineName = "步行";
            String pure = walkText.replace("步行至", "").replace("步行", "").trim();
            boolean pureBad = pure.isEmpty() || pure.length() < 2
                    || pure.matches("[\\d\\s]+")
                    || pure.matches("(\\d+号口|支?[A-Za-z]{1,2}口)");
            String dest = pureBad
                    ? ((all.length > 0 && all[0] != null && !all[0].isEmpty()) ? all[0] : "步行中")
                    : pure;
            s.curStation = dest;
            s.walkTo = dest;
            // v1.6.12：百度步行里程/耗时由 hook 从 routeCache 步行 step 探测下发
            s.walkMeters = parseIntSafe(o.optString("walkLen", ""));
            s.walkSeconds = parseIntSafe(o.optString("walkTime", ""));
            s.walkPort = parseExit(walkText);
            s.curIndex = 0;
            s.remainStations = all.length - 1;
            s.upcoming = slice(all, 1);
            s.xferText = walkText.isEmpty() ? "步行中" : walkText;
            s.boarding = true;
        } else if ("transfer".equals(status)) {
            s.xferText = "正在换乘 " + line + "（" + dir + "）";
        }
        if (!finalFlag && !"walk".equals(status)) {
            // v1.3.8：boarding 仅 wait 态（见高德分支注释）——百度起点站
            // NEXT/NEAR 不再显示"方向+起点站"，改"下一站 Y"
            s.boarding = "wait".equals(status);
        }

        String key = s.curIndex + "|" + s.curStation + "|" + s.remainStations + "|" + status;
        long now = System.currentTimeMillis();
        boolean important = "final".equals(status) || "arrive".equals(status)
                || "transfer".equals(status) || "walk".equals(status);
        if (key.equals(lastKey) && !important && now - lastSendAt < 8000) return;
        lastKey = key;
        lastSendAt = now;

        AppLog.i("LinkedTrip-bd: " + status + " cur=" + s.curStation
                + " idx=" + curIndex + " remain=" + s.remainStations
                + " line=" + line + " dir=" + dir);
        IslandSender.send(ctx, s, route);
    }

    private static int indexOf(String[] arr, String name) {
        if (name == null || name.isEmpty()) return -1;
        for (int i = 0; i < arr.length; i++) {
            if (arr[i].equals(name)) return i;
        }
        return -1;
    }

    // ─────────────────────────── 辅助 ───────────────────────────

    /** 定位全局当前站索引：站名匹配优先；curStation 为空=段起点（不倒推）；
     *  站名匹配失败才用"终点倒推"（total-1-remain）兜底 */
    private static int locate(List<String> stations, int[] segStarts, int[] segLens,
                              int curSeg, String curStation, int remain) {
        int total = stations.size();
        if (curStation != null && !curStation.isEmpty()) {
            for (int i = segStarts[curSeg]; i < Math.min(segStarts[curSeg] + segLens[curSeg], total); i++) {
                if (stations.get(i).equals(curStation)) return i;
            }
        }
        // v1.1.4：curStation 为空 = 高德还没推当前站（行程刚发起/步行/数据瞬断），
        // 此时不倒推"下一站"——实测 remain 是乘车段剩余，倒推会显示错位站
        // （"先显示下一站、几秒后才切步行段"的根因），直接用段起点+进站未上车态
        if (curStation == null || curStation.isEmpty()) {
            return Math.min(segStarts[curSeg], total - 1);
        }
        // 倒推：终点 = total-1，当前 = total-1-remain（含当前站剩余语义调整：-1）
        int byRemain = Math.max(0, total - 1 - remain);
        if (byRemain >= segStarts[curSeg] && byRemain < total) return byRemain;
        return Math.min(segStarts[curSeg], total - 1);
    }

    /** 后续段站数（段间去重后的新增站数） */
    private static int tailStations(JSONArray segs, int curSeg) {
        int n = 0;
        for (int i = curSeg + 1; i < segs.length(); i++) {
            JSONArray st = segs.optJSONObject(i).optJSONArray("stations");
            if (st == null) continue;
            n += Math.max(0, st.length() - 1);
        }
        return n;
    }

    /** v1.1.3：从高德步行文案提取进站口（"3号口"/"支G口"/"B口"等），无则空串 */
    private static String parseExit(String text) {
        if (text == null || text.isEmpty()) return "";
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(\\d+号口|支?[A-Za-z]{1,2}口)")
                    .matcher(text);
            return m.find() ? m.group(1) : "";
        } catch (Throwable t) {
            return "";
        }
    }

    /** v1.6.11：安全解析接口数字串（"416"/"416.0"/""/null → 0） */
    private static int parseIntSafe(String s) {
        if (s == null) return 0;
        String t = s.trim();
        if (t.isEmpty()) return 0;
        try {
            int dot = t.indexOf('.');
            if (dot > 0) t = t.substring(0, dot);
            return Integer.parseInt(t);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static String buildXferText(int[] xAt, String[] xLine, String[] xDir,
                                        String[] all, int idx) {
        for (int i = 0; i < xAt.length; i++) {
            if (xAt[i] == idx) {
                return "在此换乘 " + xLine[i] + "（" + xDir[i] + "）";
            }
        }
        for (int i = 0; i < xAt.length; i++) {
            int at = xAt[i];
            if (at > idx && at < all.length - 1) {
                int d = at - idx;
                return (d == 1 ? "下一站" : d + "站后") + " " + all[at]
                        + " 换乘 " + xLine[i] + "（" + xDir[i] + "）";
            }
        }
        return "后续无换乘 · 直达终点";
    }

    private static int[] defaultLegs(int n) {
        int[] legs = new int[Math.max(0, n - 1)];
        for (int i = 0; i < legs.length; i++) legs[i] = 2;
        return legs;
    }

    private static int parseColor(String hex) {
        try {
            if (hex == null || hex.isEmpty()) return 0xFF666666;
            String h = hex.trim();
            if (h.startsWith("#")) h = h.substring(1);
            if (h.length() == 6) h = "FF" + h;
            if (h.length() != 8) return 0xFF666666;
            long v = Long.parseLong(h, 16);
            return (int) v;
        } catch (Throwable t) {
            return 0xFF666666;
        }
    }

    private static String[] slice(String[] arr, int from) {
        if (arr == null || from >= arr.length) return new String[0];
        String[] out = new String[arr.length - from];
        System.arraycopy(arr, from, out, 0, out.length);
        return out;
    }

    private static String etaFromNow(int minutes) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.add(java.util.Calendar.MINUTE, minutes);
        return String.format(java.util.Locale.US, "%02d:%02d",
                c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE));
    }
}
