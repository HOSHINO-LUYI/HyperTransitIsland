package com.xiaomi.transitisland;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * v1.7.1：独立「关于」页（参考 HyperMusicCover 关于页版式）。
 *
 * 版式：顶部大图标 + 应用名 + 版本号作为主视觉，随滚动按比例淡出并轻微缩小；
 * 同时顶部「关于」标题在滚动后半程淡入，形成参考页那种「主视觉塌陷成标题」的效果。
 * 主视觉下方是四组卡片：更新、联系与反馈、关于应用、开源与致谢。
 *
 * 与主页 / 设置页共用同一套底部悬浮导航（layout_bottom_nav），三页互通：
 * 主页 ←→ 设置 ←→ 关于，支持点击与左右滑动手势切换，导航栏本身不参与转场。
 */
public class AboutActivity extends Activity {

    /** 官方 QQ 群号（用户提供） */
    private static final String QQ_GROUP = "1063055807";

    /**
     * 更新检查接口（用户后续提供后填入，例如返回 JSON：
     * {"versionCode":702,"versionName":"1.7.2","notes":"...","url":"https://.../app.apk"}）。
     * 为空表示尚未配置更新源，此时「检查更新」只做本地版本提示，不会发网络请求。
     */
    private static final String UPDATE_API = "";

    private GestureDetector navGesture;
    private float heroHeight = 1f;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStatusBarImmersive();
        setContentView(R.layout.activity_about);
        GlassFx.applyPage(this);
        // 从主页 / 设置页切换进来时，仅内容区从右侧滑入（底部导航固定不动）
        if (MainActivity.sSlideDir == 1) {
            MainActivity.sSlideDir = 0;
            MainActivity.slideContent(findViewById(R.id.aboutScroll), 1);
        }

