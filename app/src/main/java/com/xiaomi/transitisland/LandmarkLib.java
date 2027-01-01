package com.xiaomi.transitisland;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * v1.7.29 内置地标库：43 城 115 处（OPPO C17 素材，名称图标已烘焙到图片右下角）。
 * 静态图 {@code lm_<slug>}，动图 {@code lm_<slug>_a}（15 帧、约 2.3 秒、只播一次）。
 * 选择顺序：当前城市内「站名/线路名命中地标名」→ 城市代表地标 → 全国通用图（日/夜）。
 */
public final class LandmarkLib {

    public static final class Lm {
        public final String slug;
        public final String cityId;
        public final String cityCn;
        public final String nameCn;
        public final boolean hasAnim;
        public final boolean cityDefault;
        public final int resStatic;
        public final int resAnim;

        Lm(String slug, String cityId, String cityCn, String nameCn,
           boolean hasAnim, boolean cityDefault, int resStatic, int resAnim) {
            this.slug = slug;
            this.cityId = cityId;
            this.cityCn = cityCn;
            this.nameCn = nameCn;
            this.hasAnim = hasAnim;
            this.cityDefault = cityDefault;
            this.resStatic = resStatic;
            this.resAnim = resAnim;
        }
    }

    private static final List<Lm> ALL = new ArrayList<>();
    private static final Map<String, List<Lm>> BY_CITY = new HashMap<>();
    private static final Map<String, Lm> BY_SLUG = new HashMap<>();

