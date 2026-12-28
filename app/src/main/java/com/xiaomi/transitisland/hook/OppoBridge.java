package com.xiaomi.transitisland.hook;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.libxposed.api.XposedInterface;

/**
 * 高德穿戴通道门控 —— v1.4.10 起改为「版本无关」实现，不再硬编码任何混淆类名。
 *
 * ── 为什么以前每次高德更新都要重适配 ──
 * 17.02 的适配依赖四个混淆类：OPPO 卡设备 nl3 / 113 工厂 l73 / 103 工厂 it0 /
 * 设备配置 iq0，外加设备字段 h、g。这些是 R8 的短名，高德每次发版重排混淆就会变，
 * 任何一次改名都要人工重新逆向 —— 这正是反复失效的根因。
 *
 * ── 为什么这一版不会 ──
 * 只挂高德自己的 AJX 模块 com.amap.bundle.wearable.ajx.NativesModuleWearable 的
 * 【公开 JS 方法】。这些名字写死在 APK 的 AJX 模块表 assets/container/modules.fb 里
 * （实测 17.02 该表列出 wearable 模块的 9 个方法：bizBegin / bizBeginWithData /
 * bizEnd / bizEndWithSessionId / sendMessage / sendMessageWithSessionId /
 * sendNotify / sendLockScreenMessage / areActivitiesEnabled），JS 侧按名字调用，
 * 混淆器不能改，也不受内部实现重排影响。HMC 的数据读取路径（AmapTransitShare）
 * 用的就是同一层，所以它读数据这一半一直没坏。
 *
 * ── 门控怎么绕过 ──
 * 高德脚本要先收到「设备已连接」（bizBegin 的回调 code=1）才肯调 sendMessage。
 * 真机路径是：bizBegin → 配置工厂给设备列表 → OPPO 卡 isSupport 查 provider →
 * connect 成功 → 回调 {code:1,message,displayName,silentConnect}。这条链每一环都
 * 可能是混淆名。本类改为直接在 bizBegin/bizBeginWithData 里回一个与真机完全同构的
 * 成功回调（OPPO 卡的 connect 本来就是本地直接成功，不依赖任何 provider），
 * 于是脚本立刻进入发送状态；随后 sendMessage 的载荷由本类直接截获交给 TripSession。
 * 真实设备管理器不再参与，也就不存在「哪个类改名了」的问题。
 *
 * 保留的策略：只吞穿戴模块这 9 个方法，不碰高德其他任何代码；载荷解析与上岛逻辑
 * （TripSession / IslandSender）完全不变。
 */
final class OppoBridge {

    private static final String TAG = "gate: ";

    /** AJX 模块类名；17.00 / 17.02 均为此名。找不到时走惰性发现（见 watchModuleLoads）。 */
    private static final String MODULE = "com.amap.bundle.wearable.ajx.NativesModuleWearable";
    private static final String WEARABLE_PKG = "com.amap.bundle.wearable.";
    private static final String AMAP_PKG = "com.autonavi.minimap";

    private static final int RIDE_BIZ = 103;   // 行程卡 cardData
    private static final int LIVE_BIZ = 113;   // 计划(type24)+实时(type25)
    private static final int WALK_BIZ = 101;   // 步行导航（仅留痕/TripSession 自行忽略）

    /** 由本类接管的方法（AJX 模块表里的公开方法名，版本无关）。 */
    private static final Set<String> OWNED = new HashSet<>(Arrays.asList(
            "bizBegin", "bizBeginWithData", "bizEnd", "bizEndWithSessionId",
            "sendMessage", "sendMessageWithSessionId", "sendNotify",
            "sendLockScreenMessage", "areActivitiesEnabled"));

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<Class<?>, Method> CB_METHODS = new ConcurrentHashMap<>();
    /** 载荷体检日志节流：biz → 上次打印时间 */
    private static final Map<Integer, Long> RAW_TS = new ConcurrentHashMap<>();
    private static volatile boolean sInstalled = false;

    private OppoBridge() {
    }

