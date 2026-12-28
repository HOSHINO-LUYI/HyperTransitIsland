package com.xiaomi.transitisland.hook;

import android.app.Application;
import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.libxposed.api.XposedInterface;

/**
 * v1.6.25：智能助理（com.miui.personalassistant）高铁行程取证 Hook —— 验证版。
 * 只记录结构化字段 + 回传主 App 落日志，不推送手表、不触发上岛。
 *
 * 静态锚点（智能助理 25.41.91.00-11202016 / vc 2541910，jadx 1.5.7 反编译确认）：
 *  - 数据管理器（Kotlin 顶层混淆名）：
 *    com.miui.personalassistant.travelservice.datacenter.datasource.crgt.h
 *      d()                       → List<CrgtTravelInfo> 读库+解密（负一屏/行程助手共用入口）
 *      f(List)                   → saveTravelToDb 云端拉取/推送写库
 *      i(String,String,String,String,ContinuationImpl) → deal12306Push 推送处理
 *      g(h, ContinuationImpl)    → syncPushMessage 云同步（POST /cpa/travel/schedule/list）
 *      e()                       → TravelCpBindInfo 12306 绑定状态
 *  - 版本无关兜底：CrgtTravelInfo.decryptPersonalInfo()（bean 类名/方法名未混淆，
 *    任何读库解密路径都会经过；crgt.h 改名时仍能逐条取证）
 *  - 仓库层调用观测：TravelDataRepository.f(...) = getAllTravelViewList、
 *    g(...) = getLocalAndCrgtData（协程入口，只记调用不取返回值）
 *
 * 注意：trainNo/seatNumber/passengerName 落库为 AndroidKeyStore AES/GCM 密文
 * （别名 travel_database），只能在进程内拿解密后的对象——本 Hook 即为此验证。
 * 所有反射均 try/catch；锚点缺失只影响取证，不影响智能助理本身与其它链路。
 */
final class SmartAssistantHook {

    private static final String TAG = "HTI-SA";
    private static final String PKG = "com.miui.personalassistant";
    private static final String CRGT = "com.miui.personalassistant.travelservice.datacenter.datasource.crgt.h";
    private static final String BEAN = "com.miui.personalassistant.travelservice.datacenter.bean.CrgtTravelInfo";
    private static final String REPO = "com.miui.personalassistant.travelservice.datacenter.TravelDataRepository";

