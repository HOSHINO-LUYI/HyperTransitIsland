package com.xiaomi.transitisland;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 更新日志本地缓存。
 *
 * 缓存键带当前版本名和版本号：App 升级后键自然失效，关于页会在后台自动拉取
 * 一次新版本日志；同一版本内再次打开弹窗直接读取本地内容，不重复请求网络。
 */
final class ChangelogCache {

    private static final String PREF_NAME = "about_changelog_cache";
    private static final String KEY_LAST_RAW = "last_raw";
    private static final String KEY_LAST_VERSION = "last_version";

    private ChangelogCache() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    private static String currentKey(Context context) {
        return "changelog_" + BuildConfig.VERSION_NAME + "_" + BuildConfig.VERSION_CODE;
    }

    static String current(Context context) {
        if (context == null) return null;
        return prefs(context).getString(currentKey(context), null);
    }

    static boolean hasCurrent(Context context) {
        String raw = current(context);
        return raw != null && !raw.trim().isEmpty();
    }

    static void saveCurrent(Context context, String raw) {
        if (context == null || raw == null || raw.trim().isEmpty()) return;
        prefs(context).edit()
                .putString(currentKey(context), raw)
                .putString(KEY_LAST_RAW, raw)
                .putString(KEY_LAST_VERSION,
                        BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")")
                .apply();
    }

    /** 当前版本拉取失败时，允许展示上一版本成功缓存，避免弹窗完全无内容。 */
    static String lastRaw(Context context) {
        if (context == null) return null;
        return prefs(context).getString(KEY_LAST_RAW, null);
    }
}
