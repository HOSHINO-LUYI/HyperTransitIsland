package com.xiaomi.transitisland;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import com.xiaomi.transitisland.watch.WatchBridge;

/**
 * v3.4.0：设置页（权限状态 / 地图 API Key / 测试线路 / 日志 / 关于）。
 */
public class SettingsActivity extends Activity {

    private TextView tvNotifPerm, tvLocPerm, tvProto, tvAkState, tvGdAkState;
    private TextView tvBypassState;
    private EditText etAk, etGdAk;
    // v1.0：焦点通知白名单绕过方式（模块 / Shizuku 双通道）
    private RadioButton rbBypassModule, rbBypassShizuku;
    // v1.6.16：内置白名单移除开关（SystemUI 判定 + XMSF 签名校验）
    private Switch swUnlockFocus;
    private TextView tvUnlockFocusState;
    private boolean suppressUnlockListener;
    // v1.6.51：表端焦点通知放行开关（Hook 小米运动健康白名单）
    private Switch swWatchFocus;
    private boolean suppressWatchListener;
    // v490：大岛模板切换（详细信息 / 简洁信息 / 自定义）
    private RadioButton rbTplDetail, rbTplSimple, rbTplCustom;
    private LinearLayout customQrPanel;
    private CheckBox cbQrAlipay, cbQrWechat;
    private Switch swSmartCardButton;
    private boolean suppressQrPrefs;
    // v1.1.0：行程数据源切换（自驱动 / 高德联动）
    private RadioButton rbTripSelf, rbTripLinked;
    /** v1.5.0：运行模式提示行 / 测试演示间隔输入 */
    private TextView tvModeHint;
    private EditText etDemoSec;
    private static final int REQ_SHIZUKU = 7001;
    private static final int REQ_PICK_CUSTOM_BG = 7012;
    // v1.0：测试线路统一走 TripManager（全局，切换页面/退后台自动演示继续运行）
    private int selTestRoute = 0;
    private static final String PREF_TEST_AUTO = "test_auto";
    private Switch swTauto;
    /** v1.6.5：免 Root 模式顶部穿戴设备联动卡片（与主页同一布局） */
    private LinearLayout cardWatch, watchAlert;
    private TextView tvWatchName, tvWatchState, tvWatchTs, tvWatchHint;
    private ImageView imgWatch, imgWatchOutline;
    private View watchFaceBg;
    /** v1.6.5：底部导航手势检测 */
    private GestureDetector navGesture;

    private SharedPreferences prefs() {
        return getSharedPreferences("htisland_cfg", Context.MODE_PRIVATE);
    }

    private void refreshCustomQrPanel(boolean custom) {
        if (customQrPanel != null) {
            customQrPanel.setVisibility(custom ? View.VISIBLE : View.GONE);
        }
    }

    /** v1.5.0：页面字号自适应——系统字体超大时钳制到布局可容纳范围 */
    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiFont.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStatusBarImmersive();
        setContentView(R.layout.activity_settings);
        GlassFx.applyPage(this); // v1.6.6：毛玻璃质感（随设置开关）
        // v1.6.6：从主页切换进来时，仅内容区从右侧滑入（导航栏固定不动）
        if (MainActivity.sSlideDir == 1) {
            MainActivity.sSlideDir = 0;
            MainActivity.slideContent(findViewById(R.id.settingsScroll), 1);
        } else if (MainActivity.sSlideDir == -1) {
            // v1.7.1：从「关于」页返回时从左侧滑入
            MainActivity.sSlideDir = 0;
            MainActivity.slideContent(findViewById(R.id.settingsScroll), -1);
        }
        // v1.6.6：毛玻璃效果开关
        Switch swGlass = findViewById(R.id.swGlass);
        if (swGlass != null) {
            swGlass.setChecked(GlassFx.enabled(this));
            swGlass.setOnCheckedChangeListener((b, checked) -> {
                GlassFx.setEnabled(this, checked);
                GlassFx.applyPage(this);
            });
        }
        bindCustomBackground();
        bindWelcomeReplay();

