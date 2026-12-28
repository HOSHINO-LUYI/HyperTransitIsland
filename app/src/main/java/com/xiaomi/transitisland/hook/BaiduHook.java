package com.xiaomi.transitisland.hook;

import java.lang.reflect.Executable;

import io.github.libxposed.api.XposedInterface;

/**
 * v1.2.1：百度联动模式 hook（root + LSPosed，作用于 com.baidu.BaiduMap）。
 *
 * 逆向结论升级（百度地图 22.0.0，jadx 反编译确认）：
 * 百度公交导航 OEM 数据是"提醒策略"产物，三路数据：
 *  1) BusRemindManager.onEvent（事件总线，BusPositionEvent 定位事件驱动，
 *     每次定位推进都触发）→ mRemindStrategy.doRemind(String, BusSolutionBindData,
 *     RouteCache, boolean isGpsWeak, Bundle) ——【权威推进源】
 *       · RouteCache.getBusStationBeanList() = 完整站序（跨段全站）
 *       · BusSolutionBindData.getBindStationBean() = 当前绑定站（定位判定）
 *       · getRemainStopCountInStep() = 本段剩余站数
 *       · isWaitingStatus()/isDeviation()/bindStatus4DuHelper = 等车/偏航/状态
 *       · OEMUtil.getInstance().getLineNameDesc/getDirectionDesc/getLineColorDesc
 *         （与百度岛内展示同源，反射可调）
 *  2) doRemind 内部按提醒类型构造 OEMGuideData → r1.a.onBusNavMgs ——【展示细节源】
 *     换乘文案/步行文案/出口/候车时刻等，仅在"状态变化去重后"触发（isSameOEMStatus），
 *     因此仅靠它无法逐站推进。
 *  3) 行程结束走 onNavEnd(boolean)（notifyNaviEndForOEM 直接调用，不经过
 *     onBusNavMgs）——【结束源】
 *
 * 三路合并：doRemind 保证完整站序 + 每次定位推进刷新；onBusNavMgs 补充展示细节；
 * onNavEnd 保证结束同步。全部反射取字段，不依赖编译时类。
 */
final class BaiduHook {

    /** 百度提醒策略（未混淆）：doRemind 权威推进源 */
    private static final String REMIND_STRATEGY = "com.baidu.baidumaps.route.bus.reminder.strategy.BusNaviRemindStrategy2";
    /** 百度行程数据监听器：r1.a（混淆，onBusNavMgs/onNavEnd 方法名未混淆） */
    private static final String R1_LISTENER = "r1.a";
    /** 百度 OEM 工具（未混淆）：getFirstStepRemind/getSecondStepRemind —— 步行描述源 */
    private static final String OEM_UTIL = "com.baidu.baidumaps.route.busnavi.util.OEMUtil";
    /** 百度 OEM 引导管理器（未混淆）：onNavEndUpdate/notifyNaviEndForOEM —— 权威结束源 */
    private static final String OEM_GUIDE_MGR = "com.baidu.baidumaps.route.busnavi.oem.BusOemGuideManager";

    // v1.6.13：r1.a 是 22.0.0 的混淆名，新版百度可能改名 → onNavEnd 钩不上时
    // 在首次 doRemind 时从 BusOemGuideManager 的字段里动态发现真实监听器类补钩
    private static volatile boolean sListenerDiscovered = false;
    private static volatile boolean sNavEndHooked = false;

    private BaiduHook() {
    }

    static void install(XposedInterface api, ClassLoader cl) {
        BaiduSession.sCl = cl;
        hookDoRemind(api, cl);
        hookMethod(api, cl, R1_LISTENER, "onBusNavMgs");
        boolean navEndOk = hookMethod(api, cl, R1_LISTENER, "onNavEnd");
        sNavEndHooked = navEndOk;
        hookOEMUtil(api, cl);
        hookEndEntry(api, cl);
        hookEndSignals(api, cl);
        HookRoot.log("baidu hook installed (doRemind + oem guide + navEnd=" + navEndOk
                + " + walkDesc + endEntry + endSignals)");
    }

