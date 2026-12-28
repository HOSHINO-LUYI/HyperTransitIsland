package com.xiaomi.transitisland;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * v3.3.14：模拟线路配置（两条地铁换乘 + 一条公交）。
 *  - route1：9→10号线（观音桥→国博中心，红土地站换乘）
 *  - route2：3→2→1→环（观音桥→重庆西站，牛角沱/大坪/沙坪坝三次换乘）
 *  - route3：公交601路（观音桥→石桥铺，重庆主城线路）
 */
public final class RouteConfig {
    public final String label;      // 按钮文案
    public final String line;       // 当前线路名
    public final String dir;        // 方向
    public final String[] stations; // 全程站序（含起终点）
    public final int[] legs;        // 相邻站间分钟数
    public final int fare;          // 全程票价（元）
    public final int weakLeg;       // 信号弱区间（-1 表示无）
    public final String endName;    // 终点名称（详情）
    public final boolean isBus;     // 公交线路（无换乘、不加"地铁"前缀）
    /** 换乘计划：at=站序号（0-based），line=换入线路，dir=换入线路方向 */
    public final int[] xferAt;
    public final String[] xferLine;
    public final String[] xferDir;
    /** 换乘后是否为公交（API 混合方案：地铁→公交换乘） */
    public final boolean[] xferIsBus;
    /** 真实途经站数（lite 接口 stop_num 汇总；0 = 未知，用 stations.length 兜底） */
    public int planStations = 0;
    /** 各段线路色 ARGB（与换乘链顺序对应；-1 = 未知，用内置调色板兜底） */
    public int[] planLineColors;
    /** v508：全程轨迹点（拼接各段 path），null=无轨迹数据 */
    public java.util.List<double[]> pathPts;

    public RouteConfig(String label, String line, String dir, String[] stations,
                       int[] legs, int fare, int weakLeg, String endName,
                       int[] xferAt, String[] xferLine, String[] xferDir) {
        this(label, line, dir, stations, legs, fare, weakLeg, endName,
                false, xferAt, xferLine, xferDir, null);
    }

    public RouteConfig(String label, String line, String dir, String[] stations,
                       int[] legs, int fare, int weakLeg, String endName, boolean isBus,
                       int[] xferAt, String[] xferLine, String[] xferDir) {
        this(label, line, dir, stations, legs, fare, weakLeg, endName,
                isBus, xferAt, xferLine, xferDir, null);
    }

    public RouteConfig(String label, String line, String dir, String[] stations,
                       int[] legs, int fare, int weakLeg, String endName, boolean isBus,
                       int[] xferAt, String[] xferLine, String[] xferDir,
                       boolean[] xferIsBus) {
        this.label = label;
        this.dir = dir;
        this.line = displayLine(line, dir);
        this.stations = stations;
        this.legs = legs;
        this.fare = fare;
        this.weakLeg = weakLeg;
        this.endName = endName;
        this.isBus = isBus;
        this.xferAt = xferAt;
        this.xferDir = xferDir;
        this.xferLine = normalizeLines(xferLine, xferDir);
        this.xferIsBus = xferIsBus;
    }

    private static String[] normalizeLines(String[] lines, String[] dirs) {
        if (lines == null) return null;
        String[] out = new String[lines.length];
        for (int i = 0; i < lines.length; i++) {
            String dir = (dirs != null && i < dirs.length) ? dirs[i] : null;
            out[i] = displayLine(lines[i], dir);
        }
        return out;
    }

    /**
     * 线路展示名归一。部分地图（含百度 OEM 字段）把环线方向放在 directionDesc
     * 而不是 lineName；当线路名只有“环线”时，用方向字段补回内/外环。
     */
    public static String displayLine(String line, String dir) {
        String s = shortLine(line);
        if (s.contains("环线") && !s.contains("内环") && !s.contains("外环")) {
            String loopDir = loopDirection(dir);
            if (!loopDir.isEmpty()) s = "环线" + loopDir;
        }
        return s;
    }

    /** 重庆轨道交通线路标准色 */
    /** 按城市查询线路颜色（内置全国配色优先，未知返回灰） */
    public static int lineColor(String city, String line) {
        return CityPalette.color(city, line);
    }

    /** 重庆线路颜色（既有调用默认走重庆，兼容大岛/小岛/换乘徽标等全部渲染路径） */
    public static int lineColor(String line) {
        return CityPalette.colorChongqing(line);
    }