    static void install(XposedInterface api, ClassLoader cl) {
        if (sInstalled) {
            return;
        }
        String pkg = currentPackage(cl);
        if (pkg != null && !AMAP_PKG.equals(pkg)) {
            // 百度地图进程里不装任何东西（本类只管高德）
            return;
        }
        Class<?> module = resolve(cl);
        if (module != null) {
            installOn(api, module);
            return;
        }
        if (pkg == null) {
            // 连进程名都取不到时不做全进程 ClassLoader 监听，避免误伤
            HookRoot.log(TAG + "module missing and host unknown, skip lazy watch");
            return;
        }
        HookRoot.log(TAG + "wearable module not found by name, watching class loads");
        watchModuleLoads(api);
    }

    private static String currentPackage(ClassLoader cl) {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread", false, cl);
            Method m = at.getDeclaredMethod("currentPackageName");
            m.setAccessible(true);
            Object pn = m.invoke(null);
            return pn == null ? null : pn.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static Class<?> resolve(ClassLoader cl) {
        try {
            return Class.forName(MODULE, false, cl);
        } catch (Throwable t) {
            HookRoot.log(TAG + "module not at " + MODULE + ": " + t);
            return null;
        }
    }

    private static synchronized void installOn(XposedInterface api, Class<?> module) {
        if (sInstalled) {
            return;
        }
        int hooked = 0;
        Set<String> done = new HashSet<>();
        // 沿继承链找（万一某版把方法挪到父类/基类模块里）
        for (Class<?> c = module; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                String name = m.getName();
                if (!OWNED.contains(name) || !done.add(name)) {
                    continue;
                }
                try {
                    m.setAccessible(true);
                    api.hook(m).intercept(chain -> handle(name, chain));
                    hooked++;
                } catch (Throwable t) {
                    HookRoot.log(TAG + name + " hook fail: " + t);
                }
            }
        }
        sInstalled = true;
        HookRoot.log(TAG + "version-agnostic gate ready: " + hooked
                + " methods on " + module.getName());
    }

    /**
     * 类名真的被改时的兜底：监听 ClassLoader.loadClass，一旦加载到
     * com.amap.bundle.wearable.* 下、且带 bizBegin(int,...)/sendMessage(int,String,...)
     * 的类，就认定是穿戴 AJX 模块并即时挂钩。正常版本永远不会走到这里。
     */
    private static void watchModuleLoads(XposedInterface api) {
        try {
            for (Method m : ClassLoader.class.getDeclaredMethods()) {
                if (!"loadClass".equals(m.getName())) {
                    continue;
                }
                Class<?>[] ps = m.getParameterTypes();
                if (ps.length == 0 || ps[0] != String.class || !Class.class.equals(m.getReturnType())) {
                    continue;
                }
                m.setAccessible(true);
                api.hook(m).intercept(chain -> {
                    Object out = chain.proceed();
                    try {
                        if (!sInstalled && out instanceof Class && looksLikeModule((Class<?>) out)) {
                            final Class<?> c = (Class<?>) out;
                            MAIN.post(() -> installOn(api, c));
                        }
                    } catch (Throwable ignored) {
                    }
                    return out;
                });
            }
            HookRoot.log(TAG + "class-loader watch installed");
        } catch (Throwable t) {
            HookRoot.log(TAG + "class-loader watch fail: " + t);
        }
    }

    private static boolean looksLikeModule(Class<?> c) {
        String n = c.getName();
        if (!n.startsWith(WEARABLE_PKG)) {
            return false;
        }
        boolean begin = false;
        boolean send = false;
        for (Method m : c.getDeclaredMethods()) {
            if ("bizBegin".equals(m.getName()) && m.getParameterCount() >= 2) {
                begin = true;
            } else if ("sendMessage".equals(m.getName()) && m.getParameterCount() >= 2) {
                send = true;
            }
            if (begin && send) {
                return true;
            }
        }
        return false;
    }

    // ─────────────────────────── 拦截 ───────────────────────────

