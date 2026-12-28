package com.xiaomi.transitisland;

import java.util.HashMap;
import java.util.Map;

/**
 * CN city metro line colours (built-in). Source: RMG Palette / railmapgen.
 * 48 CN cities, keyed by city id (chongqing/beijing/shanghai/...).
 */
public final class CityPalette {
    private static final Map<String, Map<String, Integer>> PALETTES = new HashMap<>();

    static {
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFC23A30);
            m.put("2号线", 0xFF006098);
            m.put("3号线", 0xFFCE093D);
            m.put("4号线", 0xFF008E9C);
            m.put("5号线", 0xFFA6217F);
            m.put("6号线", 0xFFD29700);
            m.put("7号线", 0xFFF6C582);
            m.put("8号线", 0xFF009B6B);
            m.put("9号线", 0xFF8FC31F);
            m.put("10号线", 0xFF009BC0);
            m.put("11号线", 0xFFED796B);
            m.put("12号线", 0xFFBD6F16);
            m.put("13号线", 0xFFF9E700);
            m.put("14号线", 0xFFD5A7A1);
            m.put("15号线", 0xFF5B2C68);
            m.put("16号线", 0xFF76A32E);
            m.put("17号线", 0xFF00A9A9);
            m.put("18号线", 0xFF776CB1);
            m.put("19号线", 0xFFD6ABC1);
            m.put("22号线（平谷线）", 0xFFF4C1CA);
            m.put("亦庄线", 0xFFE40077);
            m.put("房山线", 0xFFE46022);
            m.put("S1线", 0xFFB35A20);
            m.put("昌平线", 0xFFDE82B2);
            m.put("28号线", 0xFF476205);
            m.put("西郊线", 0xFFE50619);
            m.put("亦庄T1线", 0xFFE5061B);
            m.put("首都机场线", 0xFFA29BBB);
            m.put("大兴机场线", 0xFF004A9F);
            PALETTES.put("beijing", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE30010);
            m.put("2号线", 0xFF396994);
            m.put("3号线", 0xFF009942);
            m.put("4号线", 0xFF7D4797);
            m.put("5号线", 0xFFA67822);
            m.put("6号线", 0xFFE98F99);
            m.put("7号线", 0xFFA4308A);
            m.put("8号线", 0xFF25B6BB);
            m.put("9号线", 0xFF2878C0);
            PALETTES.put("changchun", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE70014);
            m.put("2号线", 0xFF00B0EC);
            m.put("3号线", 0xFFABCD05);
            m.put("4号线", 0xFF920882);
            m.put("5号线", 0xFFFFE114);
            m.put("6号线", 0xFF005BAC);
            m.put("7号线", 0xFF009739);
            m.put("8号线", 0xFFD9027D);
            m.put("9号线", 0xFF00BFB2);
            m.put("10号线", 0xFF81312F);
            m.put("11号线", 0xFFDE7C00);
            m.put("12号线", 0xFF9063CD);
            m.put("长株潭城际(S1)", 0xFF083D21);
            m.put("S2线", 0xFFEF91A1);
            m.put("Y1大王山旅游线", 0xFF1DA692);
            m.put("西环线", 0xFFDB7093);
            m.put("芒果巴士", 0xFFEC931F);
            PALETTES.put("changsha", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFCD5C5C);
            m.put("2号线", 0xFF529FC9);
            PALETTES.put("changzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF222A8C);
            m.put("2号线", 0xFFEB5A35);
            m.put("3号线", 0xFFD5006A);
            m.put("4号线", 0xFF00AA58);
            m.put("5号线", 0xFFA23E92);
            m.put("6号线", 0xFFBE7331);
            m.put("7号线", 0xFF6DC6D6);
            m.put("8号线", 0xFFA6C214);
            m.put("9号线", 0xFFF1AD17);
            m.put("10号线", 0xFF0050A3);
            m.put("11号线", 0xFF8C7732);
            m.put("12号线", 0xFF772583);
            m.put("13号线", 0xFFC5A900);
            m.put("14号线", 0xFF6F263D);
            m.put("15号线", 0xFFD958A0);
            m.put("16号线", 0xFF0085CA);
            m.put("17号线", 0xFF80E0AA);
            m.put("18号线", 0xFF006268);
            m.put("19号线", 0xFF89ABE3);
            m.put("20号线", 0xFFB86125);
            m.put("21号线", 0xFFFFC27B);
            m.put("22号线", 0xFF6AD1E3);
            m.put("23号线", 0xFFDFA0C9);
            m.put("26号线", 0xFF43B02A);
            m.put("27号线", 0xFF00A3E0);
            m.put("28号线", 0xFF9678D3);
            m.put("29号线", 0xFF7C78FF);
            m.put("30号线", 0xFFF67599);
            m.put("32号线", 0xFF003DA5);
            m.put("33号线", 0xFF8EDD65);
            m.put("S1线", 0xFFA4D65E);
            m.put("S2线", 0xFFC98BDB);
            m.put("S3线", 0xFF75787B);
            m.put("S4线", 0xFF97D700);
            m.put("S5线", 0xFF5C88DA);
            m.put("S6线", 0xFFA05088);
            m.put("S7线", 0xFF00CC78);
            m.put("S8线", 0xFF007CCC);
            m.put("S9线", 0xFF539A58);
            m.put("S10线", 0xFFC0FA08);
            m.put("S11线", 0xFF737B4C);
            m.put("S12线", 0xFF0050A0);
            m.put("S13线", 0xFFC55C64);
            m.put("S14线", 0xFFB8B800);
            m.put("S15线", 0xFF0080FF);
            m.put("S16线", 0xFFFF8800);
            m.put("S17线", 0xFF059370);
            m.put("S18线", 0xFF00BAF8);
            m.put("蓉2号线", 0xFF7F9F3A);
            PALETTES.put("chengdu", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("环线", 0xFFF2A900);
            m.put("1号线", 0xFFE4002B);
            m.put("2号线", 0xFF007A33);
            m.put("3号线", 0xFF003DA5);
            m.put("4号线", 0xFFDC8633);
            m.put("5号线", 0xFF00A3E0);
            m.put("6号线", 0xFFF67599);
            m.put("7号线", 0xFF008C95);
            m.put("8号线", 0xFF7A9A01);
            m.put("9号线", 0xFF862041);
            m.put("10号线", 0xFF5F249F);
            m.put("11号线", 0xFFD986BA);
            m.put("12号线", 0xFFD2D755);
            m.put("13号线", 0xFFB89D18);
            m.put("14号线", 0xFFB94700);
            m.put("15号线", 0xFF0057B7);
            m.put("16号线", 0xFFB04A5A);
            m.put("17号线", 0xFF9F5CC0);
            m.put("18号线", 0xFF2CD5C4);
            m.put("19号线", 0xFF0057B7);
            m.put("20号线", 0xFF0057B7);
            m.put("21号线", 0xFF309B42);
            m.put("22号线", 0xFF2F6F7A);
            m.put("23号线", 0xFF93C90F);
            m.put("24号线", 0xFFD7A048);
            m.put("25号线", 0xFF8A75D1);
            m.put("26号线", 0xFF0057B7);
            m.put("27号线", 0xFF0057B7);
            m.put("28号线", 0xFF0057B7);
            m.put("29号线", 0xFFFF585D);
            m.put("江跳线", 0xFF0057B7);
            m.put("璧铜线", 0xFF0057B7);
            m.put("永川线", 0xFF0057B7);
            m.put("南川线", 0xFF0057B7);
            m.put("綦万线", 0xFF0057B7);
            m.put("大足线", 0xFF0057B7);
            m.put("国博线", 0xFFF67599);
            m.put("重庆云巴线", 0xFF00A651);
            PALETTES.put("chongqing", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("宁滁线", 0xFFFF631B);
            PALETTES.put("chuzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF43B02A);
            m.put("2号线", 0xFF009CDD);
            m.put("3号线", 0xFFEC008C);
            m.put("4号线", 0xFF5D2D29);
            m.put("5号线", 0xFFE50309);
            m.put("6号线", 0xFF1D1F8A);
            m.put("7号线", 0xFFF58427);
            m.put("8号线", 0xFF00601E);
            m.put("9号线", 0xFF63C1C0);
            m.put("10号线", 0xFF53C2F9);
            m.put("11号线", 0xFFDE83A6);
            m.put("12号线", 0xFF554B9B);
            m.put("13号线", 0xFFF0C701);
            PALETTES.put("dalian", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF4F8EC5);
            m.put("2号线", 0xFFED1C24);
            m.put("3号线", 0xFFFAA61A);
            m.put("4号线", 0xFF00AB4E);
            PALETTES.put("dongguan", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("广佛线", 0xFFBBD501);
            m.put("2号线", 0xFFF6112E);
            m.put("3号线", 0xFF002DA0);
            m.put("4号线", 0xFF923A7F);
            m.put("6号线", 0xFFFFB81D);
            m.put("9号线", 0xFFA25EB5);
            m.put("11号线", 0xFF2A3976);
            m.put("13号线", 0xFF32B7EA);
            m.put("南海有轨1号线", 0xFF60B5E5);
            m.put("高明有轨1号线", 0xFF4CA585);
            PALETTES.put("foshan", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFBB1E10);
            m.put("2号线", 0xFF325928);
            m.put("4号线", 0xFFFF7F41);
            m.put("5号线", 0xFF893B67);
            m.put("6号线", 0xFF005EB8);
            m.put("滨海快线", 0xFF00ADBB);
            PALETTES.put("fuzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFF3D03E);
            m.put("2号线", 0xFF00629B);
            m.put("3号线", 0xFFECA154);
            m.put("4号线", 0xFF00843D);
            m.put("5号线", 0xFFC5003E);
            m.put("6号线", 0xFF80225F);
            m.put("7号线", 0xFF97D700);
            m.put("8号线", 0xFF008C95);
            m.put("9号线", 0xFF71CC98);
            m.put("10号线", 0xFF7D9CC0);
            m.put("11号线", 0xFFFFB00A);
            m.put("12号线", 0xFF59621D);
            m.put("13号线", 0xFF8E8C13);
            m.put("14号线", 0xFF81312F);
            m.put("15号线", 0xFFAE8A79);
            m.put("16号线", 0xFF9E652E);
            m.put("17号线", 0xFF8B84D7);
            m.put("18号线", 0xFF3040B6);
            m.put("19号线", 0xFFBB29BB);
            m.put("20号线", 0xFFD60078);
            m.put("21号线", 0xFF211747);
            m.put("22号线", 0xFFD24C1E);
            m.put("24号线", 0xFF1FADA9);
            m.put("广佛线", 0xFFC4D600);
            m.put("珠江新城旅客自动输送系统（APM线）", 0xFF00B5E2);
            m.put("海珠有轨1号线", 0xFF61C013);
            m.put("黄埔有轨1号线", 0xFFC11B20);
            m.put("黄埔有轨2号线", 0xFFE50083);
            m.put("佛山地铁", 0xFF565656);
            m.put("广东城际", 0xFF255AA8);
            PALETTES.put("guangzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF61B32E);
            m.put("2号线", 0xFF091869);
            m.put("3号线", 0xFFF32628);
            m.put("S1号线", 0xFF972284);
            PALETTES.put("guiyang", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE8384A);
            m.put("2号线", 0xFFE17901);
            m.put("3号线", 0xFFFFCF23);
            m.put("4号线", 0xFF60C04B);
            m.put("5号线", 0xFF00AFC8);
            m.put("6号线", 0xFF0077CF);
            m.put("7号线", 0xFF790F8E);
            m.put("8号线", 0xFFA80D4D);
            m.put("9号线", 0xFFC45B03);
            m.put("10号线", 0xFFDAAA00);
            m.put("12号线", 0xFF047DA4);
            m.put("15号线", 0xFFFA8BA3);
            m.put("16号线", 0xFFFFAA52);
            m.put("18号线", 0xFF98FB98);
            m.put("19号线", 0xFF4ACBE5);
            m.put("杭海城际", 0xFF0077C8);
            m.put("杭德城际", 0xFFDAAA00);
            PALETTES.put("hangzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFC8102E);
            m.put("2号线", 0xFF44AF52);
            m.put("3号线", 0xFFFFC72C);
            PALETTES.put("harbin", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE61E25);
            m.put("2号线", 0xFF0168B3);
            m.put("3号线", 0xFF00843D);
            m.put("4号线", 0xFFF79727);
            m.put("5号线", 0xFFC1D72F);
            m.put("6号线", 0xFFC99FCD);
            m.put("7号线", 0xFFF1CC40);
            m.put("8号线", 0xFF65AEE3);
            m.put("S1号线", 0xFFBCA488);
            PALETTES.put("hefei", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE82311);
            m.put("2号线", 0xFF005BAC);
            PALETTES.put("hohhot", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFBE1FA1);
            m.put("2号线", 0xFFFFB620);
            m.put("3号线", 0xFF0073CE);
            m.put("4号线", 0xFF229719);
            m.put("6号线", 0xFF27BFF0);
            m.put("8号线", 0xFF62449C);
            m.put("济阳线", 0xFF5AC5BD);
            m.put("云巴1号线", 0xFF277AA3);
            PALETTES.put("jinan", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("金义东线", 0xFFDA1934);
            PALETTES.put("jinhua", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFEA3222);
            m.put("2号线", 0xFF03619E);
            m.put("3号线", 0xFFA13187);
            m.put("4号线", 0xFFF09C22);
            m.put("5号线", 0xFF4EA547);
            m.put("6号线", 0xFF048F92);
            PALETTES.put("kunming", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF0080BC);
            m.put("2号线", 0xFFFF0000);
            m.put("3号线", 0xFF8B4513);
            m.put("4号线", 0xFF008000);
            m.put("5号线", 0xFFC71585);
            PALETTES.put("lanzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFC4608C);
            m.put("2号线", 0xFF6FBA2C);
            PALETTES.put("luoyang", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE60039);
            m.put("2号线", 0xFFFFDA01);
            m.put("3号线", 0xFF0079C3);
            m.put("4号线", 0xFF00A560);
            m.put("5号线", 0xFFF0831E);
            PALETTES.put("nanchang", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF009ACE);
            m.put("2号线", 0xFFA6093D);
            m.put("3号线", 0xFF009A44);
            m.put("4号线", 0xFF7D55C7);
            m.put("5号线", 0xFFF2DA51);
            m.put("6号线", 0xFF4BBBB4);
            m.put("7号线", 0xFF4A7729);
            m.put("9号线", 0xFFFA4616);
            m.put("10号线", 0xFFB9975B);
            m.put("11号线", 0xFFEF426F);
            m.put("S1号线", 0xFF4BBBB4);
            m.put("S2号线", 0xFF93282C);
            m.put("S3号线", 0xFFBA84AC);
            m.put("S4号线", 0xFFFF6314);
            m.put("S5号线", 0xFFF5DF4D);
            m.put("S6号线", 0xFFC98BDB);
            m.put("S7号线", 0xFFB46B7A);
            m.put("S8号线", 0xFFFF8000);
            m.put("S9号线", 0xFFFFC600);
            PALETTES.put("nanjing", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF62BD6B);
            m.put("2号线", 0xFFEE3D2D);
            m.put("3号线", 0xFFA81BA7);
            m.put("4号线", 0xFFCDD718);
            m.put("5号线", 0xFF3A61A8);
            m.put("6号线", 0xFFF27D00);
            m.put("7号线", 0xFF945A41);
            m.put("8号线", 0xFF10B3B0);
            PALETTES.put("nanning", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE60012);
            m.put("2号线", 0xFF0072C8);
            PALETTES.put("nantong", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF1590CA);
            m.put("2号线", 0xFFD60E19);
            m.put("3号线", 0xFFF39800);
            m.put("4号线", 0xFFABCD03);
            m.put("5号线", 0xFF1D2088);
            m.put("6号线", 0xFF167F3D);
            m.put("7号线", 0xFF7C572D);
            m.put("8号线", 0xFFD33A94);
            m.put("9号线", 0xFFD16D57);
            m.put("10号线", 0xFF9A8DC3);
            m.put("11号线", 0xFFC8BF40);
            m.put("12号线", 0xFF42BDCA);
            PALETTES.put("ningbo", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFF7B000);
            m.put("2号线", 0xFFC32A05);
            m.put("3号线", 0xFF006DBB);
            m.put("4号线", 0xFF00763C);
            m.put("5号线", 0xFF9E1A96);
            m.put("6号线", 0xFF6CA3D8);
            m.put("7号线", 0xFFAD96DC);
            m.put("8号线", 0xFFE74893);
            m.put("9号线", 0xFF62A60A);
            m.put("10号线", 0xFFB46E00);
            m.put("11号线（蓝谷快线）", 0xFF304299);
            m.put("12号线", 0xFF8246AC);
            m.put("13号线（西海岸快线）", 0xFF009C86);
            m.put("14号线", 0xFFFF5859);
            m.put("15号线", 0xFFF3A9B3);
            m.put("16号线", 0xFF71DBD5);
            PALETTES.put("qingdao", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE3002B);
            m.put("2号线", 0xFF82BF25);
            m.put("3号线", 0xFFFCD600);
            m.put("4号线", 0xFF461D84);
            m.put("5号线", 0xFF944D9A);
            m.put("6号线", 0xFFD40068);
            m.put("7号线", 0xFFED6F00);
            m.put("8号线", 0xFF0094D8);
            m.put("9号线", 0xFF87CAED);
            m.put("10号线", 0xFFC6AFD4);
            m.put("11号线", 0xFF871C2B);
            m.put("12号线", 0xFF007A60);
            m.put("13号线", 0xFFE999C0);
            m.put("14号线", 0xFF626020);
            m.put("15号线", 0xFFBCA886);
            m.put("16号线", 0xFF98D1C0);
            m.put("17号线", 0xFFBC796F);
            m.put("18号线", 0xFFC4984F);
            m.put("19号线", 0xFFF5AB78);
            m.put("20号线", 0xFF009F65);
            m.put("21号线", 0xFFF7AF00);
            m.put("22号线", 0xFF5F376F);
            m.put("23号线", 0xFFB0D478);
            m.put("26号线", 0xFF5F67A9);
            m.put("27号线", 0xFF43A5A0);
            m.put("浦江线", 0xFFB5B5B6);
            m.put("金山铁路", 0xFF000000);
            m.put("磁浮线", 0xFF008B9A);
            m.put("松江有轨电车1号线", 0xFFFF0000);
            m.put("松江有轨电车2号线", 0xFF46837B);
            m.put("松江有轨电车3号线", 0xFF009400);
            m.put("松江有轨电车4号线", 0xFFFF00FF);
            m.put("松江有轨电车5号线", 0xFF00FD00);
            m.put("松江有轨电车6号线", 0xFF6E00DD);
            m.put("市域机场线", 0xFF236890);
            m.put("嘉闵线", 0xFF724A57);
            m.put("南汇支线", 0xFF93ABBB);
            m.put("示范区线", 0xFF6FB16B);
            m.put("南枫线", 0xFF4C6DA9);
            PALETTES.put("shanghai", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFC5003E);
            m.put("2号线", 0xFF307FE2);
            PALETTES.put("shaoxing", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFB63F1F);
            m.put("2号线", 0xFFE5703A);
            m.put("3号线", 0xFFE6669F);
            m.put("4号线", 0xFF6E3E94);
            m.put("6号线", 0xFFFEDC00);
            m.put("9号线", 0xFF017CBF);
            m.put("10号线", 0xFF62AA3C);
            PALETTES.put("shenyang", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线（罗宝线）", 0xFF00B140);
            m.put("2号线（蛇口线）", 0xFFB94700);
            m.put("3号线（龙岗线）", 0xFF00A9E0);
            m.put("4号线（龙华线）", 0xFFDA291C);
            m.put("5号线（环中线）", 0xFFA05EB5);
            m.put("6号线（光明线）", 0xFF00C7B1);
            m.put("6号线支线", 0xFF168773);
            m.put("7号线（西丽线）", 0xFF0033A0);
            m.put("8号线（盐田线）", 0xFFB94700);
            m.put("8号线（原）", 0xFFE45DBF);
            m.put("9号线（梅林线）", 0xFF7B6469);
            m.put("10号线（坂田线）", 0xFFF8779E);
            m.put("11号线（机场线）", 0xFF672146);
            m.put("12号线（南宝线）", 0xFFA192B2);
            m.put("13号线（石岩线）", 0xFFDE7C00);
            m.put("14号线（东部快线）", 0xFFF2C75C);
            m.put("15号线（前南环线）", 0xFF84BD00);
            m.put("16号线（龙坪线）", 0xFF1E22AA);
            m.put("17号线（平湖线）", 0xFFD3C0CD);
            m.put("18号线（外环线）", 0xFF00558C);
            m.put("19号线（坪山线）", 0xFFBB16A3);
            m.put("20号线（会展快线）", 0xFF88DBDF);
            m.put("22号线（中轴线）", 0xFFF5E425);
            m.put("25号线（宝浪线）", 0xFFFFA970);
            m.put("27号线（南龙线）", 0xFF598E94);
            m.put("29号线（南光线）", 0xFF91D6AC);
            m.put("32号线（大鹏线）", 0xFF744F28);
            m.put("有轨电车", 0xFFB8B8B8);
            m.put("坪山云巴", 0xFF1974D2);
            PALETTES.put("shenzhen", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFFF0D33);
            m.put("2号线", 0xFFF2BF19);
            m.put("3号线", 0xFF33BCE7);
            PALETTES.put("shijiazhuang", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF78BA25);
            m.put("2号线", 0xFFED3240);
            m.put("3号线", 0xFFF88211);
            m.put("4号线", 0xFF196EAE);
            m.put("5号线", 0xFFE63A9A);
            m.put("6号线", 0xFF41B6E6);
            m.put("7号线", 0xFFA77BCA);
            m.put("8号线", 0xFFA09200);
            m.put("10号线", 0xFFCA9A8E);
            m.put("11号线", 0xFFF1C6A6);
            m.put("有轨电车", 0xFFD8E4C0);
            m.put("未开通线路", 0xFFDDDDDD);
            PALETTES.put("suzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF1B5EAB);
            m.put("2号线", 0xFFB31C21);
            PALETTES.put("taiyuan", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("S1线", 0xFF0C9CDC);
            PALETTES.put("taizhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFCB333B);
            m.put("2号线", 0xFFE1E000);
            m.put("3号线", 0xFF0081A6);
            m.put("4号线", 0xFF007A33);
            m.put("5号线", 0xFFE35205);
            m.put("6号线", 0xFF994878);
            m.put("7号线", 0xFFC6893F);
            m.put("8号线", 0xFF84329B);
            m.put("9号线", 0xFF0047BB);
            m.put("10号线", 0xFFC4D600);
            m.put("11号线", 0xFF002D72);
            m.put("12号线", 0xFFF99FC9);
            m.put("13号线", 0xFFFFC845);
            m.put("14号线", 0xFF99D6EA);
            m.put("15号线", 0xFF6ECEB2);
            m.put("B1线", 0xFFE03E52);
            m.put("B2线", 0xFFF3EA5D);
            m.put("B3线", 0xFF2CCCD3);
            m.put("B4线", 0xFF6CC24A);
            m.put("B5线", 0xFFFEAD77);
            m.put("B6线", 0xFFB06C95);
            m.put("B7线", 0xFFB9975B);
            m.put("C1线", 0xFFD1CE69);
            m.put("C2线", 0xFFDD8DAE);
            m.put("C3线", 0xFF769C62);
            m.put("C4线", 0xFF5C480F);
            m.put("Z1线", 0xFF626DA7);
            m.put("Z2线", 0xFF006BA6);
            m.put("Z3线", 0xFFBD5832);
            m.put("Z4线", 0xFFA57FB2);
            m.put("导轨1号线", 0xFF8FC31F);
            m.put("津静线", 0xFFF8B5C4);
            m.put("津武线", 0xFFFFC72C);
            m.put("津宁线", 0xFFDECD63);
            m.put("津滨线", 0xFF8B84D7);
            m.put("津港线", 0xFF4A412A);
            m.put("宁武联络线", 0xFFFDAA63);
            m.put("双湖联络线", 0xFFC66E4E);
            PALETTES.put("tianjin", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF10069F);
            m.put("2号线", 0xFF5FE864);
            m.put("3号线", 0xFFFFC110);
            m.put("4号线", 0xFFFF4152);
            PALETTES.put("urumqi", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("S1线", 0xFF0061AE);
            m.put("S2线", 0xFFE4002B);
            PALETTES.put("wenzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF3D84C6);
            m.put("2号线", 0xFFEB7CAF);
            m.put("3号线", 0xFFD9B966);
            m.put("4号线", 0xFF8EC720);
            m.put("5号线", 0xFFA62E37);
            m.put("6号线", 0xFF008536);
            m.put("7号线", 0xFFEB7900);
            m.put("8号线", 0xFF98ACAB);
            m.put("10号线", 0xFF7F74AC);
            m.put("11号线", 0xFFF2CF01);
            m.put("12号线", 0xFF00A3E9);
            m.put("16号线", 0xFFCC0256);
            m.put("19号线", 0xFF18A079);
            m.put("21号线", 0xFFCF0192);
            m.put("空轨旅游线", 0xFF05AFF1);
            m.put("武汉光谷现代有轨电车1号线", 0xFF0000FF);
            m.put("武汉光谷现代有轨电车2号线", 0xFFFF0000);
            m.put("武汉光谷现代有轨电车5号线（大型活动开行）", 0xFF818181);
            PALETTES.put("wuhan", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE3002B);
            m.put("2号线", 0xFF4A86E8);
            PALETTES.put("wuhu", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFEE2737);
            m.put("2号线", 0xFF00B140);
            m.put("3号线", 0xFF00A9E0);
            m.put("4号线", 0xFF93328E);
            m.put("5号线", 0xFFFFB81C);
            PALETTES.put("wuxi", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFE27326);
            m.put("2号线", 0xFF52AB43);
            m.put("3号线", 0xFF2EC6D6);
            m.put("快速公交", 0xFF00A5A6);
            PALETTES.put("xiamen", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFF0077C8);
            m.put("2号线", 0xFFEF3340);
            m.put("3号线", 0xFFCE70CC);
            m.put("4号线", 0xFF39B09E);
            m.put("5号线", 0xFFA6E35F);
            m.put("6号线", 0xFF485CC7);
            m.put("8号线", 0xFFE6B10E);
            m.put("9号线", 0xFFFF9E1B);
            m.put("10号线", 0xFF00A353);
            m.put("机场城际", 0xFF00C1D4);
            m.put("15号线", 0xFFE06287);
            m.put("16号线", 0xFFEE805F);
            m.put("西户线", 0xFF720160);
            m.put("西咸智轨1号线", 0xFFBB0601);
            PALETTES.put("xian", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFA33438);
            m.put("2号线", 0xFFF08300);
            m.put("3号线", 0xFF008CD6);
            m.put("4号线", 0xFF6FBA2C);
            m.put("5号线", 0xFFAF4284);
            m.put("6号线", 0xFF552375);
            m.put("7号线", 0xFFB44C21);
            m.put("S1号线", 0xFFA5D4AD);
            m.put("S2号线", 0xFFBAE3F9);
            m.put("S3号线", 0xFFF4B4D0);
            m.put("S4号线", 0xFFCFD500);
            PALETTES.put("xuzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("1号线", 0xFFD20200);
            m.put("2号线", 0xFFD28F00);
            m.put("3号线", 0xFFCB5100);
            m.put("4号线", 0xFF3792D6);
            m.put("5号线", 0xFF25AC74);
            m.put("6号线", 0xFF852081);
            m.put("7号线", 0xFFC0955A);
            m.put("8号线", 0xFFE6E394);
            m.put("城郊线", 0xFF828C47);
            m.put("10号线", 0xFFB15F56);
            m.put("12号线", 0xFF225E9E);
            m.put("14号线", 0xFF844F7C);
            m.put("17号线（郑许市域铁路）", 0xFF1D4155);
            PALETTES.put("zhengzhou", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("宁句线", 0xFFC98BDB);
            PALETTES.put("zhenjiang", m);
        }
        {
            Map<String, Integer> m = new HashMap<>();
            m.put("广州18号线", 0xFF3040B6);
            PALETTES.put("zhongshan", m);
        }
    }

    /** Look up line colour (ARGB) by city id + Chinese line name; unknown -> grey */
    public static int color(String cityId, String lineName) {
        if (cityId == null || lineName == null) return 0xFF666666;
        // 全国官方配色（高德公开数据）优先
        Integer official = CityColors.get(cityId, lineName);
        if (official != null) return official;
        Map<String, Integer> m = PALETTES.get(cityId);
        if (m == null) return 0xFF666666;
        Integer c = m.get(lineName);
        if (c == null) c = m.get(paletteKey(lineName));
        if (c == null && (lineName.contains("内环") || lineName.contains("外环")
                || lineName.contains("环线"))) {
            // v504：重庆"地铁内环/地铁外环"等环线别名映射到"环线"色
            c = m.get("环线");
        }
        if (c != null) return c;
        // v1.0：当前城市未收录该线路时回退重庆配色（内置测试线路均为重庆线路），避免显示灰色兜底
        if (!"chongqing".equals(cityId)) return color("chongqing", lineName);
        return 0xFF666666;
    }

    /** 线路名归一化到调色板键：截取"X号线"前缀（如"1号线八通线"→"1号线"、"17号线南段"→"17号线"） */
    private static String paletteKey(String lineName) {
        if (lineName == null) return "";
        // v523：用正则提取任意位置的"X号线"，兼容"轨道交通3号线""地铁3号线"等带前缀
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,2}号线)").matcher(lineName);
        if (m.find()) return m.group(1);
        return lineName;
    }

    /** Chongqing default (backwards compatible with current app usage) */
    public static int colorChongqing(String lineName) {
        return color("chongqing", lineName);
    }

    /** 当前所在城市 id（App 定位后设置，默认重庆）；供方案/大岛/小岛按城市取色 */
    public static volatile String currentCityId = "chongqing";

    /** 按当前城市查询线路色 */
    public static int colorForCurrent(String lineName) {
        return color(currentCityId, lineName);
    }

    /** 中文城市名（含"市"后缀）→ city id；未知返回 null */
    public static String cityIdFor(String cityName) {
        if (cityName == null) return null;
        String n = cityName.replace("市", "").replace("自治州", "").trim();
        return CN_NAME_TO_ID.get(n);
    }

    /** city id → 中文城市名（展示用，未知回退重庆） */
    public static String cityName(String cityId) {
        if (cityId == null) return "重庆";
        for (Map.Entry<String, String> e : CN_NAME_TO_ID.entrySet()) {
            if (e.getValue().equals(cityId)) return e.getKey();
        }
        return "重庆";
    }

    /** 全部支持城市中文名列表（v3.5.7 城市手动切换用） */
    public static String[] allCityNames() {
        return CN_NAME_TO_ID.keySet().toArray(new String[0]);
    }

    /** 全部支持城市 id 列表（与 allCityNames() 同序） */
    public static String[] allCityIds() {
        return CN_NAME_TO_ID.values().toArray(new String[0]);
    }

    /** 中文城市名（去"市"）→ city id */
    private static final Map<String, String> CN_NAME_TO_ID = new HashMap<>();
    static {
        CN_NAME_TO_ID.put("重庆", "chongqing");
        CN_NAME_TO_ID.put("北京", "beijing");
        CN_NAME_TO_ID.put("上海", "shanghai");
        CN_NAME_TO_ID.put("广州", "guangzhou");
        CN_NAME_TO_ID.put("深圳", "shenzhen");
        CN_NAME_TO_ID.put("成都", "chengdu");
        CN_NAME_TO_ID.put("武汉", "wuhan");
        CN_NAME_TO_ID.put("南京", "nanjing");
        CN_NAME_TO_ID.put("西安", "xian");
        CN_NAME_TO_ID.put("杭州", "hangzhou");
        CN_NAME_TO_ID.put("天津", "tianjin");
        CN_NAME_TO_ID.put("苏州", "suzhou");
        CN_NAME_TO_ID.put("长沙", "changsha");
        CN_NAME_TO_ID.put("郑州", "zhengzhou");
        CN_NAME_TO_ID.put("青岛", "qingdao");
        CN_NAME_TO_ID.put("沈阳", "shenyang");
        CN_NAME_TO_ID.put("大连", "dalian");
        CN_NAME_TO_ID.put("昆明", "kunming");
        CN_NAME_TO_ID.put("哈尔滨", "harbin");
        CN_NAME_TO_ID.put("长春", "changchun");
        CN_NAME_TO_ID.put("石家庄", "shijiazhuang");
        CN_NAME_TO_ID.put("太原", "taiyuan");
        CN_NAME_TO_ID.put("济南", "jinan");
        CN_NAME_TO_ID.put("合肥", "hefei");
        CN_NAME_TO_ID.put("南昌", "nanchang");
        CN_NAME_TO_ID.put("福州", "fuzhou");
        CN_NAME_TO_ID.put("厦门", "xiamen");
        CN_NAME_TO_ID.put("贵阳", "guiyang");
        CN_NAME_TO_ID.put("南宁", "nanning");
        CN_NAME_TO_ID.put("兰州", "lanzhou");
        CN_NAME_TO_ID.put("乌鲁木齐", "urumqi");
        CN_NAME_TO_ID.put("呼和浩特", "hohhot");
        CN_NAME_TO_ID.put("洛阳", "luoyang");
        CN_NAME_TO_ID.put("无锡", "wuxi");
        CN_NAME_TO_ID.put("宁波", "ningbo");
        CN_NAME_TO_ID.put("温州", "wenzhou");
        CN_NAME_TO_ID.put("常州", "changzhou");
        CN_NAME_TO_ID.put("徐州", "xuzhou");
        CN_NAME_TO_ID.put("南通", "nantong");
        CN_NAME_TO_ID.put("镇江", "zhenjiang");
        CN_NAME_TO_ID.put("佛山", "foshan");
        CN_NAME_TO_ID.put("东莞", "dongguan");
        CN_NAME_TO_ID.put("芜湖", "wuhu");
        CN_NAME_TO_ID.put("滁州", "chuzhou");
        CN_NAME_TO_ID.put("绍兴", "shaoxing");
        CN_NAME_TO_ID.put("台州", "taizhou");
        CN_NAME_TO_ID.put("中山", "zhongshan");
        CN_NAME_TO_ID.put("金华", "jinhua");
    }
}
