package com.xiaomi.transitisland;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ViewFlipper;

import com.xiaomi.transitisland.watch.WatchBridge;

/**
 * 首次启动欢迎页。
 *
 * 三页结构：产品介绍 → 按运行模式展示权限/通道 → 风险与用户须知。
 * 仅在首次安装（或清除应用数据）后由 MainActivity 拉起；设置页可回放。
 */
public class WelcomeActivity extends Activity {

    public static final String EXTRA_REPLAY = "replay_welcome";
    private static final String PREF_NAME = "welcome_prefs";
    private static final String KEY_SEEN_V1 = "seen_welcome_v1";
    private static final int REQ_WELCOME_PERMISSIONS = 7101;
    private static final int REQ_SHIZUKU = 7102;

    private boolean replay;
    private boolean leaving;
    private boolean selectedRoot;
    private boolean askedNotification;
    private boolean askedLocation;
    private boolean rootChecking;
    private boolean rootGranted;

    private ViewFlipper flipper;
    private View modeSelf;
    private View modeRoot;
    private ImageView selfCheck;
    private ImageView rootCheck;

    private View locationRow;
    private View shizukuRow;
    private View rootExtra;
    private TextView notifStatus;
    private TextView locationStatus;
    private TextView shizukuStatus;
    private TextView rootStatus;
    private TextView whitelistStatus;
    private TextView rootScopeHint;

