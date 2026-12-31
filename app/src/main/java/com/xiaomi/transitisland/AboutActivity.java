package com.xiaomi.transitisland;

import android.app.Activity;
import android.app.Dialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.xiaomi.transitisland.watch.WatchBridge;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * v1.7.2：独立「关于」页。
 *
 * 顶部主视觉随滚动塌陷；下方为开发者、更新、反馈、简介与开源链接卡片。
 * 更新日志优先读取 GitHub 仓库中的 CHANGELOG.md；远程缺少当前版本时使用随包 assets 兜底。
 */
public class AboutActivity extends Activity {

    private static final String QQ_GROUP = "1063055807";
    private static final String GITHUB_OWNER = "HOSHINO-LUYI";
    private static final String GITHUB_REPO = "HyperTransitIsland";
    private static final String REPO_URL =
            "https://github.com/" + GITHUB_OWNER + "/" + GITHUB_REPO;
    private static final String PROFILE_URL = "https://github.com/" + GITHUB_OWNER;
    private static final String LATEST_RELEASE_URL =
            "https://api.github.com/repos/" + GITHUB_OWNER + "/" + GITHUB_REPO
                    + "/releases/latest";
    private static final String WEAR_GITHUB_REPO = "WatchTransit";
    private static final String WEAR_RELEASES_URL =
            "https://api.github.com/repos/" + GITHUB_OWNER + "/" + WEAR_GITHUB_REPO
                    + "/releases?per_page=30";
    private static final int WEAR_TYPE_NONE = 0;
    private static final int WEAR_TYPE_STANDARD_BAND = 1;
    private static final int WEAR_TYPE_SQUARE_ROUND = 2;
    private static final String COOLAPK_URL = "https://www.coolapk.com/u/22313034";
    private static final String[] CHANGELOG_URLS = new String[]{
            "https://cdn.jsdelivr.net/gh/" + GITHUB_OWNER + "/" + GITHUB_REPO
                    + "@main/CHANGELOG.md",
            "https://fastly.jsdelivr.net/gh/" + GITHUB_OWNER + "/" + GITHUB_REPO
                    + "@main/CHANGELOG.md",
            "https://raw.githubusercontent.com/" + GITHUB_OWNER + "/" + GITHUB_REPO
                    + "/main/CHANGELOG.md",
            "https://api.github.com/repos/" + GITHUB_OWNER + "/" + GITHUB_REPO
                    + "/contents/CHANGELOG.md?ref=main"
    };

    /** 仅展示项目名与地址；包含手机端、手表端和官方文档。 */
    private static final String[][] CREDITS = new String[][]{
            {"LSPosed", "https://github.com/LSPosed/LSPosed"},
            {"libxposed API", "https://github.com/libxposed/api"},
            {"HyperMusicCover", "https://github.com/zyl6932/HyperMusicCover"},
            {"HyperIsland-ToolKit", "https://github.com/D4vidDf/HyperIsland-ToolKit"},
            {"票灵阁", "Vela 快应用、互联互通、导航帧与手表适配参考（一個小果冻 / 九磅九万便士）"},
            {"Google Material Symbols", "https://github.com/google/material-design-icons"},
            {"小米超级岛开发指南",
                    "https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2140"},
            {"小米焦点通知接入指南",
                    "https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2131"},
            {"小米 Vela 快应用文档", "https://iot.mi.com/vela/quickapp/zh/"}
    };

    private GestureDetector navGesture;
    private float heroHeight = 1f;

    private long apkDownloadId = -1L;
    private Uri pendingApkUri;
    private boolean awaitingInstallPermission;
    private BroadcastReceiver apkDownloadReceiver;
    private long wearDownloadId = -1L;
    private String wearDownloadFileName;
    private Dialog changelogDialogRef;
    private String changelogPhoneRaw;
    private String wearableChangelogRaw;
    private String wearableChangelogError;
    private boolean wearableChangelogLoaded;
    private boolean wearableChangelogLoading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStatusBarImmersive();
        setContentView(R.layout.activity_about);
        GlassFx.applyPage(this);

        if (MainActivity.sSlideDir == 1) {
            MainActivity.sSlideDir = 0;
            MainActivity.slideContent(findViewById(R.id.aboutScroll), 1);
        }