    private static Object handle(String name, XposedInterface.Chain chain) throws Throwable {
        List<Object> args = chain.getArgs();
        int biz = firstInt(args);

        switch (name) {
            case "areActivitiesEnabled":
                // 高德脚本用它判断本机是否走 OPPO 卡路径（原实现要求 BRAND=oppo 且开关开）
                return Boolean.TRUE;

            case "bizBegin":
            case "bizBeginWithData":
                if (biz == RIDE_BIZ) {
                    TripSession.channel(RIDE_BIZ, name, null);
                }
                fire(args, connectSuccess());
                HookRoot.log(TAG + "begin biz=" + biz + " -> connect_success (no device needed)");
                return null; // 不进入真实设备管理器，避免其内部类名/字段名参与

            case "bizEnd":
                if (biz == RIDE_BIZ) {
                    TripSession.channel(RIDE_BIZ, "bizEnd", null);
                }
                HookRoot.log(TAG + "end biz=" + biz);
                return null;

            case "bizEndWithSessionId":
                // 会话式关闭（open_session_id 通道）：没有 bizType，按结束处理但不猜段
                HookRoot.log(TAG + "end by session");
                return null;

            case "sendMessage": {
                String text = pickText(args);
                deliver(biz, text);
                fire(args, sendSuccess());
                raw("sendMessage", biz, text);
                HookRoot.log(TAG + "send biz=" + biz + " " + (text == null ? 0 : text.length()) + "B");
                return null;
            }

            case "sendMessageWithSessionId": {
                String text = pickText(args);
                int b = bizOf(text);
                deliver(b, text);
                fire(args, sendSuccess());
                raw("sendMessageWithSessionId", b, text);
                HookRoot.log(TAG + "send by session biz=" + b + " "
                        + (text == null ? 0 : text.length()) + "B");
                return null;
            }

            case "sendNotify":
            case "sendLockScreenMessage":
                // 无设备时原生路径只会回错误码；这里直接给成功，避免脚本因此停发
                fire(args, sendSuccess());
                return null;

            default:
                return chain.proceed();
        }
    }

    private static void deliver(int biz, String text) {
        if (text == null) {
            return;
        }
        if (biz == RIDE_BIZ || biz == LIVE_BIZ || biz == WALK_BIZ) {
            TripSession.channel(biz, "sendMessage", text);
        }
    }

    /**
     * 载荷体检日志：每档 biz 每 30s 只记一次前 260 字符。
     * 高德某版改字段时，这行就是现场证据（103 看 cardData、113 看 datas/segmentlist）。
     */
    private static void raw(String method, int biz, String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = RAW_TS.get(biz);
        if (last != null && now - last < 30000) {
            return;
        }
        RAW_TS.put(biz, now);
        String head = text.length() > 260 ? text.substring(0, 260) + "…" : text;
        HookRoot.log(TAG + "raw " + method + " biz=" + biz + " " + head);
    }

    // ─────────────────────────── 回调 ───────────────────────────

    /**
     * 与真机 OPPO 卡 connect 后的回调逐字对齐（17.02 反编译实测）：
     *   gq0.a(code=1, sq.a("connect_success","OPPO","OppoIntelligentCard"), cb, device)
     *   sq.a(...) = {"msg":..,"manufacturer":..,"device_name":..} 的 JSON 字符串
     *   device.getDisplayName() = "OppoIntelligentCard"，getExtraMap() = {"silentConnect":true}
     * 所以 message 必须是 JSON 串而不是纯文本——JS 侧会 JSON.parse。
     */
    private static JSONObject connectSuccess() {
        JSONObject o = new JSONObject();
        try {
            o.put("code", 1);
            o.put("message", message("connect_success", "OPPO", "OppoIntelligentCard"));
            o.put("displayName", "OppoIntelligentCard");
            o.put("silentConnect", true);
        } catch (Throwable ignored) {
        }
        return o;
    }

    /**
     * 与 SendResult.SUCCESS 一致（17.02 classes6.dex 静态初始化实测：
     * code=1 / message="send_success"；FAILED 为 code=2 / "send_failed"）。
     */
    private static JSONObject sendSuccess() {
        JSONObject o = new JSONObject();
        try {
            o.put("code", 1);
            o.put("message", message("send_success", "OPPO",
                    "thid_sdk_template_oppo_intelligent"));
        } catch (Throwable ignored) {
        }
        return o;
    }

    /** sq.a(msg, manufacturer, deviceName) 的等价实现。 */
    private static String message(String msg, String manufacturer, String deviceName) {
        JSONObject m = new JSONObject();
        try {
            m.put("msg", msg);
            m.put("manufacturer", manufacturer);
            m.put("device_name", deviceName);
        } catch (Throwable ignored) {
        }
        return m.toString();
    }