    public static final List<RouteConfig> ALL = new ArrayList<>();

    static {
        // v3.5.5：测试线路由内置全国站表展开（3号线 观音桥→两路口，换 1 号线→璧山），
        // 不再硬编码站序；站表缺失时回退内置兜底站序，保证演示不中断。
        String[] seg1 = CityStations.expandStations("chongqing", "3号线", "观音桥", "两路口");
        String[] seg2 = CityStations.expandStations("chongqing", "1号线", "两路口", "璧山");
        String[] full;
        int xAt = -1;
        if (seg1 != null && seg2 != null && seg1.length >= 2 && seg2.length >= 2) {
            List<String> all = new ArrayList<>();
            for (String s : seg1) all.add(s);
            for (int i = 1; i < seg2.length; i++) all.add(seg2[i]); // 去重换乘站
            xAt = seg1.length - 1;
            full = all.toArray(new String[0]);
        } else {
            full = new String[]{"观音桥", "牛角沱", "两路口", "七星岗", "较场口", "小什字",
                    "朝天门", "大坪", "石油路", "石桥铺", "沙坪坝", "杨公桥", "烈士墓",
                    "磁器口", "石井坡", "双碑", "赖家桥", "微电园", "陈家桥", "大学城",
                    "尖顶坡", "璧山"};
            xAt = 2;
        }
        int n = full.length;
        int[] legs = new int[n - 1];
        for (int i = 0; i < legs.length; i++) legs[i] = 2; // 站间约 2 分钟（演示）
        RouteConfig r1 = new RouteConfig(
                "3→1号线 · 观音桥→璧山",
                "3号线", "鱼洞方向",
                full, legs, 7, -1, "璧山",
                xAt >= 0 ? new int[]{xAt} : new int[0],
                xAt >= 0 ? new String[]{"1号线"} : new String[0],
                xAt >= 0 ? new String[]{"璧山方向"} : new String[0]);
        // v1.0：测试线路固定重庆线路色，不受当前定位/手动切换城市影响
        r1.planLineColors = new int[]{0xFF2249A3, 0xFFCC0000};
        ALL.add(r1);

        // v1.0：第二条测试线路——3号线 观音桥→红旗河沟，换 6号线（国博线）→重庆国际博览中心
        String[] seg1b = CityStations.expandStations("chongqing", "3号线", "观音桥", "红旗河沟");
        String[] seg2b = CityStations.expandStations("chongqing", "6号线", "红旗河沟", "重庆国际博览中心");
        String[] fullB;
        int xAtB = -1;
        if (seg1b != null && seg2b != null && seg1b.length >= 2 && seg2b.length >= 2) {
            List<String> allB = new ArrayList<>();
            for (String s : seg1b) allB.add(s);
            for (int i = 1; i < seg2b.length; i++) allB.add(seg2b[i]);
            xAtB = seg1b.length - 1;
            fullB = allB.toArray(new String[0]);
        } else {
            fullB = new String[]{"观音桥", "红旗河沟", "花卉园", "大龙山", "冉家坝",
                    "光电园", "大竹林", "康庄", "九曲河", "礼嘉",
                    "欢乐谷", "黄茅坪", "高义口", "重庆国际博览中心"};
            xAtB = 1;
        }
        int nB = fullB.length;
        int[] legsB = new int[nB - 1];
        for (int i = 0; i < legsB.length; i++) legsB[i] = 2; // 站间约 2 分钟（演示）
        RouteConfig r2 = new RouteConfig(
                "3→6号线 · 观音桥→国博中心",
                "3号线", "江北机场方向",
                fullB, legsB, 6, -1, "重庆国际博览中心",
                xAtB >= 0 ? new int[]{xAtB} : new int[0],
                xAtB >= 0 ? new String[]{"6号线"} : new String[0],
                xAtB >= 0 ? new String[]{"北碚方向"} : new String[0]);
        // v1.0：测试线路固定重庆线路色
        r2.planLineColors = new int[]{0xFF2249A3, 0xFFEA6183};
        ALL.add(r2);
    }