        bindHero();
        bindUpdateCard();
        bindContactCard();
        bindDeveloperCard();
        bindCreditsCard();
        setupBottomNav();
        registerApkDownloadReceiver();
        ChangelogCache.pruneOldVersions(this);
        prefetchChangelogAfterUpgrade();
    }

    @Override
    protected void onResume() {
        super.onResume();
        GlassFx.applyPage(this);
        if (awaitingInstallPermission && pendingApkUri != null && canInstallApk()) {
            awaitingInstallPermission = false;
            installPendingApk();
        }
    }

    @Override
    protected void onDestroy() {
        if (apkDownloadReceiver != null) {
            try {
                unregisterReceiver(apkDownloadReceiver);
            } catch (Throwable ignored) {
            }
            apkDownloadReceiver = null;
        }
        super.onDestroy();
    }

    // ────────────────────────── 主视觉 ──────────────────────────

    private void bindHero() {
        ImageView logo = findViewById(R.id.aboutLogo);
        if (logo != null) {
            logo.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            logo.setClipToOutline(true);
        }
        ImageView avatar = findViewById(R.id.imgDeveloperAvatar);
        if (avatar != null) {
            avatar.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
            avatar.setClipToOutline(true);
        }

        TextView ver = findViewById(R.id.aboutVerName);
        if (ver != null) {
            ver.setText("v" + versionName()
                    + " · 构建 " + BuildConfig.VERSION_CODE
                    + " · " + BuildConfig.BUILD_TIME);
            ver.setOnClickListener(v -> showChangelog());
        }
        TextView changeVer = findViewById(R.id.tvChangelogVer);
        if (changeVer != null) changeVer.setText("GitHub");

        final View hero = findViewById(R.id.aboutHero);
        final TextView name = findViewById(R.id.aboutName);
        final View logoBox = findViewById(R.id.aboutLogoBox);
        ScrollView scroll = findViewById(R.id.aboutScroll);
        if (scroll != null) {
            scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldX, oldY) -> {
                try {
                    if (heroHeight <= 1f && hero != null) heroHeight = Math.max(1, hero.getHeight());
                    float p = Math.min(1f, scrollY / heroHeight);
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
            state.setText("v" + versionName() + " · 点击检查更新");
        }
        View check = findViewById(R.id.btnCheckUpdate);
        if (check != null) {
            check.setOnClickListener(v -> checkForUpdate());
        }
        View rowLog = findViewById(R.id.rowChangelog);
        if (rowLog != null) {
            rowLog.setOnClickListener(v -> {
                try {
                    showChangelog();
                } catch (Throwable t) {
                    AppLog.e("openChangelogDialog: " + t);
                    Toast.makeText(this, "更新日志打开失败：" + t.getMessage(),
                            Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    // ────────────────────────── GitHub Release 更新 ──────────────────────────

    private static final class PhoneUpdate {
        String version;
        String notes;
        String apkUrl;
        String error;
        boolean newer;
    }

    private static final class WearUpdate {
        int category;
        String deviceName;
        String localVersion;
        String remoteVersion;
        String downloadUrl;
        String fileName;
        boolean hasUpdate;
        String error;

        String label() {
            return category == WEAR_TYPE_STANDARD_BAND ? "标准版手环" : "方屏环表";
        }
    }

    private void checkForUpdate() {
        final TextView state = findViewById(R.id.tvUpdateState);
        if (state != null) state.setText("正在检查更新…");
        Toast.makeText(this, "正在检查更新", Toast.LENGTH_SHORT).show();

        new Thread(() -> {
            PhoneUpdate phone = fetchPhoneUpdate();
            WearUpdate wear = null;
            String wearError = null;
            String deviceName = WatchBridge.watchName();
            int category = detectWearCategory(deviceName);
            if (category != WEAR_TYPE_NONE) {
                try {
                    wear = fetchWearUpdate(category, deviceName);
                    if (wear != null) wearError = wear.error;
                } catch (Throwable t) {
                    wearError = t.getMessage() == null ? t.toString() : t.getMessage();
                    AppLog.e("checkWearUpdate: " + t);
                }
            }
            final PhoneUpdate fp = phone;
            final WearUpdate fw = wear;
            final String fwearErr = wearError;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                boolean wearStarted = false;
                String wearMessage = null;
                if (fw != null && fw.hasUpdate && fw.downloadUrl != null) {
                    wearStarted = startWearableDownload(fw);
                    wearMessage = wearStarted
                            ? (fw.label() + " v" + fw.remoteVersion + " 已开始下载（请自行安装）")
                            : (fw.label() + " 安装包下载任务创建失败");
                } else if (fw != null && fw.hasUpdate) {
                    wearMessage = fw.label() + " 发现新版本，但未找到 RPK 安装包";
                } else if (fw != null && fw.error != null && !fw.error.isEmpty()) {
                    wearMessage = "穿戴设备检查失败：" + fw.error;
                } else if (fw != null && fw.remoteVersion != null && !fw.remoteVersion.isEmpty()) {
                    wearMessage = fw.label() + "已是最新版本（v" + fw.remoteVersion + "）";
                } else if (fwearErr != null && !fwearErr.isEmpty()) {
                    wearMessage = "穿戴设备检查失败：" + fwearErr;
                }

                if (fp.error != null) {
                    String s = "v" + versionName() + " · 手机端检查失败";
                    if (wearStarted) s += " · 穿戴端下载中";
                    if (state != null) state.setText(s);
                    String msg = "检查手机端更新失败：" + fp.error;
                    if (wearMessage != null) msg += "\n" + wearMessage;
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                    return;
                }
                if (fp.newer && fp.apkUrl != null) {
                    String s = "发现新版本 v" + fp.version;
                    if (wearStarted) s += " · " + fw.label() + "下载中";
                    if (state != null) state.setText(s);
                    showUpdateDialog(fp.version, fp.notes, fp.apkUrl);
                    if (wearMessage != null) Toast.makeText(this, wearMessage, Toast.LENGTH_LONG).show();
                } else if (fp.newer) {
                    if (state != null) state.setText("v" + versionName() + " · 未找到 APK 资产");
                    Toast.makeText(this, "发现 v" + fp.version + "，但 Release 中没有 APK",
                            Toast.LENGTH_LONG).show();
                    if (wearMessage != null) Toast.makeText(this, wearMessage, Toast.LENGTH_LONG).show();
                } else if (wearStarted) {
                    if (state != null) {
                        state.setText("v" + versionName() + " · " + fw.label() + " v"
                                + fw.remoteVersion + " 下载中");
                    }
                    Toast.makeText(this, "手机端已是最新版本；" + wearMessage,
                            Toast.LENGTH_LONG).show();
                } else if (wearMessage != null) {
                    if (state != null) state.setText("v" + versionName() + " · " + wearMessage);
                    Toast.makeText(this, "手机端已是最新版本；" + wearMessage,
                            Toast.LENGTH_LONG).show();
                } else {
                    if (state != null) state.setText("v" + versionName() + " · 已是最新版本");
                    Toast.makeText(this, "已是最新版本（v" + versionName() + "）",
                            Toast.LENGTH_SHORT).show();
                }
            });
        }, "hti-check-update").start();
    }

    private PhoneUpdate fetchPhoneUpdate() {
        PhoneUpdate out = new PhoneUpdate();
        try {
            String raw = httpGet(LATEST_RELEASE_URL, 12000);
            org.json.JSONObject release = new org.json.JSONObject(raw);
            String tag = release.optString("tag_name", "");
            out.version = tag.replaceFirst("^[vV]", "").trim();
            out.notes = release.optString("body", "");
            out.apkUrl = findApkAssetUrl(release.optJSONArray("assets"));
            out.newer = compareVersion(out.version, versionName()) > 0;
        } catch (Throwable t) {
            out.error = t.getMessage() == null ? t.toString() : t.getMessage();
            AppLog.e("checkForUpdate: " + t);
        }
        return out;
    }

    /**
     * 按穿戴设备名称判断应检查哪一类安装包：
     * 手环 10 / 11（非 Pro）→ 标准版手环通用包；
     * 手环 9 Pro / 10 Pro、REDMI Watch 5 / 6 → 方屏环表通用包。
     */
    static int detectWearCategory(String name) {
        if (name == null) return WEAR_TYPE_NONE;
        String n = name.toLowerCase(Locale.US)
                .replace(" ", "").replace("-", "").replace("_", "");
        boolean band10Or11 = n.contains("手环10") || n.contains("手环11")
                || n.contains("band10") || n.contains("band11");
        if (band10Or11 && !n.contains("pro")) return WEAR_TYPE_STANDARD_BAND;
        if (n.contains("手环9pro") || n.contains("band9pro") || n.contains("9pro")
                || n.contains("手环10pro") || n.contains("band10pro") || n.contains("10pro")
                || n.contains("n67cn") || n.contains("p67cn") || n.contains("p67tc")
                || n.contains("redmiwatch5") || n.contains("红米手表5") || n.contains("红米watch5")
                || n.contains("redmiwatch6") || n.contains("红米手表6") || n.contains("红米watch6")) {
            return WEAR_TYPE_SQUARE_ROUND;
        }
        return WEAR_TYPE_NONE;
    }

    private WearUpdate fetchWearUpdate(int category, String deviceName) throws Exception {
        WearUpdate out = new WearUpdate();
        out.category = category;
        out.deviceName = deviceName;
        out.localVersion = WatchBridge.watchAppVersion();
        String json = httpGet(WEAR_RELEASES_URL, 12000);
        org.json.JSONArray releases = new org.json.JSONArray(json);
        String prefix = category == WEAR_TYPE_STANDARD_BAND ? "band-" : "watch-";
        String bestVer = null;
        String bestUrl = null;
        String bestName = null;
        for (int i = 0; i < releases.length(); i++) {
            org.json.JSONObject r = releases.optJSONObject(i);
            if (r == null) continue;
            if (r.optBoolean("draft", false) || r.optBoolean("prerelease", false)) continue;
            String tag = r.optString("tag_name", "").trim();
            if (!tag.toLowerCase(Locale.US).startsWith(prefix)) continue;
            String ver = tag.substring(prefix.length()).replaceFirst("^[vV]", "").trim();
            if (ver.isEmpty()) continue;
            String url = null;
            String name = null;
            org.json.JSONArray assets = r.optJSONArray("assets");
            if (assets != null) {
                for (int j = 0; j < assets.length(); j++) {
                    org.json.JSONObject asset = assets.optJSONObject(j);
                    if (asset == null) continue;
                    String assetName = asset.optString("name", "");
                    String assetUrl = asset.optString("browser_download_url", "");
                    if (!assetUrl.isEmpty() && assetName.toLowerCase(Locale.US).endsWith(".rpk")) {
                        url = assetUrl;
                        name = assetName;
                        break;
                    }
                }
            }
            if (url == null || url.isEmpty()) continue;
            if (bestVer == null || compareVersion(ver, bestVer) > 0) {
                bestVer = ver;
                bestUrl = url;
                bestName = name;
            }
        }
        if (bestVer == null) {
            out.error = "未找到对应的穿戴设备发行版";
            return out;
        }
        out.remoteVersion = bestVer;
        out.downloadUrl = bestUrl;
        out.fileName = (bestName != null && !bestName.trim().isEmpty())
                ? bestName : ("WatchTransit-" + bestVer + ".rpk");
        String local = out.localVersion == null ? "" : out.localVersion.trim().replaceFirst("^[vV]", "");
        out.hasUpdate = local.isEmpty() || compareVersion(bestVer, local) > 0;
        return out;
    }

    private boolean startWearableDownload(WearUpdate update) {
        try {
            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (dm == null) {
                Toast.makeText(this, "系统下载服务不可用", Toast.LENGTH_LONG).show();
                return false;
            }
            String fileName = update.fileName == null ? "" : update.fileName.trim();
            if (fileName.isEmpty()) fileName = "WatchTransit-" + update.remoteVersion + ".rpk";
            fileName = fileName.replace('/', '_').replace('\\', '_');
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(update.downloadUrl));
            request.setMimeType("application/octet-stream");
            request.setTitle(update.label() + " v" + update.remoteVersion);
            request.setDescription("正在下载穿戴设备安装包（下载后请自行安装）");
            request.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(true);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
            wearDownloadId = dm.enqueue(request);
            wearDownloadFileName = fileName;
            Toast.makeText(this, "已开始下载" + update.label() + " v" + update.remoteVersion
                    + " 安装包，下载后请自行安装", Toast.LENGTH_LONG).show();
            return true;
        } catch (Throwable t) {
            AppLog.e("startWearableDownload: " + t);
            Toast.makeText(this, "创建穿戴设备下载任务失败：" + t.getMessage(),
                    Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private String httpGet(String urlString, int timeoutMs) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlString).openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "HyperTransitIsland-Android");
            int code = conn.getResponseCode();
            InputStream is = code >= 200 && code < 300
                    ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (is != null) {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(is, "UTF-8"))) {
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                }
            }
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("GitHub HTTP " + code);
            }
            return sb.toString();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String findApkAssetUrl(org.json.JSONArray assets) {
        if (assets == null) return null;
        String fallback = null;
        for (int i = 0; i < assets.length(); i++) {
            org.json.JSONObject asset = assets.optJSONObject(i);
            if (asset == null) continue;
            String name = asset.optString("name", "");
            String url = asset.optString("browser_download_url", "");
            if (url.isEmpty() || !name.toLowerCase().endsWith(".apk")) continue;
            if (name.toLowerCase().contains("transitisland")) return url;
            if (fallback == null) fallback = url;
        }
        return fallback;
    }

    private void showUpdateDialog(String remoteVersion, String notes, String apkUrl) {
        String body = notes == null || notes.trim().isEmpty()
                ? "发现新版本 v" + remoteVersion + "。\n\n点击下方按钮从 GitHub 下载并安装。"
                : notes.trim();
        // 标题已经展示版本号，正文里的 Markdown 标题整行移除，避免重复占用弹窗高度。
        body = body.replaceAll("(?m)^\\s*#{1,6}\\s*.*$", "")
                .replace("**", "")
                .replace("`", "")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();

        Dialog dialog = showDialog("发现新版本 v" + remoteVersion, body, true);
        TextView message = dialog.findViewById(R.id.dialogMessage);
        if (message != null) {
            // 更新日志可能很长：限制正文高度并在 TextView 内部滚动，保证底部按钮始终可见。
            int maxMessageHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.50f);
            message.setMaxHeight(maxMessageHeight);
            message.setVerticalScrollBarEnabled(true);
            message.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            message.setMovementMethod(new android.text.method.ScrollingMovementMethod());
        }
        TextView primary = dialog.findViewById(R.id.btnDialogPrimary);
        TextView secondary = dialog.findViewById(R.id.btnDialogSecondary);
        if (primary != null) {
            primary.setText("下载并安装");
            primary.setOnClickListener(v -> {
                dialog.dismiss();
                startApkDownload(remoteVersion, apkUrl);
            });
        }
        if (secondary != null) {
            secondary.setText("稍后");
            secondary.setOnClickListener(v -> dialog.dismiss());
        }
    }

    private int compareVersion(String remote, String current) {
        int[] a = parseVersionParts(remote);
        int[] b = parseVersionParts(current);
        int n = Math.max(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    private int[] parseVersionParts(String version) {
        if (version == null) return new int[]{0};
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+")
                .matcher(version);
        java.util.List<Integer> parts = new java.util.ArrayList<>();
        while (m.find()) {
            try {
                parts.add(Integer.parseInt(m.group()));
            } catch (NumberFormatException ignored) {
            }
        }
        if (parts.isEmpty()) return new int[]{0};
        int[] out = new int[parts.size()];
        for (int i = 0; i < out.length; i++) out[i] = parts.get(i);
        return out;
    }

    private void registerApkDownloadReceiver() {
        apkDownloadReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null
                        || !DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) {
                    return;
                }
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
                if (id == wearDownloadId) {
                    DownloadManager wdm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                    if (wdm == null) return;
                    try (Cursor cursor = wdm.query(
                            new DownloadManager.Query().setFilterById(id))) {
                        if (cursor != null && cursor.moveToFirst()) {
                            int status = cursor.getInt(cursor.getColumnIndexOrThrow(
                                    DownloadManager.COLUMN_STATUS));
                            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                                String name = wearDownloadFileName == null
                                        ? "RPK 安装包" : wearDownloadFileName;
                                Toast.makeText(AboutActivity.this,
                                        "穿戴设备安装包已下载：" + name + "，请前往下载目录自行安装",
                                        Toast.LENGTH_LONG).show();
                            } else if (status == DownloadManager.STATUS_FAILED) {
                                int reason = cursor.getInt(cursor.getColumnIndexOrThrow(
                                        DownloadManager.COLUMN_REASON));
                                Toast.makeText(AboutActivity.this,
                                        "穿戴设备安装包下载失败（" + reason + "），请稍后重试",
                                        Toast.LENGTH_LONG).show();
                            }
                        }
                    } catch (Throwable t) {
                        AppLog.e("wearDownloadComplete: " + t);
                    }
                    return;
                }
                if (id != apkDownloadId) return;

                DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                if (dm == null) return;
                DownloadManager.Query query = new DownloadManager.Query().setFilterById(id);
                try (Cursor cursor = dm.query(query)) {
                    if (cursor == null || !cursor.moveToFirst()) return;
                    int status = cursor.getInt(
                            cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                    if (status == DownloadManager.STATUS_SUCCESSFUL) {
                        pendingApkUri = dm.getUriForDownloadedFile(id);
                        if (pendingApkUri == null) {
                            int uriCol = cursor.getColumnIndex(
                                    DownloadManager.COLUMN_LOCAL_URI);
                            if (uriCol >= 0) {
                                String localUri = cursor.getString(uriCol);
                                if (localUri != null && localUri.startsWith("content://")) {
                                    pendingApkUri = Uri.parse(localUri);
                                }
                            }
                        }
                        if (pendingApkUri != null) {
                            Toast.makeText(AboutActivity.this,
                                    "下载完成，正在拉起安装器", Toast.LENGTH_SHORT).show();
                            installPendingApk();
                        } else {
                            Toast.makeText(AboutActivity.this,
                                    "下载完成，但未找到安装包 URI", Toast.LENGTH_LONG).show();
                        }
                    } else if (status == DownloadManager.STATUS_FAILED) {
                        int reason = cursor.getInt(
                                cursor.getColumnIndexOrThrow(
                                        DownloadManager.COLUMN_REASON));
                        Toast.makeText(AboutActivity.this,
                                "下载失败（" + reason + "），请稍后重试",
                                Toast.LENGTH_LONG).show();
                    }
                } catch (Throwable t) {
                    AppLog.e("apkDownloadComplete: " + t);
                }
            }
        };
        IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(apkDownloadReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(apkDownloadReceiver, filter);
        }
    }

    private void startApkDownload(String version, String url) {
        try {
            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (dm == null) {
                Toast.makeText(this, "系统下载服务不可用", Toast.LENGTH_LONG).show();
                return;
            }
            pendingApkUri = null;
            awaitingInstallPermission = false;
            String fileName = "transitisland-" + version + "-update.apk";
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            request.setMimeType("application/vnd.android.package-archive");
            request.setTitle("HyperTransitIsland v" + version);
            request.setDescription("正在下载更新包…");
            request.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(true);
            request.setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS, fileName);
            apkDownloadId = dm.enqueue(request);

            TextView state = findViewById(R.id.tvUpdateState);
            if (state != null) state.setText("v" + versionName() + " · 正在下载 v" + version);
            Toast.makeText(this, "已开始下载，可在通知栏查看进度", Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            AppLog.e("startApkDownload: " + t);
            Toast.makeText(this, "创建下载任务失败：" + t.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private boolean canInstallApk() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return true;
        return getPackageManager().canRequestPackageInstalls();
    }

    private void installPendingApk() {
        if (pendingApkUri == null) return;
        if (!canInstallApk()) {
            awaitingInstallPermission = true;
            Toast.makeText(this, "请先允许安装未知应用，返回后将继续安装",
                    Toast.LENGTH_LONG).show();
            try {
                Intent settings = new Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(settings);
            } catch (Throwable t) {
                AppLog.e("openInstallPermissionSettings: " + t);
            }
            return;
        }

        try {
            Intent install = new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(pendingApkUri,
                    "application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(install);
        } catch (Throwable t) {
            AppLog.e("installPendingApk: " + t);
            Toast.makeText(this, "无法拉起安装器：" + t.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private interface ChangelogCallback {
        void onResult(String body, String error);
    }

    private void prefetchChangelogAfterUpgrade() {
        if (ChangelogCache.hasCurrent(this)) return;
        // 仅缓存 GitHub 上匹配当前版本的日志；内置 assets 只作为断网兜底，
        // 不写入“当前版本已联网获取”标记，避免后续不再拉取 GitHub。
        fetchChangelog((body, error) -> saveCurrentChangelogIfMatched(body));
    }

    private boolean saveCurrentChangelogIfMatched(String body) {
        String currentSection = extractCurrentChangelog(body);
        if (currentSection == null) return false;
        // 只缓存当前版本段落；CDN 短暂返回旧文件时不会写入新版本缓存键。
        ChangelogCache.saveCurrent(this, currentSection);
        return true;
    }

    private void showChangelog() {
        final Dialog dialog = showDialog("更新日志", null, false);
        final TextView message = dialog.findViewById(R.id.dialogMessage);
        final LinearLayout content = dialog.findViewById(R.id.dialogLinks);
        final TextView primary = dialog.findViewById(R.id.btnDialogPrimary);
        final TextView secondary = dialog.findViewById(R.id.btnDialogSecondary);
        primary.setText("关闭");
        primary.setOnClickListener(v -> dialog.dismiss());
        secondary.setVisibility(View.GONE);

        String cached = extractCurrentChangelog(ChangelogCache.current(this));
        if (cached != null) {
            showChangelogContent(dialog, message, content, primary, secondary, cached);
            return;
        }

        final String bundled = extractCurrentChangelog(bundledChangelog());
        if (bundled != null) {
            showChangelogContent(dialog, message, content, primary, secondary, bundled);
        } else {
            showChangelogLoading(message, content, primary, secondary);
        }

        fetchChangelog((body, error) -> {
            if (isFinishing() || !dialog.isShowing()) return;
            String remoteSection = extractCurrentChangelog(body);
            if (remoteSection != null) {
                ChangelogCache.saveCurrent(this, remoteSection);
                showChangelogContent(dialog, message, content, primary, secondary,
                        remoteSection);
            } else if (bundled != null) {
                showChangelogContent(dialog, message, content, primary, secondary, bundled);
            } else if (ChangelogCache.current(this) == null) {
                showChangelogError(dialog, message, content, primary, secondary, error);
            }
        });
    }

    private void showChangelogLoading(TextView message, LinearLayout content,
                                      TextView primary, TextView secondary) {
        content.setVisibility(View.GONE);
        content.removeAllViews();
        message.setVisibility(View.VISIBLE);
        message.setText("正在获取更新日志…");
        primary.setEnabled(false);
        primary.setAlpha(0.58f);
        secondary.setVisibility(View.GONE);
    }

    private void showChangelogContent(Dialog dialog, TextView message, LinearLayout content,
                                      TextView primary, TextView secondary, String raw) {
        message.setVisibility(View.GONE);
        message.setText("");
        content.setVisibility(View.VISIBLE);
        changelogDialogRef = dialog;
        changelogPhoneRaw = raw;
        renderChangelogWithWearable(content, raw);
        primary.setEnabled(true);
        primary.setAlpha(1f);
        primary.setText("关闭");
        primary.setOnClickListener(v -> dialog.dismiss());
        secondary.setVisibility(View.GONE);
    }

    /** 手机端当前版本日志之后，再附上穿戴设备最新快捷应用发行版的更新日志。 */
    private void renderChangelogWithWearable(LinearLayout content, String phoneRaw) {
        if (wearableChangelogLoaded) {
            if (wearableChangelogRaw != null && !wearableChangelogRaw.trim().isEmpty()) {
                renderChangelog(content, phoneRaw + "\n\n" + wearableChangelogRaw);
            } else {
                renderChangelog(content, phoneRaw);
                String err = (wearableChangelogError == null || wearableChangelogError.isEmpty())
                        ? "穿戴设备更新日志暂时不可用"
                        : "穿戴设备更新日志获取失败：" + wearableChangelogError;
                content.addView(createChangelogParagraph(err));
            }
        } else {
            renderChangelog(content, phoneRaw);
            content.addView(createChangelogParagraph("正在加载穿戴设备更新日志…"));
            if (!wearableChangelogLoading) startWearableChangelogFetch();
        }
    }

    private void startWearableChangelogFetch() {
        wearableChangelogLoading = true;
        new Thread(() -> {
            String raw = null;
            String error = null;
            try {
                raw = fetchWearableChangelogSync();
            } catch (Throwable t) {
                error = t.getMessage() == null ? t.toString() : t.getMessage();
                AppLog.e("wearableChangelog: " + t);
            }
            final String fraw = raw;
            final String ferr = error;
            runOnUiThread(() -> {
                wearableChangelogLoading = false;
                wearableChangelogLoaded = true;
                wearableChangelogRaw = fraw;
                wearableChangelogError = ferr;
                if (isFinishing()) return;
                Dialog d = changelogDialogRef;
                LinearLayout content = d == null ? null : d.findViewById(R.id.dialogLinks);
                if (d != null && d.isShowing() && content != null && changelogPhoneRaw != null) {
                    renderChangelogWithWearable(content, changelogPhoneRaw);
                }
            });
        }, "about-wearable-changelog").start();
    }

    /**
     * 读取 WatchTransit 仓库的全部发行版，按分类取版本号最高的两个最新发行版：
     * band-* 标准版手环、watch-* 方屏环表，拼成可渲染的 Markdown 片段。
     */
    private String fetchWearableChangelogSync() throws Exception {
        String json = httpGet(WEAR_RELEASES_URL, 10000);
        org.json.JSONArray releases = new org.json.JSONArray(json);
        org.json.JSONObject bestBand = null;
        org.json.JSONObject bestWatch = null;
        String bandVer = null;
        String watchVer = null;
        for (int i = 0; i < releases.length(); i++) {
            org.json.JSONObject r = releases.optJSONObject(i);
            if (r == null) continue;
            if (r.optBoolean("draft", false) || r.optBoolean("prerelease", false)) continue;
            String tag = r.optString("tag_name", "").trim();
            String lower = tag.toLowerCase(Locale.US);
            if (lower.startsWith("band-")) {
                String ver = tag.substring(5).replaceFirst("^[vV]", "").trim();
                if (!ver.isEmpty() && (bandVer == null || compareVersion(ver, bandVer) > 0)) {
                    bandVer = ver;
                    bestBand = r;
                }
            } else if (lower.startsWith("watch-")) {
                String ver = tag.substring(6).replaceFirst("^[vV]", "").trim();
                if (!ver.isEmpty() && (watchVer == null || compareVersion(ver, watchVer) > 0)) {
                    watchVer = ver;
                    bestWatch = r;
                }
            }
        }
        if (bestBand == null && bestWatch == null) return null;
        StringBuilder sb = new StringBuilder();
        if (bestBand != null) {
            appendWearableReleaseSection(sb, "标准版手环", bandVer,
                    bestBand.optString("body", ""), "小米手环 10 / 11");
        }
        if (bestWatch != null) {
            appendWearableReleaseSection(sb, "方屏环表", watchVer,
                    bestWatch.optString("body", ""), "REDMI Watch 6");
        }
        return "## 穿戴设备更新日志\n" + sb;
    }

    private void appendWearableReleaseSection(StringBuilder sb, String label, String version,
                                              String body, String devices) {
        sb.append("\n\n### ").append(label).append(" v").append(version)
                .append("（").append(devices).append("）");
        String log = extractReleaseChangelog(body);
        if (log == null || log.trim().isEmpty()) {
            log = body == null ? "" : body.trim();
        }
        if (!log.isEmpty()) sb.append("\n\n").append(log.trim());
    }

    private String extractReleaseChangelog(String body) {
        if (body == null || body.trim().isEmpty()) return null;
        String normalized = body.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n");
        int start = -1;
        int level = 0;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            int lv = markdownHeadingLevel(t);
            if (lv > 0 && (t.contains("更新日志")
                    || t.toLowerCase(Locale.US).contains("changelog"))) {
                start = i;
                level = lv;
                break;
            }
        }
        if (start < 0) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = start + 1; i < lines.length; i++) {
            String t = lines[i].trim();
            int lv = markdownHeadingLevel(t);
            if (lv > 0 && lv <= level) break;
            sb.append(lines[i]).append('\n');
        }
        return sb.toString().trim();
    }

    private void showChangelogError(Dialog dialog, TextView message, LinearLayout content,
                                    TextView primary, TextView secondary, String error) {
        content.setVisibility(View.GONE);
        content.removeAllViews();
        message.setVisibility(View.VISIBLE);
        message.setText("更新日志获取失败，请检查网络后重试。\n"
                + (error == null ? "" : error));
        primary.setEnabled(true);
        primary.setAlpha(1f);
        primary.setText("重试");
        primary.setOnClickListener(v -> {
            showChangelogLoading(message, content, primary, secondary);
            final String bundled = extractCurrentChangelog(bundledChangelog());
            fetchChangelog((body, err) -> {
                if (isFinishing() || !dialog.isShowing()) return;
                String remoteSection = extractCurrentChangelog(body);
                if (remoteSection != null) {
                    ChangelogCache.saveCurrent(this, remoteSection);
                    showChangelogContent(dialog, message, content, primary, secondary,
                            remoteSection);
                } else if (bundled != null) {
                    showChangelogContent(dialog, message, content, primary, secondary, bundled);
                } else {
                    showChangelogError(dialog, message, content, primary, secondary, err);
                }
            });
        });
        secondary.setText("关闭");
        secondary.setVisibility(View.VISIBLE);
        secondary.setOnClickListener(v -> dialog.dismiss());
    }

    /**
     * 从完整 CHANGELOG 中提取当前版本段落。产品要求只展示当前版本，
     * 因此远程文件即使仍保留历史版本，也不会把旧段落渲染到弹窗或写入缓存。
     */
    private String extractCurrentChangelog(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;

        String normalized = raw.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n");
        int start = -1;
        int headingLevel = Integer.MAX_VALUE;
        java.util.regex.Pattern versionPattern = java.util.regex.Pattern.compile(
                "(?i)(?<![0-9A-Za-z.])v?"
                        + java.util.regex.Pattern.quote(versionName())
                        + "(?![0-9.])");

        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            int level = markdownHeadingLevel(trimmed);
            if (level > 0 && versionPattern.matcher(trimmed).find()) {
                start = i;
                headingLevel = level;
                break;
            }
        }
        if (start < 0) return null;

        int end = lines.length;
        for (int i = start + 1; i < lines.length; i++) {
            int level = markdownHeadingLevel(lines[i].trim());
            if (level > 0 && level <= headingLevel) {
                end = i;
                break;
            }
        }

        StringBuilder sb = new StringBuilder();
        for (int i = start; i < end; i++) {
            if (i > start) sb.append('\n');
            sb.append(lines[i]);
        }
        String section = sb.toString().trim();
        return section.isEmpty() ? null : section;
    }

    private int markdownHeadingLevel(String line) {
        if (line == null) return 0;
        int level = 0;
        while (level < line.length() && line.charAt(level) == '#') level++;
        if (level > 0 && level < line.length() && line.charAt(level) == ' ') {
            return level;
        }
        return 0;
    }

    private String bundledChangelog() {
        InputStream input = null;
        try {
            input = getAssets().open("CHANGELOG.md");
            BufferedReader reader = new BufferedReader(new InputStreamReader(input, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            reader.close();
            return sb.toString();
        } catch (Throwable t) {
            AppLog.e("bundledChangelog: " + t);
            return null;
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void fetchChangelog(final ChangelogCallback callback) {
        new Thread(() -> {
            String body = null;
            StringBuilder errors = new StringBuilder();
            for (String url : CHANGELOG_URLS) {
                HttpURLConnection c = null;
                try {
                    String requestUrl = url;
                    if (requestUrl.contains("cdn.jsdelivr.net")
                            || requestUrl.contains("fastly.jsdelivr.net")) {
                        requestUrl += (requestUrl.contains("?") ? "&" : "?")
                                + "v=" + BuildConfig.VERSION_CODE
                                + "&t=" + System.currentTimeMillis();
                    }
                    c = (HttpURLConnection) new URL(requestUrl).openConnection();
                    c.setConnectTimeout(6000);
                    c.setReadTimeout(6000);
                    c.setRequestProperty("Accept", "text/plain, application/json");
                    c.setRequestProperty("Cache-Control", "no-cache");
                    int code = c.getResponseCode();
                    if (code != 200) {
                        errors.append(url).append(" → HTTP ").append(code).append('\n');
                        continue;
                    }
                    BufferedReader r = new BufferedReader(
                            new InputStreamReader(c.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line).append('\n');
                    r.close();
                    String raw = sb.toString();
                    if (url.contains("api.github.com")) raw = decodeGitHubContents(raw);
                    if (raw != null && !raw.trim().isEmpty()) {
                        body = raw;
                        break;
                    }
                } catch (Throwable t) {
                    errors.append(url).append(" → ").append(t.getMessage()).append('\n');
                    AppLog.e("loadChangelog[" + url + "]: " + t);
                } finally {
                    if (c != null) c.disconnect();
                }
            }

            final String result = body;
            final String err = errors.toString();
            runOnUiThread(() -> {
                if (callback != null) callback.onResult(result, err);
            });
        }, "about-changelog").start();
    }

    /** GitHub Contents API 返回 base64 文件内容，解码为 Markdown 原文。 */
    private String decodeGitHubContents(String json) {
        try {
            org.json.JSONObject object = new org.json.JSONObject(json);
            String content = object.optString("content", "").replaceAll("\\s", "");
            byte[] bytes = android.util.Base64.decode(content, android.util.Base64.DEFAULT);
            return new String(bytes, "UTF-8");
        } catch (Throwable t) {
            AppLog.e("decodeGitHubContents: " + t);
            return null;
        }
    }

    /** 将更新日志渲染成版本标题 + 圆角条目卡片，避免大段纯文本拥挤。 */
    private void renderChangelog(LinearLayout container, String raw) {
        container.removeAllViews();
        String[] lines = raw.replace("\r\n", "\n").split("\n");
        boolean firstH1Skipped = false;
        boolean firstVersionAdded = false;

        for (String original : lines) {
            String line = original.trim();
            if (line.isEmpty()) continue;

            if (line.startsWith("# ")) {
                if (!firstH1Skipped) {
                    firstH1Skipped = true;
                    continue;
                }
                line = line.substring(2).trim();
            }

            if (line.startsWith("## ") || line.startsWith("### ")) {
                int prefix = line.startsWith("## ") ? 3 : 4;
                String title = stripInlineMarkdown(line.substring(prefix).trim());
                container.addView(createChangelogVersion(title, firstVersionAdded));
                firstVersionAdded = true;
            } else if (line.startsWith("- ") || line.startsWith("* ")) {
                String item = stripInlineMarkdown(line.substring(2).trim());
                container.addView(createChangelogBullet(item));
            } else {
                container.addView(createChangelogParagraph(stripInlineMarkdown(line)));
            }
        }
    }

    private View createChangelogVersion(String title, boolean hasPrevious) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(hasPrevious ? 15 : 2);
        lp.bottomMargin = dp(9);
        row.setLayoutParams(lp);

        View bar = new View(this);
        bar.setBackgroundResource(R.drawable.bg_dialog_accent_bar);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(4), dp(18));
        bar.setLayoutParams(barLp);
        row.addView(bar);

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(getColor(R.color.text_primary));
        tv.setTextSize(15.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        textLp.leftMargin = dp(8);
        tv.setLayoutParams(textLp);
        row.addView(tv);
        return row;
    }

    private View createChangelogBullet(String text) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackgroundResource(R.drawable.bg_dialog_item);
        int padH = dp(12);
        int padV = dp(11);
        card.setPadding(padH, padV, padH, padV);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        card.setLayoutParams(lp);

        TextView dot = new TextView(this);
        dot.setText("•");
        dot.setTextColor(getColor(R.color.brand_blue));
        dot.setTextSize(15f);
        dot.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(14),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        dot.setLayoutParams(dotLp);
        card.addView(dot);

        TextView body = new TextView(this);
        body.setText(text);
        body.setTextColor(getColor(R.color.text_secondary));
        body.setTextSize(13f);
        body.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        body.setLayoutParams(bodyLp);
        card.addView(body);
        return card;
    }

    private View createChangelogParagraph(String text) {
        TextView body = new TextView(this);
        body.setText(text);
        body.setTextColor(getColor(R.color.text_secondary));
        body.setTextSize(13f);
        body.setLineSpacing(dp(3), 1f);
        body.setBackgroundResource(R.drawable.bg_dialog_item);
        int padH = dp(12);
        int padV = dp(11);
        body.setPadding(padH, padV, padH, padV);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        body.setLayoutParams(lp);
        return body;
    }

    private static String stripInlineMarkdown(String s) {
        return s.replace("**", "").replace("`", "");
    }

    // ────────────────────────── 开发者 / 联系 ──────────────────────────

    private void bindDeveloperCard() {
        View github = findViewById(R.id.rowGithubProfile);
        if (github != null) github.setOnClickListener(v -> openUrl(PROFILE_URL));
        View coolapk = findViewById(R.id.rowCoolapk);
        if (coolapk != null) coolapk.setOnClickListener(v -> openUrl(COOLAPK_URL));
        View reward = findViewById(R.id.rowReward);
        if (reward != null) reward.setOnClickListener(v -> showRewardDialog());
    }

    private void showRewardDialog() {
        Dialog dialog = showDialog("赞赏与支持", null, false);
        TextView message = dialog.findViewById(R.id.dialogMessage);
        ImageView qr = dialog.findViewById(R.id.dialogImage);
        TextView primary = dialog.findViewById(R.id.btnDialogPrimary);
        TextView secondary = dialog.findViewById(R.id.btnDialogSecondary);

        message.setVisibility(View.VISIBLE);
        message.setText("感谢您的支持！祝您生活愉快。\n赞赏收入都会用于继续完成后面的更新维护与开发。");
        secondary.setVisibility(View.GONE);
        primary.setText("关闭");
        primary.setOnClickListener(v -> dialog.dismiss());

        if (qr != null) {
            qr.setVisibility(View.VISIBLE);
            qr.setImageResource(R.drawable.reward_qr);
            qr.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(16));
                }
            });
            qr.setClipToOutline(true);
        }
    }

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
                    overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
                } catch (Throwable t) {
                    Toast.makeText(this, "无法打开日志页", Toast.LENGTH_SHORT).show();
                }
            });
        }
    }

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
        if (repo != null) repo.setOnClickListener(v -> openUrl(REPO_URL));
        View credits = findViewById(R.id.rowCredits);
        if (credits != null) {
            credits.setOnClickListener(v -> {
                try {
                    showCredits();
                } catch (Throwable t) {
                    AppLog.e("openCreditsDialog: " + t);
                    Toast.makeText(this, "致谢列表打开失败：" + t.getMessage(),
                            Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    private void showCredits() {
        Dialog dialog = showDialog("开源依赖与致谢", null, false);
        TextView message = dialog.findViewById(R.id.dialogMessage);
        LinearLayout links = dialog.findViewById(R.id.dialogLinks);
        TextView primary = dialog.findViewById(R.id.btnDialogPrimary);
        TextView secondary = dialog.findViewById(R.id.btnDialogSecondary);

        message.setVisibility(View.GONE);
        links.setVisibility(View.VISIBLE);
        links.removeAllViews();
        secondary.setVisibility(View.GONE);
        primary.setText("关闭");
        primary.setOnClickListener(v -> dialog.dismiss());

        for (int i = 0; i < CREDITS.length; i++) {
            final String name = CREDITS[i][0];
            final String url = CREDITS[i][1];

            final boolean isLink = url != null && url.startsWith("http");
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackgroundResource(isLink
                    ? R.drawable.bg_dialog_item_clickable
                    : R.drawable.bg_dialog_item);
            row.setPadding(dp(13), dp(12), dp(13), dp(12));
            row.setClickable(isLink);
            row.setFocusable(isLink);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(9);
            row.setLayoutParams(rowLp);
            if (isLink) row.setOnClickListener(v -> openUrl(url));

            TextView tvName = new TextView(this);
            tvName.setText(name);
            tvName.setTextColor(getColor(R.color.text_primary));
            tvName.setTextSize(14f);
            tvName.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(tvName);

            TextView tvUrl = new TextView(this);
            tvUrl.setText(url);
            tvUrl.setTextColor(getColor(R.color.text_third));
            tvUrl.setTextSize(11.5f);
            tvUrl.setLineSpacing(dp(1), 1f);
            LinearLayout.LayoutParams urlLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            urlLp.topMargin = dp(4);
            tvUrl.setLayoutParams(urlLp);
            row.addView(tvUrl);
            links.addView(row);
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            copyToClipboard(url);
            Toast.makeText(this, "无法打开浏览器，链接已复制", Toast.LENGTH_SHORT).show();
        }
    }

    // ────────────────────────── 圆角弹窗 ──────────────────────────

    private Dialog showDialog(String title, String message, boolean hasSecondary) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_about);
        dialog.setCanceledOnTouchOutside(true);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setDimAmount(0.42f);
            window.setGravity(Gravity.CENTER);
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.88f);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        TextView tvTitle = dialog.findViewById(R.id.dialogTitle);
        tvTitle.setText(title);
        TextView tvMessage = dialog.findViewById(R.id.dialogMessage);
        if (message != null) {
            tvMessage.setVisibility(View.VISIBLE);
            tvMessage.setText(message);
            tvMessage.setMovementMethod(new android.text.method.ScrollingMovementMethod());
        } else {
            tvMessage.setVisibility(View.GONE);
        }
        TextView secondary = dialog.findViewById(R.id.btnDialogSecondary);
        secondary.setVisibility(hasSecondary ? View.VISIBLE : View.GONE);
        dialog.show();
        return dialog;
    }

    // ────────────────────────── 导航 ──────────────────────────

    private void setupBottomNav() {
        View home = findViewById(R.id.navHome);
        View settings = findViewById(R.id.navSettings);
        View about = findViewById(R.id.navAbout);
        if (home != null) home.setOnClickListener(v -> goHome());
        if (settings != null) settings.setOnClickListener(v -> openSettings());
        if (about != null) about.setOnClickListener(v -> { });
        styleNav(2);

        final float threshold = 60f * getResources().getDisplayMetrics().density;
        navGesture = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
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
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
            finish();
            overridePendingTransition(0, 0);
        } catch (Throwable t) {
            AppLog.e("openSettings: " + t);
        }
    }

    @Override
    public void onBackPressed() {
        openSettings();
    }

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
                getWindow().setStatusBarColor(Color.TRANSPARENT);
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

    /** 解析主题中的 selectableItemBackground，避免把 attr id 当 drawable id。 */
    private static final class TypedValueFix {
        static void applySelectableBackground(View v) {
            try {
                android.util.TypedValue out = new android.util.TypedValue();
                v.getContext().getTheme().resolveAttribute(
                        android.R.attr.selectableItemBackground, out, true);
                v.setBackgroundResource(out.resourceId);
            } catch (Throwable ignored) {
            }
        }
    }
}
