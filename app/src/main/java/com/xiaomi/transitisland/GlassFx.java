package com.xiaomi.transitisland;

import android.app.Activity;
import android.content.Context;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * v1.6.8：毛玻璃质感管理（方案一：整层模糊一次、多处复用）。
 *
 * 开启时：
 *  1) 页面底层插入 AuroraView 氛围光斑层（缓慢漂移的柔和光斑），所有 tag="glass" 的功能卡片
 *     换用半透明玻璃底，透出同一层光斑 —— 整层只画一次，多张卡片复用；
 *  2) 底部导航栏换用 BackdropBlurView：对背后滚动内容做实时高斯模糊（API 31+，
 *     saveLayer + Paint RenderEffect，滚动时内容真的被模糊），低版本降级为半透明玻璃底；
 *  3) 关闭时恢复不透明卡片模板与普通导航栏背景。
 * 开关持久化在 htisland_cfg/glass_fx，默认开启。
 */
public final class GlassFx {

    private static final String PREF = "htisland_cfg";
    private static final String KEY = "glass_fx";

    private GlassFx() {}

    public static boolean enabled(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY, true);
    }

    public static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply();
    }

    /** 给整个页面套用/还原毛玻璃质感（可在开关切换时反复调用） */
    public static void applyPage(Activity a) {
        try {
            boolean on = enabled(a);
            ViewGroup content = a.findViewById(android.R.id.content);
            if (content == null || content.getChildCount() == 0) return;
            View root = content.getChildAt(0);
            if (!(root instanceof ViewGroup)) return;
            ViewGroup page = (ViewGroup) root;

            // v1.7.2：用户自定义壁纸始终位于最底层；存在壁纸时不再叠加氛围光斑，避免改变原图观感。
            boolean customBg = AppBackground.exists(a);
            AppBackground.apply(a, page);

            // 氛围光斑层：置于壁纸之上、内容之下，仅从卡片间隙与半透明卡片中透出
            View aurora = page.findViewWithTag("glass_aurora");
            if (on && !customBg) {
                if (aurora == null) {
                    aurora = new AuroraView(a);
                    aurora.setTag("glass_aurora");
                    page.addView(aurora, 0, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
                }
                aurora.setVisibility(View.VISIBLE);
                if (aurora instanceof AuroraView) ((AuroraView) aurora).start();
            } else if (aurora != null) {
                aurora.setVisibility(View.GONE);
                if (aurora instanceof AuroraView) ((AuroraView) aurora).stop();
            }

            styleCards(page, on);
            applyNav(a, on);
        } catch (Throwable t) {
            AppLog.e("GlassFx.applyPage: " + t);
        }
    }

    /** 底部导航栏：开启时用实时背景模糊层（代码插入），关闭时用普通圆角背景 */
    private static void applyNav(Activity a, boolean on) {
        View nav = a.findViewById(R.id.navBar);
        if (nav == null) return;
        if (!(nav instanceof FrameLayout)) {
            // 结构异常兜底：保持旧版半透明/普通背景，绝不影响启动
            nav.setBackgroundResource(on ? R.drawable.bg_nav_glass : R.drawable.bg_nav_bar);
            return;
        }
        FrameLayout bar = (FrameLayout) nav;
        View existing = bar.findViewWithTag("nav_blur");
        BackdropBlurView blur = null;
        if (existing instanceof BackdropBlurView) {
            blur = (BackdropBlurView) existing;
        } else if (existing != null) {
            bar.removeView(existing);
        }

        if (on) {
            if (blur == null) {
                blur = new BackdropBlurView(a);
                blur.setTag("nav_blur");
                bar.addView(blur, 0, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
            }
            View src = a.findViewById(R.id.mainScroll);
            if (src == null) src = a.findViewById(R.id.settingsScroll);
            if (src == null) src = a.findViewById(R.id.aboutScroll); // v1.7.1：关于页
            blur.setup(src, dp(a, 22), dp(a, 23),
                    a.getColor(R.color.nav_glass),
                    a.getColor(R.color.nav_glass_stroke), dp(a, 1));
            blur.setVisibility(View.VISIBLE);
            // 背景交给模糊层绘制（染色 + 描边），避免双层底色叠加
            bar.setBackgroundResource(0);
        } else {
            if (blur != null) blur.setVisibility(View.GONE);
            bar.setBackgroundResource(R.drawable.bg_nav_bar);
        }
    }

    /** 递归给 tag="glass" 的卡片换玻璃/普通背景 */
    private static void styleCards(View v, boolean on) {
        if ("glass".equals(v.getTag())) {
            v.setBackgroundResource(on ? R.drawable.card_bg_glass : R.drawable.card_bg);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) styleCards(g.getChildAt(i), on);
        }
    }

    private static float dp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics());
    }
}