    /**
     * 由地图 API 方案（RoutePlan）构造 RouteConfig（v3.4.0）。
     * 线路名规范化：轨道交通9号线 → 9号线；方向取段末站："往XX方向"。
     */
    public static RouteConfig fromPlan(RoutePlan plan, String startName, String endName) {
        if (plan == null || plan.segments.isEmpty()) return null;
        // v3.5.1：按当前城市站表把各段"首末站"展开为完整站序（未收录线路回退接口数据）
        for (RoutePlan.Segment seg : plan.segments) {
            if (seg.stations == null || seg.stations.length < 2) continue;
            String[] full = CityStations.expandStations(
                    CityPalette.currentCityId,
                    seg.lineName, seg.stations[0], seg.stations[seg.stations.length - 1]);
            if (full != null && full.length > seg.stations.length) {
                seg.stations = full;
            }
        }
        java.util.List<String> all = plan.allStations();
        if (all.isEmpty()) return null;
        RoutePlan.Segment first = plan.segments.get(0);

        // 分段站间分钟：每段时长按站数均摊，至少 1 分钟
        java.util.List<Integer> legs = new java.util.ArrayList<>();
        int totalLegs = all.size() - 1;
        if (totalLegs <= 0) return null;
        int base = Math.max(1, (plan.durationSec / 60) / totalLegs);
        if (base < 1) base = 1;
        for (int i = 0; i < totalLegs; i++) legs.add(base);

        // 换乘计划：段边界（第 2 段起，换乘站 = 该段首站在全局序列中的下标）
        java.util.List<Integer> xAt = new java.util.ArrayList<>();
        java.util.List<String> xLine = new java.util.ArrayList<>();
        java.util.List<String> xDir = new java.util.ArrayList<>();
        java.util.List<Boolean> xBus = new java.util.ArrayList<>();

        int global = 0;
        for (int i = 0; i < plan.segments.size(); i++) {
            RoutePlan.Segment seg = plan.segments.get(i);
            if (i > 0) {
                int xIdx = global - 1; // 换乘站 = 前段末站（去重后的全局下标）
                if (xIdx >= 0) {
                    xAt.add(xIdx);
                    xLine.add(shortLine(seg.lineName));
                    // v1.0：换乘段方向取该线路行车方向终点（内置站表），表外回退段末站
                    String xTerm = CityStations.lineTerminal(
                            CityPalette.currentCityId, shortLine(seg.lineName),
                            seg.stations[0], seg.stations[seg.stations.length - 1]);
                    xDir.add((xTerm != null && !xTerm.isEmpty())
                            ? "往" + cleanName(xTerm) + "方向"
                            : "往" + cleanName(seg.stations[seg.stations.length - 1]) + "方向");
                    xBus.add(seg.isBus);
                }
            }
            global += seg.stations.length - (i == 0 ? 0 : 1); // 去重换乘站
        }

        int[] xAtArr = new int[xAt.size()];
        String[] xLineArr = new String[xAt.size()];
        String[] xDirArr = new String[xAt.size()];
        boolean[] xBusArr = new boolean[xAt.size()];
        for (int i = 0; i < xAt.size(); i++) {
            xAtArr[i] = xAt.get(i);
            xLineArr[i] = xLine.get(i);
            xDirArr[i] = xDir.get(i);
            xBusArr[i] = xBus.get(i);
        }

        String firstLookupLine = shortLine(first.lineName);
        RoutePlan.Segment lastSeg = plan.segments.get(plan.segments.size() - 1);
        // v1.0：首段方向取首段线路行车方向终点（内置站表），
        // 修复换乘方案把全程终点当首段方向的问题（如 四公里(3号线) 应为"往江北机场T2航站楼方向"而非"往璧山方向"）
        String firstTerm = CityStations.lineTerminal(
                CityPalette.currentCityId, firstLookupLine,
                first.stations[0], first.stations[first.stations.length - 1]);
        String dir = (firstTerm != null && !firstTerm.isEmpty())
                ? "往" + cleanName(firstTerm) + "方向"
                : "往" + cleanName(lastSeg.stations[lastSeg.stations.length - 1]) + "方向";
        String firstLine = displayLine(first.lineName, dir);
        String lastLine = displayLine(lastSeg.lineName, null);
        String label = firstLine + " → " + lastLine;
        // 简化标签：同线直达只写一条
        if (plan.segments.size() == 1) label = firstLine + " · " + startName + "→" + endName;

        int[] legArr = new int[legs.size()];
        for (int i = 0; i < legArr.length; i++) legArr[i] = legs.get(i);

        RouteConfig rc = new RouteConfig(
                label, firstLine, dir,
                all.toArray(new String[0]), legArr,
                plan.price, -1, all.get(all.size() - 1), first.isBus,
                xAtArr, xLineArr, xDirArr, xBusArr);
        rc.planStations = plan.realStationCount();
        // 各段线路色：内置调色板（rmg-palette 城市线色）优先，接口色仅兜底
        // （实测百度 line_color 偶有不准，如把 9 号线误给成绿色）
        rc.planLineColors = new int[plan.segments.size()];
        for (int i = 0; i < plan.segments.size(); i++) {
            RoutePlan.Segment sg = plan.segments.get(i);
            int c = CityPalette.colorForCurrent(shortLine(sg.lineName));
            if (c == 0xFF666666 && sg.lineColor >= 0) c = sg.lineColor;
            if (c < 0) c = 0xFF666666;
            rc.planLineColors[i] = c;
        }
        // v508：拼接各段轨迹点串
        java.util.List<double[]> allPts = new java.util.ArrayList<>();
        for (RoutePlan.Segment sg : plan.segments) {
            if (sg.pathRaw == null || sg.pathRaw.isEmpty()) continue;
            for (String tok : sg.pathRaw.split(";")) {
                try {
                    String[] xy = tok.split(",");
                    if (xy.length >= 2) {
                        allPts.add(new double[]{Double.parseDouble(xy[0].trim()), Double.parseDouble(xy[1].trim())});
                    }
                } catch (Throwable ignored) {}
            }
        }
        rc.pathPts = allPts.isEmpty() ? null : allPts;
        // 站表展开后，真实站数以展开站序为准（更可靠）
        if (all.size() > rc.planStations) {
            rc.planStations = all.size();
        }
        return rc;
    }

