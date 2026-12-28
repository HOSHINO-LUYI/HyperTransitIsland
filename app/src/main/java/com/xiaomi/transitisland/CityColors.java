package com.xiaomi.transitisland;

import java.util.HashMap;
import java.util.Map;

/**
 * v3.5.4：全国城市轨道交通线路官方配色（高德公开数据，覆盖 45 城）。
 * CityPalette.color() 优先查询本表；未覆盖的线路回退 CityPalette 原有
 * 48 城手写色板。
 */
public final class CityColors {

    private CityColors() {}

    private static final Map<String, Map<String, Integer>> COLORS = new HashMap<>();

    static {
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线八通线", 0xFFCC0000);
            m.put("2号线", 0xFF0065B3);
            m.put("3号线", 0xFFE3002A);
            m.put("4号线大兴线", 0xFF008187);
            m.put("5号线", 0xFFA61D7F);
            m.put("6号线", 0xFFD0970A);
            m.put("7号线", 0xFFF9BE58);
            m.put("8号线", 0xFF018237);
            m.put("9号线", 0xFF86B81C);
            m.put("10号线", 0xFF019AC3);
            m.put("11号线", 0xFFEE3F42);
            m.put("12号线", 0xFFB35A1F);
            m.put("13号线", 0xFFFCD600);
            m.put("14号线", 0xFFE4A8A3);
            m.put("15号线", 0xFF793E8C);
            m.put("16号线", 0xFF6CB46B);
            m.put("17号线", 0xFF00AD8E);
            m.put("18号线", 0xFF786DAF);
            m.put("19号线", 0xFFB97CAF);
            m.put("S1线", 0xFFB35A1F);
            m.put("亦庄线", 0xFFF0087D);
            m.put("大兴机场线", 0xFF2249A3);
            m.put("房山线", 0xFFEE782E);
            m.put("昌平线", 0xFFEB81B9);
            m.put("燕房线", 0xFFEE782E);
            m.put("西郊线", 0xFFFC0601);
            m.put("首都机场线", 0xFFA49ABD);
            COLORS.put("beijing", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE3002A);
            m.put("2号线", 0xFF86B81C);
            m.put("3号线", 0xFFFCD600);
            m.put("4号线", 0xFF5A2B8D);
            m.put("5号线", 0xFF96499A);
            m.put("6号线", 0xFFF0087D);
            m.put("7号线", 0xFFEE782E);
            m.put("8号线", 0xFF01A2E2);
            m.put("9号线", 0xFF69C7F4);
            m.put("10号线", 0xFFC6AFD4);
            m.put("11号线", 0xFF871C2A);
            m.put("12号线", 0xFF007A61);
            m.put("13号线", 0xFFEB81B9);
            m.put("14号线", 0xFF818530);
            m.put("15号线", 0xFFDAC17D);
            m.put("16号线", 0xFF98D1C0);
            m.put("17号线", 0xFFB85A4E);
            m.put("18号线", 0xFFD0970A);
            m.put("市域机场线", 0xFF99ADAC);
            m.put("浦江线", 0xFFB5B5B6);
            m.put("磁浮线", 0xFF008187);
            COLORS.put("shanghai", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFFCD600);
            m.put("2号线", 0xFF0065B3);
            m.put("3号线", 0xFFFFA500);
            m.put("4号线", 0xFF018237);
            m.put("5号线", 0xFFC5003E);
            m.put("6号线", 0xFF741D51);
            m.put("7号线", 0xFF86B81C);
            m.put("8号线", 0xFF008187);
            m.put("9号线", 0xFF64BD91);
            m.put("10号线", 0xFF52A8C9);
            m.put("11号线", 0xFFF9BE58);
            m.put("12号线", 0xFF0F4524);
            m.put("13号线", 0xFF818530);
            m.put("14号线", 0xFF871C2A);
            m.put("14号线支线(知识城线)", 0xFF871C2A);
            m.put("18号线", 0xFF2249A3);
            m.put("21号线", 0xFF0C1335);
            m.put("22号线", 0xFFB35A1F);
            m.put("APM线", 0xFF02B6E3);
            m.put("佛山2号线", 0xFFFC0601);
            m.put("广佛线", 0xFFB8D201);
            COLORS.put("guangzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF00AB4F);
            m.put("2号线", 0xFFB35A1F);
            m.put("3号线", 0xFF01A2E2);
            m.put("4号线", 0xFFCC0000);
            m.put("5号线", 0xFF96499A);
            m.put("6号线", 0xFF00AD8E);
            m.put("6号线支线", 0xFF008187);
            m.put("7号线", 0xFF2249A3);
            m.put("9号线", 0xFF86656D);
            m.put("10号线", 0xFFEA6183);
            m.put("11号线", 0xFF741D51);
            m.put("12号线", 0xFFA49ABD);
            m.put("13号线", 0xFFEE782E);
            m.put("14号线", 0xFFDAC17D);
            m.put("16号线", 0xFF1C24A4);
            m.put("20号线", 0xFF019AC3);
            m.put("坪山云巴1号线", 0xFF2249A3);
            COLORS.put("shenzhen", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF2249A3);
            m.put("2号线", 0xFFEE782E);
            m.put("3号线", 0xFFF0087D);
            m.put("4号线", 0xFF00AB4F);
            m.put("5号线", 0xFF96499A);
            m.put("6号线", 0xFFB35A1F);
            m.put("7号线", 0xFF84C3D0);
            m.put("8号线", 0xFF86B81C);
            m.put("9号线", 0xFFD0970A);
            m.put("10号线", 0xFF0065B3);
            m.put("13号线", 0xFFDAC17D);
            m.put("17号线", 0xFF98D1C0);
            m.put("18号线", 0xFF008187);
            m.put("19号线", 0xFFBBB6D7);
            m.put("27号线", 0xFF01A2E2);
            m.put("30号线", 0xFFEB81B9);
            m.put("S3(资阳)线", 0xFFB5B5B6);
            COLORS.put("chengdu", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFCC0000);
            m.put("2号线", 0xFF018237);
            m.put("3号线", 0xFF2249A3);
            m.put("3号线(空港线)", 0xFF2249A3);
            m.put("4号线", 0xFFEE782E);
            m.put("5号线", 0xFF01A2E2);
            m.put("6号线", 0xFFEA6183);
            m.put("6号线东站段", 0xFFEA6183);
            m.put("9号线", 0xFF871C2A);
            m.put("10号线", 0xFF5A2B8D);
            m.put("18号线", 0xFF98D1C0);
            m.put("国博线", 0xFFEA6183);
            m.put("江跳线", 0xFF3080B7);
            m.put("环线", 0xFFFFA500);
            m.put("璧铜线", 0xFF0065B3);
            m.put("重庆云巴线", 0xFF00A651);
            COLORS.put("chongqing", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF3080B7);
            m.put("2号线", 0xFFEB81B9);
            m.put("3号线", 0xFFDAC17D);
            m.put("4号线", 0xFF86B81C);
            m.put("5号线", 0xFFB85A4E);
            m.put("6号线", 0xFF018237);
            m.put("7号线", 0xFFEE782E);
            m.put("8号线", 0xFF99ADAC);
            m.put("11号线", 0xFFFCD600);
            m.put("12号线", 0xFF01A2E2);
            m.put("16号线", 0xFFD10195);
            m.put("19号线", 0xFF00AD8E);
            m.put("阳逻线", 0xFFD10195);
            COLORS.put("wuhan", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF01A2E2);
            m.put("2号线", 0xFFC5003E);
            m.put("3号线", 0xFF018237);
            m.put("4号线", 0xFF786DAF);
            m.put("5号线", 0xFFFCD600);
            m.put("7号线", 0xFF818530);
            m.put("10号线", 0xFFDAC17D);
            m.put("S1号线(机场线)", 0xFF00AD8E);
            m.put("S2号线(宁马线)", 0xFFB85A4E);
            m.put("S3号线(宁和线)", 0xFFB97CAF);
            m.put("S6号线(宁句线)", 0xFFC6AFD4);
            m.put("S7号线(宁溧线)", 0xFFE4A8A3);
            m.put("S8号线(宁天线)", 0xFFFFA500);
            m.put("S9号线(宁高线)", 0xFFF9BE58);
            COLORS.put("nanjing", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF01A2E2);
            m.put("2号线", 0xFFFC0601);
            m.put("3号线", 0xFFB97CAF);
            m.put("4号线", 0xFF00AD8E);
            m.put("5号线", 0xFF86B81C);
            m.put("6号线", 0xFF786DAF);
            m.put("9号线", 0xFFEE782E);
            m.put("10号线", 0xFF00AB4F);
            m.put("14号线", 0xFF019AC3);
            m.put("15号线", 0xFFEA6183);
            m.put("16号线", 0xFFEC8464);
            m.put("8号(环)线", 0xFFFFA500);
            COLORS.put("xian", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFFC0601);
            m.put("2号线", 0xFFEE782E);
            m.put("3号线", 0xFFFFA500);
            m.put("4号线", 0xFF00AB4F);
            m.put("5号线", 0xFF008FA5);
            m.put("6号线", 0xFF2249A3);
            m.put("7号线", 0xFF793E8C);
            m.put("8号线", 0xFF741D51);
            m.put("9号线", 0xFFB35A1F);
            m.put("10号线", 0xFFD0970A);
            m.put("16号线", 0xFFFCD600);
            m.put("19号线", 0xFF019AC3);
            m.put("杭海城际", 0xFF0065B3);
            m.put("绍兴1号线", 0xFFE3002A);
            COLORS.put("hangzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF00AB4F);
            m.put("2号线", 0xFFFC0601);
            m.put("3号线", 0xFFEE782E);
            m.put("4号线", 0xFF01A2E2);
            m.put("5号线", 0xFFD10195);
            m.put("6号线", 0xFF02B6E3);
            m.put("7号线", 0xFFB97CAF);
            m.put("8号线", 0xFF818530);
            m.put("11号线", 0xFFE4A8A3);
            COLORS.put("suzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFB85A4E);
            m.put("2号线", 0xFF0065B3);
            m.put("3号线", 0xFF0F4524);
            m.put("4号线", 0xFF381366);
            m.put("6号线", 0xFFEA6183);
            m.put("7号线", 0xFF96499A);
            m.put("8号线", 0xFF52A8C9);
            COLORS.put("changchun", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFCC0000);
            m.put("2号线", 0xFF52A8C9);
            m.put("3号线", 0xFF86B81C);
            m.put("4号线", 0xFFD10195);
            m.put("5号线", 0xFFFCD600);
            m.put("6号线", 0xFF0065B3);
            m.put("S2线", 0xFFEB81B9);
            COLORS.put("changsha", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFCC0000);
            m.put("2号线", 0xFF3080B7);
            COLORS.put("changzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF018237);
            m.put("2号线", 0xFF01A2E2);
            m.put("3号线", 0xFFF0087D);
            m.put("3号线支线", 0xFFF0087D);
            m.put("5号线", 0xFFFC0601);
            m.put("12号线", 0xFF5A2B8D);
            m.put("13号线", 0xFFFCD600);
            COLORS.put("dalian", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF3080B7);
            m.put("2号线", 0xFFFC0601);
            COLORS.put("dongguan", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("3号线", 0xFF0065B3);
            m.put("7号线", 0xFF86B81C);
            m.put("佛山2号线", 0xFFFC0601);
            m.put("南海有轨电车1号线", 0xFF01A2E2);
            m.put("广佛线", 0xFFB8D201);
            COLORS.put("foshan", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFFC0601);
            m.put("2号线", 0xFF00AB4F);
            m.put("4号线", 0xFFEE782E);
            m.put("5号线", 0xFF741D51);
            m.put("6号线", 0xFF01A2E2);
            m.put("滨海快线", 0xFF019AC3);
            COLORS.put("fuzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF86B81C);
            m.put("2号线", 0xFF2249A3);
            m.put("3号线", 0xFFFC0601);
            m.put("S1线", 0xFFA61D7F);
            COLORS.put("guiyang", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFFC0601);
            m.put("2号线", 0xFF00AB4F);
            m.put("3号线", 0xFFFFA500);
            COLORS.put("haerbin", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFCC0000);
            m.put("2号线", 0xFF0065B3);
            m.put("3号线", 0xFF00AB4F);
            m.put("4号线", 0xFFEE782E);
            m.put("5号线", 0xFFB8D201);
            m.put("6号线", 0xFFC6AFD4);
            m.put("7号线", 0xFFFCD600);
            m.put("8号线", 0xFF52A8C9);
            COLORS.put("hefei", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFCC0000);
            m.put("2号线", 0xFF2249A3);
            COLORS.put("huhehaote", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFD10195);
            m.put("2号线", 0xFFFFA500);
            m.put("3号线", 0xFF2249A3);
            m.put("4号线", 0xFF018237);
            m.put("6号线", 0xFF02B6E3);
            m.put("8号线", 0xFF5A2B8D);
            m.put("云巴1号线", 0xFF3080B7);
            m.put("济阳线", 0xFF98D1C0);
            COLORS.put("jinan", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("金义东线义东段", 0xFFEE3F42);
            m.put("金义东线金义段", 0xFFEE3F42);
            COLORS.put("jinhua", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFFC0601);
            m.put("2号线", 0xFF0065B3);
            m.put("3号线", 0xFFA61D7F);
            m.put("4号线", 0xFFFFA500);
            m.put("5号线", 0xFF00AB4F);
            m.put("6号线", 0xFF008FA5);
            COLORS.put("kunming", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF0065B3);
            m.put("2号线", 0xFFDF5914);
            COLORS.put("lanzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFB97CAF);
            m.put("2号线", 0xFF86B81C);
            COLORS.put("luoyang", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE3002A);
            m.put("2号线", 0xFFFFA500);
            m.put("3号线", 0xFF0065B3);
            m.put("4号线", 0xFF00AD8E);
            COLORS.put("nanchang", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF6CB46B);
            m.put("2号线", 0xFFCC0000);
            m.put("3号线", 0xFF96499A);
            m.put("4号线", 0xFFFCD600);
            m.put("5号线", 0xFF027CFF);
            COLORS.put("nanning", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFFC0601);
            m.put("2号线", 0xFF0065B3);
            COLORS.put("nantong", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF3080B7);
            m.put("2号线", 0xFFCC0000);
            m.put("3号线", 0xFFFFC04C);
            m.put("4号线", 0xFF6CB46B);
            m.put("5号线", 0xFF2249A3);
            m.put("6号线", 0xFF018237);
            m.put("7号线", 0xFFB35A1F);
            m.put("8号线", 0xFFD10195);
            COLORS.put("ningbo", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFFCD600);
            m.put("2号线", 0xFFCC0000);
            m.put("3号线", 0xFF0065B3);
            m.put("4号线", 0xFF018237);
            m.put("6号线", 0xFF3080B7);
            m.put("8号线", 0xFFD10195);
            m.put("蓝谷快线", 0xFF2249A3);
            m.put("西海岸快线", 0xFF00AD8E);
            COLORS.put("qingdao", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE3002A);
            m.put("1号线支线", 0xFFE3002A);
            m.put("2号线", 0xFF2249A3);
            COLORS.put("shaoxing", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFFC0601);
            m.put("2号线", 0xFFEE782E);
            m.put("3号线", 0xFFEB81B9);
            m.put("4号线", 0xFF793E8C);
            m.put("9号线", 0xFF027CFF);
            m.put("10号线", 0xFF6CB46B);
            COLORS.put("shenyang", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFCC0000);
            m.put("2号线", 0xFFFCD600);
            m.put("3号线", 0xFF52A8C9);
            COLORS.put("shijiazhuang", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF0065B3);
            m.put("2号线", 0xFFCC0000);
            COLORS.put("taiyuan", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("S1线", 0xFF01A2E2);
            COLORS.put("taizhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFCC0000);
            m.put("2号线", 0xFFFCD600);
            m.put("3号线", 0xFF019AC3);
            m.put("4号线", 0xFF018237);
            m.put("5号线", 0xFFEE782E);
            m.put("6号线", 0xFFA61D7F);
            m.put("7号线", 0xFFD0970A);
            m.put("9号线", 0xFF2249A3);
            m.put("10号线", 0xFFB8D201);
            m.put("11号线", 0xFF2249A3);
            m.put("Z4线", 0xFFB97CAF);
            m.put("津静线", 0xFFE4A8A3);
            COLORS.put("tianjin", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("S1线", 0xFF027CFF);
            m.put("S2线", 0xFFE3002A);
            COLORS.put("wenzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFCC0000);
            m.put("2号线", 0xFF01A2E2);
            COLORS.put("wuhu", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF2249A3);
            m.put("机场捷运", 0xFFFFA500);
            COLORS.put("wulumuqi", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFEE3F42);
            m.put("2号线", 0xFF00AB4F);
            m.put("3号线", 0xFF01A2E2);
            m.put("4号线", 0xFFB93FF5);
            m.put("S1线", 0xFFEE3F42);
            COLORS.put("wuxi", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFEE782E);
            m.put("2号线", 0xFF00AB4F);
            m.put("3号线", 0xFF027CFF);
            COLORS.put("xiamen", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFCC0000);
            m.put("2号线", 0xFFEE782E);
            m.put("3号线", 0xFF3080B7);
            m.put("6号线", 0xFF793E8C);
            COLORS.put("xuzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFFC0601);
            m.put("2号线", 0xFFFFA500);
            m.put("3号线", 0xFFEE782E);
            m.put("4号线", 0xFF019AC3);
            m.put("5号线", 0xFF018237);
            m.put("6号线", 0xFFA61D7F);
            m.put("7号线", 0xFFF9BE58);
            m.put("8号线", 0xFFE3EB10);
            m.put("10号线", 0xFFB85A4E);
            m.put("12号线", 0xFF0065B3);
            m.put("14号线", 0xFF793E8C);
            m.put("城郊线", 0xFF818530);
            m.put("郑许线", 0xFF1C3C54);
            COLORS.put("zhengzhou", m);
        }    }

    public static Integer get(String cityId, String lineName) {
        if (cityId == null || lineName == null) return null;
        Map<String, Integer> m = COLORS.get(cityId);
        if (m == null) return null;
        Integer c = m.get(lineName);
        if (c == null) c = m.get(CityStations.shortName(lineName));
        return c;
    }
}
