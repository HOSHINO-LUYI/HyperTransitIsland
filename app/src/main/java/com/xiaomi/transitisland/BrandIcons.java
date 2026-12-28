package com.xiaomi.transitisland;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * v1.6.49：码号焦点通知的品牌图标（手机超级岛、手机焦点通知卡、表端小岛、表端焦点卡共用）。
 *
 * 素材与手表快应用同一套（品牌 logo 144×144、无品牌场景 192×192 彩标），
 * 已拷进 res/drawable-nodpi/brand_*.png；命中就发品牌图，没命中回退本应用图标。
 * 焦点通知只有一个图形槽，这里把它整块换成品牌 logo，四处显示自然统一。
 */
final class BrandIcons {

    /** 品牌关键字（小写包含匹配） → 素材名；顺序即优先级，长名放前面 */
    private static final String[][] BRANDS = {
            // 茶饮 / 咖啡
            {"蜜雪", "mixue"},
            {"瑞幸", "luckin"},
            {"茶百道", "chapanda"},
            {"霸王茶姬", "chagee"},
            {"古茗", "guming"},
            {"喜茶", "heytea"},
            {"奈雪", "naixue"},
            {"一点点", "alittle"},
            {"coco", "coco"},
            {"都可", "coco"},
            {"益禾堂", "yihetang"},
            {"书亦", "shuyi"},
            {"沪上阿姨", "hushangayi"},
            {"甜啦啦", "tianlala"},
            {"七分甜", "sweet7"},
            {"柠季", "ningji"},
            {"挪瓦", "nuowa"},
            {"幸运咖", "xingyunka"},
            {"库迪", "cotti"},
            {"星巴克", "starbucks"},
            {"manner", "manner"},
            {"m stand", "mstand"},
            {"mstand", "mstand"},
            {"costa", "costa"},
            {"太平洋", "taipingyang"},
            {"皮爷", "peets"},
            {"tims", "timhortons"},
            {"天好", "timhortons"},
            // 快餐 / 餐饮
            {"麦当劳", "mcd"},
            {"肯德基", "kfc"},
            {"汉堡王", "bk"},
            {"塔斯汀", "tasiting"},
            {"华莱士", "hualaishi"},
            {"必胜客", "pizzahut"},
            {"德克士", "dicos"},
            {"真功夫", "zkungfu"},
            {"阿嬷手作", "amoshouzuo"},
            {"秋大叔", "qiudashu"},
            {"去茶山", "quchashan"},
            {"林里", "linlee"},
            {"老乡鸡", "lxj"},
            {"酸奶牛", "ayogurtcow"},
            // 快递物流
            {"顺丰", "sf"},
            {"极兔", "jtexpress"},
            {"邮政", "ems"},
            {"ems", "ems"},
            {"韵达", "yunda"},
            {"申通", "sto"},
            {"圆通", "yto"},
            {"中通", "zto"},
            {"京东", "jdl"},
            {"菜鸟", "cainiao"},
            // v1.6.55：品类包新增品牌（logo 素材可能缺，缺时回退应用图标）
            {"茶颜悦色", "cyystea"},
            {"茉莉奶白", "mollytea"},
            {"茶话弄", "chahalo"},
            {"爷爷不泡茶", "yeyecha"},
            {"乡村基", "csc100"},
            {"大米先生", "dmxsjdcp"},
            {"茉酸奶", "yogurt"},
    };