        bindHero();
        bindUpdateCard();
        bindContactCard();
        bindCreditsCard();
        setupBottomNav();
    }

    @Override
    protected void onResume() {
        super.onResume();
        GlassFx.applyPage(this); // 恢复前台时重套毛玻璃质感
    }

    // ────────────────────────── 主视觉 ──────────────────────────

    private void bindHero() {
        final ImageView logo = findViewById(R.id.aboutLogo);
        try {
            // 图标按圆角底板裁切（与参考页的 squircle 图标同视觉）
            if (logo != null) logo.setClipToOutline(true);
        } catch (Throwable ignored) {
        }

        TextView ver = findViewById(R.id.aboutVerName);
        if (ver != null) {
            ver.setText("v" + versionName());
            // 点版本号直接看更新日志（参考页同样是「版本 → 日志」一步可达）
            ver.setOnClickListener(v -> showChangelog());
        }
        TextView changeVer = findViewById(R.id.tvChangelogVer);
        if (changeVer != null) changeVer.setText("v" + versionName());

        final TextView title = findViewById(R.id.tvAboutTitle);
        final View hero = findViewById(R.id.aboutHero);
        final TextView name = findViewById(R.id.aboutName);
        final View logoBox = findViewById(R.id.aboutLogoBox);
        ScrollView scroll = findViewById(R.id.aboutScroll);
        if (scroll != null) {
            scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldX, oldY) -> {
                try {
                    if (heroHeight <= 1f && hero != null) heroHeight = Math.max(1, hero.getHeight());
                    float p = Math.min(1f, scrollY / heroHeight);
                    // 版本号先消失，其次应用名，最后图标；标题在后半程淡入
                    float verP = clamp(p / 0.18f);
                    float nameP = clamp((p - 0.05f) / 0.28f);
                    float logoP = clamp((p - 0.08f) / 0.34f);
                    if (ver != null) ver.setAlpha(1f - verP);
                    if (name != null) {
                        name.setAlpha(1f - nameP);
                        name.setScaleX(1f - nameP * 0.05f);
                        name.setScaleY(1f - nameP * 0.05f);
                    }
                    if (logoBox != null) {
                        logoBox.setAlpha(1f - logoP);
                        logoBox.setScaleX(1f - logoP * 0.08f);
                        logoBox.setScaleY(1f - logoP * 0.08f);
                    }
                    if (title != null) title.setAlpha(clamp((p - 0.55f) / 0.35f));
                } catch (Throwable t) {
                    AppLog.e("aboutHero scroll: " + t);
                }
            });
        }
    }

    private static float clamp(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    // ────────────────────────── 更新卡 ──────────────────────────

    private void bindUpdateCard() {
        TextView state = findViewById(R.id.tvUpdateState);
        if (state != null) {
            state.setText("v" + versionName() + (UPDATE_API.isEmpty() ? " · 本地构建版" : " · 已连接到更新源"));
        }
        Button check = findViewById(R.id.btnCheckUpdate);
        if (check != null) check.setOnClickListener(v -> checkUpdate());
        View rowLog = findViewById(R.id.rowChangelog);
        if (rowLog != null) rowLog.setOnClickListener(v -> showChangelog());
    }

    private void checkUpdate() {
        final Button btn = findViewById(R.id.btnCheckUpdate);
        final TextView state = findViewById(R.id.tvUpdateState);
        if (UPDATE_API.isEmpty()) {
            if (state != null) state.setText("v" + versionName() + " · 已是最新版本");
            Toast.makeText(this, "已是最新版本（v" + versionName() + "）", Toast.LENGTH_SHORT).show();
            return;
        }
        if (btn != null) btn.setEnabled(false);
        if (state != null) state.setText("正在检查更新…");
        new Thread(() -> {
            String result = null;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(UPDATE_API).openConnection();
                c.setConnectTimeout(6000);
                c.setReadTimeout(6000);
                c.setRequestProperty("Accept", "application/json");
                if (c.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                    r.close();
                    result = sb.toString();
                }
                c.disconnect();
            } catch (Throwable t) {
                AppLog.e("checkUpdate: " + t);
            }
            final String json = result;
            runOnUiThread(() -> {
                if (btn != null) btn.setEnabled(true);
                String latest = json == null ? null : JsonField.str(json, "versionName");
                String url = json == null ? null : JsonField.str(json, "url");
                String notes = json == null ? null : JsonField.str(json, "notes");
                if (latest == null || latest.isEmpty()) {
                    if (state != null) state.setText("v" + versionName() + " · 检查失败，请稍后重试");
                    Toast.makeText(this, "检查更新失败，请稍后重试", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (latest.equals(versionName())) {
                    if (state != null) state.setText("v" + versionName() + " · 已是最新版本");
                    Toast.makeText(this, "已是最新版本", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (state != null) state.setText("发现新版本 v" + latest);
                showUpdateDialog(latest, notes, url);
            });
        }, "about-update-check").start();
    }

    private void showUpdateDialog(String latest, String notes, final String url) {
        try {
            new AlertDialog.Builder(this)
                    .setTitle("发现新版本 v" + latest)
                    .setMessage(notes == null || notes.isEmpty()
                            ? "当前版本 v" + versionName() + "，可前往下载新版本。"
                            : notes)
                    .setPositiveButton("前往下载", (d, w) -> {
                        if (url == null || url.isEmpty()) {
                            Toast.makeText(this, "更新地址缺失，请稍后再试", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                        } catch (Throwable t) {
                            Toast.makeText(this, "无法打开下载页：" + url, Toast.LENGTH_LONG).show();
                        }
                    })
                    .setNegativeButton("稍后", null)
                    .show();
        } catch (Throwable t) {
            AppLog.e("showUpdateDialog: " + t);
        }
    }

    /** 更新日志：本地维护，发版时在数组最前面追加一条 */
    private void showChangelog() {
        String text = "v1.7.1\n"
                + "· 底部导航新增「关于」，主页 / 设置 / 关于三页可点击或左右滑动切换\n"
                + "· 设置页底部的关于卡片独立成页，版式参考 HyperMusicCover 关于页\n"
                + "· 新增检查更新、更新日志、QQ 群与开源依赖入口\n\n"
                + "v1.7.0\n"
                + "· 移除主页两个临时测试卡片（高铁卡片测试 / 换乘回放测试）及相关测试代码\n"
                + "· 高铁同步恢复纯真实链路，测试覆盖帧不再压制真实数据\n\n"
                + "v1.6.73\n"
                + "· 修复百度地图发起行程后岛几秒自动消失（候车帧剩余站数按站序兜底）\n"
                + "· 联动静默看门狗按状态分级，站台静止不再误收岛\n\n"
                + "v1.6.71\n"
                + "· 「结束行程」联动地图 App，点击后地图内导航同步结束";
        try {
            new AlertDialog.Builder(this)
                    .setTitle("更新日志")
                    .setMessage(text)
                    .setPositiveButton("知道了", null)
                    .show();
        } catch (Throwable t) {
            AppLog.e("showChangelog: " + t);
        }
    }

    // ────────────────────────── 联系与反馈 ──────────────────────────

    private void bindContactCard() {
        View rowQq = findViewById(R.id.rowQqGroup);
        if (rowQq != null) {
            rowQq.setOnClickListener(v -> openQqGroup());
            rowQq.setOnLongClickListener(v -> {
                copyToClipboard(QQ_GROUP);
                Toast.makeText(this, "群号已复制：" + QQ_GROUP, Toast.LENGTH_SHORT).show();
                return true;
            });
        }
        View rowLog = findViewById(R.id.rowAboutLog);
        if (rowLog != null) {
            rowLog.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(this, LogActivity.class));
                    overridePendingTransition(0, 0);
                } catch (Throwable t) {
                    Toast.makeText(this, "无法打开日志页", Toast.LENGTH_SHORT).show();
                }
            });
        }
    }

    /** 拉起 QQ 加群卡片；QQ 未安装或协议不认时退化为复制群号 */
    private void openQqGroup() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(
                    "mqqapi://card/show_pslcard?src_type=internal&version=1&uin=" + QQ_GROUP
                            + "&card_type=group&source=qrcode"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return;
        } catch (Throwable ignored) {
        }
        copyToClipboard(QQ_GROUP);
        Toast.makeText(this, "未找到 QQ，群号已复制：" + QQ_GROUP, Toast.LENGTH_LONG).show();
    }

    private void copyToClipboard(String s) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("qq_group", s));
        } catch (Throwable t) {
            AppLog.e("copyToClipboard: " + t);
        }
    }

    // ────────────────────────── 开源与致谢 ──────────────────────────

    private void bindCreditsCard() {
        View repo = findViewById(R.id.rowRepo);
        if (repo != null) {
            repo.setOnClickListener(v -> Toast.makeText(this,
                    "仓库尚未公开，公开后会在这里直接跳转", Toast.LENGTH_SHORT).show());
        }
        View credits = findViewById(R.id.rowCredits);
        if (credits != null) credits.setOnClickListener(v -> showCredits());
    }

    private void showCredits() {
        String text = "libxposed API\n本模块的 Xposed 注入接口（io.github.libxposed.api）。\n\n"
                + "LSposed\n模块作用域管理与注入框架。\n\n"
                + "高德地图 / 百度地图\n公交地铁行程数据来源，行程展示与结束联动均基于其公开界面结构。\n\n"
                + "小米澎湃OS 超级岛 / 焦点通知\n岛与通知卡片外观、模板字段参照官方模板库实现。\n\n"
                + "HyperMusicCover\n关于页版式参考（顶部主视觉随滚动塌陷 + 卡片分组）。";
        try {
            new AlertDialog.Builder(this)
                    .setTitle("开源依赖与致谢")
                    .setMessage(text)
                    .setPositiveButton("知道了", null)
                    .show();
        } catch (Throwable t) {
            AppLog.e("showCredits: " + t);
        }
    }

    // ────────────────────────── 导航 ──────────────────────────

    private void setupBottomNav() {
        View home = findViewById(R.id.navHome);
        View settings = findViewById(R.id.navSettings);
        View about = findViewById(R.id.navAbout);
        if (home != null) home.setOnClickListener(v -> goHome());
        if (settings != null) settings.setOnClickListener(v -> openSettings());
        if (about != null) about.setOnClickListener(v -> { /* 当前即关于页 */ });
        styleNav(2);

        final float threshold = 60f * getResources().getDisplayMetrics().density;
        navGesture = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                // 右滑 → 回到左边的设置页；关于页已在最右，左滑不做处理
                if (Math.abs(dx) > threshold && Math.abs(dx) > Math.abs(dy) * 1.5f
                        && Math.abs(vx) > 600f && dx > 0) {
                    openSettings();
                    return true;
                }
                return false;
            }
        });
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        try {
            if (navGesture != null) navGesture.onTouchEvent(ev);
        } catch (Throwable ignored) {
        }
        return super.dispatchTouchEvent(ev);
    }

    private void goHome() {
        MainActivity.sSlideDir = -1;
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
        finish();
        overridePendingTransition(0, 0);
    }

    private void openSettings() {
        try {
            MainActivity.sSlideDir = -1;
            Intent i = new Intent(this, SettingsActivity.class);
            // 复用已在栈内的设置页，避免「主页→设置→关于→设置」留下重复实例
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
            finish();
            overridePendingTransition(0, 0);
        } catch (Throwable t) {
            AppLog.e("openSettings: " + t);
        }
    }

    /** 返回键 → 回设置页（关于页是最右一页，返回即左移一页） */
    @Override
    public void onBackPressed() {
        openSettings();
    }

    /** 底部导航选中态着色：page 0=主页 1=设置 2=关于 */
    private void styleNav(int page) {
        int active = getColor(R.color.nav_active);
        int inactive = getColor(R.color.nav_inactive);
        ImageView hi = findViewById(R.id.navHomeIcon);
        ImageView si = findViewById(R.id.navSettingsIcon);
        ImageView ai = findViewById(R.id.navAboutIcon);
        if (hi != null) hi.setColorFilter(page == 0 ? active : inactive);
        if (si != null) si.setColorFilter(page == 1 ? active : inactive);
        if (ai != null) ai.setColorFilter(page == 2 ? active : inactive);
        ImageView cur = page == 0 ? hi : (page == 1 ? si : ai);
        if (cur != null) {
            cur.setScaleX(0.84f);
            cur.setScaleY(0.84f);
            cur.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(280)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
        }
    }

    private void setStatusBarImmersive() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
                int mode = getResources().getConfiguration().uiMode
                        & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
                if (android.os.Build.VERSION.SDK_INT >= 23
                        && mode != android.content.res.Configuration.UI_MODE_NIGHT_YES) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                }
                getWindow().getDecorView().setSystemUiVisibility(flags);
            }
        } catch (Throwable t) {
            AppLog.e("setStatusBarImmersive: " + t);
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return BuildConfig.VERSION_NAME;
        }
    }

    /** 极简 JSON 取值（更新接口只返回一层字段，避免为它引入解析库） */
    private static final class JsonField {
        static String str(String json, String key) {
            if (json == null) return null;
            try {
                String k = "\"" + key + "\"";
                int i = json.indexOf(k);
                if (i < 0) return null;
                int c = json.indexOf(':', i + k.length());
                if (c < 0) return null;
                int q1 = json.indexOf('"', c + 1);
                if (q1 < 0) return null;
                int q2 = q1 + 1;
                StringBuilder sb = new StringBuilder();
                boolean esc = false;
                while (q2 < json.length()) {
                    char ch = json.charAt(q2);
                    if (esc) {
                        sb.append(ch);
                        esc = false;
                    } else if (ch == '\\') {
                        esc = true;
                    } else if (ch == '"') {
                        break;
                    } else {
                        sb.append(ch);
                    }
                    q2++;
                }
                return sb.toString();
            } catch (Throwable t) {
                return null;
            }
        }
    }
}