    static {
        // ---- 43 城 115 处地标（cityDefault=true 的是该城市代表地标） ----
        add("forbiddencity", "beijing", "北京", "天安门广场", true, true,
                R.drawable.lm_forbiddencity, R.drawable.lm_forbiddencity_a);
        add("heaventemple", "beijing", "北京", "天坛", true, false,
                R.drawable.lm_heaventemple, R.drawable.lm_heaventemple_a);
        add("oldsummerpalace", "beijing", "北京", "圆明园", true, false,
                R.drawable.lm_oldsummerpalace, R.drawable.lm_oldsummerpalace_a);
        add("summerpalace", "beijing", "北京", "颐和园", true, false,
                R.drawable.lm_summerpalace, R.drawable.lm_summerpalace_a);
        add("universalbeijingresort", "beijing", "北京", "环球影城", true, false,
                R.drawable.lm_universalbeijingresort, R.drawable.lm_universalbeijingresort_a);
        add("yonghetemple", "beijing", "北京", "雍和宫", true, false,
                R.drawable.lm_yonghetemple, R.drawable.lm_yonghetemple_a);
        add("jingyuetan", "changchun", "长春", "净月潭", true, false,
                R.drawable.lm_jingyuetan, R.drawable.lm_jingyuetan_a);
        add("puppetemperorpalace", "changchun", "长春", "伪满皇宫博物馆", true, true,
                R.drawable.lm_puppetemperorpalace, R.drawable.lm_puppetemperorpalace_a);
        add("internationalfinancesquare", "changsha", "长沙", "国金中心", true, false,
                R.drawable.lm_internationalfinancesquare, R.drawable.lm_internationalfinancesquare_a);
        add("yuelumountain", "changsha", "长沙", "岳麓山", true, true,
                R.drawable.lm_yuelumountain, R.drawable.lm_yuelumountain_a);
        add("chinadinosaurpark", "changzhou", "常州", "中华恐龙园", true, true,
                R.drawable.lm_chinadinosaurpark, R.drawable.lm_chinadinosaurpark_a);
        add("tiannantemple", "changzhou", "常州", "天宁寺", true, false,
                R.drawable.lm_tiannantemple, R.drawable.lm_tiannantemple_a);
        add("chengdupandabase", "chengdu", "成都", "大熊猫繁育基地", true, true,
                R.drawable.lm_chengdupandabase, R.drawable.lm_chengdupandabase_a);
        add("chunxiroad", "chengdu", "成都", "春熙路", true, false,
                R.drawable.lm_chunxiroad, R.drawable.lm_chunxiroad_a);
        add("dufucottage", "chengdu", "成都", "杜甫草堂", true, false,
                R.drawable.lm_dufucottage, R.drawable.lm_dufucottage_a);
        add("kuanzhaialley", "chengdu", "成都", "宽窄巷子", true, false,
                R.drawable.lm_kuanzhaialley, R.drawable.lm_kuanzhaialley_a);
        add("sanxingdui", "chengdu", "成都", "三星堆博物馆", true, false,
                R.drawable.lm_sanxingdui, R.drawable.lm_sanxingdui_a);
        add("tianfusquare", "chengdu", "成都", "天府广场", true, false,
                R.drawable.lm_tianfusquare, R.drawable.lm_tianfusquare_a);
        add("hongyadong", "chongqing", "重庆", "洪崖洞", true, true,
                R.drawable.lm_hongyadong, R.drawable.lm_hongyadong_a);
        add("jiefangmonument", "chongqing", "重庆", "解放碑", true, false,
                R.drawable.lm_jiefangmonument, R.drawable.lm_jiefangmonument_a);
        add("fishermanwharf", "dalian", "大连", "渔人码头", true, true,
                R.drawable.lm_fishermanwharf, R.drawable.lm_fishermanwharf_a);
        add("zhongshansquare", "dalian", "大连", "中山广场", true, false,
                R.drawable.lm_zhongshansquare, R.drawable.lm_zhongshansquare_a);
        add("dongguanmemories", "dongguan", "东莞", "东莞记忆", true, false,
                R.drawable.lm_dongguanmemories, R.drawable.lm_dongguanmemories_a);
        add("dongguanicc", "dongguan", "东莞", "国贸", true, true,
                R.drawable.lm_dongguanicc, R.drawable.lm_dongguanicc_a);
        add("ancestraltemple", "foshan", "佛山", "祖庙", true, true,
                R.drawable.lm_ancestraltemple, R.drawable.lm_ancestraltemple_a);
        add("qinghuigarden", "foshan", "佛山", "清晖园", true, false,
                R.drawable.lm_qinghuigarden, R.drawable.lm_qinghuigarden_a);
        add("threelanesandsevenalleys", "fuzhou", "福州", "三坊七巷", true, true,
                R.drawable.lm_threelanesandsevenalleys, R.drawable.lm_threelanesandsevenalleys_a);
        add("zhongzhouisland", "fuzhou", "福州", "中洲岛", true, false,
                R.drawable.lm_zhongzhouisland, R.drawable.lm_zhongzhouisland_a);
        add("baiyunmountain", "guangzhou", "广州", "白云山", true, false,
                R.drawable.lm_baiyunmountain, R.drawable.lm_baiyunmountain_a);
        add("cantontower", "guangzhou", "广州", "广州塔", true, true,
                R.drawable.lm_cantontower, R.drawable.lm_cantontower_a);
        add("chimelong", "guangzhou", "广州", "长隆", true, false,
                R.drawable.lm_chimelong, R.drawable.lm_chimelong_a);
        add("sacredheartcathedral", "guangzhou", "广州", "圣心大教堂", true, false,
                R.drawable.lm_sacredheartcathedral, R.drawable.lm_sacredheartcathedral_a);
        add("shamian", "guangzhou", "广州", "沙面", true, false,
                R.drawable.lm_shamian, R.drawable.lm_shamian_a);
        add("yuexiupark", "guangzhou", "广州", "越秀公园", true, false,
                R.drawable.lm_yuexiupark, R.drawable.lm_yuexiupark_a);
        add("hebinpark", "guiyang", "贵阳", "甲秀楼", true, true,
                R.drawable.lm_hebinpark, R.drawable.lm_hebinpark_a);
        add("qianlingshanpark", "guiyang", "贵阳", "黔灵山公园", true, false,
                R.drawable.lm_qianlingshanpark, R.drawable.lm_qianlingshanpark_a);
        add("westlake", "hangzhou", "杭州", "西湖", true, true,
                R.drawable.lm_westlake, R.drawable.lm_westlake_a);
        add("zhejiangprovincialmuseum", "hangzhou", "杭州", "浙江博物馆之江馆", true, false,
                R.drawable.lm_zhejiangprovincialmuseum, R.drawable.lm_zhejiangprovincialmuseum_a);
        add("centralstreet", "harbin", "哈尔滨", "中央大街", true, false,
                R.drawable.lm_centralstreet, R.drawable.lm_centralstreet_a);
        add("sophiacathedral", "harbin", "哈尔滨", "圣索菲亚教堂", true, true,
                R.drawable.lm_sophiacathedral, R.drawable.lm_sophiacathedral_a);
        add("hechai1972", "hefei", "合肥", "合柴1972", true, false,
                R.drawable.lm_hechai1972, R.drawable.lm_hechai1972_a);
        add("xiaoyaojinpark", "hefei", "合肥", "逍遥津", true, true,
                R.drawable.lm_xiaoyaojinpark, R.drawable.lm_xiaoyaojinpark_a);
        add("dazhaotemple", "hohhot", "呼和浩特", "大召寺", true, true,
                R.drawable.lm_dazhaotemple, R.drawable.lm_dazhaotemple_a);
        add("suiyuancitygeneraloffice", "hohhot", "呼和浩特", "绥远城将军衙署", true, false,
                R.drawable.lm_suiyuancitygeneraloffice, R.drawable.lm_suiyuancitygeneraloffice_a);
        add("baotuspring", "jinan", "济南", "趵突泉", true, true,
                R.drawable.lm_baotuspring, R.drawable.lm_baotuspring_a);
        add("chaorantower", "jinan", "济南", "超然楼", true, false,
                R.drawable.lm_chaorantower, R.drawable.lm_chaorantower_a);
        add("quanchengsquare", "jinan", "济南", "泉城广场", true, false,
                R.drawable.lm_quanchengsquare, R.drawable.lm_quanchengsquare_a);
        add("dianchilake", "kunming", "昆明", "滇池", true, true,
                R.drawable.lm_dianchilake, R.drawable.lm_dianchilake_a);
        add("kunmingoldstreet", "kunming", "昆明", "昆明老街", true, false,
                R.drawable.lm_kunmingoldstreet, R.drawable.lm_kunmingoldstreet_a);
        add("lanzhouyellowrivertower", "lanzhou", "兰州", "黄河楼", true, false,
                R.drawable.lm_lanzhouyellowrivertower, R.drawable.lm_lanzhouyellowrivertower_a);
        add("zhongshanbridge", "lanzhou", "兰州", "中山桥", true, true,
                R.drawable.lm_zhongshanbridge, R.drawable.lm_zhongshanbridge_a);
        add("bayisquare", "nanchang", "南昌", "八一广场", true, false,
                R.drawable.lm_bayisquare, R.drawable.lm_bayisquare_a);
        add("tengwangpavilion", "nanchang", "南昌", "滕王阁", true, true,
                R.drawable.lm_tengwangpavilion, R.drawable.lm_tengwangpavilion_a);
        add("confuciustemple", "nanjing", "南京", "夫子庙", true, true,
                R.drawable.lm_confuciustemple, R.drawable.lm_confuciustemple_a);
        add("jimingtemple", "nanjing", "南京", "古鸡鸣寺", true, false,
                R.drawable.lm_jimingtemple, R.drawable.lm_jimingtemple_a);
        add("meilingpalace", "nanjing", "南京", "美龄宫", true, false,
                R.drawable.lm_meilingpalace, R.drawable.lm_meilingpalace_a);
        add("mingxiaolingmausoleum", "nanjing", "南京", "明孝陵", true, false,
                R.drawable.lm_mingxiaolingmausoleum, R.drawable.lm_mingxiaolingmausoleum_a);
        add("chaoyangsquare", "nanning", "南宁", "朝阳广场", true, false,
                R.drawable.lm_chaoyangsquare, R.drawable.lm_chaoyangsquare_a);
        add("qingxiumountain", "nanning", "南宁", "青秀山", true, true,
                R.drawable.lm_qingxiumountain, R.drawable.lm_qingxiumountain_a);
        add("belltowersquare", "nantong", "南通", "钟楼广场", true, true,
                R.drawable.lm_belltowersquare, R.drawable.lm_belltowersquare_a);
        add("nantongmuseum", "nantong", "南通", "南通博物苑", true, false,
                R.drawable.lm_nantongmuseum, R.drawable.lm_nantongmuseum_a);
        add("drumtower", "ningbo", "宁波", "鼓楼", true, false,
                R.drawable.lm_drumtower, R.drawable.lm_drumtower_a);
        add("tianyisquare", "ningbo", "宁波", "天一广场", true, true,
                R.drawable.lm_tianyisquare, R.drawable.lm_tianyisquare_a);
        add("mayfourthsquare", "qingdao", "青岛", "五四广场", true, true,
                R.drawable.lm_mayfourthsquare, R.drawable.lm_mayfourthsquare_a);
        add("zhanqiaopier", "qingdao", "青岛", "栈桥", true, false,
                R.drawable.lm_zhanqiaopier, R.drawable.lm_zhanqiaopier_a);
        add("jingantemple", "shanghai", "上海", "静安寺", true, false,
                R.drawable.lm_jingantemple, R.drawable.lm_jingantemple_a);
        add("orientalpearltower", "shanghai", "上海", "东方明珠", true, true,
                R.drawable.lm_orientalpearltower, R.drawable.lm_orientalpearltower_a);
        add("shanghaidisneyresort", "shanghai", "上海", "迪士尼", true, false,
                R.drawable.lm_shanghaidisneyresort, R.drawable.lm_shanghaidisneyresort_a);
        add("thebund", "shanghai", "上海", "外滩", true, false,
                R.drawable.lm_thebund, R.drawable.lm_thebund_a);
        add("wukangbuilding", "shanghai", "上海", "武康大楼", true, false,
                R.drawable.lm_wukangbuilding, R.drawable.lm_wukangbuilding_a);
        add("yugarden", "shanghai", "上海", "豫园", true, false,
                R.drawable.lm_yugarden, R.drawable.lm_yugarden_a);
        add("luxunhometown", "shaoxing", "绍兴", "鲁迅故里", true, true,
                R.drawable.lm_luxunhometown, R.drawable.lm_luxunhometown_a);
        add("shaoxingorchidpavilion", "shaoxing", "绍兴", "绍兴兰亭", true, false,
                R.drawable.lm_shaoxingorchidpavilion, R.drawable.lm_shaoxingorchidpavilion_a);
        add("beilingpark", "shenyang", "沈阳", "北陵公园", true, false,
                R.drawable.lm_beilingpark, R.drawable.lm_beilingpark_a);
        add("mukdenpalace", "shenyang", "沈阳", "沈阳故宫", true, true,
                R.drawable.lm_mukdenpalace, R.drawable.lm_mukdenpalace_a);
        add("civiccenter", "shenzhen", "深圳", "市民中心", true, false,
                R.drawable.lm_civiccenter, R.drawable.lm_civiccenter_a);
        add("fairylakesquare", "shenzhen", "深圳", "仙湖广场", true, false,
                R.drawable.lm_fairylakesquare, R.drawable.lm_fairylakesquare_a);
        add("happyharbour", "shenzhen", "深圳", "欢乐港湾", true, false,
                R.drawable.lm_happyharbour, R.drawable.lm_happyharbour_a);
        add("nantouancientcity", "shenzhen", "深圳", "南头古城", true, false,
                R.drawable.lm_nantouancientcity, R.drawable.lm_nantouancientcity_a);
        add("seaworld", "shenzhen", "深圳", "海上世界", true, false,
                R.drawable.lm_seaworld, R.drawable.lm_seaworld_a);
        add("windowoftheworld", "shenzhen", "深圳", "世界之窗", true, true,
                R.drawable.lm_windowoftheworld, R.drawable.lm_windowoftheworld_a);
        add("xiaomeisha", "shenzhen", "深圳", "小梅沙海洋世界", true, false,
                R.drawable.lm_xiaomeisha, R.drawable.lm_xiaomeisha_a);
        add("hebeimuseum", "shijiazhuang", "石家庄", "河北博物馆", true, true,
                R.drawable.lm_hebeimuseum, R.drawable.lm_hebeimuseum_a);
        add("shijiazhuangtvtower", "shijiazhuang", "石家庄", "电视塔", true, false,
                R.drawable.lm_shijiazhuangtvtower, R.drawable.lm_shijiazhuangtvtower_a);
        add("nationaldefaultdaysnow", "subway", "通用", "全国通用默认图（日间雪景）", true, false,
                R.drawable.lm_nationaldefaultdaysnow, R.drawable.lm_nationaldefaultdaysnow_a);
        add("nationaldefaultday", "subway", "通用", "全国通用默认图（日间）", true, false,
                R.drawable.lm_nationaldefaultday, R.drawable.lm_nationaldefaultday_a);
        add("nationaldefaultnightsnow", "subway", "通用", "全国通用默认图（夜间雪景）", true, false,
                R.drawable.lm_nationaldefaultnightsnow, R.drawable.lm_nationaldefaultnightsnow_a);
        add("nationaldefaultnight", "subway", "通用", "全国通用默认图（夜间）", true, false,
                R.drawable.lm_nationaldefaultnight, R.drawable.lm_nationaldefaultnight_a);
        add("gateoftheorient", "suzhou", "苏州", "东方之门", true, true,
                R.drawable.lm_gateoftheorient, R.drawable.lm_gateoftheorient_a);
        add("humbleadministratorgarden", "suzhou", "苏州", "拙政园", true, false,
                R.drawable.lm_humbleadministratorgarden, R.drawable.lm_humbleadministratorgarden_a);
        add("shuangtapark", "taiyuan", "太原", "双塔寺", true, true,
                R.drawable.lm_shuangtapark, R.drawable.lm_shuangtapark_a);
        add("wuyisquare", "taiyuan", "太原", "五一广场", true, false,
                R.drawable.lm_wuyisquare, R.drawable.lm_wuyisquare_a);
        add("centuryclock", "tianjin", "天津", "世纪钟", true, true,
                R.drawable.lm_centuryclock, R.drawable.lm_centuryclock_a);
        add("fivegreatavenues", "tianjin", "天津", "五大道", true, false,
                R.drawable.lm_fivegreatavenues, R.drawable.lm_fivegreatavenues_a);
        add("internationalgrandbazaar", "urumqi", "乌鲁木齐", "国际大巴扎", true, true,
                R.drawable.lm_internationalgrandbazaar, R.drawable.lm_internationalgrandbazaar_a);
        add("xinjiangmuseum", "urumqi", "乌鲁木齐", "新疆博物馆", true, false,
                R.drawable.lm_xinjiangmuseum, R.drawable.lm_xinjiangmuseum_a);
        add("wumastreet", "wenzhou", "温州", "五马街", true, true,
                R.drawable.lm_wumastreet, R.drawable.lm_wumastreet_a);
        add("xunshanpark", "wenzhou", "温州", "巽山公园", true, false,
                R.drawable.lm_xunshanpark, R.drawable.lm_xunshanpark_a);
        add("eastlake", "wuhan", "武汉", "东湖", true, false,
                R.drawable.lm_eastlake, R.drawable.lm_eastlake_a);
        add("gudetemple", "wuhan", "武汉", "古德寺", true, false,
                R.drawable.lm_gudetemple, R.drawable.lm_gudetemple_a);
        add("hubeiprovincialmuseum", "wuhan", "武汉", "湖北省博物馆", true, false,
                R.drawable.lm_hubeiprovincialmuseum, R.drawable.lm_hubeiprovincialmuseum_a);
        add("wuhanyangtzeriverbridge", "wuhan", "武汉", "武汉长江大桥", true, false,
                R.drawable.lm_wuhanyangtzeriverbridge, R.drawable.lm_wuhanyangtzeriverbridge_a);
        add("yellowcranetower", "wuhan", "武汉", "黄鹤楼", true, true,
                R.drawable.lm_yellowcranetower, R.drawable.lm_yellowcranetower_a);
        add("wuhuancientcity", "wuhu", "芜湖", "芜湖古城", true, true,
                R.drawable.lm_wuhuancientcity, R.drawable.lm_wuhuancientcity_a);
        add("wuhufantawild", "wuhu", "芜湖", "方特", true, false,
                R.drawable.lm_wuhufantawild, R.drawable.lm_wuhufantawild_a);
        add("huishanancienttown", "wuxi", "无锡", "惠山古镇", true, true,
                R.drawable.lm_huishanancienttown, R.drawable.lm_huishanancienttown_a);
        add("wuxinanchantemple", "wuxi", "无锡", "南禅寺", true, false,
                R.drawable.lm_wuxinanchantemple, R.drawable.lm_wuxinanchantemple_a);
        add("xiamenshapowei", "xiamen", "厦门", "沙坡尾", true, false,
                R.drawable.lm_xiamenshapowei, R.drawable.lm_xiamenshapowei_a);
        add("xiamentwintowers", "xiamen", "厦门", "双子塔", true, true,
                R.drawable.lm_xiamentwintowers, R.drawable.lm_xiamentwintowers_a);
        add("giantwildgoosepagoda", "xian", "西安", "大雁塔", true, true,
                R.drawable.lm_giantwildgoosepagoda, R.drawable.lm_giantwildgoosepagoda_a);
        add("xianbelltower", "xian", "西安", "钟楼", true, false,
                R.drawable.lm_xianbelltower, R.drawable.lm_xianbelltower_a);
        add("baoliantemple", "xuzhou", "徐州", "宝莲寺", true, false,
                R.drawable.lm_baoliantemple, R.drawable.lm_baoliantemple_a);
        add("xuzhoumuseum", "xuzhou", "徐州", "徐州博物馆", true, true,
                R.drawable.lm_xuzhoumuseum, R.drawable.lm_xuzhoumuseum_a);
        add("erqisquare", "zhengzhou", "郑州", "二七纪念塔", true, true,
                R.drawable.lm_erqisquare, R.drawable.lm_erqisquare_a);
        add("henanmuseum", "zhengzhou", "郑州", "河南博物馆", true, false,
                R.drawable.lm_henanmuseum, R.drawable.lm_henanmuseum_a);
    }