        tvNotifPerm = findViewById(R.id.tvNotifPerm);
        tvLocPerm = findViewById(R.id.tvLocPerm);
        tvProto = findViewById(R.id.tvProto);
        tvAkState = findViewById(R.id.tvAkState);
        tvGdAkState = findViewById(R.id.tvGdAkState);
        etAk = findViewById(R.id.etAk);
        etGdAk = findViewById(R.id.etGdAk);
        swTauto = findViewById(R.id.swTauto);
        // v1.5.0：自动演示间隔（秒/站），默认 5 秒，范围 1~120
        etDemoSec = findViewById(R.id.etDemoSec);
        if (etDemoSec != null) {
            etDemoSec.setText(String.valueOf(AppPrefs.demoIntervalSec(this)));
            etDemoSec.setOnFocusChangeListener((v, hasFocus) -> {
                if (!hasFocus) applyDemoSec();
            });
            etDemoSec.setOnEditorActionListener((v, actionId, e) -> {
                applyDemoSec();
                return false;
            });
        }
        // v1.0：焦点通知白名单绕过方式 + 环境自检
        tvBypassState = findViewById(R.id.tvBypassState);
        rbBypassModule = findViewById(R.id.rbBypassModule);
        rbBypassShizuku = findViewById(R.id.rbBypassShizuku);
        // v1.6.16：内置白名单移除开关；启动时把 SP 状态同步到 Settings.Global
        swUnlockFocus = findViewById(R.id.swUnlockFocus);
        tvUnlockFocusState = findViewById(R.id.tvUnlockFocusState);
        if (swUnlockFocus != null) {
            swUnlockFocus.setChecked(AppPrefs.unlockFocusWhitelist(this));
            swUnlockFocus.setOnCheckedChangeListener((btn, on) -> {
                if (suppressUnlockListener) return;
                AppPrefs.setUnlockFocusWhitelist(this, on);
                refresh();
            });
        }
        if (AppPrefs.isRootMode(this)) {
            AppPrefs.syncUnlockFocusGlobal(this, AppPrefs.unlockFocusWhitelist(this));
        }
        // v1.6.51：表端焦点通知放行开关（Hook 小米运动健康）
        swWatchFocus = findViewById(R.id.swWatchFocus);
        if (swWatchFocus != null) {
            swWatchFocus.setChecked(AppPrefs.unlockWatchFocus(this));
            swWatchFocus.setOnCheckedChangeListener((btn, on) -> {
                if (suppressWatchListener) return;
                AppPrefs.setUnlockWatchFocus(this, on);
                if (on) {
                    Toast.makeText(this,
                            "已开启。请在 LSPosed 里勾选「小米运动健康」，再用右上角重启作用域重启它",
                            Toast.LENGTH_LONG).show();
                }
                refresh();
            });
        }
        if (AppPrefs.isRootMode(this)) {
            AppPrefs.syncWatchFocusGlobal(this, AppPrefs.unlockWatchFocus(this));
        }
        // v1.6.27：码号/高铁同步开关已移至主页 cardSyncSwitches，设置页不再承载
        // v1.6.17：右上角重启作用域入口（仅图标）
        View btnRestart = findViewById(R.id.btnRestartScopes);
        if (btnRestart != null) btnRestart.setOnClickListener(v -> showRestartScopeDialog());
        // v490/v1.7.11：大岛模板切换（详细 / 简洁 / 自定义）+ 乘车码与智能卡按钮
        rbTplDetail = findViewById(R.id.rbTplDetail);
        rbTplSimple = findViewById(R.id.rbTplSimple);
        rbTplCustom = findViewById(R.id.rbTplCustom);
        customQrPanel = findViewById(R.id.customQrPanel);
        cbQrAlipay = findViewById(R.id.cbQrAlipay);
        cbQrWechat = findViewById(R.id.cbQrWechat);
        swSmartCardButton = findViewById(R.id.swSmartCardButton);
        if (rbTplDetail != null && rbTplSimple != null) {
            String tpl = AppPrefs.islandTemplate(this);
            boolean detail = AppPrefs.TPL_DETAIL.equals(tpl);
            boolean simple = AppPrefs.TPL_SIMPLE.equals(tpl);
            boolean custom = AppPrefs.TPL_CUSTOM.equals(tpl);
            rbTplDetail.setChecked(detail);
            rbTplSimple.setChecked(simple);
            if (rbTplCustom != null) rbTplCustom.setChecked(custom);
            refreshCustomQrPanel(custom);
            rbTplDetail.setOnClickListener(v -> {
                rbTplSimple.setChecked(false);
                if (rbTplCustom != null) rbTplCustom.setChecked(false);
                AppPrefs.setIslandTemplate(this, AppPrefs.TPL_DETAIL);
                refreshCustomQrPanel(false);
            });
            rbTplSimple.setOnClickListener(v -> {
                rbTplDetail.setChecked(false);
                if (rbTplCustom != null) rbTplCustom.setChecked(false);
                AppPrefs.setIslandTemplate(this, AppPrefs.TPL_SIMPLE);
                refreshCustomQrPanel(false);
            });
            if (rbTplCustom != null) {
                rbTplCustom.setOnClickListener(v -> {
                    rbTplDetail.setChecked(false);
                    rbTplSimple.setChecked(false);
                    AppPrefs.setIslandTemplate(this, AppPrefs.TPL_CUSTOM);
                    refreshCustomQrPanel(true);
                });
            }
        }
        suppressQrPrefs = true;
        if (cbQrAlipay != null) cbQrAlipay.setChecked(AppPrefs.alipayQrPref(this));
        if (cbQrWechat != null) cbQrWechat.setChecked(AppPrefs.wechatQrPref(this));
        if (swSmartCardButton != null) swSmartCardButton.setChecked(AppPrefs.showSmartCardButton(this));
        suppressQrPrefs = false;
        if (cbQrAlipay != null) {
            cbQrAlipay.setOnCheckedChangeListener((b, on) -> {
                if (suppressQrPrefs) return;
                AppPrefs.setShowAlipayQr(this, on);
            });
        }
        if (cbQrWechat != null) {
            cbQrWechat.setOnCheckedChangeListener((b, on) -> {
                if (suppressQrPrefs) return;
                AppPrefs.setShowWechatQr(this, on);
            });
        }
        if (swSmartCardButton != null) {
            swSmartCardButton.setOnCheckedChangeListener((b, on) -> {
                if (suppressQrPrefs) return;
                AppPrefs.setShowSmartCardButton(this, on);
                if (on) {
                    Toast.makeText(this,
                            "已开启。请在 LSPosed 中勾选「小米智能卡（com.miui.tsmclient）」作用域，再重启它",
                            Toast.LENGTH_LONG).show();
                }
            });
        }
        // v1.1.0 行程数据源 → v1.5.0 运行模式（Root 联动 / 免 Root 自驱，功能互斥）
        rbTripSelf = findViewById(R.id.rbTripSelf);
        rbTripLinked = findViewById(R.id.rbTripLinked);
        tvModeHint = findViewById(R.id.tvModeHint);
        if (rbTripSelf != null && rbTripLinked != null) {
            boolean root = AppPrefs.isRootMode(this);
            rbTripSelf.setChecked(!root);
            rbTripLinked.setChecked(root);
            rbTripSelf.setOnClickListener(v -> {
                rbTripLinked.setChecked(false);
                AppPrefs.setRootMode(this, false);
                onModeSwitched(false);
            });
            rbTripLinked.setOnClickListener(v -> {
                rbTripSelf.setChecked(false);
                AppPrefs.setRootMode(this, true);
                onModeSwitched(true);
            });
        }

        // v1.6.4：免 Root 模式顶部穿戴设备卡片
        cardWatch = findViewById(R.id.cardWatch);
        tvWatchName = findViewById(R.id.tvWatchName);
        tvWatchState = findViewById(R.id.tvWatchState);
        tvWatchTs = findViewById(R.id.tvWatchTs);
        tvWatchHint = findViewById(R.id.tvWatchHint);
        watchFaceBg = findViewById(R.id.watchFaceBg);
        imgWatch = findViewById(R.id.imgWatch);
        imgWatchOutline = findViewById(R.id.imgWatchOutline);
        watchAlert = findViewById(R.id.watchAlert);
        Button btnWatchSync = findViewById(R.id.btnWatchSync);
        if (btnWatchSync != null) {
            btnWatchSync.setOnClickListener(v -> {
                WatchBridge.syncNow();
                refreshWatchUi();
            });
        }