    /**
     * v1.6.55：商品名关键字 → 高清商品渲染图后缀（kind_<品牌>_<后缀>.png）。
     * 命中商品图 > 品牌默认杯图 > 场景通用图。顺序即优先级。
     */
    private static final String[][] PRODUCTS = {
            {"mixue", "草莓摇摇奶昔", "caomeiyaoyainaixi"},
            {"mixue", "满杯百香果", "manbaibaixiangguo"},
            {"mixue", "蜜桃四季春", "mitaosijichun"},
            {"mixue", "柠檬水", "ningmengshui"},
            {"mixue", "珍珠奶茶", "zhenzhunaicha"},
            {"luckin", "冰美式", "bingmeishi"},
            {"luckin", "橙C美式", "chengcmeishi"},
            {"luckin", "橙c美式", "chengcmeishi"},
            {"luckin", "生椰拿铁", "shengyenatie"},
            {"starbucks", "馥芮白", "furuibai"},
            {"starbucks", "焦糖玛奇朵", "jiaotangmaqiduo"},
            {"starbucks", "摩卡", "moka"},
            {"starbucks", "星冰乐", "xingbingle"},
            {"starbucks", "美式", "meishi"},
            {"coco", "百香果", "baixiangguoshuangxiangpao"},
            {"coco", "芒果冰沙", "mangguobingsha"},
            {"coco", "鲜芋", "xianyuniumilk"},
            {"coco", "珍珠奶茶", "zhenzhunaicha"},
            {"alittle", "冰淇淋红茶", "bingqilinhongcha"},
            {"alittle", "波霸", "bobanachai"},
            {"alittle", "玛奇朵", "hongchamagiqi"},
            {"alittle", "四季春", "sijichun"},
            {"guming", "芝士桃桃", "zhishitaotao"},
            {"guming", "芝士葡萄", "zhishiputao"},
            {"guming", "杨枝甘露", "yangzhiganlu"},
            {"guming", "珍珠奶茶", "zhenzhunaicha"},
            {"heytea", "绿妍", "chunlvyanchahou"},
            {"heytea", "黑糖波波", "kaoheitangboboniuru"},
            {"heytea", "多肉葡萄", "rouruputao"},
            {"heytea", "芝芝芒芒", "zhizhimangmang"},
            {"naixue", "芝士草莓", "zhishicaomei"},
            {"naixue", "芝士葡萄", "zhishiputao"},
            {"naixue", "小紫瓶", "xiaoziping"},
            {"naixue", "鸭屎香", "yashixiang"},
            {"linlee", "手打", "shouda"},
            {"linlee", "香水", "xiangshui"},
            {"linlee", "鸭屎香", "yashixiang"},
            {"hushangayi", "一桶", "yitong"},
            {"hushangayi", "西瓜椰椰", "xiguayeye"},
            {"hushangayi", "血糯米", "xuomimi"},
            {"hushangayi", "珍珠奶茶", "zhenzhunaicha"},
            {"chapanda", "水果茶", "shuiguocha"},
            {"chapanda", "玉麒麟", "douruyuqilin"},
            {"chapanda", "杨枝甘露", "yangzhiganlu"},
            {"chapanda", "芋圆", "yuyuan"},
            {"chagee", "伯牙绝弦", "boyajuexian"},
            {"chagee", "花田乌龙", "huatianwulong"},
            {"cotti", "蜜润", "mirunatie"},
            {"cotti", "潘帕斯", "panpasinatie"},
            {"cotti", "生酪", "shengluonatie"},
            {"cotti", "生椰", "shengyenatie"},
            {"cotti", "美式", "meishi"},
            {"manner", "金桔", "jinju"},
            {"manner", "抹茶", "mochanatie"},
            {"manner", "dirty", "yanmaidirty"},
            {"manner", "燕麦拿铁", "yanmainatie"},
            {"manner", "美式", "meishi"},
            {"cyystea", "声声乌龙", "shengshengwulong"},
            {"cyystea", "幽兰拿铁", "youlannatie"},
    };

    private static final Map<String, Bitmap> CACHE = new HashMap<>();

    private BrandIcons() {
    }

    /** 品牌 / 码号类型 → 192×192 图标；都没有对应素材时返回 null（调用方回退应用图标） */
    static Bitmap resolve(Context c, String brand, String kind) {
        if (c == null) return null;
        String slug = slug(brand, kind);
        if (slug.isEmpty()) return null;
        synchronized (CACHE) {
            Bitmap hit = CACHE.get(slug);
            if (hit != null) return hit;
        }
        Bitmap bm = load(c, slug);
        if (bm == null) return null;
        synchronized (CACHE) {
            CACHE.put(slug, bm);
        }
        return bm;
    }

