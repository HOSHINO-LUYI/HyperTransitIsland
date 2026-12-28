package com.xiaomi.transitisland;

import android.content.Intent;

/** 导航状态数据模型（由 Hook 层填充，IslandSender 消费） */
public class NavState {
    public boolean active = false;      // 是否处于导航中
    public boolean ended = false;       // 已结束（到站/手动）
    public String curStation = "";      // 当前站点名
    public int curIndex = 0;            // 当前是第几站（1-based）
    public int totalStations = 0;       // 总站数
    public int remainStations = 0;      // 剩余站数
    public String lineName = "";        // 当前线路，如 "3号线"
    public String direction = "";       // 方向，如 "鱼洞方向"
    public String[] upcoming = new String[0]; // 未来站点序列（不含当前站）
    public String xferText = "";        // 换乘提示文案（预到/可换乘/正在换乘）
    public int remainMinutes = 0;       // 剩余分钟
    public String eta = "";             // 预计到达 "HH:mm"
    public int fare = 0;                // 全程票价（元）
    public boolean signalWeak = false;  // 信号弱
    public String endName = "";         // 终点站名/枢纽
    public boolean isBus = false;       // 是否公交线路（公交不加"地铁"前缀、无换乘）
    /** v1.1.3：进站未上车态（当前站=乘车段起点，小岛右/大岛行1显示方向而非当前站） */
    public boolean boarding = false;
    /** v1.1.6：HMC 式里程碑（wait/next/cur/transfer/walk/arrive/final），
     *  小岛左侧状态词与 ticker 据此决策（对齐 HyperMusicCover 模板） */
    public String milestone = "";
    /** v1.1.8：候车态下一班车时刻（高德 live.subway tripTime mainTitle，如"3分钟"） */
    public String next = "";
    /** v1.3.0：第二班车时刻（下一辆，如"9分钟"；对齐 HMC 多辆班次显示） */
    public String next2 = "";
    /** v1.1.8：当前/终点段出站口（高德 outport.name，如"B口"）——到站卡出口 chip */
    public String exit = "";
    /** 非最后乘车段到达换乘站：当前段已到站，但全程仍有后续区间，不能按终到处理 */
    public boolean segmentArrived = false;
    /** v1.1.9：下一段线路名（换乘卡右槽 chip，HMC transferCard rightLine） */
    public String nextLine = "";
    /** v1.1.9：下一段是否公交（换乘右 chip 色/短名） */
    public boolean nextLineBus = false;
    /** v1.6.11：步行段目的地（下一乘车段上车站 / 末段为行程目的地）；空 = 未知 */
    public String walkTo = "";
    /** v1.6.11：步行段里程（米），0 = 未知 */
    public int walkMeters = 0;
    /** v1.6.11：步行段耗时（秒），0 = 未知 */
    public int walkSeconds = 0;
    /** v1.6.11：步行段进站口提示（仅"X口"形态有效），空 = 无 */
    public String walkPort = "";

    

    
}
