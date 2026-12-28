package com.xiaomi.transitisland;

import android.app.Activity;
import android.content.res.Configuration;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import com.xiaomi.transitisland.watch.WatchBridge;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * v1.6.7：穿戴设备卡片统一绑定器（主页 Root 与设置页免 Root 共用同一套布局与口径）。
 * 信息层级：设备名 → 连接状态（加粗、醒目色）→ 最后同步时间（精确到秒，贴标题左对齐）。
 * 同步按钮背景随连接状态变化：未连接=灰，已连接=绿。
 */
public final class WatchCardBinder {

    private WatchCardBinder() {}

    public static void apply(Activity a) {
        try {
            if (a == null || a.findViewById(R.id.cardWatch) == null) return;
            boolean bound = WatchBridge.isWatchBound();
            String name = WatchBridge.watchName();
            boolean night = isNight(a);

            TextView tvName = a.findViewById(R.id.tvWatchName);
            TextView tvState = a.findViewById(R.id.tvWatchState);
            TextView tvTs = a.findViewById(R.id.tvWatchTs);
            TextView tvHint = a.findViewById(R.id.tvWatchHint);
            View rowTs = a.findViewById(R.id.rowWatchTs);
            ImageView img = a.findViewById(R.id.imgWatch);
            ImageView outline = a.findViewById(R.id.imgWatchOutline);
            View alert = a.findViewById(R.id.watchAlert);
            View faceBg = a.findViewById(R.id.watchFaceBg);
            Button sync = a.findViewById(R.id.btnWatchSync);

            if (tvName != null) {
                tvName.setText(bound
                        ? (name != null && !name.isEmpty() ? name : "设备名未知")
                        : "未连接穿戴设备");
            }
            if (tvState != null) {
                // v1.6.10：已连接时在后面追加手表端快应用版本号（由手表端连接/取数时上报）
                String stateText = bound ? "已连接" : "未连接";
                if (bound) {
                    String ver = WatchBridge.watchAppVersion();
                    stateText = (ver != null && !ver.isEmpty())
                            ? ("已连接 · v" + ver)
                            : "已连接 · 版本待上报";
                }
                tvState.setText(stateText);
                tvState.setTextColor(bound
                        ? (night ? 0xFF4ADE80 : 0xFF15803D)
                        : (night ? 0xFFFF6B6B : 0xFFC62828));
            }
            if (tvTs != null) tvTs.setText(formatTs(WatchBridge.lastWatchTs()));
            if (rowTs != null) rowTs.setVisibility(bound ? View.VISIBLE : View.GONE);
            if (tvHint != null) tvHint.setVisibility(bound ? View.GONE : View.VISIBLE);

            if (img != null && outline != null && alert != null) {
                int res = matchWatchImage(bound ? name : null);
                if (bound && res != 0) {
                    img.setImageResource(res);
                    img.setVisibility(View.VISIBLE);
                    outline.setVisibility(View.GONE);
                    alert.setVisibility(View.GONE);
                    if (faceBg != null) faceBg.setVisibility(View.GONE);
                } else {
                    img.setVisibility(View.GONE);
                    outline.setVisibility(View.VISIBLE);
                    alert.setVisibility(bound ? View.GONE : View.VISIBLE);
                    if (faceBg != null) faceBg.setVisibility(bound ? View.GONE : View.VISIBLE);
                }
            }

            // v1.6.7：同步按钮——未连接灰底 / 已连接绿底
            if (sync != null) {
                sync.setBackgroundResource(bound
                        ? R.drawable.btn_sync_green : R.drawable.btn_sync_gray);
            }
        } catch (Throwable t) {
            AppLog.e("WatchCardBinder.apply: " + t);
        }
    }

    /** 最后同步时间：今天只显示时分秒，跨天补月-日；无记录显示“暂无同步” */
    static String formatTs(long ts) {
        if (ts <= 0L) return "暂无同步";
        Date d = new Date(ts);
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(d);
        String pat = today.equals(day) ? "HH:mm:ss" : "MM-dd HH:mm:ss";
        return new SimpleDateFormat(pat, Locale.CHINA).format(d);
    }