    /**
     * v1.6.13：结束信号多路兜底（不依赖混淆类名）：
     *  1) BusOemGuideManager.onNavEndUpdate / notifyNaviEndForOEM —— 百度 UI
     *     "结束导航"/到达终点都经此管理器收口（USER_CANCEL/ARRIVE 等 reason）；
     *  2) OEMUtil.stopBusNaviOrRemind —— 停导航/停提醒的静态入口。
     * 任一被调用 → BaiduSession.onNavEnd()（延迟 5s 收岛，与高德对齐）。
     * 修复"百度内结束行程后岛不消失"：旧版只钩 r1.a.onNavEnd，混淆名一变即失效。
     */
    private static void hookEndSignals(XposedInterface api, ClassLoader cl) {
        int n = 0;
        try {
            Class<?> c = Class.forName(OEM_GUIDE_MGR, false, cl);
            for (Executable ex : c.getDeclaredMethods()) {
                String nm = ex.getName();
                if (!"onNavEndUpdate".equals(nm) && !"notifyNaviEndForOEM".equals(nm)) continue;
                ex.setAccessible(true);
                api.hook(ex).intercept(chain -> {
                    Object out;
                    try {
                        out = chain.proceed();
                    } catch (Throwable t) {
                        throw t;
                    }
                    try {
                        BaiduSession.onNavEnd();
                    } catch (Throwable ignored) {
                    }
                    return out;
                });
                n++;
            }
        } catch (Throwable t) {
            HookRoot.log("endSignals mgr fail: " + t);
        }
        try {
            Class<?> c = Class.forName(OEM_UTIL, false, cl);
            for (Executable ex : c.getDeclaredMethods()) {
                if (!"stopBusNaviOrRemind".equals(ex.getName())) continue;
                ex.setAccessible(true);
                api.hook(ex).intercept(chain -> {
                    Object out;
                    try {
                        out = chain.proceed();
                    } catch (Throwable t) {
                        throw t;
                    }
                    try {
                        BaiduSession.onNavEnd();
                    } catch (Throwable ignored) {
                    }
                    return out;
                });
                n++;
            }
        } catch (Throwable t) {
            HookRoot.log("endSignals util fail: " + t);
        }
        HookRoot.log("baidu endSignals hooked=" + n);
    }