    /** 站名清理：去掉括号入口信息，如"重庆西站(1口)" → "重庆西站" */
    private static String cleanName(String s) {
        if (s == null) return "";
        int p = s.indexOf('(');
        return p > 0 ? s.substring(0, p) : s;
    }

    /**
     * 轨道交通9号线 → 9号线；轨道交通环线外环 → 环线外环；601路 保持原名。
     * 环线的内/外环属于乘车方向的一部分，不能在展示层丢掉；站表和配色查询
     * 另有 CityStations / CityPalette 的底层归一。
     */
    static String shortLine(String name) {
        if (name == null) return "";
        String raw = name.trim();
        String loopDir = loopDirection(raw);
        String s = raw.replace("轨道交通", "")
                .replace("地铁", "")
                .replace("轻轨", "")
                .replaceAll("[\\(（].*?[\\)）]", "")
                .trim();
        int idx = s.indexOf("号线");
        if (idx >= 0) {
            // "4号线(M4)"→"4号线"、"1号线八通线"→"1号线"
            s = s.substring(0, idx + 2);
        } else if (s.contains("环线") || "内环".equals(s) || "外环".equals(s)) {
            // 保留高德/百度常见拼接名中的内外环："环线外环"、"环线（内环）"、"地铁外环"。
            s = "环线" + loopDir;
        }
        return s.isEmpty() ? raw : s;
    }

    /** 从线路原始名中提取环线方向；内外环同时出现或均缺失时返回空串。 */
    static String loopDirection(String raw) {
        if (raw == null) return "";
        boolean outer = raw.contains("外环");
        boolean inner = raw.contains("内环");
        if (outer == inner) return "";
        return outer ? "外环" : "内环";
    }

    /** 从起点出发的初始导航状态 */
    public NavState startState() {
        NavState s = new NavState();
        s.active = true;
        s.lineName = line;
        s.direction = dir;
        s.isBus = isBus;
        s.curStation = stations[0];
        s.curIndex = 0;
        s.totalStations = stations.length;
        s.remainStations = stations.length - 1;
        s.upcoming = slice(stations, 1);
        s.remainMinutes = sumLegs(0);
        s.eta = etaFromNow(s.remainMinutes);
        s.fare = fare;
        s.signalWeak = false;
        s.endName = endName;
        s.xferText = buildXferText(0);
        return s;
    }