    /** 找到 JS 回调对象并异步回一次（与真机一样不在调用栈内同步重入 JS）。 */
    private static void fire(List<Object> args, JSONObject payload) {
        Object cb = callbackArg(args);
        if (cb == null) {
            long now = System.currentTimeMillis();
            Long last = RAW_TS.get(-1);
            if (last == null || now - last >= 60000) {
                RAW_TS.put(-1, now);
                HookRoot.log(TAG + "no callback object in args: " + argClasses(args));
            }
            return;
        }
        MAIN.post(() -> {
            try {
                Method m = callbackMethod(cb.getClass());
                if (m == null) {
                    HookRoot.log(TAG + "callback method missing on " + cb.getClass().getName());
                    return;
                }
                Class<?> p = m.getParameterTypes()[0];
                // 关键：Ajx 的 JsFunctionCallback.callback 是 varargs —— 字节码签名
                // callback([Ljava/lang/Object;)Ljava/lang/Object;。必须包成 Object[]，
                // 直接传 JSONObject 会抛 IllegalArgumentException: argument type mismatch。
                Object[] call;
                if (p.isArray() && p.getComponentType() == Object.class) {
                    call = new Object[]{new Object[]{payload}};
                } else if (p == String.class || CharSequence.class.equals(p)) {
                    call = new Object[]{payload.toString()};
                } else if (p == JSONObject.class) {
                    call = new Object[]{payload};
                } else {
                    // 其它声明类型（如 Map / Object）先给 JSONObject，由接口自己转换
                    call = new Object[]{payload};
                }
                m.setAccessible(true);
                m.invoke(cb, call);
            } catch (Throwable t) {
                HookRoot.log(TAG + "callback invoke fail: " + t);
            }
        });
    }

    private static Object callbackArg(List<Object> args) {
        for (Object a : args) {
            if (a == null || a instanceof Number || a instanceof String || a instanceof Boolean) {
                continue;
            }
            if (callbackMethod(a.getClass()) != null) {
                return a;
            }
        }
        return null;
    }

    private static Method callbackMethod(Class<?> c) {
        Method cached = CB_METHODS.get(c);
        if (cached != null) {
            return cached;
        }
        Method best = null;
        for (Method m : c.getMethods()) {
            if (m.getParameterCount() != 1) {
                continue;
            }
            String name = m.getName();
            if ("callback".equals(name)) {
                best = m;
                break;
            }
            // 极少数版本会把接口方法改名，只在 JsFunction 系列类上放宽
            if (("call".equals(name) || "invoke".equals(name))
                    && c.getName().contains("JsFunction")) {
                best = m;
                break;
            }
        }
        if (best != null) {
            CB_METHODS.put(c, best);
        }
        return best;
    }

    private static String argClasses(List<Object> args) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < args.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            Object a = args.get(i);
            sb.append(a == null ? "null" : a.getClass().getSimpleName());
        }
        return sb.append(']').toString();
    }

    // ─────────────────────────── 参数解析 ───────────────────────────

    private static int firstInt(List<Object> args) {
        for (Object a : args) {
            if (a instanceof Integer) {
                return (Integer) a;
            }
            if (a instanceof Number) {
                int v = ((Number) a).intValue();
                if (v == RIDE_BIZ || v == LIVE_BIZ || v == WALK_BIZ) {
                    return v;
                }
            }
        }
        return -1;
    }

    /** 载荷是 JSON 字符串；会话式方法首参是 sessionId，优先取以 { 开头的那一个。 */
    private static String pickText(List<Object> args) {
        String longest = null;
        for (Object a : args) {
            if (!(a instanceof String)) {
                continue;
            }
            String s = (String) a;
            if (s.length() < 2) {
                continue;
            }
            char c0 = s.charAt(0);
            if (c0 == '{' || c0 == '[') {
                return s;
            }
            if (longest == null || s.length() > longest.length()) {
                longest = s;
            }
        }
        return longest;
    }

    /** 会话式发送没有 bizType，按载荷形状判定。 */
    private static int bizOf(String text) {
        if (text == null) {
            return -1;
        }
        if (text.contains("\"cardData\"")) {
            return RIDE_BIZ;
        }
        if (text.contains("\"datas\"")) {
            return LIVE_BIZ;
        }
        if (text.contains("\"segmentlist\"") || text.contains("\"groupRemainDistance\"")) {
            return LIVE_BIZ;
        }
        return -1;
    }
}