    private static void add(String slug, String cityId, String cityCn, String nameCn,
                            boolean hasAnim, boolean cityDefault, int resStatic, int resAnim) {
        Lm lm = new Lm(slug, cityId, cityCn, nameCn, hasAnim, cityDefault, resStatic, resAnim);
        ALL.add(lm);
        BY_SLUG.put(slug, lm);
        List<Lm> list = BY_CITY.get(cityId);
        if (list == null) {
            list = new ArrayList<>();
            BY_CITY.put(cityId, list);
        }
        if (cityDefault) {
            list.add(0, lm);
        } else {
            list.add(lm);
        }
    }

    public static int count() {
        return ALL.size();
    }

    public static Lm bySlug(String slug) {
        return slug == null ? null : BY_SLUG.get(slug);
    }

    /** 城市代表地标（v1.7.30 起不再作为默认兜底，仅留作调试/预览用） */
    public static Lm cityDefault(String cityId) {
        List<Lm> list = BY_CITY.get(cityId);
        return (list == null || list.isEmpty()) ? null : list.get(0);
    }

    // ------------------------------------------------------------------ v1.7.30
    /** 站表里的城市 id（haerbin/huhehaote/wulumuqi）→ 地标库城市 id */
    private static final Map<String, String> CITY_ALIAS = new HashMap<>();
    /** 「站名与地标就在旁边、必须到该站出站」的邻近关系：city|站名 → slug */
    private static final Map<String, String> NEAR = new HashMap<>();

