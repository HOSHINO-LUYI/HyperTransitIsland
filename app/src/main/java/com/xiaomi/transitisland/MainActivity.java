package com.xiaomi.transitisland;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.xiaomi.transitisland.watch.WatchBridge;

import java.util.ArrayList;
import java.util.List;

/**
 * v3.4.0：HyperTransitIsland 主页面（真实导航）。
 * 路线查询（起终点站名 → 地图 API 多方案，耗时短/票价低优先）
 * → 选择方案 → 开始导航（前台定位 + 双确认到站 + 自适应 ETA + 上岛）
 * 无 API Key / 断网 / 无定位权限时自动降级：测试线路 + 计时模拟，演示不中断。
 */
public class MainActivity extends Activity {

    private static final int REQ_LOCATION = 1001;

    private TextView tvSubtitle;
    private TextView tvCityChip;
    private LinearLayout cardTrip, cardPlan, cardPlans;
    /** v1.5.0：Root 模式专属页面（与免 Root 自驱页面互斥显示） */
    private LinearLayout cardLinked;
    private TextView tvLinkedState, tvLinkedHint, tvLinkedBadge, btnSourceChip;
    private Button btnOpenLinkedMap;
    /** v1.6.1：Root 模式主页 手表/手环 状态卡片 */
    private LinearLayout cardWatch;
    /** v1.7.11：自定义同步/查询时间卡片（1~5 秒） */
    private LinearLayout cardWatchInterval;
    private TextView tvWatchInterval;
    // v1.6.27：主页双同步开关卡片（设备连接卡下方，仅 Root 显示）
    private LinearLayout cardSyncSwitches;
    private Switch swMainMemSync;
    private Switch swMainTrainSync;
    /** v1.6.28（试验）：码号焦点通知（表端超级岛样式）开关 */
    private Switch swMainMemFocus;
    private TextView tvMainMemHint;
    private TextView tvMainTrainHint;
    private TextView tvMainMemFocusHint;
    private boolean bindingSyncSwitches;
    private TextView tvWatchName, tvWatchState, tvWatchTs;
    private ImageView imgWatch;
    private Button btnWatchSync;
    /** v1.6.5：未连接默认轮廓 + 黑色表盘底 + 感叹号叠层 + 引导文案 */
    private ImageView imgWatchOutline;
    private LinearLayout watchAlert;
    private View watchFaceBg;
    private TextView tvWatchHint;
    /** v1.6.4：Root 主页行程卡片（对齐桌面小组件模板）；v1.7.17 叠一层右上角地标动画 */
    private View cardTripRoot;
    /** v1.7.17：应用内行程卡片右上角地标建筑动画层（仅覆盖角标区域，不再铺整卡） */
    private LandmarkLayer islandLandmark;
    private View islandTripCard;
    private String landmarkKey = "";
    private TextView islandTitle, islandSub, islandEta, islandEndBtn;
    private ImageView islandTrack, islandTrainIcon, islandQrAlipay, islandQrWechat, islandQrSmartCard;
    private TextView tvTripLine, tvTripSub, tvTripCur, tvTripNext, tvTripRemain, tvTripEta, tvTripFare;
    private EditText etStart, etEnd;
    private TextView tvSearchState;
    private LinearLayout llPlans;
    private Button btnStartNav, btnEndTrip;
    /** v1.6.5：底部导航手势检测 */
    private GestureDetector navGesture;
    /** v1.6.6：页面切换内容滑动方向（1=去设置页，-1=回主页，0=无动画）；导航栏固定不参与动画 */
    static int sSlideDir = 0;

    private List<RouteConfig> planList = new ArrayList<>();
    private List<RoutePlan> planRaw = new ArrayList<>(); // 原始方案（全程预览步骤数据源）
    private LinearLayout cardHistory;
    private LinearLayout llHistory;
    private TextView btnClearHistory;
    private LinearLayout rowHistoryHeader;
    private TextView tvHistoryArrow;
    private boolean historyExpanded = false; // v1.0：历史行程默认收起
    private RouteConfig selectedPlan;
    private int planSelTagId = View.NO_ID; // v1.0：方案卡"✓ 已选择"状态框 id
    private boolean pendingStart = false;

    // 测试线路功能已移至设置页（v1.0 主页面不再重复展示）
    private final Handler handler = new Handler(Looper.getMainLooper());
    // v1.6.13：主页行程卡实时刷新节流时间戳
    private long lastLiveRefreshAt = 0;

