package com.xiaomi.transitisland;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/**
 * v1.5.0：当前超级岛行程的「发起方地图 App」记录。
 *
 * Root 模式（地图联动）下，超级岛的数据来自高德/百度 hook，点击岛应当回到
 * 发起本次行程的地图 App 查看详情；免 Root 模式（本机自驱）下没有地图 App
 * 参与，点击仍回本应用。
 *
 * 记录点：LinkedTripAdapter 收到联动快照时（高德 v=1 / 百度 v=2）；
 * 清除点：行程结束 / 收岛。进程被杀后记录丢失时，按数据源设置兜底。
 */
public final class TripOrigin {

    public static final String PKG_AMAP = "com.autonavi.minimap";
    public static final String PKG_BAIDU = "com.baidu.BaiduMap";

    private static volatile String sPkg = "";

    private TripOrigin() {
    }

    /** 记录本次联动行程的发起方包名 */
    static void set(String pkg) {
        if (PKG_AMAP.equals(pkg) || PKG_BAIDU.equals(pkg)) {
            sPkg = pkg;
        }
    }

    static void clear() {
        sPkg = "";
    }

    /** 当前记录到的发起方包名（可能为空；调用方自行按数据源兜底） */
    public static String recorded() {
        return sPkg;
    }

    /**
     * Root 模式点击超级岛应打开的地图 App 包名。
     * 优先用真实行程来源；没有记录（进程刚重启/尚未收到快照）时按数据源兜底。
     * 免 Root 模式返回 null（调用方应打开本应用）。
     */
    public static String mapPackage(Context c) {
        if (!AppPrefs.isRootMode(c)) {
            return null;
        }
        String p = sPkg;
        if (PKG_AMAP.equals(p) || PKG_BAIDU.equals(p)) {
            return p;
        }
        return AppPrefs.isAmap(c) ? PKG_AMAP : PKG_BAIDU;
    }

    /** 地图 App 显示名 */
    public static String label(String pkg) {
        if (PKG_AMAP.equals(pkg)) return "高德地图";
        if (PKG_BAIDU.equals(pkg)) return "百度地图";
        return "地图 App";
    }

    /**
     * 地图 App 的启动 Intent。
     * 用 PackageManager 的 launcher intent 把地图 App 已有任务整体提到前台：
     * 高德/百度在导航中时导航页就在该任务栈顶，因此能直接回到行程详情，
     * 而不是新开一个空白主页。
     * 需要在 Manifest 的 queries 里声明包名（Android 11+ 包可见性）。
     */
    public static Intent launchIntent(Context c, String pkg) {
        if (c == null || pkg == null || pkg.isEmpty()) {
            return null;
        }
        try {
            PackageManager pm = c.getPackageManager();
            Intent i = pm.getLaunchIntentForPackage(pkg);
            if (i == null) {
                return null;
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            return i;
        } catch (Throwable t) {
            AppLog.e("TripOrigin.launchIntent(" + pkg + "): " + t);
            return null;
        }
    }

    /** 直接拉起地图 App，返回是否成功 */
    public static boolean openMapApp(Context c, String pkg) {
        Intent i = launchIntent(c, pkg);
        if (i == null) {
            return false;
        }
        try {
            c.startActivity(i);
            return true;
        } catch (Throwable t) {
            AppLog.e("TripOrigin.openMapApp(" + pkg + "): " + t);
            return false;
        }
    }
}