    private static void near(String cityId, String station, String slug) {
        NEAR.put(cityId + "|" + station, slug);
    }

    static {
        CITY_ALIAS.put("haerbin", "harbin");
        CITY_ALIAS.put("huhehaote", "hohhot");
        CITY_ALIAS.put("wulumuqi", "urumqi");
        CITY_ALIAS.put("xian", "xian");
        // 北京：天安门广场（天安门东/西、前门、王府井 出站即到）
        near("beijing", "天安门东", "forbiddencity");
        near("beijing", "天安门西", "forbiddencity");
        near("beijing", "前门", "forbiddencity");
        near("beijing", "王府井", "forbiddencity");
        near("beijing", "和平门", "forbiddencity");
        near("beijing", "天坛东门", "heaventemple");
        near("beijing", "环球度假区", "universalbeijingresort");
        near("beijing", "北宫门", "summerpalace");
        near("beijing", "西苑", "summerpalace");
        near("beijing", "圆明园", "oldsummerpalace");
        // 上海：东方明珠 / 外滩 / 豫园
        near("shanghai", "陆家嘴", "orientalpearltower");
        near("shanghai", "南京东路", "thebund");
        near("shanghai", "豫园", "yugarden");
        near("shanghai", "国际客运中心", "orientalpearltower");
        near("shanghai", "上海图书馆", "wukangbuilding");
        near("shanghai", "交通大学", "wukangbuilding");
        // 重庆：洪崖洞 / 解放碑
        near("chongqing", "小什字", "hongyadong");
        near("chongqing", "临江门", "hongyadong");
        near("chongqing", "朝天门", "hongyadong");
        near("chongqing", "较场口", "jiefangmonument");
        near("chongqing", "校场口", "jiefangmonument");
        near("chongqing", "牛角沱", "jiefangmonument");
        // 深圳
        near("shenzhen", "华侨城", "windowoftheworld");
        near("shenzhen", "少年宫", "civiccenter");
        near("shenzhen", "会展中心", "civiccenter");
        near("shenzhen", "仙湖路", "fairylakesquare");
        near("shenzhen", "仙湖植物园", "fairylakesquare");
        // 广州
        near("guangzhou", "体育西路", "cantontower");
        near("guangzhou", "花城大道", "cantontower");
        near("guangzhou", "白云公园", "baiyunmountain");
        near("guangzhou", "汉溪长隆", "chimelong");
        near("guangzhou", "一德路", "sacredheartcathedral");
        near("guangzhou", "黄沙", "shamian");
        near("guangzhou", "越秀公园", "yuexiupark");
        // 杭州 / 南京 / 武汉 / 成都 / 西安
        near("hangzhou", "龙翔桥", "westlake");
        near("hangzhou", "定安路", "westlake");
        near("hangzhou", "凤起路", "westlake");
        near("nanjing", "鸡鸣寺", "jimingtemple");
        near("nanjing", "苜蓿园", "mingxiaolingmausoleum");
        near("nanjing", "下马坊", "mingxiaolingmausoleum");
        near("wuhan", "司门口黄鹤楼", "yellowcranetower");
        near("wuhan", "彭刘杨", "yellowcranetower");
        near("wuhan", "省博物馆", "hubeiprovincialmuseum");
        near("wuhan", "东亭", "eastlake");
        near("chengdu", "熊猫大道", "chengdupandabase");
        near("chengdu", "动物园", "chengdupandabase");
        near("xian", "永宁门", "xianbelltower");
        // 其他城市
        near("zhengzhou", "二七广场", "erqisquare");
        near("zhengzhou", "二七纪念塔", "erqisquare");
        near("tianjin", "津湾广场", "centuryclock");
        near("tianjin", "营口道", "fivegreatavenues");
        near("qingdao", "青岛站", "zhanqiaopier");
        near("qingdao", "人民会堂", "mayfourthsquare");
        near("nanchang", "滕王阁", "tengwangpavilion");
        near("changsha", "五一广场", "internationalfinancesquare");
        near("kunming", "西山公园", "dianchilake");
        near("lanzhou", "中山桥", "zhongshanbridge");
        near("hefei", "大东门", "xiaoyaojinpark");
        near("shijiazhuang", "博物院", "hebeimuseum");
        near("suzhou", "东方之门", "gateoftheorient");
        near("suzhou", "苏州博物馆", "humbleadministratorgarden");
        near("ningbo", "东门口", "tianyisquare");
        near("wuxi", "惠山", "huishanancienttown");
        near("xiamen", "沙坡尾", "xiamenshapowei");
        near("urumqi", "二道桥", "internationalgrandbazaar");
        near("harbin", "中央大街", "centralstreet");
        near("harbin", "博物馆", "centralstreet");
        near("shenyang", "故宫", "mukdenpalace");
        near("shenyang", "北陵公园", "beilingpark");
        near("jinan", "趵突泉", "baotuspring");
        near("wuhan", "汉阳火车站", "wuhanyangtzeriverbridge");
    }

