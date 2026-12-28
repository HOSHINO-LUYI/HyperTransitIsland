package com.xiaomi.transitisland.hook;

import io.github.libxposed.api.XposedInterface;

/**
 * 高德穿戴通道入口 com.amap.bundle.wearable.ajx.NativesModuleWearable 的说明位。
 * 三档 biz：103（行程卡）/ 113（计划+实时）/ 101（步行导航，暂只留痕），载荷是 JSON。
 *
 * v1.4.10：本类不再安装 hook。同一批方法现在由 {@link OppoBridge} 统一接管
 * （门控 + 取数一体）：它必须拦下 sendMessage 才能在不依赖混淆设备类的情况下
 * 让脚本持续发送，若本类再挂一层，后挂的链路永远收不到调用，只会造成重复日志。
 */
final class WearableHook {

    private static final String MODULE = "com.amap.bundle.wearable.ajx.NativesModuleWearable";
    private static final int RIDE_BIZ = 103;
    private static final int LIVE_BIZ = 113;
    private static final int WALK_BIZ = 101;

    private WearableHook() {
    }

    static void install(XposedInterface api, ClassLoader cl) {
        HookRoot.log("wearable hooks owned by gate (" + MODULE + ", biz " + RIDE_BIZ
                + "/" + LIVE_BIZ + "/" + WALK_BIZ + ")");
    }
}