    /**
     * v1.6.55：高清品类渲染图（kind_*.png，来自小爱取码图标包/品牌品类图标包，336×392 原生不裁形）。
     * 优先级：品牌+商品专属杯图 > 品牌默认杯图 > 场景通用图（快递箱/寄存柜/普通饮品…）。
     */
    static Bitmap resolveKindHD(Context c, String brand, String kind, String product) {
        if (c == null) return null;
        String slug = brandSlug(brand);
        String p = product == null ? "" : product.toLowerCase(Locale.ROOT);
        if (!slug.isEmpty() && !p.isEmpty()) {
            for (String[] row : PRODUCTS) {
                if (row[0].equals(slug) && p.contains(row[1].toLowerCase(Locale.ROOT))) {
                    Bitmap bm = loadNative(c, "kind_" + slug + "_" + row[2]);
                    if (bm != null) return bm;
                }
            }
        }
        if (!slug.isEmpty()) {
            Bitmap bm = loadNative(c, "kind_" + slug);
            if (bm != null) return bm;
        }
        // 场景通用高清兜底
        String g = kindSlug(kind);
        if (!g.isEmpty()) {
            String name;
            switch (g) {
                case "delivery": name = "kind_delivery"; break;
                case "locker": name = "kind_locker"; break;
                case "pickup_drink": name = "kind_drink"; break;
                default: name = ""; break;
            }
            if (!name.isEmpty()) {
                Bitmap bm = loadNative(c, name);
                if (bm != null) return bm;
            }
        }
        return null;
    }

    private static String brandSlug(String brand) {
        String b = brand == null ? "" : brand.trim().toLowerCase(Locale.ROOT);
        if (!b.isEmpty()) {
            for (String[] row : BRANDS) {
                if (b.contains(row[0])) return row[1];
            }
        }
        return "";
    }

    private static String slug(String brand, String kind) {
        String s = brandSlug(brand);
        if (!s.isEmpty()) return s;
        // 没有品牌名（排队号 / 寄存柜 / 普通快递…）时按码号类型给场景图标
        return kindSlug(kind);
    }

    /** 码号类型 → 品类素材名 */
    private static String kindSlug(String kind) {
        String k = kind == null ? "" : kind;
        if (k.contains("取件") || k.contains("快递") || k.contains("包裹")) return "delivery";
        if (k.contains("寄存") || k.contains("柜")) return "locker";
        if (k.contains("排队") || k.contains("取号")) return "queue";
        if (k.contains("取餐") || k.contains("餐")) return "pickup_drink";
        return "";
    }

    private static Bitmap load(Context c, String slug) {
        try {
            int id = c.getResources().getIdentifier("brand_" + slug, "drawable", c.getPackageName());
            if (id == 0) return null;
            Drawable d = c.getResources().getDrawable(id, c.getTheme());
            if (d == null) return null;
            Bitmap src;
            if (d instanceof BitmapDrawable) {
                src = ((BitmapDrawable) d).getBitmap();
            } else {
                int w = Math.max(1, d.getIntrinsicWidth());
                int h = Math.max(1, d.getIntrinsicHeight());
                Bitmap tmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas cv = new Canvas(tmp);
                d.setBounds(0, 0, w, h);
                d.draw(cv);
                src = tmp;
            }
            if (src == null || src.getWidth() <= 0) return null;
            // v1.6.50：识别图形组件3（图文模板左侧大图）建议 ≥224×224，按 224 缩放
            return Bitmap.createScaledBitmap(src, 224, 224, true);
        } catch (Throwable t) {
            AppLog.e("码号焦点通知 品牌图标加载失败: " + slug + " " + t);
            return null;
        }
    }

    /** v1.6.55：按资源名原样加载（保持宽高比、不裁形），超过 512 才等比缩，带缓存 */
    private static Bitmap loadNative(Context c, String name) {
        synchronized (CACHE) {
            Bitmap hit = CACHE.get(name);
            if (hit != null) return hit;
        }
        try {
            int id = c.getResources().getIdentifier(name, "drawable", c.getPackageName());
            if (id == 0) return null;
            Drawable d = c.getResources().getDrawable(id, c.getTheme());
            if (d == null) return null;
            Bitmap src;
            if (d instanceof BitmapDrawable) {
                src = ((BitmapDrawable) d).getBitmap();
            } else {
                int w = Math.max(1, d.getIntrinsicWidth());
                int h = Math.max(1, d.getIntrinsicHeight());
                Bitmap tmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas cv = new Canvas(tmp);
                d.setBounds(0, 0, w, h);
                d.draw(cv);
                src = tmp;
            }
            if (src == null || src.getWidth() <= 0) return null;
            int max = Math.max(src.getWidth(), src.getHeight());
            if (max > 512) {
                float f = 512f / max;
                src = Bitmap.createScaledBitmap(src,
                        Math.round(src.getWidth() * f), Math.round(src.getHeight() * f), true);
            }
            synchronized (CACHE) {
                CACHE.put(name, src);
            }
            return src;
        } catch (Throwable t) {
            AppLog.e("码号焦点通知 品类图标加载失败: " + name + " " + t);
            return null;
        }
    }
}