    /** v1.5.0：页面字号自适应——系统字体超大时钳制到布局可容纳范围 */
    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiFont.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this); // v522：日志持久化初始化
        AppPrefs.ensureQrDefaultsOnFirstRun(this); // v1.7.13：默认显示支付宝/微信乘车码按钮
        if (!WelcomeActivity.isSeen(this)) {
            Intent welcome = new Intent(this, WelcomeActivity.class);
            welcome.putExtra(WelcomeActivity.EXTRA_REPLAY, false);
            welcome.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(welcome);
            overridePendingTransition(R.anim.fade_in, 0);
            finish();
            return;
        }
        setStatusBarImmersive();
        setContentView(R.layout.activity_main);
        GlassFx.applyPage(this); // v1.6.6：毛玻璃质感（随设置开关）
        cleanupLegacyCenterCard();
        // v1.6.46：清掉试验期遗留的通知类别（手机端静默/隐藏、手表联调探针等），只留现用的
        MemoryFocusSender.purgeChannels(this);
        // v3.5.7：用户手动选择的城市优先于定位识别
        applyManualCity();
        // v498：无手动城市时，先用上次落库的定位城市，避免异步逆地理失败一律默认重庆
        if (!hasManualCity()) {
            String lastLocated = AppPrefs.locatedCity(this);
            if (lastLocated != null && !lastLocated.isEmpty()) {
                CityPalette.currentCityId = lastLocated;
                AppLog.i("启动沿用上次定位城市: " + lastLocated);
            }
        }
        detectCityAndRefresh();

        tvSubtitle = findViewById(R.id.tvSubtitle);
        tvCityChip = findViewById(R.id.tvCityChip);
        tvCityChip.setOnClickListener(v -> showCityPicker());
        cardTrip = findViewById(R.id.cardTrip);
        cardPlan = findViewById(R.id.cardPlan);
        cardPlans = findViewById(R.id.cardPlans);
        // v1.5.0：Root 模式卡片
        cardLinked = findViewById(R.id.cardLinked);
        tvLinkedState = findViewById(R.id.tvLinkedState);
        tvLinkedHint = findViewById(R.id.tvLinkedHint);
        tvLinkedBadge = findViewById(R.id.tvLinkedBadge);
        btnOpenLinkedMap = findViewById(R.id.btnOpenLinkedMap);
        if (btnOpenLinkedMap != null) {
            btnOpenLinkedMap.setOnClickListener(v -> openLinkedMap());
        }
        // v1.6.1：Root 模式主页手表/手环卡片
        cardWatch = findViewById(R.id.cardWatch);
        tvWatchName = findViewById(R.id.tvWatchName);
        tvWatchState = findViewById(R.id.tvWatchState);
        tvWatchTs = findViewById(R.id.tvWatchTs);
        imgWatch = findViewById(R.id.imgWatch);
        imgWatchOutline = findViewById(R.id.imgWatchOutline);
        watchAlert = findViewById(R.id.watchAlert);
        watchFaceBg = findViewById(R.id.watchFaceBg);
        tvWatchHint = findViewById(R.id.tvWatchHint);
        btnWatchSync = findViewById(R.id.btnWatchSync);
        cardWatchInterval = findViewById(R.id.cardWatchInterval);
        tvWatchInterval = findViewById(R.id.tvWatchInterval);
        View rowWatchInterval = findViewById(R.id.rowWatchInterval);
        if (rowWatchInterval != null) {
            rowWatchInterval.setOnClickListener(v -> showWatchIntervalMenu());
        }
        if (cardWatchInterval != null) {
            cardWatchInterval.setOnClickListener(v -> showWatchIntervalMenu());
        }
        updateWatchIntervalUi();
        // v1.6.4：Root 主页行程卡片（小组件模板）
        cardTripRoot = findViewById(R.id.cardTripRoot);
        islandTripCard = findViewById(R.id.islandRoot);
        islandLandmark = findViewById(R.id.islandLandmark);
        applyHomeCardBg();   // v1.7.27：主页卡底改回旧紫色玻璃
        islandTitle = findViewById(R.id.islandTitle);
        islandSub = findViewById(R.id.islandSub);
        islandTrack = findViewById(R.id.islandTrack);
        islandEta = findViewById(R.id.islandEta);
        islandEndBtn = findViewById(R.id.islandEndBtn);
        islandTrainIcon = findViewById(R.id.islandTrainIcon);
        islandQrAlipay = findViewById(R.id.islandQrAlipay);
        islandQrWechat = findViewById(R.id.islandQrWechat);
        islandQrSmartCard = findViewById(R.id.islandQrSmartCard);
        if (btnWatchSync != null) {
            btnWatchSync.setOnClickListener(v -> {
                int r = WatchBridge.syncNow();
                if (r == 1) {
                    Toast.makeText(this, "已同步：码号 / 行程 / 高铁行程", Toast.LENGTH_SHORT).show();
                } else if (r == 0) {
                    Toast.makeText(this, "手表未连接，正在重新尝试连接，请稍后再同步",
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, "同步失败，请查看日志", Toast.LENGTH_SHORT).show();
                }
                refreshWatchUi();
            });
        }
        // v1.6.27：主页双同步开关（码号 / 高铁行程），与设置页旧开关同偏好键
        cardSyncSwitches = findViewById(R.id.cardSyncSwitches);
        swMainMemSync = findViewById(R.id.swMainMemSync);
        swMainTrainSync = findViewById(R.id.swMainTrainSync);
        swMainMemFocus = findViewById(R.id.swMainMemFocus);
        tvMainMemHint = findViewById(R.id.tvMainMemHint);
        tvMainTrainHint = findViewById(R.id.tvMainTrainHint);
        tvMainMemFocusHint = findViewById(R.id.tvMainMemFocusHint);
        if (swMainMemSync != null) {
            swMainMemSync.setOnCheckedChangeListener((btn, on) -> {
                if (bindingSyncSwitches) return;
                AppPrefs.setMemorySyncEnabled(this, on);
                if (on) {
                    WatchBridge.syncMemoryNow();
                } else {
                    WatchBridge.clearMemorySyncSnapshot();
                }
                refreshSyncSwitchHints();
            });
        }
        if (swMainTrainSync != null) {
            swMainTrainSync.setOnCheckedChangeListener((btn, on) -> {
                if (bindingSyncSwitches) return;
                AppPrefs.setTrainSyncEnabled(this, on);
                WatchBridge.syncTrainNow();
                refreshSyncSwitchHints();
            });
        }
        // v1.6.28（试验）：码号焦点通知开关——只管新增的焦点通知，不动 memory_list 推送
        if (swMainMemFocus != null) {
            swMainMemFocus.setOnCheckedChangeListener((btn, on) -> {
                if (bindingSyncSwitches) return;
                AppPrefs.setMemoryFocusEnabled(this, on);
                if (on) {
                    MemoryFocusSender.forceSync(this);
                } else {
                    MemoryFocusSender.cancel(this);
                }
                refreshSyncSwitchHints();
            });
        }
        if (islandEndBtn != null) {
            islandEndBtn.setOnClickListener(v -> {
                try {
                    android.app.PendingIntent pi = IslandSender.endPi(this);
                    if (pi != null) pi.send();
                } catch (Throwable t) {
                    AppLog.e("主页行程结束: " + t);
                }
                refreshRootTripUi();
            });
        }
        tvTripLine = findViewById(R.id.tvTripLine);
        tvTripSub = findViewById(R.id.tvTripSub);
        tvTripCur = findViewById(R.id.tvTripCur);
        tvTripNext = findViewById(R.id.tvTripNext);
        tvTripRemain = findViewById(R.id.tvTripRemain);
        tvTripEta = findViewById(R.id.tvTripEta);
        tvTripFare = findViewById(R.id.tvTripFare);
        btnEndTrip = findViewById(R.id.btnEndTrip);
        etStart = findViewById(R.id.etStart);
        autoFillStart();
        etEnd = findViewById(R.id.etEnd);
        tvSearchState = findViewById(R.id.tvSearchState);
        llPlans = findViewById(R.id.llPlans);
        btnStartNav = findViewById(R.id.btnStartNav);
        cardHistory = findViewById(R.id.cardHistory);
        llHistory = findViewById(R.id.llHistory);
        btnClearHistory = findViewById(R.id.btnClearHistory);
        btnClearHistory.setOnClickListener(v -> {
            AppPrefs.clearHistory(this);
            refreshHistory();
            Toast.makeText(this, "历史记录已清空", Toast.LENGTH_SHORT).show();
        });
        // v1.0：历史行程默认收起，点击标题行展开/收起
        rowHistoryHeader = findViewById(R.id.rowHistoryHeader);
        tvHistoryArrow = findViewById(R.id.tvHistoryArrow);
        rowHistoryHeader.setOnClickListener(v -> {
            historyExpanded = !historyExpanded;
            applyHistoryExpand(historyExpanded);
        });
        // v500：顶部数据源切换胶囊（百度/高德一键切换）
        TextView btnSource = findViewById(R.id.btnSource);
        btnSourceChip = btnSource;
        if (btnSource != null) {
            applySourceBadge(btnSource);
            btnSource.setOnClickListener(v -> {
                boolean toAmap = !AppPrefs.isAmap(this);
                // v501：目标数据源未填 AK 时提醒
                String ak = toAmap ? AppPrefs.amapAk(this) : loadBaiduAk();
                AppPrefs.setSource(this, toAmap ? AppPrefs.SRC_AMAP : AppPrefs.SRC_BAIDU);
                applySourceBadge(btnSource);
                Toast.makeText(this, "已切换到" + (toAmap ? "高德地图" : "百度地图"),
                        Toast.LENGTH_SHORT).show();
                if ((ak == null || ak.trim().isEmpty()) && !AppPrefs.isRootMode(this)) {
                    // v1.6.17：Root 联动不依赖 AK，仅免 Root 自驱查询需要提醒
                    Toast.makeText(this, "请确认是否在设置中填写了AK密钥",
                            Toast.LENGTH_LONG).show();
                }
                applySourceBadge(btnSource);
                refreshCityBadge();
                if (AppPrefs.isRootMode(this)) refreshLinkedUi();
            });
        }
        // v1.0：清空搜索（不手动清空则切换页面/退后台不清空搜索方案）
        findViewById(R.id.btnClearSearch).setOnClickListener(v -> clearSearch());

        // v1.6.5：底部悬浮导航栏（主页 / 设置），点击 + 左右滑动切换
        setupBottomNav();
        findViewById(R.id.btnSwap).setOnClickListener(v -> {
            String s = etStart.getText().toString().trim();
            String e = etEnd.getText().toString().trim();
            etStart.setText(e);
            etEnd.setText(s);
        });
        findViewById(R.id.btnSearch).setOnClickListener(v -> searchPlans());

        btnStartNav.setOnClickListener(v -> startNavigation());
        btnEndTrip.setOnClickListener(v -> {
            TripManager.get().end(this);
            refreshTripUi();
        });

        // 行程状态机接线：真实导航到站/结束刷新 UI
        TripManager.get().setListener(new TripManager.TripListener() {
            @Override public void onArrived(NavState s, RouteConfig route) {
                runOnUiThread(MainActivity.this::refreshTripUi);
            }
            @Override public void onTripEnded(boolean reachedEnd) {
                runOnUiThread(() -> {
                    refreshTripUi();
                    if (reachedEnd) {
                        Toast.makeText(MainActivity.this,
                                "已到达终点，行程结束", Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });

        refreshTripUi();
        refreshHistory();
        applyModeUi();
        try { TransitWidgetProvider.push(this); } catch (Throwable ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        // v1.6.10：手表端版本号上报到达时即时刷新设备卡
        WatchBridge.setWatchInfoListener(new WatchBridge.WatchInfoListener() {
            @Override
            public void onWatchInfoChanged() {
                refreshWatchUi();
            }
        });
        // v1.6.13：联动行程每帧快照到达即刷新主页行程卡/联动卡（此前仅切页才刷）
        IslandSender.setStateListener(() -> runOnUiThread(() -> {
            long now = System.currentTimeMillis();
            if (now - lastLiveRefreshAt < 800) return; // 节流：轨道位图重绘限 ~1Hz
            lastLiveRefreshAt = now;
            refreshRootTripUi();
            refreshLinkedUi();
        }));
        // v1.6.6：毛玻璃开关可能在设置页被切换，回到主页时重新套用
        GlassFx.applyPage(this);
        if (sSlideDir == -1) {
            sSlideDir = 0;
            slideContent(findViewById(R.id.mainScroll), -1);
        }
        restoreTripIfNeeded();
        // v1.1.1：日志移到恢复之后，如实反映恢复后的行程活动状态
        AppLog.i("MainActivity.onResume: tripActive=" + TripManager.get().isActive());
        refreshTripUi();
        refreshCityBadge();
        applyModeUi();
        // v1.0：回到前台时强制刷新桌面小组件，修复"测试/导航后小组件不显示行程"的时序问题
        try { TransitWidgetProvider.push(this); } catch (Throwable ignored) {}
    }

    @Override
    protected void onPause() {
        super.onPause();
        // v1.6.10：离开前台就摘掉监听，避免后台回调打到已不可见的界面
        WatchBridge.setWatchInfoListener(null);
        // v1.6.13：行程卡实时刷新监听同生命周期摘除
        IslandSender.setStateListener(null);
    }

    /** 更新头部城市标识（识别完成/手动切换后调用） */
    private void refreshCityBadge() {
        String city = CityPalette.cityName(CityPalette.currentCityId);
        if (tvSubtitle != null) {
            // v1.6.5：副标题 = 行程信息上岛 + 版本号，不显示地图软件名
            tvSubtitle.setText("行程信息上岛 · v" + BuildConfig.VERSION_NAME);
        }
        if (tvCityChip != null) {
            tvCityChip.setText(city + " ▾");
            GradientDrawable g = new GradientDrawable();
            g.setColor(0xFF2563EB);
            g.setCornerRadius(dp(14));
            tvCityChip.setBackground(g);
            tvCityChip.setTextColor(0xFFFFFFFF);
        }
    }

    /** 用户手动选择的城市（持久化，优先于定位识别） */
    private static final String PREF_CITY_MANUAL = "city_manual";

    private boolean hasManualCity() {
        return getSharedPreferences("pref", MODE_PRIVATE).contains(PREF_CITY_MANUAL);
    }

    private void applyManualCity() {
        try {
            String manual = getSharedPreferences("pref", MODE_PRIVATE)
                    .getString(PREF_CITY_MANUAL, "");
            if (manual.isEmpty()) return;
            for (String id : CityPalette.allCityIds()) {
                if (id.equals(manual)) {
                    CityPalette.currentCityId = manual;
                    AppLog.i("应用手动城市: " + manual);
                    return;
                }
            }
        } catch (Throwable t) {
            AppLog.e("applyManualCity: " + t);
        }
    }

    /** 历史行程列表：读取缓存记录，点击直接复用方案（v3.5.8；v1.0 默认收起） */
    private void refreshHistory() {
        if (llHistory == null || cardHistory == null) return;
        java.util.List<AppPrefs.HistoryEntry> list = AppPrefs.history(this);
        if (list.isEmpty()) {
            cardHistory.setVisibility(View.GONE);
            return;
        }
        cardHistory.setVisibility(View.VISIBLE);
        historyExpanded = false;
        llHistory.setVisibility(View.GONE);
        if (tvHistoryArrow != null) {
            tvHistoryArrow.setText("▸");
            tvHistoryArrow.setRotation(0);
        }
        if (btnClearHistory != null) btnClearHistory.setVisibility(View.GONE);
        llHistory.removeAllViews();
        for (int i = 0; i < list.size() && i < 6; i++) {
            final AppPrefs.HistoryEntry e = list.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(isNightMode() ? 0xFF26292E : getResources().getColor(R.color.pill_gray_bg));
            bg.setCornerRadius(dp(12));
            row.setBackground(bg);
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> useHistory(e));

            TextView main = new TextView(this);
            String cityName = CityPalette.cityName(e.cityId);
            String srcLabel = AppPrefs.SRC_AMAP.equals(e.source) ? "高德" : "百度";
            main.setText(e.start + " → " + e.end);
            main.setTextColor(getResources().getColor(R.color.text_primary));
            main.setTextSize(14f);
            main.setTypeface(main.getTypeface(), android.graphics.Typeface.BOLD);
            row.addView(main);

            TextView sub = new TextView(this);
            java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("MM-dd HH:mm",
                    java.util.Locale.CHINA);
            sub.setText(cityName + " · " + srcLabel + " · " + fmt.format(new java.util.Date(e.ts)));
            sub.setTextColor(getResources().getColor(R.color.text_third));
            sub.setTextSize(11f);
            sub.setPadding(0, dp(3), 0, 0);
            row.addView(sub);

            llHistory.addView(row);
            if (i > 0) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) row.getLayoutParams();
                lp.topMargin = dp(8);
                row.setLayoutParams(lp);
            }
        }
    }

    /** v503：数据源切换胶囊渐变——高德=蓝白渐变，百度=红白渐变 */
    private void applySourceBadge(TextView v) {
        boolean amap = AppPrefs.isAmap(this);
        android.graphics.drawable.GradientDrawable gd =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                        amap ? new int[]{0xFF3B82F6, 0xFFDBEAFE}
                             : new int[]{0xFFEF4444, 0xFFFEE2E2});
        gd.setCornerRadius(19 * getResources().getDisplayMetrics().density);
        v.setBackground(gd);
        v.setTextColor(0xFF1F2937);
        // v1.6.5：胶囊只显示地图名（高德 / 百度）
        v.setText(amap ? "高德" : "百度");
    }

    private String loadBaiduAk() {
        try {
            return getSharedPreferences("htisland_cfg", MODE_PRIVATE)
                    .getString("bd_ak", "");
        } catch (Throwable t) {
            return "";
        }
    }

    /** v500：历史行程卡片高度展开/收起动画（高度插值 + 箭头旋转 + 清空按钮淡入） */
    private void applyHistoryExpand(boolean expand) {
        if (expand) {
            llHistory.setVisibility(View.VISIBLE);
            llHistory.measure(View.MeasureSpec.makeMeasureSpec(
                    llHistory.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            final int targetH = llHistory.getMeasuredHeight();
            android.animation.ValueAnimator va = android.animation.ValueAnimator.ofInt(0, targetH);
            va.setDuration(260);
            va.setInterpolator(new android.view.animation.DecelerateInterpolator());
            va.addUpdateListener(a -> {
                android.view.ViewGroup.LayoutParams p = llHistory.getLayoutParams();
                p.height = (int) a.getAnimatedValue();
                llHistory.setLayoutParams(p);
            });
            va.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator an) {
                    android.view.ViewGroup.LayoutParams p = llHistory.getLayoutParams();
                    p.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
                    llHistory.setLayoutParams(p);
                }
            });
            va.start();
            btnClearHistory.setAlpha(0f);
            btnClearHistory.setVisibility(View.VISIBLE);
            btnClearHistory.animate().alpha(1f).setDuration(260).start();
            tvHistoryArrow.animate().rotation(90).setDuration(260).start();
        } else {
            final int startH = llHistory.getHeight();
            android.animation.ValueAnimator va = android.animation.ValueAnimator.ofInt(startH, 0);
            va.setDuration(220);
            va.setInterpolator(new android.view.animation.AccelerateInterpolator());
            va.addUpdateListener(a -> {
                android.view.ViewGroup.LayoutParams p = llHistory.getLayoutParams();
                p.height = (int) a.getAnimatedValue();
                llHistory.setLayoutParams(p);
            });
            va.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator an) {
                    llHistory.setVisibility(View.GONE);
                    btnClearHistory.setVisibility(View.GONE);
                    android.view.ViewGroup.LayoutParams p = llHistory.getLayoutParams();
                    p.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
                    llHistory.setLayoutParams(p);
                }
            });
            va.start();
            btnClearHistory.animate().alpha(0f).setDuration(220).start();
            tvHistoryArrow.animate().rotation(0).setDuration(220).start();
        }
    }

    /** 点击历史行程：回填输入框并查询（命中缓存零配额；源不同自动切换） */
    private void useHistory(AppPrefs.HistoryEntry e) {
        String cur = AppPrefs.source(this);
        if (!cur.equals(e.source)) {
            AppPrefs.setSource(this, e.source);
            Toast.makeText(this, "已切换到" + (AppPrefs.SRC_AMAP.equals(e.source)
                    ? "高德地图" : "百度地图") + "数据源", Toast.LENGTH_SHORT).show();
        }
        etStart.setText(e.start);
        etEnd.setText(e.end);
        searchPlans();
    }

    /** 城市切换：弹出全部内置城市列表（圆角卡片 + 当前定位城市标识，v3.5.8） */
    private void showCityPicker() {
        final String[] names = CityPalette.allCityNames();
        final String[] ids = CityPalette.allCityIds();
        final String located = AppPrefs.locatedCity(this);
        final String current = CityPalette.currentCityId;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(16), dp(18), dp(10));
        root.setBackground(roundedCardBg());

        TextView title = new TextView(this);
        title.setText("选择城市");
        title.setTextColor(getResources().getColor(R.color.text_primary));
        title.setTextSize(17);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        root.addView(title);

        TextView tip = new TextView(this);
        tip.setText("点击切换线路配色与站表数据（共 " + names.length + " 城）");
        tip.setTextColor(getResources().getColor(R.color.text_third));
        tip.setTextSize(11.5f);
        tip.setPadding(0, dp(3), 0, 0);
        root.addView(tip);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(10), 0, dp(6));
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(380)));

        for (int i = 0; i < names.length; i++) {
            final int fi = i;
            final boolean selected = ids[i].equals(current);
            final boolean isLocated = ids[i].equals(located) && !located.isEmpty();
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(11), dp(12), dp(11));
            GradientDrawable rbg = new GradientDrawable();
            rbg.setColor(selected ? (isNightMode() ? 0x332563EB : getResources().getColor(R.color.accent_soft))
                    : 0x00000000);
            rbg.setCornerRadius(dp(12));
            row.setBackground(rbg);
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> {
                CityPalette.currentCityId = ids[fi];
                getSharedPreferences("pref", MODE_PRIVATE)
                        .edit().putString(PREF_CITY_MANUAL, ids[fi]).apply();
                refreshCityBadge();
                planRaw.clear();
                selectedPlan = null;
                llPlans.removeAllViews();
                cardPlans.setVisibility(View.GONE);
                btnStartNav.setVisibility(View.GONE);
                tvSearchState.setText("");
                Toast.makeText(this, "已切换到" + names[fi] + "，请重新搜索方案",
                        Toast.LENGTH_SHORT).show();
                try {
                    // 找到当前 Dialog 并关闭
                    ((android.app.Dialog) v.getTag()).dismiss();
                } catch (Throwable ignored) {}
            });

            TextView nm = new TextView(this);
            nm.setText(names[i]);
            nm.setTextColor(selected
                    ? getResources().getColor(R.color.accent)
                    : getResources().getColor(R.color.text_primary));
            nm.setTextSize(14.5f);
            nm.setTypeface(nm.getTypeface(), selected ? android.graphics.Typeface.BOLD
                    : android.graphics.Typeface.NORMAL);
            row.addView(nm, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (isLocated) {
                TextView tag = new TextView(this);
                tag.setText("当前定位城市");
                tag.setTextColor(getResources().getColor(R.color.text_secondary));
                tag.setTextSize(10.5f);
                tag.setPadding(dp(8), dp(2), dp(8), dp(2));
                GradientDrawable tg = new GradientDrawable();
                tg.setColor(isNightMode() ? 0xFF2A2D31 : 0xFFE8EAED);
                tg.setCornerRadius(dp(8));
                tag.setBackground(tg);
                row.addView(tag);
            }
            if (selected) {
                TextView chk = new TextView(this);
                chk.setText("✓");
                chk.setTextColor(getResources().getColor(R.color.accent));
                chk.setTextSize(14);
                chk.setTypeface(chk.getTypeface(), android.graphics.Typeface.BOLD);
                chk.setPadding(dp(8), 0, 0, 0);
                row.addView(chk);
            }
            list.addView(row);
        }

        // v1.0：自绘底部取消按钮（透明窗口下系统按钮与内容重叠看不清）
        TextView btnCancel = new TextView(this);
        btnCancel.setText("取消");
        btnCancel.setTextSize(14);
        btnCancel.setTypeface(btnCancel.getTypeface(), android.graphics.Typeface.BOLD);
        btnCancel.setTextColor(getResources().getColor(R.color.text_primary));
        btnCancel.setBackground(pillBg(isNightMode() ? 0xFF2E3238 : 0xFFF2F3F5, dp(12)));
        btnCancel.setPadding(dp(18), dp(10), dp(18), dp(10));
        btnCancel.setGravity(android.view.Gravity.CENTER);
        btnCancel.setClickable(true);
        btnCancel.setFocusable(true);
        LinearLayout.LayoutParams lpCancelRow = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpCancelRow.topMargin = dp(6);
        root.addView(btnCancel, lpCancelRow);

        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setView(root)
                .create();
        btnCancel.setOnClickListener(v -> {
            try { dialog.dismiss(); } catch (Throwable ignored) {}
        });
        // v3.5.9：窗口背景置透明，只保留 root 的圆角卡片（修复外层直角白面板）
        try {
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        } catch (Throwable ignored) {
        }
        // 让行点击能关闭 Dialog（tag 携带）
        for (int i = 0; i < list.getChildCount(); i++) {
            list.getChildAt(i).setTag(dialog);
        }
        dialog.show();
    }

    /**
     * v3.5.0：定位当前城市 → 逆地理编码 → 匹配内置城市调色板，
     * 使方案/大岛/小岛的线路颜色跟随所在城市；识别失败保持默认重庆。
     * v3.5.9：定位城市先落库（locatedCity，供城市选择器"当前定位城市"标签），
     * 再按是否手动选过城市决定是否应用到 currentCityId。
     */
    private void detectCityAndRefresh() {
        refreshCityBadge();
        if (!LocationEngine.hasPermission(this)) return;
        new Thread(() -> {
            try {
                android.location.Location l = LocationEngine.getOnce(getApplicationContext(), 6000);
                if (l == null) { AppLog.w("城市识别: 6s 内未获取到位置"); return; }
                String city = ApiClient.reverseCity(this, l.getLatitude(), l.getLongitude());
                String id = CityPalette.cityIdFor(city);
                if (id != null) {
                    // 无论是否手动选过城市，都更新"当前定位城市"落库
                    AppPrefs.setLocatedCity(this, id);
                    AppLog.i("城市识别: " + city + " → " + id
                            + " cur=" + CityPalette.currentCityId
                            + " manual=" + hasManualCity());
                    // v509：定位城市与当前不同 → 自动切换（虚拟定位切城市/真实移动都跟随），
                    // 并清除旧手动缓存（用户已用定位城市覆盖了手动选择）
                    if (!id.equals(CityPalette.currentCityId)) {
                        CityPalette.currentCityId = id;
                        try {
                            getSharedPreferences("pref", MODE_PRIVATE)
                                    .edit().remove(PREF_CITY_MANUAL).apply();
                        } catch (Throwable ignored) {}
                        runOnUiThread(this::refreshCityBadge);
                        AppLog.i("城市自动切换 → " + id + "（已清手动缓存）");
                    }
                } else {
                    AppLog.w("城市识别: 未收录城市 " + city);
                }
            } catch (Throwable t) {
                AppLog.e("城市识别失败: " + t);
            }
        }).start();
    }

    @Override
    protected void onStop() {
        super.onStop();
        AppLog.i("MainActivity.onStop: tripActive=" + TripManager.get().isActive());
    }

    /**
     * v3.4.6：进程被系统回收后重新进入时，从持久化恢复行程状态
     * （小组件/通知/上岛全链路恢复，行程继续实时推进）。
     * v1.1.1：高德联动模式下行程由高德 hook 通道推送，不恢复自驱行程。
     */
    private void restoreTripIfNeeded() {
        try {
            if (AppPrefs.isLinkedMode(this)) {
                AppLog.i("MainActivity.restoreTrip: 联动模式，跳过自驱行程恢复");
                return;
            }
            if (TripManager.get().isActive()) return;
            TripStateStore.Restore r = TripStateStore.load(this);
            if (r == null || r.state == null || r.route == null) return;
            TripManager.get().restore(this, r.state, r.route);
            AppLog.i("restoreTripIfNeeded: 已恢复持久化行程");
        } catch (Throwable t) {
            AppLog.e("restoreTripIfNeeded: " + t);
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ── 路线查询 ──────────────────────────────────────────────────────────

    private void searchPlans() {
        final String start = etStart.getText().toString().trim();
        final String end = etEnd.getText().toString().trim();
        if (TextUtils.isEmpty(start) || TextUtils.isEmpty(end)) {
            Toast.makeText(this, "请输入起点和终点站名", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!IslandSender.hasPerm(this)) {
            Toast.makeText(this, "请先开启通知权限（设置 → 通知）", Toast.LENGTH_SHORT).show();
            return;
        }
        tvSearchState.setText("正在查询方案…");
        planList.clear();
        llPlans.removeAllViews();
        btnStartNav.setVisibility(View.GONE);
        selectedPlan = null;

        RoutePlanner.plan(this, start, end, new RoutePlanner.Callback() {
            @Override public void onSuccess(List<RouteConfig> plans, List<RoutePlan> raw) {
                planList = plans;
                planRaw = raw;
                tvSearchState.setText("找到 " + plans.size() + " 个方案，点击选择");
                cardPlans.setVisibility(View.VISIBLE);
                buildPlanCards();
            }
            @Override public void onError(String message) {
                tvSearchState.setText("查询失败：" + message + "\n可到「设置 → 测试线路」体验上岛");
                cardPlans.setVisibility(View.GONE);
            }
        });
    }

    private void buildPlanCards() {
        llPlans.removeAllViews();
        for (int i = 0; i < planList.size(); i++) {
            final RouteConfig rc = planList.get(i);
            final RoutePlan raw = (i < planRaw.size()) ? planRaw.get(i) : null;
            final int idx = i;
            View card = makePlanCard(rc, i);
            // 点击方案卡 → 全程预览（百度 App 同款交互）；「使用此方案」确认选中
            card.setOnClickListener(v -> showPlanPreview(rc, raw, idx));
            llPlans.addView(card);
            if (i > 0) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
                lp.topMargin = dp(8);
                card.setLayoutParams(lp);
            }
        }
        btnStartNav.setVisibility(planList.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** 是否深色模式 */
    private boolean isNightMode() {
        int mode = getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    /** 圆角卡片背景（深浅色自适应）：圆角 16dp + 细描边，轮廓清晰 */
    private GradientDrawable roundedCardBg() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(isNightMode() ? 0xFF26292E : getResources().getColor(R.color.card));
        g.setCornerRadius(dp(16));
        g.setStroke(dp(1), isNightMode() ? 0x33FFFFFF : 0x14000000);
        return g;
    }

    /** 方案总览卡背景：圆角 + 品牌色淡染 + 描边 */
    private GradientDrawable roundedAccentBg() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(isNightMode() ? 0x332563EB : getResources().getColor(R.color.accent_soft));
        g.setCornerRadius(dp(16));
        g.setStroke(dp(1), isNightMode() ? 0x552563EB : 0x332563EB);
        return g;
    }

    /** 方向文案规整：兼容"往XX方向"与裸站名，避免"往往…方向方向" */
    private static String formatDir(String dir) {
        if (dir == null || dir.isEmpty()) return "";
        String d = dir.trim();
        if (!d.startsWith("往")) d = "往" + d;
        if (!d.endsWith("方向")) d = d + "方向";
        return d;
    }

    /** 小胶囊背景（给定底色 + 圆角） */
    private static GradientDrawable pillBg(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusDp);
        return g;
    }

    /**
     * 全程预览对话框（v3.5.0 重做）：圆角卡片 + 深浅色适配 + 完整站序。
     * 顶部总览卡 → 逐段卡片（线路胶囊/方向/途经完整站序/换乘指示）→ 底部操作区。
     */
    private void showPlanPreview(RouteConfig rc, RoutePlan raw, int idx) {
        if (raw == null) {
            selectPlan(rc, idx);
            return;
        }
        try {
            showPlanPreviewInner(rc, raw, idx);
        } catch (Throwable t) {
            // 防御：预览构建异常不再闪退，记录日志并回退到"选中方案"
            AppLog.e("showPlanPreview 异常: " + t);
            try { selectPlan(rc, idx); } catch (Throwable ignored) {}
            Toast.makeText(this, "预览生成失败，已直接选中该方案", Toast.LENGTH_SHORT).show();
        }
    }

    private void showPlanPreviewInner(RouteConfig rc, RoutePlan raw, int idx) {
        GradientDrawable bgCard = roundedCardBg();
        int cPrimary = getResources().getColor(R.color.text_primary);
        int cThird = getResources().getColor(R.color.text_third);
        int cAccent = getResources().getColor(R.color.accent);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(4), dp(4), dp(4), dp(4));
        // v1.0：恢复卡片样式，标题由卡片内自绘承载（无返回按钮/顶部线路胶囊）
        TextView dlgTitle = new TextView(this);
        dlgTitle.setText("全程预览");
        dlgTitle.setTextColor(cPrimary);
        dlgTitle.setTextSize(17);
        dlgTitle.setTypeface(dlgTitle.getTypeface(), android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams lpDt = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpDt.leftMargin = dp(14);
        lpDt.rightMargin = dp(14);
        lpDt.topMargin = dp(8);
        body.addView(dlgTitle, lpDt);

        // ── 顶部总览卡 ────────────────────────────────
        LinearLayout ovCard = new LinearLayout(this);
        ovCard.setOrientation(LinearLayout.VERTICAL);
        ovCard.setPadding(dp(16), dp(13), dp(16), dp(13));
        ovCard.setBackground(roundedAccentBg());
        LinearLayout.LayoutParams lpOvCard = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpOvCard.leftMargin = dp(2);
        lpOvCard.rightMargin = dp(2);
        lpOvCard.topMargin = dp(4);

        TextView ovTitle = new TextView(this);
        ovTitle.setText("方案总览");
        ovTitle.setTextSize(12.5f);
        ovTitle.setTextColor(cThird);
        ovCard.addView(ovTitle);

        int totalMin = (raw.durationSec > 0) ? (raw.durationSec + 59) / 60 : rc.sumLegs(0);
        String ov = "全程约 " + totalMin + " 分钟";
        if (rc.planStations > 0) ov += " · 共 " + rc.planStations + " 站";
        int walkSum = 0;
        for (RoutePlan.Step ws : raw.steps) {
            if (ws.type == 1) walkSum += ws.walkDistance;
        }
        if (walkSum > 0) ov += " · 步行 " + walkSum + " 米";
        if (rc.fare > 0) ov += " · 票价 ¥" + rc.fare;
        TextView overview = new TextView(this);
        overview.setText(ov);
        overview.setTextSize(15);
        overview.setTypeface(overview.getTypeface(), android.graphics.Typeface.BOLD);
        overview.setTextColor(cAccent);
        LinearLayout.LayoutParams lpOv = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpOv.topMargin = dp(2);
        ovCard.addView(overview, lpOv);

        TextView rangeTv = new TextView(this);
        String fromSt = (rc.stations != null && rc.stations.length > 0)
                ? cleanStation(rc.stations[0]) : "起点";
        rangeTv.setText(fromSt + " → " + cleanStation(rc.endName));
        rangeTv.setTextSize(12.5f);
        rangeTv.setTextColor(cPrimary);
        LinearLayout.LayoutParams lpRg = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpRg.topMargin = dp(4);
        ovCard.addView(rangeTv, lpRg);
        body.addView(ovCard, lpOvCard);

        // ── 逐段卡片（按换乘点切段，显示完整站序） ──────
        int segCount = Math.max(1, 1 + (rc.xferLine == null ? 0 : rc.xferLine.length));
        int xferN = (rc.xferAt == null) ? 0 : rc.xferAt.length;
        int stationsN = (rc.stations == null) ? 0 : rc.stations.length;
        int start = 0;
        for (int s = 0; s < segCount && stationsN > 0; s++) {
            int end;
            if (s < xferN && rc.xferAt[s] > start && rc.xferAt[s] < stationsN) {
                end = rc.xferAt[s];
            } else {
                end = stationsN - 1;
            }
            String lineName = (s == 0) ? rc.line
                    : (rc.xferLine != null && s - 1 < rc.xferLine.length ? rc.xferLine[s - 1] : rc.line);
            String dirName = (s == 0) ? rc.dir
                    : (rc.xferDir != null && s - 1 < rc.xferDir.length ? rc.xferDir[s - 1] : null);
            int lineColor = (rc.planLineColors != null && s < rc.planLineColors.length
                    && rc.planLineColors[s] != 0)
                    ? rc.planLineColors[s] : CityPalette.colorForCurrent(lineName);
            // v1.0：线路色未命中（API 未解析/内置表缺失）时兜底品牌蓝，避免线路胶囊透明无底色
            if (lineColor == 0) lineColor = 0xFF2563EB;

            LinearLayout segCard = new LinearLayout(this);
            segCard.setOrientation(LinearLayout.VERTICAL);
            segCard.setPadding(dp(14), dp(12), dp(14), dp(12));
            segCard.setBackground(bgCard);
            LinearLayout.LayoutParams lpSeg = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lpSeg.topMargin = dp(12);
            body.addView(segCard, lpSeg);

            // 段头：线路胶囊 + 方向 + 站数
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(android.view.Gravity.CENTER_VERTICAL);

            TextView chip = new TextView(this);
            chip.setText(RouteConfig.shortLine(lineName));
            chip.setTextColor(0xFFFFFFFF);
            chip.setTextSize(12.5f);
            chip.setTypeface(chip.getTypeface(), android.graphics.Typeface.BOLD);
            chip.setBackground(pillBg(lineColor, dp(8)));
            chip.setPadding(dp(8), dp(3), dp(8), dp(3));
            head.addView(chip);

            StringBuilder headTxt = new StringBuilder();
            if (dirName != null && !dirName.isEmpty()) {
                headTxt.append("  ").append(formatDir(dirName));
            }
            int segStations = end - start + 1;
            if (segStations > 1) headTxt.append(" · ").append(segStations - 1).append("站");
            TextView dir = new TextView(this);
            dir.setText(headTxt.toString());
            dir.setTextSize(13);
            dir.setTypeface(dir.getTypeface(), android.graphics.Typeface.BOLD);
            dir.setTextColor(cPrimary);
            head.addView(dir);
            segCard.addView(head);

            // 完整站序：纵向时间轴（v1.0 借鉴高德/百度全程预览——贯穿竖线 + 节点圆点，
            // 起点绿点 / 普通站线路色点 / 换乘站橙点 / 终点红点）
            LinearLayout timeline = new LinearLayout(this);
            timeline.setOrientation(LinearLayout.VERTICAL);
            timeline.setPadding(0, dp(4), 0, dp(2));
            int rowH = dp(30);
            // v3.5.9：深色下胶囊底色提亮 + 细描边，避免与卡片背景融为一体看不清
            int chipBg = isNightMode() ? 0xFF3A3F47 : 0xFFF2F3F5;
            int chipFg = isNightMode() ? 0xFFFFFFFF : 0xFF1F2937;
            int vc = isNightMode() ? 0x55FFFFFF : 0x22000000;
            for (int k = start; k <= end && k < stationsN; k++) {
                String st = rc.stations[k];
                if (st == null) continue;
                st = cleanStation(st);
                boolean isSegStart = (k == start);
                boolean isSegEnd = (k == end);
                boolean isTripStart = (s == 0 && k == 0);
                // v1.0：真终点（最后一段末站）黄底；换乘节点（段末站且非终点）站名后跟换乘线路与方向；
                //       可换乘站（非换乘节点）站名后跟"可换乘"+ 各线路独立胶囊
                boolean isFinalEnd = (s == segCount - 1) && (k == stationsN - 1);
                boolean isXferNode = (k == end) && (s < xferN) && (end < stationsN - 1);
                String[] xf = null;
                try { xf = rc.xferLinesAtAny(k, lineName); } catch (Throwable ignored) {}
                boolean hasXf = xf != null && xf.length > 0 && !isFinalEnd && !isXferNode && k != start;

                LinearLayout nodeRow = new LinearLayout(this);
                nodeRow.setOrientation(LinearLayout.HORIZONTAL);
                nodeRow.setGravity(android.view.Gravity.CENTER_VERTICAL);

                // 节点列：贯穿竖线（首行下半段 / 末行上半段）+ 节点圆点
                FrameLayout nodeCol = new FrameLayout(this);
                if (!(isSegStart && isSegEnd)) {
                    View vline = new View(this);
                    vline.setBackgroundColor(vc);
                    FrameLayout.LayoutParams vlp;
                    if (isSegStart) {
                        vlp = new FrameLayout.LayoutParams(dp(2), rowH / 2,
                                android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
                    } else if (isSegEnd) {
                        vlp = new FrameLayout.LayoutParams(dp(2), rowH / 2,
                                android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
                    } else {
                        vlp = new FrameLayout.LayoutParams(dp(2), FrameLayout.LayoutParams.MATCH_PARENT,
                                android.view.Gravity.CENTER_HORIZONTAL);
                    }
                    nodeCol.addView(vline, vlp);
                }
                View dot = new View(this);
                GradientDrawable dotBg = new GradientDrawable();
                dotBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                if (isFinalEnd) dotBg.setColor(0xFFEF4444);
                else if (isTripStart) dotBg.setColor(0xFF22C55E);
                else if (isXferNode) dotBg.setColor(0xFFF59E0B);
                else dotBg.setColor(lineColor);
                dotBg.setStroke(dp(2), isNightMode() ? 0xFF1B1E24 : 0xFFFFFFFF);
                dot.setBackground(dotBg);
                FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                        dp(12), dp(12), android.view.Gravity.CENTER);
                nodeCol.addView(dot, dlp);
                LinearLayout.LayoutParams ncLp = new LinearLayout.LayoutParams(dp(20), rowH);
                nodeRow.addView(nodeCol, ncLp);

                // 站名胶囊：真终点黄底黑字 / 其余灰底（换乘节点与可换乘站加橙色细描边）
                TextView c = new TextView(this);
                c.setPadding(dp(10), dp(4), dp(10), dp(4));
                c.setTextSize(12.5f);
                c.setTypeface(c.getTypeface(), android.graphics.Typeface.BOLD);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(9));
                if (isFinalEnd) {
                    c.setText(st);
                    bg.setColor(0xFFF5C518);
                    c.setTextColor(0xFF1F0F00);
                } else {
                    c.setText(st);
                    bg.setColor(chipBg);
                    bg.setStroke(dp(1), (hasXf || isXferNode)
                            ? 0xFFF59E0B : (isNightMode() ? 0x33FFFFFF : 0x00000000));
                    c.setTextColor(chipFg);
                }
                c.setBackground(bg);
                nodeRow.addView(c);

                // v1.0：可换乘线路 → "可换乘"标签 + 各线路独立胶囊（带线路底色，不与站名共用一个胶囊）
                if (hasXf) {
                    TextView tag = new TextView(this);
                    tag.setText("可换乘");
                    tag.setTextSize(11.5f);
                    tag.setTypeface(tag.getTypeface(), android.graphics.Typeface.BOLD);
                    tag.setTextColor(0xFFF59E0B);
                    nodeRow.addView(tag);
                    for (String xl : xf) {
                        int xc = CityPalette.colorForCurrent(xl);
                        if (xc == 0) xc = 0xFF2563EB;
                        TextView xcv = new TextView(this);
                        xcv.setText(RouteConfig.shortLine(xl));
                        xcv.setTextSize(11f);
                        xcv.setTypeface(xcv.getTypeface(), android.graphics.Typeface.BOLD);
                        xcv.setTextColor(0xFFFFFFFF);
                        xcv.setBackground(pillBg(xc, dp(8)));
                        xcv.setPadding(dp(7), dp(2), dp(7), dp(2));
                        nodeRow.addView(xcv);
                    }
                }
                // v1.0：换乘节点 → "换乘" + 线路胶囊（对应线路底色）+ 方向
                if (isXferNode) {
                    String xl = (rc.xferLine != null && s < rc.xferLine.length)
                            ? RouteConfig.shortLine(rc.xferLine[s]) : "";
                    String xd = (rc.xferDir != null && s < rc.xferDir.length)
                            ? formatDir(rc.xferDir[s]) : "";
                    TextView tx = new TextView(this);
                    tx.setText("换乘");
                    tx.setTextSize(12f);
                    tx.setTypeface(tx.getTypeface(), android.graphics.Typeface.BOLD);
                    tx.setTextColor(0xFFF59E0B);
                    nodeRow.addView(tx);
                    int xc = CityPalette.colorForCurrent(xl);
                    if (xc == 0) xc = 0xFF2563EB;
                    TextView xcv = new TextView(this);
                    xcv.setText(xl);
                    xcv.setTextSize(11f);
                    xcv.setTypeface(xcv.getTypeface(), android.graphics.Typeface.BOLD);
                    xcv.setTextColor(0xFFFFFFFF);
                    xcv.setBackground(pillBg(xc, dp(8)));
                    xcv.setPadding(dp(7), dp(2), dp(7), dp(2));
                    nodeRow.addView(xcv);
                    if (!xd.isEmpty()) {
                        TextView txd = new TextView(this);
                        txd.setText("（" + xd + "）");
                        txd.setTextSize(12f);
                        txd.setTypeface(txd.getTypeface(), android.graphics.Typeface.BOLD);
                        txd.setTextColor(0xFFF59E0B);
                        nodeRow.addView(txd);
                    }
                }

                LinearLayout.LayoutParams rlp2 = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, rowH);
                timeline.addView(nodeRow, rlp2);
            }
            LinearLayout.LayoutParams lpFlow = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lpFlow.topMargin = dp(8);
            segCard.addView(timeline, lpFlow);

            start = end;
        }

        // v3.5.9：全程步行合并为一行（过滤 <20m 的零碎步行段），
        // 替代原先"每段卡内逐条堆叠步行"导致的 N 行看不懂问题
        int walkTotal = 0, walkSec = 0;
        for (RoutePlan.Step ws : raw.steps) {
            if (ws.type == 1 && ws.walkDistance >= 20) {
                walkTotal += ws.walkDistance;
                walkSec += ws.durationSec;
            }
        }
        if (walkTotal > 0) {
            TextView walkAll = new TextView(this);
            String wt = "🚶 步行合计 " + walkTotal + " 米";
            if (walkSec > 0) wt += " · 约 " + ((walkSec + 59) / 60) + " 分钟";
            wt += "（换乘/进出站步行）";
            walkAll.setText(wt);
            walkAll.setTextSize(12);
            walkAll.setTextColor(cThird);
            GradientDrawable wbg = new GradientDrawable();
            wbg.setColor(isNightMode() ? 0x1AFFFFFF : 0x0D000000);
            wbg.setCornerRadius(dp(10));
            walkAll.setBackground(wbg);
            walkAll.setPadding(dp(12), dp(8), dp(12), dp(8));
            LinearLayout.LayoutParams lpWalk = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lpWalk.leftMargin = dp(2);
            lpWalk.rightMargin = dp(2);
            lpWalk.topMargin = dp(12);
            body.addView(walkAll, lpWalk);
        }

        // 滚动容器（内容区限高滚动）
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(body);
        sv.setPadding(dp(6), dp(4), dp(6), dp(4));
        sv.setBackgroundColor(0x00000000);
        // v1.0：隐藏滚动条（灰色竖条贴右缘超出圆角框）；内容裁剪到圆角，滚动到顶/底部不超出左右圆角
        sv.setVerticalScrollBarEnabled(false);
        sv.setHorizontalScrollBarEnabled(false);
        sv.setClipToOutline(true);
        sv.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(16));
            }
        });

        // v1.0：底部操作按钮改为自绘（透明窗口下系统 AlertDialog 按钮与内容重叠看不清）。
        // 固定在弹窗底部，不随内容滚动。
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(dp(14), dp(8), dp(14), dp(14));
        btnRow.setGravity(android.view.Gravity.CENTER);

        TextView btnCancel = new TextView(this);
        btnCancel.setText("取消");
        btnCancel.setTextSize(14);
        btnCancel.setTypeface(btnCancel.getTypeface(), android.graphics.Typeface.BOLD);
        btnCancel.setTextColor(cPrimary);
        btnCancel.setBackground(pillBg(isNightMode() ? 0xFF2E3238 : 0xFFF2F3F5, dp(12)));
        btnCancel.setPadding(dp(18), dp(10), dp(18), dp(10));
        btnCancel.setClickable(true);
        btnCancel.setFocusable(true);
        LinearLayout.LayoutParams lpCancel = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpCancel.rightMargin = dp(12);
        lpCancel.gravity = android.view.Gravity.CENTER;
        btnRow.addView(btnCancel, lpCancel);

        TextView btnUse = new TextView(this);
        btnUse.setText("使用此方案");
        btnUse.setTextSize(14);
        btnUse.setTypeface(btnUse.getTypeface(), android.graphics.Typeface.BOLD);
        btnUse.setTextColor(0xFFFFFFFF);
        btnUse.setBackground(pillBg(getResources().getColor(R.color.accent), dp(12)));
        btnUse.setPadding(dp(18), dp(10), dp(18), dp(10));
        btnUse.setClickable(true);
        btnUse.setFocusable(true);
        LinearLayout.LayoutParams lpUse = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpUse.gravity = android.view.Gravity.CENTER;
        btnRow.addView(btnUse, lpUse);

        btnCancel.setOnClickListener(v -> {
            try { ((android.app.Dialog) btnCancel.getTag()).dismiss(); } catch (Throwable ignored) {}
        });
        btnUse.setOnClickListener(v -> {
            selectPlan(rc, idx);
            try { ((android.app.Dialog) btnUse.getTag()).dismiss(); } catch (Throwable ignored) {}
        });

        // v1.0：弹窗顶部紧贴状态栏下沿、底部至少留 20dp —— 先算好状态栏高度与目标卡片高度
        int stBar = 0;
        try {
            int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (resId > 0) stBar = getResources().getDimensionPixelSize(resId);
        } catch (Throwable ignored) {
        }
        final int dialogH = Math.max(dp(200),
                getResources().getDisplayMetrics().heightPixels - stBar - dp(24));

        // v1.0：恢复卡片样式——圆角卡片 = 标题 + 滚动内容 + 底部按钮（透明窗口）
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(roundedCardBg());
        root.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dialogH));
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(btnRow);

        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setView(root)
                .create();
        btnCancel.setTag(dialog);
        btnUse.setTag(dialog);
        dialog.show();
        // v1.0：窗口尺寸/位置必须在 show() 之后设置（show 前设置会被 AlertDialog 重置导致贴底/居中）。
        // 顶部紧贴状态栏下沿（y = 状态栏 + 2dp），底部距屏底 22dp（≥20dp）。
        try {
            android.view.Window win = dialog.getWindow();
            if (win == null) return;
            win.setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            android.view.WindowManager.LayoutParams wlp = win.getAttributes();
            wlp.height = dialogH;
            wlp.gravity = android.view.Gravity.TOP;
            wlp.y = stBar + dp(2);
            win.setAttributes(wlp);
        } catch (Throwable ignored) {
        }
    }

    /** v1.0：清空搜索（方案列表、起终点输入与搜索状态） */
    private void clearSearch() {
        etStart.setText("");
        etEnd.setText("");
        planList.clear();
        planRaw.clear();
        selectedPlan = null;
        pendingStart = false;
        tvSearchState.setText("");
        if (llPlans != null) llPlans.removeAllViews();
        cardPlans.setVisibility(View.GONE);
        cardPlan.setVisibility(View.VISIBLE);
        btnStartNav.setVisibility(View.GONE);
    }

    /** 选中方案并高亮对应卡片（v1.0：选中描边用该方案第一段线路色 + 右上角"✓ 已选择"状态框） */
    private void selectPlan(RouteConfig rc, int idx) {
        selectedPlan = rc;
        for (int k = 0; k < llPlans.getChildCount(); k++) {
            View child = llPlans.getChildAt(k);
            Object tag = child.getTag();
            int lc = (tag instanceof Integer) ? (Integer) tag : getResources().getColor(R.color.brand_blue);
            child.setBackground(makePlanBg(k == idx, lc));
            if (planSelTagId != View.NO_ID) {
                View sel = child.findViewById(planSelTagId);
                if (sel != null) sel.setVisibility(k == idx ? View.VISIBLE : View.GONE);
            }
        }
    }

    /** 站名清理：接口偶发把线路前缀带入站名（"轨道交通双龙广场站"→"双龙广场站"） */
    private static String cleanStation(String s) {
        if (s == null) return "";
        String r = s.replace("轨道交通", "").replace("地铁", "").trim();
        return r.isEmpty() ? s : r;
    }

    

    /** 方案卡片：左侧线路色条 + 标题行（线路胶囊 + 换乘） + 指标行（站数/时长/票价/方向） */
    private View makePlanCard(RouteConfig rc, int idx) {
        int[] colors = rc.planLineColors;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);

        // 左侧线路色条（第一段线路色；v1.0：左缘圆角 5dp 做半圆过渡，与卡片背景衔接更柔和）
        int barColor = (colors != null && colors.length > 0 && colors[0] >= 0)
                ? colors[0] : CityPalette.colorForCurrent(rc.line);
        if (barColor == 0) barColor = getResources().getColor(R.color.brand_blue);
        View bar = new View(this);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(barColor);
        barBg.setCornerRadii(new float[]{dp(5), dp(5), 0, 0, 0, 0, dp(5), dp(5)});
        bar.setBackground(barBg);
        card.addView(bar, new LinearLayout.LayoutParams(dp(5), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(10), dp(12), dp(10));
        content.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(content);

        // 标题行：各段线路以线路色胶囊展示，间以箭头，尾部换乘次数
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        String[] segLines = new String[1 + rc.xferLine.length];
        segLines[0] = rc.line;
        System.arraycopy(rc.xferLine, 0, segLines, 1, rc.xferLine.length);
        int showMax = 2; // 胶囊最多显示 2 条，其余折叠为 "+N"
        for (int i = 0; i < segLines.length; i++) {
            if (i == showMax && segLines.length > showMax) {
                TextView more = new TextView(this);
                more.setText(" +" + (segLines.length - showMax));
                more.setTextColor(getResources().getColor(R.color.text_secondary));
                more.setTextSize(12.5f);
                titleRow.addView(more);
                break;
            }
            if (i > 0) {
                TextView arrow = new TextView(this);
                arrow.setText(" → ");
                arrow.setTextColor(getResources().getColor(R.color.text_third));
                arrow.setTextSize(13);
                titleRow.addView(arrow);
            }
            TextView chip = new TextView(this);
            chip.setText(segLines[i]);
            chip.setTextColor(0xFFFFFFFF);
            chip.setTextSize(12.5f);
            chip.setTypeface(chip.getTypeface(), android.graphics.Typeface.BOLD);
            int c = (colors != null && i < colors.length && colors[i] >= 0)
                    ? colors[i] : CityPalette.colorForCurrent(segLines[i]);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(c);
            bg.setCornerRadius(dp(7));
            chip.setBackground(bg);
            chip.setPadding(dp(8), dp(3), dp(8), dp(3));
            titleRow.addView(chip);
        }
        TextView xf = new TextView(this);
        xf.setText("  ·  " + (rc.xferAt.length == 0 ? "直达" : "换乘" + rc.xferAt.length + "次"));
        xf.setTextColor(getResources().getColor(R.color.text_secondary));
        xf.setTextSize(12.5f);
        titleRow.addView(xf);
        content.addView(titleRow);

        TextView meta = new TextView(this);
        meta.setTextColor(getResources().getColor(R.color.text_secondary));
        meta.setTextSize(12);
        StringBuilder metaText = new StringBuilder();
        if (rc.planStations > 0) metaText.append(rc.planStations).append(" 站 · ");
        metaText.append("约 ").append(rc.sumLegs(0))
                .append(" 分钟 · 票价 ¥").append(rc.fare).append(" · ").append(rc.dir);
        if (rc.stations != null && rc.stations.length > 0) {
            metaText.insert(0, rc.stations[0] + " → "
                    + rc.stations[rc.stations.length - 1] + "  ·  ");
        }
        meta.setText(metaText.toString());
        meta.setSingleLine(true);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        content.addView(meta, lp);

        // v1.0：外层 FrameLayout 承载背景 + 右上角"✓ 已选择"状态框（选中时显示）
        FrameLayout wrap = new FrameLayout(this);
        wrap.setBackground(makePlanBg(false, 0));
        wrap.setTag(barColor);
        wrap.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView selTag = new TextView(this);
        selTag.setText("✓ 已选择");
        selTag.setTextSize(10.5f);
        selTag.setTypeface(selTag.getTypeface(), android.graphics.Typeface.BOLD);
        selTag.setTextColor(0xFFFFFFFF);
        selTag.setBackground(pillBg(barColor, dp(9)));
        selTag.setPadding(dp(8), dp(3), dp(8), dp(3));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.TOP | android.view.Gravity.RIGHT);
        slp.topMargin = dp(8);
        slp.rightMargin = dp(8);
        selTag.setVisibility(View.GONE);
        planSelTagId = android.view.View.generateViewId();
        selTag.setId(planSelTagId);
        wrap.addView(selTag, slp);
        return wrap;
    }

    private GradientDrawable makePlanBg(boolean selected, int lineColor) {
        int lc = (lineColor == 0) ? getResources().getColor(R.color.brand_blue) : lineColor;
        GradientDrawable g = new GradientDrawable();
        if (selected) {
            // v1.0：选中时背景用线路色淡染（约12%透明度），与左侧竖条/选中描边/状态框同色系衔接自然
            g.setColor((lc & 0x00FFFFFF) | 0x1F000000);
            g.setStroke(dp(2), lc);
        } else {
            g.setColor(getResources().getColor(R.color.bg));
        }
        // v1.0：左侧与线路竖条贴合（左两角直角），只圆右侧两角
        float r = dp(12);
        g.setCornerRadii(new float[]{0, 0, r, r, r, r, 0, 0});
        return g;
    }

    // ── 开始导航 ──────────────────────────────────────────────────────────

    private void startNavigation() {
        if (selectedPlan == null) {
            Toast.makeText(this, "请先选择一个方案", Toast.LENGTH_SHORT).show();
            return;
        }
        // 定位权限未授予则先请求，授权后自动继续
        if (!LocationEngine.hasPermission(this)) {
            pendingStart = true;
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOCATION);
            return;
        }
        checkStartAndNavigate();
    }

    /**
     * v3.5.8：开始导航前校验当前位置在起点站附近；
     * 偏离则提示"当前位置偏离路线方案，无法开始导航"。
     * 定位坐标 WGS84 → 当前数据源坐标系，与起点站坐标（同系缓存）比较。
     */
    private void checkStartAndNavigate() {
        final RouteConfig rc = selectedPlan;
        new Thread(() -> {
            try {
                android.location.Location l = LocationEngine.getOnce(getApplicationContext(), 8000);
                if (l == null) {
                    runOnUiThread(() -> Toast.makeText(this,
                            "未获取到位置信息，请确认系统定位已开启后重试", Toast.LENGTH_LONG).show());
                    return;
                }
                final String startName = (rc.stations != null && rc.stations.length > 0)
                        ? rc.stations[0] : etStart.getText().toString().trim();
                // 起点站坐标：方案查询时已缓存，通常零配额
                double[] coord = ApiClient.searchStation(this, startName);
                if (coord == null) {
                    runOnUiThread(() -> Toast.makeText(this,
                            "无法定位起点站：" + startName, Toast.LENGTH_SHORT).show());
                    return;
                }
                double[] here = ApiClient.toSourceCoord(this, l.getLongitude(), l.getLatitude());
                double dist = ApiClient.distanceM(here[0], here[1], coord[0], coord[1]);
                if (dist > 5000) {
                    // v498：>5km 远超任何合理 GPS 误差，判定为站名坐标解析异常（非用户偏离），
                    // 不阻断导航，避免"实际<1km 却报 6 万米无法开始"
                    AppLog.w("起点距离异常 " + (int) dist + "m（疑似坐标解析错误），跳过校验直接导航");
                    runOnUiThread(MainActivity.this::doStartNavigation);
                    return;
                }
                if (dist > 1200) {
                    // v1054: 不再硬拒绝。用户常因坐过一站/起点站选偏(如童家院子vs金童路,约2km)被挡,
                    // 实际仍在同一条轨迹线上,StationTracker投影会自动从当前站推进。
                    // 改为二次确认:提示距离,用户可选择仍开始。
                    final double dd = dist;
                    runOnUiThread(() -> new android.app.AlertDialog.Builder(this)
                            .setTitle("开始导航")
                            .setMessage("当前距起点站约 " + (int) dd + " 米,可能不在起点站。\n"
                                    + "若你已在这条线路的地铁站内,仍可开始,系统会自动识别当前位置。")
                            .setPositiveButton("仍要开始", (d, w) -> doStartNavigation())
                            .setNegativeButton("取消", null)
                            .show());
                    return;
                }
                runOnUiThread(MainActivity.this::doStartNavigation);
            } catch (Throwable t) {
                AppLog.e("checkStartAndNavigate: " + t);
                runOnUiThread(() -> Toast.makeText(this,
                        "起点校验失败：" + (t.getMessage() == null ? t.toString() : t.getMessage()),
                        Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    /**
     * v471：主页进入时自动定位最近地铁站填入起点（起点框为空且已授权定位时）。
     * 周边检索地铁站（单次配额），成功后填入起点，减少手动输入一步。
     */
    private void autoFillStart() {
        try {
            if (etStart == null || !etStart.getText().toString().trim().isEmpty()) return;
            if (!LocationEngine.hasPermission(this)) return;
            new Thread(() -> {
                try {
                    android.location.Location l = LocationEngine.getOnce(getApplicationContext(), 5000);
                    if (l == null) return;
                    final String nm = ApiClient.nearMetroStation(
                            getApplicationContext(), l.getLatitude(), l.getLongitude());
                    if (nm == null || nm.isEmpty()) return;
                    runOnUiThread(() -> {
                        try {
                            if (etStart != null
                                    && etStart.getText().toString().trim().isEmpty()) {
                                etStart.setText(nm);
                                AppLog.i("autoFillStart: 已填入起点 " + nm);
                            }
                        } catch (Throwable ignored) {
                        }
                    });
                } catch (Throwable t) {
                    AppLog.w("autoFillStart: " + t);
                }
            }).start();
        } catch (Throwable t) {
            AppLog.w("autoFillStart: " + t);
        }
    }

    private void doStartNavigation() {
        cardPlan.setVisibility(View.GONE);
        cardPlans.setVisibility(View.GONE);
        cardTrip.setVisibility(View.VISIBLE);
        TripManager.get().start(this, selectedPlan);
        tvTripLine.setText("正在定位到站 · 即将开始导航");
        refreshTripUi(); // v524：开始导航后立即刷新行程卡片信息
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION && pendingStart) {
            pendingStart = false;
            doStartNavigation();
        }
    }

    // ── 行程 UI ──────────────────────────────────────────────────────────

    private void refreshTripUi() {
        // v1.5.0：Root 模式不显示免 Root 的自驱动行程/查询页面，交给 applyModeUi 统一接管
        if (AppPrefs.isRootMode(this)) {
            if (cardTrip != null) cardTrip.setVisibility(View.GONE);
            if (cardPlan != null) cardPlan.setVisibility(View.GONE);
            if (cardPlans != null) cardPlans.setVisibility(View.GONE);
            return;
        }
        NavState s = TripManager.get().currentState();
        RouteConfig rc = TripManager.get().currentRoute();
        if (s != null && s.active && !s.ended) {
            cardTrip.setVisibility(View.VISIBLE);
            cardPlan.setVisibility(View.GONE);
            cardPlans.setVisibility(View.GONE);
            // v1.0：线路名 → 线路色胶囊；副标题 → 起点 → 终点（站数由进度条右侧显示）
            String lineName = (s.lineName == null || s.lineName.isEmpty())
                    ? "公交地铁" : s.lineName;
            tvTripLine.setText(lineName);
            try {
                GradientDrawable gd = new GradientDrawable();
                int lc = CityPalette.colorForCurrent(lineName);
                gd.setColor((lc == 0) ? getResources().getColor(R.color.accent) : lc);
                gd.setCornerRadius(dp(9));
                tvTripLine.setBackground(gd);
                tvTripLine.setTextColor(Color.WHITE);
            } catch (Throwable ignored) {}
            String start = (rc != null && rc.stations != null && rc.stations.length > 0)
                    ? rc.stations[0] : s.curStation;
            tvTripSub.setText(start + " → " + s.endName);
            // v1.0：只有起始站/终点站加前缀，中间站不显示"第几站"
            String curTag = "";
            if (s.curIndex <= 0) curTag = "上车站";
            else if (s.totalStations > 1 && s.curIndex >= s.totalStations - 1) curTag = "终点站";
            tvTripCur.setText(curTag.isEmpty() ? s.curStation : curTag + " · " + s.curStation);
            // v1.0：地铁站牌样式——轨道渐变线、站点圆点、当前站胶囊、信息卡顶条统一为线路色
            try {
                int railColor = CityPalette.colorForCurrent(lineName);
                if (railColor == 0) railColor = getResources().getColor(R.color.brand_blue);
                int c = railColor | 0xFF000000;
                int cTrans = c & 0x00FFFFFF;
                View rl = findViewById(R.id.tripCurRailLineL);
                if (rl != null) {
                    GradientDrawable gdl = new GradientDrawable(
                            GradientDrawable.Orientation.LEFT_RIGHT,
                            new int[]{cTrans, c});
                    gdl.setCornerRadius(dp(2));
                    rl.setBackground(gdl);
                }
                View rr = findViewById(R.id.tripCurRailLineR);
                if (rr != null) {
                    GradientDrawable gdr = new GradientDrawable(
                            GradientDrawable.Orientation.LEFT_RIGHT,
                            new int[]{c, cTrans});
                    gdr.setCornerRadius(dp(2));
                    rr.setBackground(gdr);
                }
                int[] dots = {R.id.tripCurRailDotL1, R.id.tripCurRailDotL2,
                        R.id.tripCurRailDotR1, R.id.tripCurRailDotR2};
                for (int did : dots) {
                    View dv = findViewById(did);
                    if (dv != null) {
                        GradientDrawable dg = new GradientDrawable();
                        dg.setShape(GradientDrawable.OVAL);
                        dg.setColor(c);
                        dv.setBackground(dg);
                    }
                }
                GradientDrawable curBg = new GradientDrawable();
                curBg.setColor(c);
                curBg.setCornerRadius(dp(20));
                tvTripCur.setBackground(curBg);
                int[] bars = {R.id.tripBarNext, R.id.tripBarRemain,
                        R.id.tripBarEta, R.id.tripBarFare};
                for (int bid : bars) {
                    View bv = findViewById(bid);
                    if (bv != null) {
                        GradientDrawable bg = new GradientDrawable();
                        bg.setColor(c);
                        bg.setCornerRadius(dp(2));
                        bv.setBackground(bg);
                    }
                }
            } catch (Throwable ignored) {}
            tvTripNext.setText(s.upcoming != null && s.upcoming.length > 0
                    ? s.upcoming[0] : "—");
            tvTripRemain.setText(s.remainStations + " 站");
            tvTripEta.setText(TextUtils.isEmpty(s.eta) ? "—" : s.eta);
            tvTripFare.setText(s.fare > 0 ? "¥" + s.fare : "—");
            // 行程进度条 + 站数进度（v3.5.6，v3.5.7 平滑推进动画；v1.0 红色圆角胶囊+地图定位标）
            try {
                ProgressBar pb = findViewById(R.id.tripProgress);
                View dot = findViewById(R.id.tripCurDot);
                if (pb != null && s.totalStations > 1) {
                    int cur = Math.max(0, Math.min(s.curIndex, s.totalStations - 1));
                    pb.setMax(s.totalStations - 1);
                    if (pb.getProgress() != cur) {
                        android.animation.ValueAnimator va =
                                android.animation.ValueAnimator.ofInt(pb.getProgress(), cur);
                        va.setDuration(600);
                        va.addUpdateListener(a -> {
                            int p = (Integer) a.getAnimatedValue();
                            pb.setProgress(p);
                            moveTripDot(pb, dot);
                        });
                        va.start();
                    } else {
                        pb.setProgress(cur);
                        moveTripDot(pb, dot);
                    }
                }
            } catch (Throwable ignored) {}        } else {
            cardTrip.setVisibility(View.GONE);
            cardPlan.setVisibility(View.VISIBLE);
            cardPlans.setVisibility(View.GONE);
        }
    }

    /**
     * v1.5.0：Root / 免 Root 运行模式页面互斥。
     * Root 模式——隐藏查询、站牌方案、历史、开始导航，只留「地图联动」卡片；
     * 免 Root 模式——隐藏联动卡片，恢复自驱动首页。
     */
    private void applyModeUi() {
        boolean root = AppPrefs.isRootMode(this);
        int selfVis = root ? View.GONE : View.VISIBLE;
        View v;
        v = findViewById(R.id.cardPlan);   if (v != null) v.setVisibility(selfVis);
        v = findViewById(R.id.cardPlans);  if (v != null) v.setVisibility(selfVis);
        v = findViewById(R.id.cardHistory);if (v != null) v.setVisibility(selfVis);
        v = findViewById(R.id.btnStartNav);if (v != null) v.setVisibility(selfVis);
        if (cardLinked != null) {
            cardLinked.setVisibility(root ? View.VISIBLE : View.GONE);
        }
        if (cardWatch != null) {
            cardWatch.setVisibility(root ? View.VISIBLE : View.GONE);
        }
        if (cardWatchInterval != null) {
            cardWatchInterval.setVisibility(root ? View.VISIBLE : View.GONE);
        }
        updateWatchIntervalUi();
        // v1.6.27：双同步开关卡片仅 Root 显示；回显偏好时屏蔽监听避免误清快照
        if (cardSyncSwitches != null) {
            cardSyncSwitches.setVisibility(root ? View.VISIBLE : View.GONE);
        }
        bindingSyncSwitches = true;
        if (swMainMemSync != null) {
            swMainMemSync.setEnabled(root);
            swMainMemSync.setChecked(root && AppPrefs.memorySyncEnabled(this));
        }
        if (swMainTrainSync != null) {
            swMainTrainSync.setEnabled(root);
            swMainTrainSync.setChecked(root && AppPrefs.trainSyncEnabled(this));
        }
        if (swMainMemFocus != null) {
            swMainMemFocus.setEnabled(root);
            swMainMemFocus.setChecked(root && AppPrefs.memoryFocusEnabled(this));
        }
        bindingSyncSwitches = false;
        refreshSyncSwitchHints();
        if (btnSourceChip != null) applySourceBadge(btnSourceChip);
        if (root) {
            refreshLinkedUi();
            refreshWatchUi();
            refreshRootTripUi();
        } else {
            refreshTripUi();
        }
    }

    /** v1.7.11：同步/查询间隔卡片回显 */
    private void updateWatchIntervalUi() {
        if (tvWatchInterval != null) {
            tvWatchInterval.setText(AppPrefs.watchSyncSec(this) + "秒");
        }
    }

    /** v1.7.12：自定义圆角弹窗选择手机同步手表 / 手表查询手机的间隔（1~5 秒） */
    private void showWatchIntervalMenu() {
        try {
            final Dialog dlg = new Dialog(this);
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dlg.setContentView(R.layout.dialog_sync_interval);
            Window w = dlg.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            }
            final int cur = AppPrefs.watchSyncSec(this);
            int[] ids = {R.id.btnSec1, R.id.btnSec2, R.id.btnSec3, R.id.btnSec4, R.id.btnSec5};
            for (int i = 0; i < ids.length; i++) {
                final int sec = i + 1;
                TextView tv = dlg.findViewById(ids[i]);
                if (tv == null) continue;
                tv.setSelected(sec == cur);
                tv.setOnClickListener(v -> {
                    AppPrefs.setWatchSyncSec(this, sec);
                    updateWatchIntervalUi();
                    WatchBridge.onSyncIntervalChanged();
                    Toast.makeText(this, "已设置为每 " + sec + " 秒同步/查询一次",
                            Toast.LENGTH_SHORT).show();
                    dlg.dismiss();
                });
            }
            dlg.show();
            if (w != null) {
                int width = Math.min(dp(330),
                        (int) (getResources().getDisplayMetrics().widthPixels * 0.88f));
                w.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
                w.setDimAmount(0.35f);
            }
        } catch (Throwable t) {
            AppLog.e("同步间隔弹窗: " + t);
        }
    }

    /** v1.6.27：双同步开关副标题随开关状态刷新 */
    private void refreshSyncSwitchHints() {
        boolean root = AppPrefs.isRootMode(this);
        if (tvMainMemHint != null) {
            tvMainMemHint.setText(root && AppPrefs.memorySyncEnabled(this)
                    ? "取件码、取餐码、排队码同步到手表"
                    : "已关闭：手表码号页将清空");
        }
        if (tvMainTrainHint != null) {
            tvMainTrainHint.setText(root && AppPrefs.trainSyncEnabled(this)
                    ? "智能助理高铁行程同步到手表首页与行程页"
                    : "已关闭：手表高铁卡将撤下");
        }
        if (tvMainMemFocusHint != null) {
            // v1.6.48：去掉「可能」（实测就是会重复），并补一句 HyperCeiler 的前置条件。
            tvMainMemFocusHint.setText("开启后APP将会发一条上岛焦点通知并且表端也会以焦点通知的样式显示信息，"
                    + "该通知会与超级小爱的码号通知重复，如果介意不建议开启。"
                    + "需要在HyperCeiler里面开启允许所有应用发送焦点通知到手表/手环");
        }
    }

    /** v1.5.0：Root 模式联动状态文案（当前地图来源 / 是否已收到行程）
     *  v1.6.0：地图名一律跟随「当前数据源设置」，而不是上一次行程记录的来源，
     *          这样在设置页切换高德/百度后主页文案会同步变化。 */
    private void refreshLinkedUi() {
        boolean amap = AppPrefs.isAmap(this);
        String pkg = amap ? TripOrigin.PKG_AMAP : TripOrigin.PKG_BAIDU;
        String label = TripOrigin.label(pkg);
        NavState ns = IslandSender.current;
        boolean running = ns != null && ns.active && !ns.ended;
        if (tvLinkedBadge != null) {
            tvLinkedBadge.setText(running ? "行程中" : "等待行程");
            tvLinkedBadge.setTextColor(running
                    ? getColor(R.color.brand_blue) : getColor(R.color.text_third));
        }
        if (tvLinkedState != null) tvLinkedState.setText("当前联动：" + label);
        if (btnOpenLinkedMap != null) btnOpenLinkedMap.setText("打开" + label);
        if (tvLinkedHint != null) {
            tvLinkedHint.setText(running
                    ? "已收到行程数据，正在同步超级岛与手表"
                    : "在地图 App 发起公交 / 地铁导航即可上岛");
        }
    }

    /** v1.6.7：手表/手环卡片统一走 WatchCardBinder（与设置页同口径） */
    private void refreshWatchUi() {
        WatchCardBinder.apply(this);
    }

    /** v1.6.4：Root 主页行程卡片，布局/文案/轨道与桌面小组件同口径 */
    private void refreshRootTripUi() {
        if (cardTripRoot == null) return;
        NavState s = IslandSender.current;
        RouteConfig route = IslandSender.currentRoute;
        boolean running = s != null && s.active && !s.ended;
        if (!running) {
            cardTripRoot.setVisibility(View.GONE);
            stopLandmarkAnim();
            return;
        }
        cardTripRoot.setVisibility(View.VISIBLE);
        int wDp = 300;
        try {
            if (islandTrack != null && islandTrack.getWidth() > 0) {
                wDp = Math.max(280, Math.round(islandTrack.getWidth()
                        / Math.max(1f, getResources().getDisplayMetrics().density)));
            }
        } catch (Throwable ignored) {}
        FocusParamBuilder.WidgetCardContent w =
                FocusParamBuilder.widgetCardContent(this, s, route, wDp);
        if (islandTitle != null) islandTitle.setText(w.title);
        if (islandSub != null) islandSub.setText(w.sub);
        if (islandEta != null) islandEta.setText(w.eta);
        if (islandTrack != null && w.track != null) islandTrack.setImageBitmap(w.track);
        if (islandTrainIcon != null) {
            // v1.6.11：步行态用蓝色步行小人图标，其余按公交/地铁
            if (w.walking) {
                islandTrainIcon.setImageBitmap(FocusParamBuilder.walkerBmp());
            } else {
                islandTrainIcon.setImageResource(w.isBus
                        ? R.drawable.widget_bus_icon : R.drawable.widget_train_icon);
            }
        }
        wireQrButtons();
        applyLandmarkAnim(s);
    }

    /** v1.7.27：主页行程卡地标——用户要求「只显示静态地标图，不要动图」，
     *  因此这里直接给 LandmarkLayer 一张带 alpha 的静态整帧 PNG（landmark_full_*），
     *  不再走 AnimatedImageDrawable，也不占 CPU 逐帧重绘。 */
    private void applyLandmarkAnim(NavState s) {
        if (islandLandmark == null || islandTripCard == null || s == null) return;
        // v1.7.30：主页卡也走内置地标库（静态图）；公交未命中地标时整块不显示
        LandmarkLib.Lm lm = LandmarkLib.pickFor(s);
        if (lm == null) {
            landmarkKey = "";
            islandLandmark.setVisibility(View.GONE);
            try {
                View deco = islandTripCard.findViewById(R.id.islandLandmarkDeco);
                if (deco != null) deco.setVisibility(View.GONE);
            } catch (Throwable ignored) {}
            return;
        }
        String key = lm.slug + "|" + s.lineName + "|" + s.curStation + "|" + s.endName;
        if (key.equals(landmarkKey) && islandLandmark.getVisibility() == View.VISIBLE) return;
        landmarkKey = key;
        try {
            // 隐藏布局里那份（小组件共用的 ImageView），改用自绘层显示静态地标
            View deco = islandTripCard.findViewById(R.id.islandLandmarkDeco);
            if (deco != null) deco.setVisibility(View.INVISIBLE);
            islandLandmark.setLandmarkDrawable(getDrawable(lm.resStatic));
            islandLandmark.setVisibility(View.VISIBLE);
        } catch (Throwable t) {
            AppLog.e("地标静态图: " + t);
            View deco = islandTripCard.findViewById(R.id.islandLandmarkDeco);
            if (deco != null) deco.setVisibility(View.VISIBLE);
            islandLandmark.setVisibility(View.GONE);
            landmarkKey = "";
        }
    }

    /** v1.7.27：主页行程卡专用紫色玻璃卡底（恢复 v1.7.14 及以前的紫色）；
     *  include 进来的 layout_widget 自带炭黑卡底，这里把它清掉让下面的紫色露出来。 */
    private void applyHomeCardBg() {
        try {
            if (islandTripCard != null) islandTripCard.setBackground(null);
            if (cardTripRoot != null) {
                cardTripRoot.setBackgroundResource(R.drawable.widget_glass_bg_purple);
            }
        } catch (Throwable t) {
            AppLog.e("主页卡底: " + t);
        }
    }

    /** v1.7.17：行程结束后停止动画、恢复静态角标，下次行程重新播放 */
    private void stopLandmarkAnim() {
        if (islandLandmark != null) {
            islandLandmark.stopAnim();
            islandLandmark.setVisibility(View.GONE);
        }        if (islandTripCard != null) {
            try {
                View deco = islandTripCard.findViewById(R.id.islandLandmarkDeco);
                if (deco != null) deco.setVisibility(View.VISIBLE);
            } catch (Throwable ignored) {}
        }
        landmarkKey = "";
    }

    /** v1.6.4/v1.7.11：主页行程卡乘车码与智能卡按钮（与小组件同一套显隐偏好/意图） */
    private void wireQrButtons() {
        boolean showAli = AppPrefs.showAlipayQr(this);
        boolean showWx = AppPrefs.showWechatQr(this);
        boolean showSmart = AppPrefs.showSmartCardButton(this);
        if (islandQrAlipay != null) {
            islandQrAlipay.setVisibility(showAli ? View.VISIBLE : View.GONE);
            islandQrAlipay.setImageResource(R.drawable.qr_alipay_icon);
            islandQrAlipay.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            android.net.Uri.parse("alipays://platformapi/startapp?appId=200011235")));
                } catch (Throwable t) {
                    AppLog.e("支付宝乘车码: " + t);
                }
            });
        }
        if (islandQrWechat != null) {
            islandQrWechat.setVisibility(showWx ? View.VISIBLE : View.GONE);
            islandQrWechat.setImageResource(R.drawable.qr_wechat_icon);
            islandQrWechat.setOnClickListener(v -> {
                try {
                    startActivity(FocusParamBuilder.wechatRideCodeIntent(this));
                } catch (Throwable t) {
                    AppLog.e("微信乘车码: " + t);
                }
            });
        }
        if (islandQrSmartCard != null) {
            islandQrSmartCard.setVisibility(showSmart ? View.VISIBLE : View.GONE);
            islandQrSmartCard.setImageResource(R.drawable.qr_smartcard_icon);
            islandQrSmartCard.setOnClickListener(v -> SmartCardLauncher.requestOpen(this));
        }
    }

    /** v1.6.7：设备名 → 渲染图资源统一由 WatchCardBinder.matchWatchImage 提供 */

    /** v1.5.0：从主页直接拉起地图 App，方便发起行程
     *  v1.6.0：跟随当前数据源设置（切换后立刻打开新地图），不再用旧行程来源 */
    private void openLinkedMap() {
        String pkg = AppPrefs.isAmap(this) ? TripOrigin.PKG_AMAP : TripOrigin.PKG_BAIDU;
        if (pkg == null) return;
        if (!TripOrigin.openMapApp(this, pkg)) {
            Toast.makeText(this, "未检测到" + TripOrigin.label(pkg) + "，请先安装",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** v1.0：进度条地图定位标跟随进度移动（图标中心对准进度位置，需在控件已布局后调用） */
    private void moveTripDot(ProgressBar pb, View dot) {
        if (pb == null || dot == null) return;
        pb.post(() -> {
            try {
                int w = pb.getWidth();
                int total = pb.getMax();
                if (w > 0 && total > 0) {
                    float f = pb.getProgress() / (float) total;
                    if (f < 0f) f = 0f;
                    if (f > 1f) f = 1f;
                    // 图标中心对准进度位置，并限制在进度条范围两端内
                    int left = (int) (f * w - dot.getWidth() / 2f);
                    if (left < 0) left = 0;
                    if (left > w - dot.getWidth()) left = w - dot.getWidth();
                    RelativeLayout.LayoutParams lp =
                            (RelativeLayout.LayoutParams) dot.getLayoutParams();
                    lp.leftMargin = left;
                    dot.setLayoutParams(lp);
                    dot.setVisibility(View.VISIBLE);
                } else {
                    dot.setVisibility(View.GONE);
                }
            } catch (Throwable ignored) {
            }
        });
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

    /** 清理旧版独立「行程详情」卡片残留（渠道/通知/服务） */
    private void cleanupLegacyCenterCard() {
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            try {
                if (nm.getNotificationChannel("transit_center") != null) {
                    nm.deleteNotificationChannel("transit_center");
                }
            } catch (Throwable ignored) {}
            nm.cancel(0x54724);
        } catch (Throwable ignored) {}
        try {
            stopService(new Intent().setClassName(getPackageName(),
                    "com.xiaomi.transitisland.TransitCenterService"));
        } catch (Throwable ignored) {}
    }

    /** v1.6.5：底部悬浮导航栏接线（点击切换 + 横向 fling 手势切换） */
    private void setupBottomNav() {
        View home = findViewById(R.id.navHome);
        View settings = findViewById(R.id.navSettings);
        View about = findViewById(R.id.navAbout);
        if (settings != null) settings.setOnClickListener(v -> openSettings());
        if (about != null) about.setOnClickListener(v -> openAbout());
        if (home != null) home.setOnClickListener(v -> { /* 当前即主页，不重复跳转 */ });
        styleNav(0);

        navGesture = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                // 左滑 → 进入设置；右滑在主页不做处理
                if (Math.abs(dx) > dp(60) && Math.abs(dx) > Math.abs(dy) * 1.5f
                        && Math.abs(vx) > 600f && dx < 0) {
                    openSettings();
                    return true;
                }
                return false;
            }
        });
    }

    /** v1.6.6：在分发链上观察全部触摸事件（ScrollView/按钮消费事件后也能收到完整手势流），
     *  修复上一版 setOnTouchListener 收不到后续事件导致左右滑动切换失效的问题 */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        try {
            if (navGesture != null) navGesture.onTouchEvent(ev);
        } catch (Throwable ignored) {}
        return super.dispatchTouchEvent(ev);
    }

    private void openSettings() {
        try {
            sSlideDir = 1;
            startActivity(new Intent(this, SettingsActivity.class));
            // 窗口不做整体转场（导航栏/背景固定不动），由设置页内容区自行滑入
            overridePendingTransition(0, 0);
        } catch (Throwable t) {
            AppLog.e("openSettings: " + t);
        }
    }

    /** v1.7.1：底部导航「关于」→ 独立关于页（内容区从右侧滑入） */
    private void openAbout() {
        try {
            sSlideDir = 1;
            startActivity(new Intent(this, AboutActivity.class));
            overridePendingTransition(0, 0);
        } catch (Throwable t) {
            AppLog.e("openAbout: " + t);
        }
    }

    /** v1.6.8：内容区入场动画（导航栏固定不参与）；dir=1 从右侧进入，-1 从左侧进入。
     *  改为小位移 + 淡入 + 轻微缩放，缓动用 PathInterpolator(0.2,0,0,1)，比整屏横移更柔和流畅 */
    static void slideContent(final View v, final int dir) {
        if (v == null) return;
        v.post(() -> {
            float w = v.getWidth();
            v.setTranslationX(dir * w * 0.16f);
            v.setAlpha(0f);
            v.setScaleX(0.985f);
            v.setScaleY(0.985f);
            v.animate()
                    .translationX(0f)
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(340)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
        });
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

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}