    /** 参与匹配的站名，按优先级排列（当前站 → 步行目的地 → 下一站 → 终点） */
    private static String[] stationsOf(NavState s) {
        List<String> out = new ArrayList<>(5);
        addName(out, s.curStation);
        addName(out, s.walkTo);
        addName(out, s.next);
        addName(out, s.next2);
        addName(out, s.endName);
        return out.toArray(new String[0]);
    }

    private static void addName(List<String> out, String v) {
        if (v == null) return;
        String t = v.trim();
        if (t.isEmpty() || out.contains(t)) return;
        if ("公交地铁".equals(t) || "当前站".equals(t) || "终点".equals(t)) return;
        out.add(t);
    }

    /** 这次行程所在城市：先按站名反查站表，查不到才回退到用户选择的城市 */
    public static String cityOf(NavState s) {
        String c = CityStations.detectCity(stationsOf(s));
        if (c == null) {
            c = CityPalette.currentCityId;
        }
        String alias = CITY_ALIAS.get(c);
        return alias != null ? alias : c;
    }

    /**
     * 行程当前应显示的地标。
     * 命中优先级：①站名含完整地标名 ②邻近站表（出站即到） ③站名与地标名前 3 字相同
     * ④站名是地标名的子串。都没命中时：地铁用全国通用图，公交返回 null（不显示）。
     */
    public static Lm pickFor(NavState s) {
        if (s == null) {
            return generic();
        }
        String city = cityOf(s);
        Lm hit = matchStations(city, stationsOf(s));
        if (hit != null) {
            return hit;
        }
        return s.isBus ? null : generic();
    }

