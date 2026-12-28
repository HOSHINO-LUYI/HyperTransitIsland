package com.xiaomi.transitisland;

import android.content.Context;
import android.content.res.Configuration;

/**
 * v1.5.0：页面字号自适应边界。
 *
 * 系统「字体大小」是全局缩放（fontScale），1.3 / 1.5 倍时，固定高度按钮、
 * 单行胶囊、两栏单选必然出现截断或换行。这里把本应用页面限定在
 * [0.85, 1.12]：
 *  - 用户调小字体 → 保留（只会更宽松，不会截断）
 *  - 用户调大字体 → 最多放大 12%，在现有布局的可容纳范围内，
 *    既尊重无障碍设置，又保证所有页面不破版
 *
 * 超级岛是系统级卡片，密度固定：RemoteViews 布局用 dp 而不是 sp 描述字号，
 * 因此完全不受系统字体缩放影响（见 layout_focus_island*.xml）。
 */
public final class UiFont {

    /** 页面允许的最小/最大字体缩放 */
    public static final float MIN_SCALE = 0.85f;
    public static final float MAX_SCALE = 1.12f;

    private UiFont() {
    }

    /** 在 Activity.attachBaseContext 里包一层，钳制 fontScale */
    public static Context wrap(Context base) {
        if (base == null) {
            return null;
        }
        try {
            Configuration cfg = new Configuration(base.getResources().getConfiguration());
            float fs = cfg.fontScale;
            if (fs < MIN_SCALE) {
                fs = MIN_SCALE;
            } else if (fs > MAX_SCALE) {
                fs = MAX_SCALE;
            } else {
                return base;
            }
            cfg.fontScale = fs;
            return base.createConfigurationContext(cfg);
        } catch (Throwable t) {
            LogSafe("UiFont.wrap fail: " + t);
            return base;
        }
    }

    private static void LogSafe(String msg) {
        try {
            AppLog.e(msg);
        } catch (Throwable ignored) {
        }
    }
}