    public static boolean isSeen(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        if (prefs.getBoolean(KEY_SEEN_V1, false)) return true;

        // 覆盖安装的老用户没有欢迎页标记，但不属于“首次安装”，直接补写已读。
        try {
            android.content.pm.PackageInfo pi = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            if (pi.lastUpdateTime > pi.firstInstallTime + 1000L) {
                markSeen(context);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void markSeen(Context context) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SEEN_V1, true)
                .apply();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        replay = getIntent() != null && getIntent().getBooleanExtra(EXTRA_REPLAY, false);
        selectedRoot = AppPrefs.isRootMode(this);
        setStatusBarImmersive();
        setContentView(R.layout.activity_welcome);

        TextView version = findViewById(R.id.welcomeVersion);
        if (version != null) version.setText("HyperTransitIsland · v" + versionName());

        flipper = findViewById(R.id.welcomeFlipper);

        bindClick(R.id.welcomeNext, v -> showSetupPage());
        bindClick(R.id.welcomeBack, v -> showIntroPage());
        bindClick(R.id.welcomeNextSetup, v -> showRiskPage());
        bindClick(R.id.welcomeRiskBack, v -> showSetupPage());
        bindClick(R.id.welcomeStart, v -> finishWelcome());

        bindPermissionRows();
        bindModeRows();
        selectMode(selectedRoot);
        refreshPermissionStatus();
        playIntroAnimations();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshPermissionStatus();
    }

    private void bindClick(int id, View.OnClickListener listener) {
        View view = findViewById(id);
        if (view != null) view.setOnClickListener(listener);
    }

    private void bindPermissionRows() {
        notifStatus = findViewById(R.id.welcomeNotifStatus);
        locationStatus = findViewById(R.id.welcomeLocationStatus);
        shizukuStatus = findViewById(R.id.welcomeShizukuStatus);
        rootStatus = findViewById(R.id.welcomeRootStatus);
        whitelistStatus = findViewById(R.id.welcomeWhitelistStatus);
        rootScopeHint = findViewById(R.id.welcomeRootScopeHint);
        locationRow = findViewById(R.id.welcomePermLocation);
        shizukuRow = findViewById(R.id.welcomePermShizuku);
        rootExtra = findViewById(R.id.welcomeRootExtra);

        bindClick(R.id.welcomePermNotif, v -> onNotificationRowClick());
        bindClick(R.id.welcomePermLocation, v -> onLocationRowClick());
        bindClick(R.id.welcomePermShizuku, v -> onShizukuRowClick());
        bindClick(R.id.welcomePermRoot, v -> requestRoot());
        bindClick(R.id.welcomeBtnWhitelist, v -> toggleWhitelist());
        bindClick(R.id.welcomeBtnRestartScopes, v -> WelcomeScopeRestarter.show(this));
    }

    private void bindModeRows() {
        modeSelf = findViewById(R.id.welcomeModeSelf);
        modeRoot = findViewById(R.id.welcomeModeRoot);
        selfCheck = findViewById(R.id.welcomeSelfCheck);
        rootCheck = findViewById(R.id.welcomeRootCheck);

        if (modeSelf != null) modeSelf.setOnClickListener(v -> selectMode(false));
        if (modeRoot != null) modeRoot.setOnClickListener(v -> selectMode(true));
    }

    private void selectMode(boolean root) {
        selectedRoot = root;
        applyModeSelection(modeSelf, selfCheck, !root);
        applyModeSelection(modeRoot, rootCheck, root);
        updateModeSpecificUi();
    }

    private void applyModeSelection(View card, ImageView check, boolean selected) {
        if (card != null) card.setSelected(selected);
        if (check != null) {
            check.setSelected(selected);
            check.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
        }
    }

    private void updateModeSpecificUi() {
        if (locationRow != null) {
            locationRow.setVisibility(selectedRoot ? View.GONE : View.VISIBLE);
        }
        if (shizukuRow != null) {
            shizukuRow.setVisibility(selectedRoot ? View.GONE : View.VISIBLE);
        }
        if (rootExtra != null) {
            rootExtra.setVisibility(selectedRoot ? View.VISIBLE : View.GONE);
        }
        refreshPermissionStatus();
    }

    private void refreshPermissionStatus() {
        boolean notifGranted = IslandSender.hasPerm(this);
        boolean locationGranted = LocationEngine.hasPermission(this);
        renderStatus(notifStatus, notifGranted ? "已允许" : "去授权", notifGranted);
        renderStatus(locationStatus, locationGranted ? "已允许" : "去授权", locationGranted);

        boolean shizukuReady = XmsfIslandBypass.isShizukuReady();
        boolean shizukuRunning = XmsfIslandBypass.isShizukuRunning();
        renderStatus(shizukuStatus,
                shizukuReady ? "已授权" : (shizukuRunning ? "去授权" : "未运行"),
                shizukuReady);

        if (rootChecking) {
            renderStatus(rootStatus, "检测中", false);
        } else {
            renderStatus(rootStatus, rootGranted ? "已授权" : "去授权", rootGranted);
        }

        boolean whitelist = AppPrefs.unlockFocusWhitelist(this);
        renderStatus(whitelistStatus, whitelist ? "已开启" : "已关闭", whitelist);

        if (rootScopeHint != null) {
            boolean xposed = XmsfIslandBypass.isXposedActive(this);
            String moduleState = xposed
                    ? "已检测到 Xposed/LSPosed 桥接。"
                    : "暂未检测到模块桥接，请先确认 LSPosed 已激活。";
            rootScopeHint.setText(moduleState
                    + "请在 LSPosed 中为以下作用域勾选本模块：高德地图、百度地图、"
                    + "小米服务框架（XMSF）、超级小爱、智能助理、小米运动健康、"
                    + "系统界面（SystemUI）。勾选并开启移除白名单后，需要重启对应作用域；"
                    + "SystemUI 重启后会自动重建。");
        }
    }

    private void renderStatus(TextView status, String text, boolean good) {
        if (status == null) return;
        status.setText(text);
        if (good) {
            status.setTextColor(0xFF8BE7C0);
            status.setBackgroundResource(R.drawable.bg_welcome_status_granted);
        } else {
            status.setTextColor(0xFFDCE8F8);
            status.setBackgroundResource(R.drawable.bg_welcome_status_pill);
        }
    }

    private void onNotificationRowClick() {
        if (IslandSender.hasPerm(this)) return;
        if (Build.VERSION.SDK_INT < 33) {
            openAppDetailsSettings();
            return;
        }
        if (!askedNotification || shouldShowRequestPermissionRationale(
                Manifest.permission.POST_NOTIFICATIONS)) {
            askedNotification = true;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_WELCOME_PERMISSIONS);
        } else {
            openNotificationSettings();
        }
    }

