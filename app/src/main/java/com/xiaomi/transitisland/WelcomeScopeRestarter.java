package com.xiaomi.transitisland;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 欢迎页 Root 模式下的 LSPosed 作用域重启工具。
 * 与设置页使用同一组包名和 su 重启命令，独立成类避免欢迎页复制整段设置逻辑。
 */
final class WelcomeScopeRestarter {

    private static final int[] ROWS = {
            R.id.rsRowAmap, R.id.rsRowBaidu, R.id.rsRowXmsf,
            R.id.rsRowVoice, R.id.rsRowAssistant, R.id.rsRowHealth, R.id.rsRowSystemui
    };

    private static final int[] CHECKS = {
            R.id.rsChkAmap, R.id.rsChkBaidu, R.id.rsChkXmsf,
            R.id.rsChkVoice, R.id.rsChkAssistant, R.id.rsChkHealth, R.id.rsChkSystemui
    };

    private static final int[] DOTS = {
            R.id.rsDotAmap, R.id.rsDotBaidu, R.id.rsDotXmsf,
            R.id.rsDotVoice, R.id.rsDotAssistant, R.id.rsDotHealth, R.id.rsDotSystemui
    };

    private static final String[] PKGS = {
            "com.autonavi.minimap", "com.baidu.BaiduMap", "com.xiaomi.xmsf",
            "com.miui.voiceassist", "com.miui.personalassistant",
            "com.mi.health", "com.android.systemui"
    };

    private static final String[] LABELS = {
            "高德地图", "百度地图", "小米服务框架（XMSF）",
            "超级小爱", "智能助理", "小米运动健康", "系统界面（SystemUI）"
    };

    private static final int[] COLORS = {
            0xFF16A34A, 0xFFF59E0B, 0xFF8B5CF6,
            0xFFEC4899, 0xFF10B981, 0xFFF97316, 0xFF2563EB
    };

    private WelcomeScopeRestarter() {
    }

    static void show(Activity activity) {
        if (activity == null || activity.isFinishing()) return;

        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_restart_scope);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
            lp.copyFrom(dialog.getWindow().getAttributes());
            lp.width = (int) (activity.getResources().getDisplayMetrics().widthPixels
                    - 56 * activity.getResources().getDisplayMetrics().density);
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            dialog.getWindow().setAttributes(lp);
        }

        for (int i = 0; i < ROWS.length; i++) {
            final int index = i;
            View dot = dialog.findViewById(DOTS[i]);
            if (dot != null) {
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(COLORS[i]);
                dot.setBackground(g);
            }
            dialog.findViewById(ROWS[i]).setOnClickListener(v -> {
                CheckBox checkBox = dialog.findViewById(CHECKS[index]);
                if (checkBox != null) checkBox.setChecked(!checkBox.isChecked());
                updateGoButton(dialog);
            });
        }

        updateGoButton(dialog);
        dialog.findViewById(R.id.rsBtnCancel).setOnClickListener(v -> dialog.dismiss());
        dialog.findViewById(R.id.rsBtnRestart).setOnClickListener(v -> {
            List<String[]> selected = new ArrayList<>();
            for (int i = 0; i < CHECKS.length; i++) {
                CheckBox checkBox = dialog.findViewById(CHECKS[i]);
                if (checkBox != null && checkBox.isChecked()) {
                    selected.add(new String[]{PKGS[i], LABELS[i]});
                }
            }
            dialog.dismiss();
            if (!selected.isEmpty()) restart(activity, selected);
        });
        dialog.show();
    }

    private static void updateGoButton(Dialog dialog) {
        int count = 0;
        for (int id : CHECKS) {
            CheckBox checkBox = dialog.findViewById(id);
            if (checkBox != null && checkBox.isChecked()) count++;
        }
        Button go = dialog.findViewById(R.id.rsBtnRestart);
        if (go != null) {
            go.setText("重启所选 (" + count + ")");
            go.setEnabled(count > 0);
            go.setAlpha(count > 0 ? 1f : 0.45f);
        }
    }

    private static void restart(Activity activity, List<String[]> targets) {
        Toast.makeText(activity, "正在请求 Root 并重启所选作用域…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            StringBuilder ok = new StringBuilder();
            StringBuilder fail = new StringBuilder();
            for (String[] target : targets) {
                String cmd = "com.android.systemui".equals(target[0])
                        ? "killall " + target[0]
                        : "am force-stop " + target[0];
                int code = -1;
                try {
                    Process process = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                    code = process.waitFor();
                } catch (Throwable ignored) {
                }
                if (code == 0) {
                    if (ok.length() > 0) ok.append("、");
                    ok.append(target[1]);
                } else {
                    if (fail.length() > 0) fail.append("、");
                    fail.append(target[1]);
                }
            }

            String message;
            if (fail.length() == 0) {
                message = "已重启：" + ok;
            } else {
                message = (ok.length() > 0 ? "已重启：" + ok + "；" : "")
                        + "失败：" + fail + "（请检查 Root 授权）";
            }
            final String result = message;
            activity.runOnUiThread(() -> Toast.makeText(activity, result, Toast.LENGTH_LONG).show());
        }, "welcome-scope-restart").start();
    }
}