    /** 行进一站后的新状态（原地修改并返回）；到达换乘站后线路/方向同步切换 */
    public NavState advance(NavState s) {
        if (s.ended || s.curIndex >= stations.length - 1) {
            s.ended = true;
            return s;
        }
        s.curIndex++;
        s.curStation = stations[s.curIndex];
        // v489：换乘后线路切换——到达换乘站的下一站才切换为换入线路与方向
        // （换乘站本身仍显示旧线，用户上车新线后 curIndex=xferAt+1 才切换）
        for (int i = 0; i < xferAt.length; i++) {
            if (xferAt[i] + 1 == s.curIndex) {
                s.lineName = xferLine[i];
                s.direction = xferDir[i];
                if (xferIsBus != null && i < xferIsBus.length) {
                    s.isBus = xferIsBus[i];
                }
                break;
            }
        }
        s.upcoming = slice(stations, s.curIndex + 1);
        s.remainStations = Math.max(0, stations.length - 1 - s.curIndex);
        s.remainMinutes = s.curIndex < legs.length ? sumLegs(s.curIndex) : 0;
        s.eta = etaFromNow(s.remainMinutes);
        // 信号弱区间
        s.signalWeak = (weakLeg >= 0 && s.curIndex == weakLeg);
        s.xferText = buildXferText(s.curIndex);
        if (s.remainStations <= 0) s.ended = true;
        return s;
    }

    public int sumLegs(int fromIdx) {
        int sum = 0;
        for (int i = fromIdx; i < legs.length; i++) sum += legs[i];
        return sum;
    }

    private String buildXferText(int idx) {
        // 当前站是换乘计划站 → 在此换乘（含方向）
        for (int i = 0; i < xferAt.length; i++) {
            if (xferAt[i] == idx) {
                return "在此换乘 " + xferLine[i] + "（" + xferDir[i] + "）";
            }
        }
        // 前方最近的换乘计划站 → 预告（含方向）
        for (int i = 0; i < xferAt.length; i++) {
            int at = xferAt[i];
            if (at > idx && at < stations.length - 1) {
                int d = at - idx;
                return (d == 1 ? "下一站" : d + "站后") + " " + stations[at]
                        + " 换乘 " + xferLine[i] + "（" + xferDir[i] + "）";
            }
        }
        return "后续无换乘 · 直达终点";
    }

    /** 某站（站序号）的换入线路（换乘计划站返回线路名，否则 null；公交也可中途换乘其它公交线） */
    public String xferLineAt(int idx) {
        for (int i = 0; i < xferAt.length; i++) {
            if (xferAt[i] == idx) return xferLine[i];
        }
        return null;
    }

    /**
     * 某站可换乘的【其他】线路（由内置全国站表"同城同名站跨线"自动推导，
     * 排除当前乘坐线路）：只要该站可换乘其它线路就返回线路名数组
     * （即使不在换乘计划中），例如 3 号线直达途中经过牛角沱 → 返回 ["2号线"]。
     * 无可换乘返回 null；公交不挂地铁换乘网徽标。
     */
    public String[] xferLinesAtAny(int idx, String currentLine) {
        if (isBus) return null;
        if (idx < 0 || idx >= stations.length) return null;
        String station = stations[idx];
        String[] all = CityStations.transferLines(CityPalette.currentCityId, station);
        if (all == null || all.length == 0) return null;

        // 步行/骑行进站帧的 NavState.lineName 会被状态机改成“步行”，但真正要乘坐的
        // 仍是 route.line（如 3号线）。若用“步行”过滤本线，会把当前线路误当成换乘线。
        String selfRaw = effectiveXferSelfLine(currentLine);
        String selfKey = CityStations.shortName(selfRaw == null ? "" : selfRaw);

        List<String> out = new ArrayList<>();
        java.util.Set<String> seenLabels = new java.util.HashSet<>();
        for (String raw : all) {
            if (raw == null) continue;
            String key = CityStations.shortName(raw);
            String label = shortLine(raw);
            if (key == null || key.trim().isEmpty() || label == null || label.trim().isEmpty()) {
                continue;
            }
            // v1.6.14：本线过滤用归一短名比较（"轨道交通3号线" vs 换乘表"3号线"），
            // 旧版全等比较导致自线混入换乘徽标
            if (selfRaw != null && key.equals(selfKey)) continue;
            // 同一线路的支线/括号别名（如 3号线空港线）在轨道徽标上只展示一次。
            if (!seenLabels.add(label)) continue;
            out.add(raw);
        }
        return out.isEmpty() ? null : out.toArray(new String[0]);
    }

    private String effectiveXferSelfLine(String currentLine) {
        if (currentLine == null) return null;
        String s = currentLine.trim();
        boolean nonRiding = s.contains("步行") || s.contains("骑行") || s.contains("驾车");
        if (nonRiding && line != null && !line.trim().isEmpty()
                && !line.contains("步行") && !line.contains("骑行") && !line.contains("驾车")) {
            return line;
        }
        return currentLine;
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