    static int matchWatchImage(String name) {
        if (name == null) return 0;
        String n = name.toLowerCase(Locale.US);
        for (Rule r : RULES) {
            for (String k : r.keys) {
                if (n.contains(k)) return r.res;
            }
        }
        return 0;
    }

    /** 机型匹配规则：特殊版本（Pro/陶瓷/原神/活力/青春/运动等）在前，普通系列在后，避免被父系列抢先匹配 */
    private static final class Rule {
        final int res;
        final String[] keys;
        Rule(int res, String[] keys) { this.res = res; this.keys = keys; }
    }

    private static final List<Rule> RULES = Arrays.asList(
        // ===== Redmi 手表 =====
        new Rule(R.drawable.ic_watch_redmi6_active, new String[]{"watch 6 活力", "watch6 active", "活力版", "q65acn"}),
        new Rule(R.drawable.ic_watch_redmi3_lite, new String[]{"watch 3 青春", "watch3 lite", "青春版", "m65ac"}),
        new Rule(R.drawable.ic_watch_redmi5, new String[]{"redmi watch 5", "redmi watch5", "红米手表5"}),
        new Rule(R.drawable.ic_watch_redmi6, new String[]{"redmi watch 6", "redmi watch6", "红米手表6", "watch 6", "watch6"}),
        new Rule(R.drawable.ic_watch_redmi3, new String[]{"redmi watch 3", "redmi watch3", "红米手表3"}),
        new Rule(R.drawable.ic_watch_redmi4, new String[]{"redmi watch 4", "redmi watch4", "红米手表4"}),
        new Rule(R.drawable.ic_watch_redmi2, new String[]{"redmi watch 2", "redmi watch2", "红米手表2"}),
        new Rule(R.drawable.ic_watch_redmi1, new String[]{"redmi 手表", "redmi watch", "红米手表"}),
        // ===== Xiaomi 手表 =====
        new Rule(R.drawable.ic_watch_mi5_esim, new String[]{"xiaomi watch 5", "watch 5 esim", "5 esim", "o61lte"}),
        new Rule(R.drawable.ic_watch_mi6, new String[]{"xiaomi watch 6", "小米手表6"}),
        new Rule(R.drawable.ic_watch_mi_color2, new String[]{"color 2", "color2", "k63"}),
        new Rule(R.drawable.ic_watch_h1, new String[]{"watch h1", "h1"}),
        new Rule(R.drawable.ic_watch_s1pro, new String[]{"s1 pro", "s1pro", "l61"}),
        new Rule(R.drawable.ic_watch_s1, new String[]{"watch s1", "s1", "k62"}),
        new Rule(R.drawable.ic_watch_s2_42, new String[]{"s2 42", "42mm", "m62a"}),
        new Rule(R.drawable.ic_watch_s2_46, new String[]{"s2 46", "46mm", "m62s"}),
        new Rule(R.drawable.ic_watch_s3_car, new String[]{"s3 car", "n62car"}),
        new Rule(R.drawable.ic_watch_s3_cg, new String[]{"s3 cg", "n62cg"}),
        new Rule(R.drawable.ic_watch_s3, new String[]{"watch s3", "s3", "n62"}),
        new Rule(R.drawable.ic_watch_s4_41, new String[]{"s4 41", "41mm", "o63"}),
        new Rule(R.drawable.ic_watch_s4_sport, new String[]{"s4 sport", "sport", "n62s"}),
        new Rule(R.drawable.ic_watch_s4_lte, new String[]{"s4 esim", "lte", "o62lte"}),
        new Rule(R.drawable.ic_watch_s4_m, new String[]{"o62m"}),
        new Rule(R.drawable.ic_watch_s5_46, new String[]{"s5 46", "p62"}),
        new Rule(R.drawable.ic_watch_s5, new String[]{"watch s5", "s5", "q63"}),
        new Rule(R.drawable.ic_watch_mi_color_sport, new String[]{"color 运动", "运动版", "sports"}),
        new Rule(R.drawable.ic_watch_mi_color, new String[]{"手表color", "color", "ds"}),
        new Rule(R.drawable.ic_watch_mars, new String[]{"mars"}),
        // ===== Redmi 手环 =====
        new Rule(R.drawable.ic_band_redmi4, new String[]{"redmi 手环 4", "redmi band 4", "红米手环4"}),
        new Rule(R.drawable.ic_band_redmi2, new String[]{"redmi 手环2", "redmi band 2", "红米手环2"}),
        new Rule(R.drawable.ic_band_redmi3, new String[]{"redmi 手环3", "redmi band 3", "红米手环3"}),
        new Rule(R.drawable.ic_band_redmi1, new String[]{"redmi 手环", "redmi band", "红米手环"}),
        // ===== 小米手环 10 系 =====
        new Rule(R.drawable.ic_band_mi10_pro_tc, new String[]{"10 pro 陶瓷", "pro 陶瓷", "p67tc"}),
        new Rule(R.drawable.ic_band_mi10_pro, new String[]{"手环10 pro", "band 10 pro", "10 pro", "p67cn"}),
        new Rule(R.drawable.ic_band_mi10_gold, new String[]{"耀影金", "gold", "o66lj"}),
        new Rule(R.drawable.ic_band_mi10_tc, new String[]{"手环10 陶瓷", "10 陶瓷", "o66tc"}),
        new Rule(R.drawable.ic_band_mi10, new String[]{"手环10", "band 10", "band10", "o66cn"}),
        // ===== 小米手环 11 系 =====
        new Rule(R.drawable.ic_band_mi11_u, new String[]{"全金属", "metal", "q66u"}),
        new Rule(R.drawable.ic_band_mi11_ys, new String[]{"原神", "ys", "q66ys"}),
        new Rule(R.drawable.ic_band_mi11_tc, new String[]{"手环11 陶瓷", "11 陶瓷", "q66tc"}),
        new Rule(R.drawable.ic_band_mi11, new String[]{"手环11", "band 11", "band11", "q66nfc"}),
        // ===== 小米手环 5~9 系（Pro / 特别版在前） =====
        new Rule(R.drawable.ic_band_mi9_pro, new String[]{"手环9 pro", "band 9 pro", "9 pro", "n67cn"}),
        new Rule(R.drawable.ic_band_mi9_tc, new String[]{"手环9 陶瓷", "9 陶瓷", "n66tc"}),
        new Rule(R.drawable.ic_band_mi9, new String[]{"手环9", "band 9", "band9", "n66cn"}),
        new Rule(R.drawable.ic_band_mi8_pro_ys, new String[]{"8 pro 原神", "m67ys"}),
        new Rule(R.drawable.ic_band_mi8_pro, new String[]{"手环8 pro", "band 8 pro", "8 pro", "m67"}),
        new Rule(R.drawable.ic_band_mi8_dsn, new String[]{"迪士尼", "dsn", "m66dsn"}),
        new Rule(R.drawable.ic_band_mi8, new String[]{"手环8", "band 8", "band8", "m66nfc"}),
        new Rule(R.drawable.ic_band_mi7_pro, new String[]{"手环7 pro", "band 7 pro", "7 pro", "l67"}),
        new Rule(R.drawable.ic_band_mi7, new String[]{"手环7", "band 7", "band7", "v7nfc"}),
        new Rule(R.drawable.ic_band_mi6, new String[]{"手环6", "band 6", "band6", "v6nfc"}),
        new Rule(R.drawable.ic_band_mi5, new String[]{"手环5", "band 5", "band5", "v5h"})
    );

    private static boolean isNight(Activity a) {
        return (a.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }
}