    private static Lm matchStations(String cityId, String[] names) {
        if (cityId == null || names == null || names.length == 0) {
            return null;
        }
        List<Lm> list = BY_CITY.get(cityId);
        if (list == null) {
            return null;
        }
        for (String name : names) {
            if (name == null) continue;
            String st = name.trim();
            if (st.length() < 2) continue;

            // ② 邻近站表：站名不叫地标名，但出站就是该地标
            String near = NEAR.get(cityId + "|" + st);
            if (near != null) {
                Lm lm = BY_SLUG.get(near);
                if (lm != null) return lm;
            }

            // ① 站名完整包含地标名（取最长的一个，避免“钟楼”吃掉“钟楼广场”）
            Lm best = null;
            int bestLen = 1;
            for (Lm lm : list) {
                int len = lm.nameCn.length();
                if (len >= 2 && len > bestLen && st.contains(lm.nameCn)) {
                    best = lm;
                    bestLen = len;
                }
            }
            if (best != null) return best;

            // ③ 前缀 3 字相同：天安门西 → 天安门广场、黄鹤楼公园 → 黄鹤楼
            for (Lm lm : list) {
                if (lm.nameCn.length() >= 3 && st.length() >= 3
                        && (st.startsWith(lm.nameCn.substring(0, 3))
                            || lm.nameCn.startsWith(st.substring(0, 3)))) {
                    return lm;
                }
            }

            // ④ 站名是地标名的一部分：鸡鸣寺 → 古鸡鸣寺
            if (st.length() >= 3) {
                for (Lm lm : list) {
                    if (lm.nameCn.length() > st.length() && lm.nameCn.contains(st)) {
                        return lm;
                    }
                }
            }
        }
        return null;
    }

    /** 无匹配时的通用图：6:00-18:00 用日间，其余用夜间 */
    public static Lm generic() {
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        Lm day = BY_SLUG.get("nationaldefaultday");
        Lm night = BY_SLUG.get("nationaldefaultnight");
        if (hour >= 6 && hour < 18) {
            return day != null ? day : night;
        }
        return night != null ? night : day;
    }
}