    private static volatile XposedInterface sApi;
    private static volatile String sLastListHash = "";
    private static volatile long sLastUnchangedLogAt = 0L;
    private static volatile boolean sVersionLogged = false;
    /** 取证回传走单线程后台队列，避免阻塞智能助理的数据读取线程 */
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "hti-sa-evidence");
        t.setDaemon(true);
        return t;
    });

    private SmartAssistantHook() {
    }

    static void install(XposedInterface api, ClassLoader cl) {
        sApi = api;
        log("install in " + PKG);
        hookCrgtManager(api, cl);
        hookBeanDecrypt(api, cl);
        hookRepository(api, cl);
        log("smart assistant evidence hooks installed");
    }

    // ───────────────────────── crgt.h 数据管理器 ─────────────────────────

    private static void hookCrgtManager(XposedInterface api, ClassLoader cl) {
        Class<?> c;
        try {
            c = cl.loadClass(CRGT);
        } catch (Throwable t) {
            log("crgt.h class not found (版本混淆名可能已变): " + t);
            return;
        }
        int hooked = 0;
        for (Method m : c.getDeclaredMethods()) {
            try {
                String name = m.getName();
                Class<?>[] p = m.getParameterTypes();
                if ("d".equals(name) && p.length == 0 && List.class.isAssignableFrom(m.getReturnType())) {
                    m.setAccessible(true);
                    api.hook(m).intercept(chain -> {
                        Object out = chain.proceed();
                        try {
                            onReadList(chain.getThisObject(), out);
                        } catch (Throwable t) {
                            log("d() evidence fail: " + t);
                        }
                        return out;
                    });
                    hooked++;
                    log("hooked crgt.h.d() 读库解密入口");
                } else if ("f".equals(name) && p.length == 1 && p[0] == List.class
                        && m.getReturnType() == void.class) {
                    m.setAccessible(true);
                    api.hook(m).intercept(chain -> {
                        Object out = chain.proceed();
                        try {
                            Object self = chain.getThisObject();
                            Object savedObj = chain.getArg(0);
                            JSONObject ev = event("save");
                            ev.put("count", savedObj instanceof List ? ((List<?>) savedObj).size() : 0);
                            sendEvent(ev);
                            // 写库后主动重读一次解密列表，验证最新字段（触发 d() Hook）
                            Method d = self.getClass().getDeclaredMethod("d");
                            d.setAccessible(true);
                            d.invoke(self);
                        } catch (Throwable t) {
                            log("f() evidence fail: " + t);
                        }
                        return out;
                    });
                    hooked++;
                    log("hooked crgt.h.f(List) 写库入口");
                } else if ("i".equals(name) && p.length == 5) {
                    m.setAccessible(true);
                    api.hook(m).intercept(chain -> {
                        try {
                            JSONObject ev = event("push");
                            ev.put("detailId", strArg(chain.getArg(0)));
                            ev.put("eventId", strArg(chain.getArg(1)));
                            ev.put("statusId", strArg(chain.getArg(2)));
                            ev.put("eventEndTime", strArg(chain.getArg(3)));
                            sendEvent(ev);
                        } catch (Throwable t) {
                            log("i() evidence fail: " + t);
                        }
                        return chain.proceed();
                    });
                    hooked++;
                    log("hooked crgt.h.i(...) deal12306Push");
                } else if ("g".equals(name) && p.length == 2 && Modifier.isStatic(m.getModifiers())) {
                    m.setAccessible(true);
                    api.hook(m).intercept(chain -> {
                        try {
                            sendEvent(event("sync"));
                        } catch (Throwable ignored) {
                        }
                        return chain.proceed();
                    });
                    hooked++;
                    log("hooked crgt.h.g(...) syncPushMessage");
                } else if ("e".equals(name) && p.length == 0
                        && m.getReturnType().getSimpleName().equals("TravelCpBindInfo")) {
                    m.setAccessible(true);
                    api.hook(m).intercept(chain -> {
                        Object out = chain.proceed();
                        try {
                            JSONObject ev = event("bind");
                            ev.put("info", dumpGetters(out));
                            sendEvent(ev);
                        } catch (Throwable t) {
                            log("e() evidence fail: " + t);
                        }
                        return out;
                    });
                    hooked++;
                    log("hooked crgt.h.e() 绑定状态");
                }
            } catch (Throwable t) {
                log("hook crgt.h." + m.getName() + " fail: " + t);
            }
        }
        if (hooked == 0) {
            log("crgt.h 没有任何方法命中——混淆名已变，依赖 bean 兜底 Hook");
        }
    }

    /** d() 返回后：全量字段取证（变更才回传主 App，未变更只留 logcat 心跳） */
    private static void onReadList(Object self, Object result) throws Exception {
        logVersionOnce();
        if (!(result instanceof List)) {
            log("d() 返回非 List: " + (result == null ? "null" : result.getClass().getName()));
            return;
        }
        List<?> list = (List<?>) result;
        JSONArray items = new JSONArray();
        StringBuilder fp = new StringBuilder();
        for (Object item : list) {
            JSONObject o = dumpTravel(item);
            items.put(o);
            fp.append(o.optString("eventId")).append('|')
                    .append(o.optString("statusId")).append('|')
                    .append(o.optString("gate")).append('|')
                    .append(o.optString("seatNumber")).append('|')
                    .append(o.optString("depTime")).append('|')
                    .append(o.optString("arrTime")).append('|')
                    .append(o.optString("delayDesc")).append(';');
        }
        String hash = fp.toString();
        if (hash.equals(sLastListHash)) {
            long now = System.currentTimeMillis();
            if (now - sLastUnchangedLogAt > 30_000L) {
                sLastUnchangedLogAt = now;
                log("d() 列表未变化 count=" + list.size());
            }
            return;
        }
        sLastListHash = hash;
        JSONObject root = new JSONObject();
        root.put("v", 1);
        root.put("type", "list");
        root.put("source", "crgt.h.d");
        root.put("ts", System.currentTimeMillis());
        root.put("count", list.size());
        root.put("items", items);
        String json = root.toString();
        log("d() 取证 count=" + list.size() + " json=" + json);
        Context ctx = context();
        IO.execute(() -> BridgeSender.sendTrain(ctx, json));
    }

    // ───────────────────────── bean 解密兜底 ─────────────────────────

    private static void hookBeanDecrypt(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> c = cl.loadClass(BEAN);
            Method m = c.getDeclaredMethod("decryptPersonalInfo");
            m.setAccessible(true);
            api.hook(m).intercept(chain -> {
                Object out = chain.proceed();
                try {
                    logVersionOnce();
                    JSONObject o = dumpTravel(chain.getThisObject());
                    JSONObject root = new JSONObject();
                    root.put("v", 1);
                    root.put("type", "item");
                    root.put("source", "bean.decrypt");
                    root.put("ts", System.currentTimeMillis());
                    root.put("item", o);
                    String json = root.toString();
                    log("decrypt 取证 " + o.optString("trainNo") + " "
                            + o.optString("depStation") + "→" + o.optString("arrStation")
                            + " status=" + o.optString("statusId"));
                    Context ctx = context();
                    IO.execute(() -> BridgeSender.sendTrain(ctx, json));
                } catch (Throwable t) {
                    log("decrypt evidence fail: " + t);
                }
                return out;
            });
            log("hooked CrgtTravelInfo.decryptPersonalInfo() 兜底");
        } catch (Throwable t) {
            log("bean decrypt hook fail: " + t);
        }
    }

    // ───────────────────────── 仓库层调用观测 ─────────────────────────

    private static void hookRepository(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> c = cl.loadClass(REPO);
            for (Method m : c.getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length != 3) continue;
                String label = null;
                if ("f".equals(m.getName()) && p[0] == Context.class) {
                    label = "getAllTravelViewList";
                } else if ("g".equals(m.getName()) && p[1] == List.class) {
                    label = "getLocalAndCrgtData";
                }
                if (label == null) continue;
                final String tag = label;
                m.setAccessible(true);
                api.hook(m).intercept(chain -> {
                    try {
                        JSONObject ev = event("repo");
                        ev.put("entry", tag);
                        sendEvent(ev);
                    } catch (Throwable ignored) {
                    }
                    return chain.proceed();
                });
                log("hooked TravelDataRepository." + m.getName() + " (" + label + ")");
            }
        } catch (Throwable t) {
            log("repository hook fail: " + t);
        }
    }

    // ───────────────────────── 字段提取 ─────────────────────────

    /** CrgtTravelInfo 全字段快照（passengerName 脱敏，其余原值——验证解密是否成功） */
    private static JSONObject dumpTravel(Object item) throws Exception {
        JSONObject o = new JSONObject();
        if (item == null) return o;
        o.put("bean", item.getClass().getName());
        String[] keys = {"eventId", "activityId", "trainNo", "trainType",
                "depStation", "arrStation", "depTime", "arrTime", "detailTime", "eventEndTime",
                "gate", "waitingRoom", "platform", "exit", "seatNumber",
                "statusId", "statusName", "ticketStatus", "delayDesc", "timeDesc"};
        for (String k : keys) {
            o.put(k, str(item, "get" + Character.toUpperCase(k.charAt(0)) + k.substring(1)));
        }
        String name = str(item, "getPassengerName");
        o.put("passengerName", name.isEmpty() ? "" : name.charAt(0) + "**");
        o.put("encodeFlag", intVal(item, "getEncodeFlag"));
        o.put("travelType", intVal(item, "getTravelType"));
        o.put("travelSource", intVal(item, "getTravelSource"));
        o.put("startTravelTime", longVal(item, "startTravelTime"));
        o.put("arriveTime", longVal(item, "arriveTime"));
        // 按钮（乘车码/订酒店/订餐）与跳转链接存在性
        JSONArray buttons = new JSONArray();
        Object bs = callGetter(item, "getButtons");
        if (bs instanceof List) {
            for (Object b : (List<?>) bs) {
                buttons.put(str(b, "getName"));
            }
        }
        o.put("buttons", buttons);
        o.put("actionButton", str(callGetter(item, "getActionButton"), "getName"));
        o.put("hasJumpLink", callGetter(item, "getJumpLink") != null);
        return o;
    }

    /** 通用 getter dump（绑定状态等未知 bean 用） */
    private static JSONObject dumpGetters(Object obj) {
        JSONObject o = new JSONObject();
        if (obj == null) return o;
        try {
            o.put("bean", obj.getClass().getName());
            for (Method m : obj.getClass().getMethods()) {
                if (m.getParameterCount() != 0 || !m.getName().startsWith("get")) continue;
                if ("getClass".equals(m.getName())) continue;
                Class<?> r = m.getReturnType();
                if (r == String.class || r == int.class || r == Integer.class
                        || r == long.class || r == Long.class
                        || r == boolean.class || r == Boolean.class) {
                    try {
                        m.setAccessible(true);
                        Object v = m.invoke(obj);
                        o.put(m.getName().substring(3), v == null ? "" : String.valueOf(v));
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return o;
    }

    private static JSONObject event(String type) throws Exception {
        logVersionOnce();
        JSONObject o = new JSONObject();
        o.put("v", 1);
        o.put("type", type);
        o.put("ts", System.currentTimeMillis());
        return o;
    }

    private static void sendEvent(JSONObject ev) {
        try {
            String json = ev.toString();
            log("event " + json);
            Context ctx = context();
            IO.execute(() -> BridgeSender.sendSaEvent(ctx, json));
        } catch (Throwable ignored) {
        }
    }

    private static void logVersionOnce() {
        if (sVersionLogged) return;
        Context ctx = context();
        if (ctx == null) return;
        try {
            android.content.pm.PackageInfo pi = ctx.getPackageManager().getPackageInfo(PKG, 0);
            log("host version " + pi.versionName + " vc=" + pi.getLongVersionCode());
            sVersionLogged = true;
        } catch (Throwable ignored) {
        }
    }

    private static String strArg(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String str(Object obj, String getter) {
        Object v = callGetter(obj, getter);
        return v == null ? "" : String.valueOf(v);
    }

    private static int intVal(Object obj, String getter) {
        Object v = callGetter(obj, getter);
        return v instanceof Number ? ((Number) v).intValue() : -1;
    }

    private static long longVal(Object obj, String getter) {
        Object v = callGetter(obj, getter);
        return v instanceof Number ? ((Number) v).longValue() : -1L;
    }

    private static Object callGetter(Object obj, String name) {
        if (obj == null) return null;
        Class<?> c = obj.getClass();
        while (c != null) {
            try {
                Method m = c.getDeclaredMethod(name);
                m.setAccessible(true);
                return m.invoke(obj);
            } catch (NoSuchMethodException e) {
                c = c.getSuperclass();
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    private static Context context() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Application) return (Application) app;
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** logcat + LSPosed 双通道日志（本进程不走 HookRoot，sApi 独立持有） */
    private static void log(String msg) {
        Log.i(TAG, msg);
        if (sApi != null) {
            try {
                sApi.log(Log.INFO, TAG, msg);
            } catch (Throwable ignored) {
            }
        }
    }
}