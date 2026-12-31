package com.xiaomi.transitisland.hook;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;

/**
 * v1.1.0：LSPosed 模块入口（现代 API 102）。
 * 作用域：com.autonavi.minimap（高德地图）+ com.baidu.BaiduMap（百度地图）
 * ——见 resources/META-INF/xposed/scope.list。
 * 原理（自行实现，协议来自对地图软件私有"穿戴/导航通道"的解析）：
 *  高德为 OPPO 穿戴设备保留两条通道，经 NativesModuleWearable.sendMessage 每 1~3s 推送：
 *    - bizType 103：行程卡（planData 胶囊 = 分段，bgColor = 线路色）
 *    - bizType 113：行程计划（type 24，开始导航时一次）+ 实时（type 25，持续）
 *  模块 hook 这两条通道，把行程实体经 ContentProvider 发回 HyperTransitIsland 主 App 上岛。
 *  无需填 AK：数据是高德导航引擎算好的现成品（curStopName 当前站 / remainStopNum 剩余站数）。
 *  v1.2.0：新增百度联动——百度公交地铁导航 OEM 通道（OEMGuideData →
 *  r1.a.onBusNavMgs 无条件回调），hook 后同样发回主 App 上岛。
 */
public final class HookEntry extends XposedModule {

    private static final String AMAP = "com.autonavi.minimap";
    private static final String BAIDU = "com.baidu.BaiduMap";
    private static final String SYSTEMUI = "com.android.systemui";
    private static final String XMSF = "com.xiaomi.xmsf";
    /** v1.6.51：小米运动健康（表端焦点通知转发的白名单门禁所在进程） */
    private static final String HEALTH = "com.mi.health";
    private static final String VOICE_ASSIST = "com.miui.voiceassist";
    private static final String PERSONAL_ASSIST = "com.miui.personalassistant";
    /** v1.7.11：小米智能卡（从大岛按钮拉起系统刷卡页的进程内桥） */
    private static final String SMART_CARD = "com.miui.tsmclient";

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        String pkg = param.getPackageName();
        if (SYSTEMUI.equals(pkg) || XMSF.equals(pkg) || HEALTH.equals(pkg)) {
            FocusWhitelistHook.install(this, param.getDefaultClassLoader(), pkg);
            return;
        }
        if (VOICE_ASSIST.equals(pkg)) {
            VoiceAssistantHook.install(this, param.getDefaultClassLoader());
            return;
        }
        if (PERSONAL_ASSIST.equals(pkg)) {
            SmartAssistantHook.install(this, param.getDefaultClassLoader());
            return;
        }
        if (SMART_CARD.equals(pkg)) {
            SmartCardHook.install(this, param.getDefaultClassLoader());
            return;
        }
        if (!AMAP.equals(pkg) && !BAIDU.equals(pkg)) return;
        HookRoot.install(this, param.getDefaultClassLoader());
    }

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        // 模块被启用/热重载：日志留痕
        log(android.util.Log.INFO, "HTI-link", "module loaded in " + param.getProcessName());
    }
}