    /**
     * v1.6.13：动态发现行程监听器（r1.a 改名兜底）。反射 BusOemGuideManager.INSTANCE
     * 的字段（含集合/数组元素一层），找同时声明 onNavEnd + onBusNavMgs 的类补钩。
     * 只在首次 doRemind 时跑一次，失败不再重试（endSignals 已兜底结束）。
     */
    private static void discoverListener(XposedInterface api, ClassLoader cl) {
        if (sListenerDiscovered || sNavEndHooked) return;
        sListenerDiscovered = true;
        try {
            Class<?> mgr = Class.forName(OEM_GUIDE_MGR, false, cl);
            Object inst = mgr.getField("INSTANCE").get(null);
            if (inst == null) return;
            java.util.List<Object> candidates = new java.util.ArrayList<>();
            for (java.lang.reflect.Field f : mgr.getDeclaredFields()) {
                f.setAccessible(true);
                Object v = f.get(inst);
                if (v == null) continue;
                if (v instanceof java.util.Collection) {
                    candidates.addAll((java.util.Collection<?>) v);
                } else if (v.getClass().isArray()) {
                    int len = java.lang.reflect.Array.getLength(v);
                    for (int i = 0; i < len; i++) candidates.add(java.lang.reflect.Array.get(v, i));
                } else {
                    candidates.add(v);
                }
            }
            for (Object o : candidates) {
                if (o == null) continue;
                Class<?> c = o.getClass();
                boolean hasEnd = false, hasMsg = false;
                for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                    if ("onNavEnd".equals(m.getName())) hasEnd = true;
                    if ("onBusNavMgs".equals(m.getName())) hasMsg = true;
                }
                if (hasEnd && hasMsg) {
                    hookMethod(api, cl, c.getName(), "onNavEnd");
                    hookMethod(api, cl, c.getName(), "onBusNavMgs");
                    HookRoot.log("baidu listener discovered: " + c.getName());
                    return;
                }
            }
            HookRoot.log("baidu listener not discovered (endSignals fallback active)");
        } catch (Throwable t) {
            HookRoot.log("discoverListener fail: " + t);
        }
    }

    /** v1.3.9：反向结束入口——主 App 点"结束行程"后显式广播到百度主进程
     *  exported receiver（com.baidu.android.common.util.GalaxyProvider，真实
     *  BroadcastReceiver），此处拦截自定义 action → BaiduSession.requestEnd()
     *  结束百度导航（BusOemGuideManager.onNavEndUpdate(USER_CANCEL)），
     *  地图 APP 内行程同步结束，再经 r1.a.onNavEnd 收岛（延迟 5 秒对齐高德）。 */
    private static void hookEndEntry(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> c = Class.forName("com.baidu.android.common.util.GalaxyProvider", false, cl);
            boolean any = false;
            for (Executable ex : c.getDeclaredMethods()) {
                if (!"onReceive".equals(ex.getName())) continue;
                if (ex.getParameterCount() != 2) continue;
                any = true;
                ex.setAccessible(true);
                api.hook(ex).intercept(chain -> {
                    try {
                        java.util.List<Object> args = chain.getArgs();
                        if (args.size() >= 2 && args.get(1) instanceof android.content.Intent) {
                            android.content.Intent it = (android.content.Intent) args.get(1);
                            if ("com.xiaomi.transitisland.END_NAVI".equals(it.getAction())) {
                                BaiduSession.requestEnd();
                                return null; // 自定义指令消费掉，不干扰百度原逻辑
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    return chain.proceed();
                });
            }
            HookRoot.log(any ? "baidu endEntry (GalaxyProvider) hooked" : "baidu endEntry not found");
        } catch (Throwable t) {
            HookRoot.log("endEntry hook fail: " + t);
        }
    }

    /** v1.3.4：OEMUtil 步行描述 hook——getFirstStepRemind（首段）/getSecondStepRemind
     *  （换乘）是 public 方法，百度生成 START/START2 卡时必然调用，返回
     *  "步行至xxx" 即截获并转发 walk 态（最直接的步行段数据源） */
    private static void hookOEMUtil(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> c = Class.forName(OEM_UTIL, false, cl);
            boolean any = false;
            for (Executable ex : c.getDeclaredMethods()) {
                String n = ex.getName();
                // v1.6.14：除步行描述外，钩百度自绘岛用的线路名/方向/线路色/地铁判定——
                // 反射直调 OEMUtil 在新版签名失配时取不到值（实测 line=公交 dir=空），
                // 钩返回值与调用方签名无关，地铁候车/乘车徽标不再误显"公交"
                boolean walkDesc = "getFirstStepRemind".equals(n) || "getSecondStepRemind".equals(n);
                boolean lineDesc = "getLineNameDesc".equals(n) || "getDirectionDesc".equals(n)
                        || "getLineColorDesc".equals(n) || "isSubWayType".equals(n);
                if (!walkDesc && !lineDesc) continue;
                if (walkDesc && ex.getParameterCount() != 2) continue;
                any = true;
                ex.setAccessible(true);
                api.hook(ex).intercept(chain -> {
                    Object out;
                    try {
                        out = chain.proceed();
                    } catch (Throwable t) {
                        throw t;
                    }
                    try {
                        if (walkDesc) {
                            if (out != null && String.valueOf(out).contains("步行至")) {
                                BaiduSession.onWalkStep(String.valueOf(out));
                            }
                        } else {
                            BaiduSession.onOemDesc(n, out);
                        }
                    } catch (Throwable ignored) {
                    }
                    return out;
                });
            }
            HookRoot.log(any ? OEM_UTIL + " walk+line hooks installed" : OEM_UTIL + " walk hooks not found");
        } catch (Throwable t) {
            HookRoot.log("OEMUtil hook fail: " + t);
        }
    }

    /** 定位事件 → doRemind：完整站序 + 当前站 + 剩余 + 状态 + GPS 弱信号 */
    private static void hookDoRemind(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> c = Class.forName(REMIND_STRATEGY, false, cl);
            boolean any = false;
            for (Executable ex : c.getDeclaredMethods()) {
                if (!"doRemind".equals(ex.getName())) continue;
                if (ex.getParameterCount() != 5) continue;
                any = true;
                ex.setAccessible(true);
                api.hook(ex).intercept(chain -> {
                    Object out;
                    try {
                        out = chain.proceed(); // 先走原逻辑（不影响百度提醒/手表）
                    } catch (Throwable t) {
                        throw t;
                    }
                    try {
                        java.util.List<Object> args = chain.getArgs();
                        if (args.size() >= 3 && args.get(1) != null && args.get(2) != null) {
                            boolean gpsWeak = args.size() >= 4 && args.get(3) instanceof Boolean
                                    && (Boolean) args.get(3);
                            BaiduSession.onDoRemind(args.get(1), args.get(2), gpsWeak);
                        }
                        // v1.6.13：导航已启动（doRemind 在跑）→ 补发现监听器（r1.a 改名兜底）
                        discoverListener(api, cl);
                    } catch (Throwable ignored) {
                    }
                    return out;
                });
            }
            HookRoot.log(any ? REMIND_STRATEGY + ".doRemind hooked" : REMIND_STRATEGY + ".doRemind not found");
        } catch (Throwable t) {
            HookRoot.log("doRemind hook fail: " + t);
        }
    }

    private static boolean hookMethod(XposedInterface api, ClassLoader cl, String cls, String name) {
        try {
            Class<?> c = Class.forName(cls, false, cl);
            boolean any = false;
            for (Executable ex : c.getDeclaredMethods()) {
                if (!ex.getName().equals(name)) continue;
                any = true;
                ex.setAccessible(true);
                api.hook(ex).intercept(chain -> {
                    Object out;
                    try {
                        out = chain.proceed();
                    } catch (Throwable t) {
                        throw t;
                    }
                    try {
                        if ("onNavEnd".equals(name)) {
                            BaiduSession.onNavEnd();
                        } else {
                            Object data = firstArg(chain);
                            if (data != null) BaiduSession.onGuide(data);
                        }
                    } catch (Throwable ignored) {
                    }
                    return out;
                });
            }
            if (any) {
                HookRoot.log(cls + "." + name + " hooked");
            } else {
                HookRoot.log(cls + "." + name + " not found");
            }
            return any;
        } catch (Throwable t) {
            HookRoot.log(cls + " hook fail: " + t);
            return false;
        }
    }

    /** 第一个非空参数（OEMGuideData 实例） */
    private static Object firstArg(XposedInterface.Chain chain) {
        try {
            for (Object a : chain.getArgs()) {
                if (a != null) return a;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