    private void onLocationRowClick() {
        if (LocationEngine.hasPermission(this)) return;
        if (!askedLocation || shouldShowRequestPermissionRationale(
                Manifest.permission.ACCESS_FINE_LOCATION)) {
            askedLocation = true;
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION},
                    REQ_WELCOME_PERMISSIONS);
        } else {
            openAppDetailsSettings();
        }
    }

    private void onShizukuRowClick() {
        if (XmsfIslandBypass.isShizukuReady()) {
            Toast.makeText(this, "Shizuku 已授权", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!XmsfIslandBypass.isShizukuRunning()) {
            Toast.makeText(this, "未检测到 Shizuku，请先安装并启动 Shizuku",
                    Toast.LENGTH_SHORT).show();
            XmsfIslandBypass.openShizukuManager(this);
            return;
        }
        boolean requested = XmsfIslandBypass.requestPermission(REQ_SHIZUKU);
        if (!requested) {
            Toast.makeText(this, "请在 Shizuku 管理器中手动授权", Toast.LENGTH_SHORT).show();
            XmsfIslandBypass.openShizukuManager(this);
        }
    }

    private void requestRoot() {
        if (rootChecking) return;
        rootChecking = true;
        rootGranted = false;
        refreshPermissionStatus();
        Toast.makeText(this, "请在 Root 授权弹窗中允许本应用", Toast.LENGTH_SHORT).show();

        new Thread(() -> {
            boolean granted = false;
            try {
                Process process = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
                granted = process.waitFor() == 0;
            } catch (Throwable ignored) {
            }
            final boolean result = granted;
            runOnUiThread(() -> {
                rootChecking = false;
                rootGranted = result;
                refreshPermissionStatus();
                Toast.makeText(this, result ? "Root 授权成功" : "未获得 Root 授权",
                        Toast.LENGTH_SHORT).show();
            });
        }, "welcome-root-check").start();
    }

    private void toggleWhitelist() {
        boolean enabled = !AppPrefs.unlockFocusWhitelist(this);
        AppPrefs.setUnlockFocusWhitelist(this, enabled);
        if (enabled && !rootGranted && !rootChecking) {
            requestRoot();
        }
        refreshPermissionStatus();
        Toast.makeText(this,
                enabled ? "已开启移除焦点通知白名单，请重启对应作用域"
                        : "已关闭移除焦点通知白名单",
                Toast.LENGTH_LONG).show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_SHIZUKU) {
            boolean ok = grantResults != null && grantResults.length > 0
                    && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            Toast.makeText(this, ok ? "Shizuku 授权成功" : "Shizuku 授权未完成",
                    Toast.LENGTH_SHORT).show();
        }
        refreshPermissionStatus();
    }

    private void openNotificationSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra("android.provider.extra.APP_PACKAGE", getPackageName());
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            return;
        } catch (Throwable ignored) {
        }
        openAppDetailsSettings();
    }

    private void openAppDetailsSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.fromParts("package", getPackageName(), null));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable ignored) {
        }
    }

    private void showSetupPage() {
        if (flipper == null || flipper.getDisplayedChild() == 1) return;
        flipper.setInAnimation(this, R.anim.slide_in_right);
        flipper.setOutAnimation(this, R.anim.slide_out_left);
        flipper.setDisplayedChild(1);
        selectMode(selectedRoot);
        playSetupAnimations();
    }

    private void showRiskPage() {
        if (flipper == null || flipper.getDisplayedChild() == 2) return;
        flipper.setInAnimation(this, R.anim.slide_in_right);
        flipper.setOutAnimation(this, R.anim.slide_out_left);
        flipper.setDisplayedChild(2);
        playRiskAnimations();
    }

    private void showIntroPage() {
        if (flipper == null || flipper.getDisplayedChild() == 0) return;
        flipper.setInAnimation(this, R.anim.slide_in_left);
        flipper.setOutAnimation(this, R.anim.slide_out_right);
        flipper.setDisplayedChild(0);
    }

    private void playIntroAnimations() {
        View logo = findViewById(R.id.welcomeLogo);
        View ring1 = findViewById(R.id.welcomeRing1);
        View ring2 = findViewById(R.id.welcomeRing2);
        View[] riseViews = new View[]{
                findViewById(R.id.welcomeTitle),
                findViewById(R.id.welcomeSlogan),
                findViewById(R.id.welcomeFeature1),
                findViewById(R.id.welcomeFeature2),
                findViewById(R.id.welcomeFeature3),
                findViewById(R.id.welcomeNext),
                findViewById(R.id.welcomeStep1),
                findViewById(R.id.welcomeVersion)
        };
        prepareRise(riseViews, 22);

        if (logo != null) {
            logo.setAlpha(0f);
            logo.setScaleX(0.78f);
            logo.setScaleY(0.78f);
            logo.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(120)
                    .setDuration(680)
                    .setInterpolator(new OvershootInterpolator(0.85f))
                    .start();
        }

        playRingPulse(ring1, 0, 1900);
        playRingPulse(ring2, 420, 2200);

        long[] delays = {300, 390, 500, 590, 680, 800, 870, 940};
        startRise(riseViews, delays, 520);
    }

    private void playSetupAnimations() {
        View[] views = new View[]{
                findViewById(R.id.welcomeSetupTitle),
                findViewById(R.id.welcomeSetupDesc),
                findViewById(R.id.welcomePermNotif),
                locationRow,
                shizukuRow,
                rootExtra,
                modeSelf,
                modeRoot,
                findViewById(R.id.welcomeNextSetup),
                findViewById(R.id.welcomeStep2)
        };
        prepareRise(views, 18);
        startRise(views, null, 420);
    }

    private void playRiskAnimations() {
        View[] views = new View[]{
                findViewById(R.id.welcomeRiskTitle),
                findViewById(R.id.welcomeRiskDesc),
                findViewById(R.id.welcomeRiskCard),
                findViewById(R.id.welcomeDisclaimerCard),
                findViewById(R.id.welcomeOpenSourceCard),
                findViewById(R.id.welcomeStart),
                findViewById(R.id.welcomeStep3)
        };
        prepareRise(views, 18);
        startRise(views, null, 430);
    }

    private void prepareRise(View[] views, float dpValue) {
        for (View v : views) {
            if (v == null || v.getVisibility() != View.VISIBLE) continue;
            v.setAlpha(0f);
            v.setTranslationY(dp(dpValue));
        }
    }

    private void startRise(View[] views, long[] delays, long duration) {
        long delay = 90;
        for (int i = 0; i < views.length; i++) {
            View v = views[i];
            if (v == null || v.getVisibility() != View.VISIBLE) continue;
            long d = delays != null && i < delays.length ? delays[i] : delay;
            v.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(d)
                    .setDuration(duration)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.1f))
                    .start();
            if (delays == null) delay += 65;
        }
    }

    private void playRingPulse(View ring, long delay, long duration) {
        if (ring == null) return;
        ring.setAlpha(0f);
        ring.setScaleX(0.82f);
        ring.setScaleY(0.82f);
        ring.animate()
                .alpha(0.42f)
                .scaleX(1.12f)
                .scaleY(1.12f)
                .setStartDelay(delay)
                .setDuration(duration)
                .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator())
                .withEndAction(() -> {
                    if (isFinishing() || leaving) return;
                    ring.setAlpha(0f);
                    ring.setScaleX(0.82f);
                    ring.setScaleY(0.82f);
                    playRingPulse(ring, 120, duration);
                })
                .start();
    }

    private void finishWelcome() {
        if (leaving) return;

        boolean oldRoot = AppPrefs.isRootMode(this);
        AppPrefs.setRootMode(this, selectedRoot);
        if (oldRoot != selectedRoot) {
            applyModeSideEffects(selectedRoot);
        }

        leaving = true;
        if (replay) {
            finish();
            overridePendingTransition(0, R.anim.fade_out);
            return;
        }

        markSeen(this);
        Intent main = new Intent(this, MainActivity.class);
        main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(main);
        overridePendingTransition(R.anim.fade_in, R.anim.fade_out);
        finish();
    }

    private void applyModeSideEffects(boolean root) {
        try {
            if (root) {
                TripManager.get().end(this);
            } else if (IslandSender.current != null && !IslandSender.current.ended) {
                IslandSender.cancel(this);
            }
            if (!root) {
                WatchBridge.clearMemorySyncSnapshot();
            }
            AppPrefs.syncUnlockFocusGlobal(this,
                    root && AppPrefs.unlockFocusWhitelist(this));
            AppPrefs.syncWatchFocusGlobal(this,
                    root && AppPrefs.unlockWatchFocus(this));
        } catch (Throwable ignored) {
            // 首次启动时部分服务可能尚未初始化，不阻塞进入主页。
        }
    }

    @Override
    public void onBackPressed() {
        if (replay) {
            leaving = true;
            finish();
            overridePendingTransition(0, R.anim.fade_out);
            return;
        }

        int child = flipper != null ? flipper.getDisplayedChild() : 0;
        if (child == 2) {
            showSetupPage();
        } else if (child == 1) {
            showIntroPage();
        } else {
            showSetupPage();
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "";
        }
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void setStatusBarImmersive() {
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
                getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                getWindow().getDecorView().setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {
        }
    }
}