        TextView tvVer = findViewById(R.id.tvVer);
        if (tvVer != null) {
            tvVer.setText("HyperTransitIsland v" + BuildConfig.VERSION_NAME);
        }
        // v1.7.1：原「关于」卡片已独立成页（底部导航「关于」），版本号统一在关于页展示

        findViewById(R.id.rowNotif).setOnClickListener(v -> openSettings(
                Settings.ACTION_APP_NOTIFICATION_SETTINGS));
        findViewById(R.id.rowLoc).setOnClickListener(v -> openSettings(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS));
        findViewById(R.id.btnSaveAk).setOnClickListener(v -> saveAk());
        findViewById(R.id.btnTestAk).setOnClickListener(v -> testAk());
        findViewById(R.id.btnSaveGdAk).setOnClickListener(v -> saveGdAk());
        findViewById(R.id.btnTestGdAk).setOnClickListener(v -> testGdAk());
        // v500：数据源切换已移至主页面右上角胶囊
        // v1.0：绕过方式由运行模式决定，只做状态展示（互斥，不允许单独改）
        String bypassMode = AppPrefs.bypassMode(this);
        rbBypassModule.setChecked(AppPrefs.BYPASS_MODULE.equals(bypassMode));
        rbBypassShizuku.setChecked(AppPrefs.BYPASS_SHIZUKU.equals(bypassMode));
        // 只做状态展示：不可点（保持正常文字颜色，不用 setEnabled 以免被系统置灰）
        rbBypassModule.setClickable(false);
        rbBypassModule.setFocusable(false);
        rbBypassShizuku.setClickable(false);
        rbBypassShizuku.setFocusable(false);
        findViewById(R.id.btnEnvCheck).setOnClickListener(v -> showEnvCheck());
        findViewById(R.id.btnShizukuGrant).setOnClickListener(v -> grantShizuku());
        // v501：设置页 AK 标题旁的数据源切换按钮
        View btnSrcSet = findViewById(R.id.btnSourceSettings);
        if (btnSrcSet != null) btnSrcSet.setOnClickListener(v -> switchSource(AppPrefs.SRC_BAIDU));
        View btnSrcSetBd = findViewById(R.id.btnSourceSettingsBaidu);
        if (btnSrcSetBd != null) btnSrcSetBd.setOnClickListener(v -> switchSource(AppPrefs.SRC_AMAP));
        // v1.0：AK 输入卡片按当前数据源切换显示，不再两个常驻
        applyAkCardVisibility();
        // v1.0：测试线路选择（两条可切换）
        final android.widget.RadioGroup rgTestRoute = findViewById(R.id.rgTestRoute);
        if (rgTestRoute != null) {
            rgTestRoute.setOnCheckedChangeListener((g, checkedId) -> {
                if (checkedId == R.id.rbTestRoute2) selTestRoute = 1;
                else selTestRoute = 0;
            });
        }
        // v1.0：发送测试通知 → 重置选中线路并发送（全局 TripManager，主页行程卡同步）
        findViewById(R.id.btnTsend).setOnClickListener(v -> {
            if (!IslandSender.hasPerm(this)) {
                Toast.makeText(this, "请先开启通知权限", Toast.LENGTH_SHORT).show();
                return;
            }
            RouteConfig rc = RouteConfig.ALL.get(
                    Math.min(selTestRoute, RouteConfig.ALL.size() - 1));
            applyDemoSec();
            TripManager.get().sendDemo(this, rc);
            if (swTauto.isChecked()) TripManager.get().startDemoAuto();
            Toast.makeText(this, "测试通知已发送", Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.btnTnext).setOnClickListener(v -> {
            if (TripManager.get().currentState() == null) {
                Toast.makeText(this, "请先发送测试通知", Toast.LENGTH_SHORT).show();
                return;
            }
            TripManager.get().advanceDemo();
        });
        // v1.0：自动演示（每 10 秒一站）——由 TripManager 全局驱动，
        // 状态持久化：切换页面/退后台后开关保持勾选、自动演示继续
        swTauto.setOnCheckedChangeListener((b, checked) -> {
            prefs().edit().putBoolean(PREF_TEST_AUTO, checked).apply();
            if (checked) {
                if (!IslandSender.hasPerm(this)) {
                    Toast.makeText(this, "请先开启通知权限", Toast.LENGTH_SHORT).show();
                    b.setChecked(false);
                    return;
                }
                if (TripManager.get().currentState() == null) {
                    RouteConfig rc = RouteConfig.ALL.get(
                            Math.min(selTestRoute, RouteConfig.ALL.size() - 1));
                    TripManager.get().sendDemo(this, rc);
                }
                applyDemoSec();
                TripManager.get().startDemoAuto();
            } else {
                TripManager.get().stopDemoAuto();
            }
        });
        // v513：一键直接添加 4×2 桌面小组件（复用 requestPinAppWidget）
        findViewById(R.id.btnAddWidget).setOnClickListener(v -> {
            try {
                android.appwidget.AppWidgetManager awm =
                        android.appwidget.AppWidgetManager.getInstance(this);
                android.content.ComponentName widgetComp =
                        new android.content.ComponentName(this, TransitWidgetProvider.class);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        && awm.isRequestPinAppWidgetSupported()) {
                    awm.requestPinAppWidget(widgetComp, null, null);
                    return;
                }
                try {
                    Intent pickIntent = new Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_PICK);
                    pickIntent.putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, widgetComp);
                    pickIntent.putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID,
                            android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID);
                    startActivity(pickIntent);
                } catch (Throwable ignored2) {
                    Intent home = new Intent(Intent.ACTION_MAIN);
                    home.addCategory(Intent.CATEGORY_HOME);
                    home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(home);
                }
            } catch (Throwable ignored) {
                Toast.makeText(this, "当前桌面不支持一键添加，请长按桌面手动添加", Toast.LENGTH_LONG).show();
            }
        });

        etAk.setText(loadBaiduAk());
        etGdAk.setText(AppPrefs.amapAk(this));
        // v1.6.5：底部悬浮导航栏（主页 / 设置），点击 + 左右滑动切换
        setupBottomNav();
        refresh();
    }

    /** v1.6.5：底部悬浮导航栏接线（点击切换 + 横向 fling 手势切换） */
    private void setupBottomNav() {
        View home = findViewById(R.id.navHome);
        View settings = findViewById(R.id.navSettings);
        View about = findViewById(R.id.navAbout);
        if (home != null) home.setOnClickListener(v -> goHome());
        if (about != null) about.setOnClickListener(v -> openAbout());
        if (settings != null) settings.setOnClickListener(v -> { /* 当前即设置页 */ });
        styleNav(1);

        final float threshold = 60f * getResources().getDisplayMetrics().density;
        navGesture = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > threshold && Math.abs(dx) > Math.abs(dy) * 1.5f
                        && Math.abs(vx) > 600f) {
                    // 右滑 → 返回主页；左滑 → 进入关于页（v1.7.1）
                    if (dx > 0) {
                        goHome();
                    } else {
                        openAbout();
                    }
                    return true;
                }
                return false;
            }
        });
    }

    /** v1.6.6：在分发链上观察全部触摸事件，保证 ScrollView 消费事件后手势流仍完整 */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        try {
            if (navGesture != null) navGesture.onTouchEvent(ev);
        } catch (Throwable ignored) {}
        return super.dispatchTouchEvent(ev);
    }

    private void goHome() {
        MainActivity.sSlideDir = -1;
        finish();
        // 窗口不做整体转场（导航栏/背景固定不动），由主页内容区自行滑入
        overridePendingTransition(0, 0);
    }

    /** v1.7.1：底部导航「关于」→ 独立关于页（内容区从右侧滑入） */
    private void openAbout() {
        try {
            MainActivity.sSlideDir = 1;
            startActivity(new Intent(this, AboutActivity.class));
            overridePendingTransition(0, 0);
        } catch (Throwable t) {
            AppLog.e("openAbout: " + t);
        }
    }

    @Override
    public void onBackPressed() {
        goHome();
    }

    /** v1.6.8：底部导航选中态着色（0=主页，1=设置，2=关于），纯图标；当前页图标加轻微脉冲反馈 */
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

    /** v3.5.8：切换数据源 */
    private void switchSource(String src) {
        AppPrefs.setSource(this, src);
        etAk.setText(loadBaiduAk());
        etGdAk.setText(AppPrefs.amapAk(this));
        applyAkCardVisibility();
        refresh();
        Toast.makeText(this, "已切换数据源：" + AppPrefs.sourceLabel(this), Toast.LENGTH_SHORT).show();
    }

    /** v1.0：只显示当前数据源对应的 AK 输入卡片（百度/高德二选一，避免两个常驻） */
    private void applyAkCardVisibility() {
        try {
            View blkBd = findViewById(R.id.akBlockBaidu);
            View blkGd = findViewById(R.id.akBlockAmap);
            boolean isAmap = AppPrefs.isAmap(this);
            if (blkBd != null) blkBd.setVisibility(isAmap ? View.GONE : View.VISIBLE);
            if (blkGd != null) blkGd.setVisibility(isAmap ? View.VISIBLE : View.GONE);
        } catch (Throwable ignored) {
        }
    }

    private String loadBaiduAk() {
        try {
            SharedPreferences sp = getSharedPreferences("htisland_cfg", Context.MODE_PRIVATE);
            String s = sp.getString("bd_ak", "");
            return s == null ? "" : s;
        } catch (Throwable t) {
            return "";
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // v1.6.10：手表端版本号上报到达时即时刷新设备卡（不必等用户点同步或切页）
        WatchBridge.setWatchInfoListener(new WatchBridge.WatchInfoListener() {
            @Override
            public void onWatchInfoChanged() {
                refreshWatchUi();
            }
        });
        GlassFx.applyPage(this); // v1.6.6：恢复前台时重套毛玻璃质感
        // v1.7.1：从右侧「关于」页返回时，内容区从左侧滑入（导航栏固定不动）
        if (MainActivity.sSlideDir == -1) {
            MainActivity.sSlideDir = 0;
            MainActivity.slideContent(findViewById(R.id.settingsScroll), -1);
        }
        refresh();
        // v1.7.6：从欢迎页回放切换运行模式后，同步设置页单选按钮状态。
        if (rbTripSelf != null && rbTripLinked != null) {
            boolean root = AppPrefs.isRootMode(this);
            rbTripSelf.setChecked(!root);
            rbTripLinked.setChecked(root);
        }
        // v504：与主页面数据源状态同步——切回设置页时刷新切换按钮文案
        View btnS = findViewById(R.id.btnSourceSettings);
        View btnS2 = findViewById(R.id.btnSourceSettingsBaidu);
        if (btnS != null) btnS.setVisibility(AppPrefs.isAmap(this) ? View.VISIBLE : View.GONE);
        if (btnS2 != null) btnS2.setVisibility(AppPrefs.isAmap(this) ? View.GONE : View.VISIBLE);
        // v1.0：恢复自动演示开关（持久化）；若开关开启但自动演示已停且有活动行程 → 恢复自动
        if (swTauto != null) {
            boolean auto = prefs().getBoolean(PREF_TEST_AUTO, false);
            swTauto.setChecked(auto);
            if (auto && TripManager.get().currentState() != null
                    && !TripManager.get().currentState().ended) {
                TripManager.get().startDemoAuto();
            }
        }
    }

    private void bindCustomBackground() {
        View row = findViewById(R.id.rowCustomBg);
        if (row == null) return;
        updateCustomBackgroundState();
        row.setOnClickListener(v -> pickCustomBackground());
        row.setOnLongClickListener(v -> {
            if (!AppBackground.exists(this)) {
                Toast.makeText(this, "当前已是默认背景", Toast.LENGTH_SHORT).show();
                return true;
            }
            AppBackground.clear(this);
            GlassFx.applyPage(this);
            updateCustomBackgroundState();
            Toast.makeText(this, "已恢复默认背景", Toast.LENGTH_SHORT).show();
            return true;
        });
    }

    private void bindWelcomeReplay() {
        View row = findViewById(R.id.rowWelcome);
        if (row == null) return;
        row.setOnClickListener(v -> {
            try {
                Intent intent = new Intent(this, WelcomeActivity.class);
                intent.putExtra(WelcomeActivity.EXTRA_REPLAY, true);
                startActivity(intent);
                overridePendingTransition(R.anim.fade_in, R.anim.fade_out);
            } catch (Throwable t) {
                AppLog.e("openWelcomeReplay: " + t);
                Toast.makeText(this, "无法打开欢迎页", Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** 优先直接拉起系统相册；个别 ROM 无相册选择 Activity 时退回文档选择器。 */
    private void pickCustomBackground() {
        try {
            Intent gallery = new Intent(Intent.ACTION_PICK,
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
            gallery.setType("image/*");
            gallery.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(gallery, REQ_PICK_CUSTOM_BG);
            return;
        } catch (Throwable t) {
            AppLog.e("pickCustomBackground gallery: " + t);
        }
        try {
            Intent documents = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            documents.addCategory(Intent.CATEGORY_OPENABLE);
            documents.setType("image/*");
            documents.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(documents, REQ_PICK_CUSTOM_BG);
        } catch (Throwable t) {
            AppLog.e("pickCustomBackground documents: " + t);
            Toast.makeText(this, "无法打开相册，请检查系统相册是否可用",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void updateCustomBackgroundState() {
        TextView state = findViewById(R.id.tvCustomBgState);
        if (state == null) return;
        state.setText(AppBackground.exists(this)
                ? "已使用自定义壁纸 · 点击更换，长按恢复默认"
                : "从相册选择壁纸；长按恢复默认背景");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_CUSTOM_BG) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        boolean ok = AppBackground.importUri(this, uri);
        if (ok) {
            GlassFx.applyPage(this);
            updateCustomBackgroundState();
            Toast.makeText(this, "背景已更新", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "图片读取失败，请换一张试试", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }

    /** v1.0：Shizuku 授权回调（requestPermission 异步返回） */
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_SHIZUKU) {
            boolean ok = grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            Toast.makeText(this, ok ? "Shizuku 授权成功" : "Shizuku 授权被拒绝",
                    Toast.LENGTH_SHORT).show();
            refresh();
        }
    }

    /** v1.0：Shizuku 授权入口（未安装则引导） */
    private void grantShizuku() {
        if (!XmsfIslandBypass.isShizukuRunning()) {
            Toast.makeText(this, "未检测到 Shizuku，请先安装并启动 Shizuku",
                    Toast.LENGTH_SHORT).show();
            XmsfIslandBypass.openShizukuManager(this);
            return;
        }
        if (XmsfIslandBypass.isShizukuReady()) {
            Toast.makeText(this, "Shizuku 已授权", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean requested = XmsfIslandBypass.requestPermission(REQ_SHIZUKU);
        if (!requested) {
            Toast.makeText(this, "Shizuku 授权请求失败，请手动打开 Shizuku 授权",
                    Toast.LENGTH_SHORT).show();
            XmsfIslandBypass.openShizukuManager(this);
        }
    }

    /** v1.0：上岛环境自检（卡片式弹窗，固定深色适配深浅色模式） */
    private void showEnvCheck() {
        int proto = FocusParamBuilder.focusProtocol(this);
        boolean focusPerm = XmsfIslandBypass.hasFocusPermission(this);
        boolean xposed = XmsfIslandBypass.isXposedActive(this);
        boolean shizukuRun = XmsfIslandBypass.isShizukuRunning();
        boolean shizukuReady = XmsfIslandBypass.isShizukuReady();
        String mode = AppPrefs.bypassMode(this);

        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(R.layout.dialog_env_check);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
            lp.copyFrom(d.getWindow().getAttributes());
            lp.width = (int) (getResources().getDisplayMetrics().widthPixels - dp(56));
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            d.getWindow().setAttributes(lp);
        }

        setEnvVal(d, R.id.envValPerm, focusPerm ? "已放行" : "未放行");
        setEnvVal(d, R.id.envValProto, proto > 0 ? "v" + proto + " · 系统支持" : "未检测到");
        setEnvVal(d, R.id.envValXposed, xposed ? "已激活" : "未检测到");
        setEnvVal(d, R.id.envValShizukuRun, shizukuRun ? "运行中" : "未运行");
        setEnvVal(d, R.id.envValShizukuPerm, shizukuReady ? "已授权" : "未授权");
        setEnvVal(d, R.id.envValMode,
                AppPrefs.BYPASS_SHIZUKU.equals(mode) ? "Shizuku 授权"
                        : "内置解锁焦点通知白名单");
        setEnvDot(d, R.id.envDotPerm, focusPerm ? 0xFF16A34A : 0xFFDC2626);
        setEnvDot(d, R.id.envDotProto, proto > 0 ? 0xFF16A34A : 0xFFDC2626);
        setEnvDot(d, R.id.envDotXposed, xposed ? 0xFF16A34A : 0xFF9CA3AF);
        setEnvDot(d, R.id.envDotShizukuRun, shizukuRun ? 0xFF16A34A : 0xFF9CA3AF);
        setEnvDot(d, R.id.envDotShizukuPerm, shizukuReady ? 0xFF16A34A : 0xFFDC2626);
        setEnvDot(d, R.id.envDotMode, 0xFF2563EB);

        String summary = XmsfIslandBypass.envCheckSummary(this);
        TextView tvCon = d.findViewById(R.id.envConclusion);
        tvCon.setText(summary);
        int conColor;
        if (summary.contains("不支持")) conColor = 0xFFDC2626;
        else if (summary.contains("已放行") || summary.contains("生效")) conColor = 0xFF16A34A;
        else conColor = 0xFFF5A623;
        tvCon.setTextColor(conColor);
        View conBg = d.findViewById(R.id.envConclusionBg);
        if (conBg != null) {
            GradientDrawable g = new GradientDrawable();
            g.setColor((conColor & 0x00FFFFFF) | 0x20000000);
            g.setCornerRadius(dp(12));
            conBg.setBackground(g);
        }
        d.findViewById(R.id.envBtnOk).setOnClickListener(v -> d.dismiss());
        d.show();
    }

    private void setEnvDot(Dialog d, int id, int color) {
        View v = d.findViewById(id);
        if (v != null) {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(color);
            v.setBackground(g);
        }
    }

    private void setEnvVal(Dialog d, int id, String text) {
        TextView tv = d.findViewById(id);
        if (tv != null) tv.setText(text);
    }

    private float dp(int v) {
        return v * getResources().getDisplayMetrics().density;
    }

    /** v1.5.0：模式切换后的双向清理 + 刷新 */
    private void onModeSwitched(boolean root) {
        if (root) {
            // 免 Root → Root：清掉本机自驱行程，避免旧 state 污染联动快照
            TripManager.get().end(this);
        } else if (IslandSender.current != null && !IslandSender.current.ended) {
            // Root → 免 Root：收掉联动岛，回退自驱链路
            IslandSender.cancel(this);
        }
        if (!root) {
            // 免 Root 不可用码号同步：清掉手机快照并通知手表清空旧码号
            WatchBridge.clearMemorySyncSnapshot();
        }
        // v1.6.16：内置白名单移除随模式同步（免 Root 模式不放行，避免残留全局开关）
        AppPrefs.syncUnlockFocusGlobal(this, root && AppPrefs.unlockFocusWhitelist(this));
        // v1.6.51：表端焦点通知放行同步（免 Root 模式同样收回）
        AppPrefs.syncWatchFocusGlobal(this, root && AppPrefs.unlockWatchFocus(this));
        refresh();
        Toast.makeText(this, root ? "已切换 Root 模式（地图联动）"
                : "已切换免 Root 模式（本机自驱）", Toast.LENGTH_SHORT).show();
    }

    /** v1.6.17：重启 LSPosed 作用域进程——SystemUI kill 后系统自动重建；其余 force-stop */
    private void showRestartScopeDialog() {
        if (!AppPrefs.isRootMode(this)) {
            Toast.makeText(this, "重启作用域仅 Root 模式可用（需 root 权限）",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        // v1.6.18：改卡片式弹窗（与环境自检同风格圆角深色），替代系统 AlertDialog
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(R.layout.dialog_restart_scope);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
            lp.copyFrom(d.getWindow().getAttributes());
            lp.width = (int) (getResources().getDisplayMetrics().widthPixels - dp(56));
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            d.getWindow().setAttributes(lp);
        }
        setEnvDot(d, R.id.rsDotSystemui, 0xFF2563EB);
        setEnvDot(d, R.id.rsDotAmap, 0xFF16A34A);
        setEnvDot(d, R.id.rsDotBaidu, 0xFFF5A623);
        setEnvDot(d, R.id.rsDotXmsf, 0xFF8B5CF6);
        setEnvDot(d, R.id.rsDotVoice, 0xFFEC4899);
        setEnvDot(d, R.id.rsDotAssistant, 0xFF10B981);
        // v1.6.51：小米运动健康（表端焦点通知白名单门禁所在进程）
        setEnvDot(d, R.id.rsDotHealth, 0xFFF97316);
        // v1.6.19：行点击=勾选多选；执行顺序固定 SystemUI 最后（避免先 kill 界面影响其余命令）
        // v1.6.27：新增超级小爱 / 智能助理作用域（码号与高铁取证进程重启后重新注入）
        final int[] rows = {R.id.rsRowAmap, R.id.rsRowBaidu, R.id.rsRowXmsf,
                R.id.rsRowVoice, R.id.rsRowAssistant, R.id.rsRowHealth, R.id.rsRowSystemui};
        final int[] chks = {R.id.rsChkAmap, R.id.rsChkBaidu, R.id.rsChkXmsf,
                R.id.rsChkVoice, R.id.rsChkAssistant, R.id.rsChkHealth, R.id.rsChkSystemui};
        final String[] pkgs = {"com.autonavi.minimap", "com.baidu.BaiduMap",
                "com.xiaomi.xmsf", "com.miui.voiceassist", "com.miui.personalassistant",
                "com.mi.health", "com.android.systemui"};
        final String[] labels = {"高德地图", "百度地图", "小米服务框架（XMSF）",
                "超级小爱", "智能助理", "小米运动健康", "系统界面（SystemUI）"};
        for (int i = 0; i < rows.length; i++) {
            final int fi = i;
            d.findViewById(rows[i]).setOnClickListener(v -> {
                CheckBox c = d.findViewById(chks[fi]);
                if (c != null) c.setChecked(!c.isChecked());
                updateRestartGo(d, chks);
            });
        }
        updateRestartGo(d, chks);
        d.findViewById(R.id.rsBtnRestart).setOnClickListener(v -> {
            java.util.ArrayList<String[]> sel = new java.util.ArrayList<>();
            for (int i = 0; i < chks.length; i++) {
                CheckBox c = d.findViewById(chks[i]);
                if (c != null && c.isChecked()) sel.add(new String[]{pkgs[i], labels[i]});
            }
            d.dismiss();
            if (!sel.isEmpty()) restartScopes(sel);
        });
        d.findViewById(R.id.rsBtnCancel).setOnClickListener(v -> d.dismiss());
        d.show();
    }

    /** v1.6.19：按勾选数刷新「重启所选 (n)」按钮文案与可用态 */
    private void updateRestartGo(Dialog d, int[] chks) {
        int n = 0;
        for (int id : chks) {
            CheckBox c = d.findViewById(id);
            if (c != null && c.isChecked()) n++;
        }
        Button go = d.findViewById(R.id.rsBtnRestart);
        if (go != null) {
            go.setText("重启所选 (" + n + ")");
            go.setEnabled(n > 0);
            go.setAlpha(n > 0 ? 1f : 0.45f);
        }
    }

    /** v1.6.19：批量重启所选作用域，逐条 su 执行并汇总结果 toast */
    private void restartScopes(java.util.List<String[]> targets) {
        new Thread(() -> {
            StringBuilder ok = new StringBuilder();
            StringBuilder fail = new StringBuilder();
            for (String[] t : targets) {
                String cmd = "com.android.systemui".equals(t[0])
                        ? "killall " + t[0] : "am force-stop " + t[0];
                int code = -1;
                try {
                    Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                    code = p.waitFor();
                } catch (Throwable ignored) {
                }
                if (code == 0) {
                    if (ok.length() > 0) ok.append("、");
                    ok.append(t[1]);
                } else {
                    if (fail.length() > 0) fail.append("、");
                    fail.append(t[1]);
                }
            }
            final String msg = (ok.length() > 0 ? "已重启：" + ok : "")
                    + (fail.length() > 0
                        ? (ok.length() > 0 ? "；" : "") + "重启失败：" + fail + "（请检查 root 授权）"
                        : "");
            runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show());
        }, "hti-restart").start();
    }

    /** v1.5.0：按运行模式互斥显示。
     *  Root 模式隐藏免 Root 的查询/历史/AK 查询与 Shizuku 授权；
     *  v1.6.0：线路测试（免 Key）两种模式都保留——Root 模式也需要离线验证
     *          上岛与手表链路，不再随模式隐藏。
     */
    private void applyModeUi() {
        boolean root = AppPrefs.isRootMode(this);
        int selfVis = root ? View.GONE : View.VISIBLE;
        View v;
        v = findViewById(R.id.cardAk);         if (v != null) v.setVisibility(selfVis);
        v = findViewById(R.id.cardTest);       if (v != null) v.setVisibility(View.VISIBLE);
        v = findViewById(R.id.tvTestGroup);    if (v != null) v.setVisibility(View.VISIBLE);
        v = findViewById(R.id.rowLoc);         if (v != null) v.setVisibility(selfVis);
        v = findViewById(R.id.rgBypass);       if (v != null) v.setVisibility(root ? View.GONE : View.VISIBLE);
        v = findViewById(R.id.rbBypassModule); if (v != null) v.setVisibility(View.GONE);
        v = findViewById(R.id.rbBypassShizuku);if (v != null) v.setVisibility(root ? View.GONE : View.VISIBLE);
        v = findViewById(R.id.btnShizukuGrant);if (v != null) v.setVisibility(root ? View.GONE : View.VISIBLE);
        // v1.6.17：模块解锁选项与描述已移除（内置放行取代）；状态行仅免 Root 显示
        v = findViewById(R.id.tvBypassState);  if (v != null) v.setVisibility(root ? View.GONE : View.VISIBLE);
        // v1.6.17：移除白名单开关行仅 Root 模式显示（免 Root 无法注入，直接隐藏）
        v = findViewById(R.id.llUnlockFocus);  if (v != null) v.setVisibility(root ? View.VISIBLE : View.GONE);
        v = findViewById(R.id.tvUnlockFocusState); if (v != null) v.setVisibility(root ? View.VISIBLE : View.GONE);
        // v1.6.51：表端焦点通知放行同样只在 Root 模式显示（免 Root 无法注入运动健康）
        v = findViewById(R.id.llWatchFocus);   if (v != null) v.setVisibility(root ? View.VISIBLE : View.GONE);
        v = findViewById(R.id.cardWatch);     if (v != null) v.setVisibility(root ? View.GONE : View.VISIBLE);
        // v1.6.27：码号同步开关卡已移主页，设置页无此卡

        TextView bypassHint = findViewById(R.id.tvBypassHint);
        if (bypassHint != null) {
            bypassHint.setText(root
                    ? "当前通道：LSPosed 模块内置放行（Root）"
                    : "当前通道：Shizuku 授权（免 Root，无需模块）");
        }
        // v1.6.16：内置白名单移除开关仅 Root 模式可用（需 LSPosed 注入 SystemUI/XMSF）
        if (swUnlockFocus != null) {
            swUnlockFocus.setEnabled(root);
            suppressUnlockListener = true;
            swUnlockFocus.setChecked(root && AppPrefs.unlockFocusWhitelist(this));
            suppressUnlockListener = false;
        }
        if (tvUnlockFocusState != null) {
            tvUnlockFocusState.setText(AppPrefs.unlockFocusWhitelist(this)
                    ? "已内置放行 SystemUI 白名单判定与 XMSF 签名校验，授予软件root权限开启后重启系统界面组件"
                    : "未开启：焦点通知将被系统白名单拦截，无法上岛");
        }
        // v1.6.51：表端焦点通知放行回显（免 Root 模式隐藏，开关置灰）
        if (swWatchFocus != null) {
            swWatchFocus.setEnabled(root);
            suppressWatchListener = true;
            swWatchFocus.setChecked(root && AppPrefs.unlockWatchFocus(this));
            suppressWatchListener = false;
        }

        // v1.6.27：码号同步开关回显随卡片移至主页 applyModeUi

        if (tvModeHint != null) {
            tvModeHint.setText(root
                    ? "Root 模式：地图 App 发起行程自动上岛；线路测试可离线验证上岛与手表"
                    : "免 Root 模式：App 内查询线路 + 本机 GPS 推进；地图联动页已隐藏");
        }
        boolean shizuku = AppPrefs.isShizukuBypass(this);
        if (rbBypassModule != null) rbBypassModule.setChecked(!shizuku);
        if (rbBypassShizuku != null) rbBypassShizuku.setChecked(shizuku);
    }

    /** v1.5.0：保存自动演示间隔（秒/站，1~120），并让运行中的演示按新间隔重排 */
    private void applyDemoSec() {
        if (etDemoSec == null) return;
        int sec;
        try {
            sec = Integer.parseInt(etDemoSec.getText().toString().trim());
        } catch (Throwable t) {
            sec = AppPrefs.demoIntervalSec(this);
        }
        if (sec < 1) sec = 1;
        if (sec > 120) sec = 120;
        AppPrefs.setDemoIntervalSec(this, sec);
        String norm = String.valueOf(sec);
        if (!norm.equals(etDemoSec.getText().toString().trim())) {
            etDemoSec.setText(norm);
            etDemoSec.setSelection(norm.length());
        }
        TripManager.get().rescheduleDemoAuto();
    }

    private void refresh() {
        int proto = FocusParamBuilder.focusProtocol(this);
        tvProto.setText(proto > 0
                ? "检测到焦点协议 v" + proto + "（需解锁白名单后上岛）"
                : "未检测到焦点协议，通知将显示为普通横幅");

        if (IslandSender.hasPerm(this)) {
            setPill(tvNotifPerm, "已开启", 0xFF1B7F3B);
        } else {
            setPill(tvNotifPerm, "去开启", 0xFFC62828);
        }
        if (LocationEngine.hasPermission(this)) {
            setPill(tvLocPerm, "已开启", 0xFF1B7F3B);
        } else {
            setPill(tvLocPerm, "去开启", 0xFFC62828);
        }
        String ak = loadBaiduAk();
        tvAkState.setText(TextUtils.isEmpty(ak)
                ? "未配置：可到 lbsyun.baidu.com 申请「服务端 API」AK（免费）"
                : "已保存 AK（" + mask(ak) + "），可查询真实路线");

        String gd = AppPrefs.amapAk(this);
        tvGdAkState.setText(TextUtils.isEmpty(gd)
                ? "未配置：可到 console.amap.com 申请「Web 服务」Key（免费）"
                : "已保存 AK（" + mask(gd) + "），可查询真实路线");

        // v1.0：上岛方式状态（双通道，由运行模式决定）
        if (tvBypassState != null) {
            if (AppPrefs.isRootMode(this)) {
                // v1.6.17：模块解锁描述已移除，Root 下状态行隐藏（见 applyModeUi）
                tvBypassState.setText("");
            } else if (AppPrefs.isShizukuBypass(this)) {
                tvBypassState.setText(XmsfIslandBypass.isShizukuReady()
                        ? "Shizuku 已授权，可绕过云端白名单上岛"
                        : "Shizuku 未授权：请先安装并启动 Shizuku，再点击授权");
            } else {
                tvBypassState.setText("未选择上岛通道，请切换运行模式以自动匹配");
            }
        }
        // v503：Shizuku 授权按钮默认灰底，仅选中 Shizuku 模式时蓝底
        Button btnShizuku = findViewById(R.id.btnShizukuGrant);
        if (btnShizuku != null) {
            boolean shizukuMode = AppPrefs.isShizukuBypass(this);
            btnShizuku.setBackgroundResource(shizukuMode
                    ? R.drawable.btn_blue : R.drawable.btn_gray);
            btnShizuku.setTextColor(shizukuMode ? Color.WHITE
                    : getResources().getColor(R.color.text_primary));
        }

        // v1.5.0：模式互斥显示
        applyModeUi();
        // v1.6.4：穿戴设备连接状态（免 Root 卡片位于顶部）
        refreshWatchUi();
    }

    /** v1.6.7：穿戴设备卡片统一走 WatchCardBinder（与主页同口径） */
    private void refreshWatchUi() {
        if (cardWatch == null) return;
        WatchCardBinder.apply(this);
    }

    /** v1.6.7：设备名 → 渲染图资源统一由 WatchCardBinder.matchWatchImage 提供 */

    @Override
    protected void onPause() {
        super.onPause();
        // v1.6.10：离开前台就摘掉监听，避免后台回调打到已不可见的界面
        WatchBridge.setWatchInfoListener(null);
        // v1.5.0：离开设置页时落盘演示间隔
        applyDemoSec();
    }

    private void saveAk() {
        String ak = etAk.getText().toString().trim();
        SharedPreferences sp = getSharedPreferences("htisland_cfg", Context.MODE_PRIVATE);
        sp.edit().putString("bd_ak", ak).apply();
        tvAkState.setText(TextUtils.isEmpty(ak)
                ? "已清空 AK，将使用内置测试线路" : "已保存 AK，点击「测试连接」验证");
        Toast.makeText(this, "AK 已保存", Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void testAk() {
        tvAkState.setText("正在测试连接…");
        new Thread(() -> {
            final String r = ApiClient.testAk(this);
            runOnUiThread(() -> tvAkState.setText("测试结果：" + r));
        }).start();
    }

    private void saveGdAk() {
        String ak = etGdAk.getText().toString().trim();
        AppPrefs.setAmapAk(this, ak);
        tvGdAkState.setText(TextUtils.isEmpty(ak)
                ? "已清空高德 AK" : "已保存 AK，点击「测试连接」验证");
        Toast.makeText(this, "高德 AK 已保存", Toast.LENGTH_SHORT).show();
    }

    private void testGdAk() {
        String ak = etGdAk.getText().toString().trim();
        if (TextUtils.isEmpty(ak)) {
            tvGdAkState.setText("请先填写高德 AK");
            return;
        }
        AppPrefs.setAmapAk(this, ak);
        tvGdAkState.setText("正在测试连接…");
        new Thread(() -> {
            try {
                double[] c = ApiClient.searchStationBySource(
                        this, "观音桥", AppPrefs.SRC_AMAP);
                String r = c != null ? "OK" : "未找到站点";
                runOnUiThread(() -> tvGdAkState.setText("测试结果：" + r));
            } catch (Throwable t) {
                runOnUiThread(() -> tvGdAkState.setText("测试失败：" + t.getMessage()));
            }
        }).start();
    }

    private void openSettings(String action) {
        try {
            if (action.equals(Settings.ACTION_APP_NOTIFICATION_SETTINGS)) {
                startActivity(new Intent(action)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            } else {
                startActivity(new Intent(action)
                        .setData(Uri.parse("package:" + getPackageName())));
            }
        } catch (Throwable t) {
            AppLog.e("openSettings: " + t);
        }
    }

    private void setPill(TextView tv, String text, int color) {
        tv.setText(text);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(20 * getResources().getDisplayMetrics().density);
        tv.setBackground(g);
        tv.setTextColor(Color.WHITE);
    }

    private String mask(String ak) {
        if (ak == null || ak.length() <= 6) return ak == null ? "" : ak;
        return ak.substring(0, 4) + "…" + ak.substring(ak.length() - 3);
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
}
