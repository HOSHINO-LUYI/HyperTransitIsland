package com.xiaomi.transitisland;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** v500：运行日志页——沉浸状态栏 + 底部悬浮栏（导出/刷新/清空），导出到 Download */
public class LogActivity extends Activity {

    private TextView tvLog;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            tvLog.setText(colorize(AppLog.dump()));
            handler.postDelayed(this, 2000);
        }
    };

    /** v1.5.0：页面字号自适应——系统字体超大时钳制到布局可容纳范围 */
    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiFont.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStatusBarImmersive();
        setContentView(R.layout.activity_log);
        tvLog = findViewById(R.id.tvLog);
        Button btnRefresh = findViewById(R.id.btnRefresh);
        Button btnClear = findViewById(R.id.btnClear);
        Button btnExport = findViewById(R.id.btnExport);
        btnRefresh.setOnClickListener(v -> tvLog.setText(AppLog.dump()));
        btnClear.setOnClickListener(v -> {
            AppLog.clear();
            tvLog.setText(colorize(AppLog.dump()));
            Toast.makeText(this, "已清空", Toast.LENGTH_SHORT).show();
        });
        btnExport.setOnClickListener(v -> exportLog());
        handler.post(refresh);
    }

    /** v502：日志按级别着色——E=红、W=黄、其余浅灰，时间戳高亮，一眼可读 */
    private CharSequence colorize(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        String[] lines = raw.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String ln = lines[i];
            int color = 0xFFB8C0CC; // 默认浅灰
            String t = ln.trim();
            if (t.startsWith("E ") || t.contains("错误") || t.contains("失败")) {
                color = 0xFFFF6B6B;
            } else if (t.startsWith("W ") || t.startsWith("W\u3000") || t.contains("未") || t.contains("异常")) {
                color = 0xFFFFD166;
            } else if (t.contains("城市识别") || t.contains("已切换") || t.contains("已填入")) {
                color = 0xFF7EE787;
            }
            int start = sb.length();
            sb.append(ln);
            int end = sb.length();
            sb.setSpan(new android.text.style.ForegroundColorSpan(color), start, end,
                    android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            // 时间戳部分（前 ~13 字符）用更亮的白
            int sp = ln.indexOf(' ');
            if (sp > 0 && sp < 20) {
                sb.setSpan(new android.text.style.ForegroundColorSpan(0xFFFFFFFF),
                        start, start + sp, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (i < lines.length - 1) sb.append("\n");
        }
        return sb;
    }

    /** 导出日志到公共 Download 目录（Android Q+ 走 MediaStore，低版本写公共目录）。
     *  v1.3.1：导出内容 = 主日志 + 完整 Hook 原始数据（RAW 段） */
    private void exportLog() {
        try {
            String content = AppLog.dump();
            String raw = AppLog.dumpRaw();
            boolean hasRaw = raw != null && !raw.isEmpty();
            if (hasRaw) {
                content = content + "\n\n════════ 完整 Hook 原始数据（新 → 旧，仅首条快照） ════════\n"
                        + raw;
            }
            String name = "hypertransit_log_"
                    + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date())
                    + ".txt";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri uri = getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new RuntimeException("MediaStore 返回空 Uri");
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    os.write(content.getBytes("UTF-8"));
                }
            } else {
                File dir = Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS);
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                File out = new File(dir, name);
                try (OutputStream os = new FileOutputStream(out);
                     OutputStreamWriter w = new OutputStreamWriter(os, "UTF-8")) {
                    w.write(content);
                }
            }
            Toast.makeText(this, "已导出到 Download/" + name
                    + (hasRaw ? "（含完整 Hook 原始数据）" : ""), Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            AppLog.e("exportLog: " + t);
            Toast.makeText(this, "导出失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onBackPressed() {
        finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void setStatusBarImmersive() {
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
                int mode = getResources().getConfiguration().uiMode
                        & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
                if (Build.VERSION.SDK_INT >= 23
                        && mode != android.content.res.Configuration.UI_MODE_NIGHT_YES) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                }
                getWindow().getDecorView().setSystemUiVisibility(flags);
            }
        } catch (Throwable t) {
            AppLog.e("setStatusBarImmersive: " + t);
        }
    }
}
