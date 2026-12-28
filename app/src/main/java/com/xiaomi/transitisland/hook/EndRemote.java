package com.xiaomi.transitisland.hook;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.libxposed.api.XposedInterface;

/**
 * v1.6.67：地图 App 进程内的「反向结束导航」通道。
 *
 * 背景：超级岛/通知/小组件/主页卡上的「结束行程」以前只撤自己的岛
 * （百度还额外发一条显式广播给 GalaxyProvider，但随百度版本变化已失效），
 * 地图 App 内的导航仍在继续，两条链路不同步。
 *
 * 本类在每个被 hook 的地图进程内（高德 / 百度）动态注册一个广播接收器，
 * 只接受持有本项目 signature 权限 com.xiaomi.transitisland.permission.END_MAP_NAVI
 * 的发送方（即本项目主 App），收到后：
 *  - 百度：先走内部结束（BaiduSession.requestEnd），失败再走界面兜底；
 *  - 高德：高德没有公开的结束导航 API，走「界面兜底」——在主线程按阶段
 *    枚举本进程所有窗口（Activity 窗口 + Dialog 窗口）中的可见控件，
 *    找到「结束导航 / 退出导航 / 结束全程」等文案或 exit/quit 类 id 的按钮
 *    直接 performClick()；找不到再做一次 onBackPressed()（高德导航页返回
 *    即退出导航，有确认弹窗时下一阶段点掉「退出」）。
 *
 * 版本无关性：不依赖任何混淆类名，只依赖文案与控件 id 语义，
 * 高德小版本更新一般不会破坏；每阶段都打 HTI-link 日志便于真机迭代。
 */
public final class EndRemote {

    /** 主 App → 地图进程的结束指令 */
    public static final String ACTION_END_MAP_NAVI =
            "com.xiaomi.transitisland.action.END_MAP_NAVI";
    /** signature 权限：只有同签名（本项目）能发这条指令 */
    public static final String PERM_END_MAP_NAVI =
            "com.xiaomi.transitisland.permission.END_MAP_NAVI";
    public static final String EXTRA_SOURCE = "source";

    private static final Handler MH = new Handler(Looper.getMainLooper());
    private static final List<WeakReference<Activity>> ACTS = new ArrayList<>();
    private static final List<WeakReference<Dialog>> DLGS = new ArrayList<>();
    private static volatile Activity topAct;
    private static volatile boolean sRegistered;
    /** 是否已经点中过「结束导航」类按钮（点中后只处理确认弹窗，不再乱点/返回） */
    private static volatile boolean sClickedNavi;
    /** v1.6.70：这次结束流程里是否是我们把地图任务强行拉到前台的 */
    private static volatile boolean sBroughtFront;
    /** 是否已经完成「结束 → 回桌面」动作，避免重复 home */
    private static volatile boolean sReturnedHome;
    private static volatile String sPkg = "";

    /** 退导航文案（按优先级，分越高越优先）
     *  v1.6.72：加入百度导航页右下角的「关闭导航」——百度（公交/地铁，百度地图 22.x
     *  实测）退导航按钮文案是「关闭导航」，点一次直接结束导航会话并回到方案页
     *  （按钮回落「开始导航」），比返回键可靠；高德那边仍是「结束导航」，优先级
     *  更高，两个 App 共用同一张词表不会互相误点。 */
    private static final String[] NAVI_EXIT = {
            "结束导航", "退出导航", "关闭导航", "结束引导", "结束行程", "退出全程", "结束本次导航"
    };
    /** 确认弹窗里的肯定按钮文案 */
    private static final String[] DIALOG_OK = {
            "退出", "结束", "确定", "确认"
    };
    /** 绝不能点的文案（避免把导航「继续」下去或误点取消） */
    private static final String[] DENY = {
            "继续导航", "继续", "取消", "再想想", "不退出", "留在导航", "稍后"
    };

    private EndRemote() {
    }

    /** HookRoot.install 时调用：只挂 Dialog.show（拿到确认弹窗的 DecorView） */
    static void install(XposedInterface api, ClassLoader cl) {
        try {
            Class<?> d = Class.forName("android.app.Dialog", false, cl);
            java.lang.reflect.Method show = d.getDeclaredMethod("show");
            show.setAccessible(true);
            api.hook(show).intercept(chain -> {
                Object out = chain.proceed();
                try {
                    Object self = selfOf(chain);
                    if (self instanceof Dialog) {
                        synchronized (DLGS) {
                            DLGS.add(new WeakReference<>((Dialog) self));
                            if (DLGS.size() > 12) DLGS.remove(0);
                        }
                    }
                } catch (Throwable ignored) {
                }
                return out;
            });
            HookRoot.log("EndRemote: Dialog.show hooked");
        } catch (Throwable t) {
            HookRoot.log("EndRemote: dialog hook fail: " + t);
        }
    }

    /** 捕获到地图 App Application 后调用：注册活动栈、动态接收器 */
    static void attach(Application app) {
        if (app == null) return;
        try {
            sPkg = app.getPackageName();
        } catch (Throwable ignored) {
        }
        try {
            app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override
                public void onActivityCreated(Activity a, Bundle b) {
                    trackAct(a);
                }

                @Override
                public void onActivityStarted(Activity a) {
                }

                @Override
                public void onActivityResumed(Activity a) {
                    topAct = a;
                    trackAct(a);
                }

                @Override
                public void onActivityPaused(Activity a) {
                }

                @Override
                public void onActivityStopped(Activity a) {
                }

                @Override
                public void onActivitySaveInstanceState(Activity a, Bundle b) {
                }

                @Override
                public void onActivityDestroyed(Activity a) {
                    synchronized (ACTS) {
                        for (int i = ACTS.size() - 1; i >= 0; i--) {
                            Activity x = ACTS.get(i).get();
                            if (x == null || x == a) ACTS.remove(i);
                        }
                    }
                    if (topAct == a) topAct = null;
                }
            });
        } catch (Throwable t) {
            HookRoot.log("EndRemote: lifecycle fail: " + t);
        }
        register(app);
    }

    /**
     * v1.6.68：只有地图 App 的「主进程」才跑界面脚本。
     * 高德/百度都有 :locationservice、:widgetProvider 等辅助进程，它们没有界面，
     * 之前每个进程都注册接收器、各自跑一遍脚本，日志全是 no candidate 噪声。
     */
    private static boolean isMainProcess() {
        try {
            String pn = Application.getProcessName();
            if (pn != null) return pn.equals(sPkg);
        } catch (Throwable ignored) {
        }
        return true;
    }

    /** 广播接收器：只接受持有本项目 signature 权限的发送方 */
    private static void register(Context app) {
        if (sRegistered) return;
        if (!isMainProcess()) {
            HookRoot.log("EndRemote: 非主进程跳过注册 pkg=" + sPkg);
            return;
        }
        try {
            IntentFilter f = new IntentFilter(ACTION_END_MAP_NAVI);
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) {
                    String act = i == null ? null : i.getAction();
                    String src = i == null ? "" : i.getStringExtra(EXTRA_SOURCE);
                    HookRoot.log("EndRemote: recv act=" + act + " src=" + src);
                    if (ACTION_END_MAP_NAVI.equals(act)) {
                        start(c);
                    }
                }
            };
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(r, f, PERM_END_MAP_NAVI, null, Context.RECEIVER_EXPORTED);
            } else {
                app.registerReceiver(r, f, PERM_END_MAP_NAVI, null);
            }
            sRegistered = true;
            HookRoot.log("EndRemote: receiver registered pkg=" + sPkg);
        } catch (Throwable t) {
            HookRoot.log("EndRemote: register fail: " + t);
        }
    }

    /** 收到结束指令 */
    private static void start(Context c) {
        String pkg = sPkg;
        if (pkg.isEmpty() && c != null) {
            try {
                pkg = c.getPackageName();
            } catch (Throwable ignored) {
            }
        }
        if (!isMainProcess()) {
            HookRoot.log("EndRemote: 非主进程忽略结束指令 pkg=" + pkg);
            return;
        }
        sClickedNavi = false;
        sReturnedHome = false;
        if ("com.baidu.BaiduMap".equals(pkg)) {
            boolean ok = false;
            try {
                ok = BaiduSession.requestEnd();
            } catch (Throwable t) {
                HookRoot.log("EndRemote: baidu requestEnd throw: " + t);
            }
            HookRoot.log("EndRemote: baidu internal end=" + ok + " → 仍走界面兜底确认");
            // v1.6.71：百度内部接口返回 true 不代表导航真的结束（版本漂移时常见假成功），
            // 一律再跑一遍界面脚本：按钮已不在就只打日志，不会乱点。
            runScript("baidu", true);
        } else {
            HookRoot.log("EndRemote: amap → UI end script");
            runScript("amap", true);
        }
    }

    /**
     * v1.6.70：真机结论——地图 App 在后台（非前台任务）时，高德对
     * performClick / 注入触摸一律不响应，而返回键只会收起导航页、
     * 导航会话仍在后台继续发帧（岛过 12s 抑制期又会弹回来）。
     * 唯一可靠的结束路径是：把地图任务调到前台，再点「结束导航」
     * （实测前台点一次即结束，按钮回到「开始导航」）。
     *
     * 于是脚本分两段：
     *  A. 后台先试一次点击（部分机型/场景可能直接成功）；
     *  B. 仍在导航 → moveTaskToFront 把地图任务拉到前台 → 再点；
     *     结束成功后若这次是我们强行拉前台的，用 HOME 把用户送回桌面。
     */
    private static void runScript(final String tag, final boolean allowBack) {
        sBroughtFront = false;
        STRICT = false;
        MH.postDelayed(() -> {
            logScan(tag + "/p0");
            clickBest(45, tag + "/p0", false);
        }, 0);
        MH.postDelayed(() -> {
            if (hasExit()) {
                HookRoot.log("EndRemote[" + tag + "/p1]: 后台点击未结束，改为把地图任务调前台");
                bringToFront(tag + "/p1");
            } else {
                HookRoot.log("EndRemote[" + tag + "/p1]: 退导航按钮已消失，视为结束成功");
            }
        }, 700);
        MH.postDelayed(() -> {
            STRICT = true;   // 已在前台，只认真正显示在屏幕上的控件
            if (hasExit()) clickBest(45, tag + "/p2", false);
            else onEnded(tag + "/p2");
        }, 1800);
        MH.postDelayed(() -> {
            if (hasExit()) {
                clickBest(45, tag + "/p3", false);
                clickBest(65, tag + "/p3d", true);
            } else {
                onEnded(tag + "/p3");
            }
        }, 2600);
        MH.postDelayed(() -> {
            if (hasExit()) {
                HookRoot.log("EndRemote[" + tag + "/p4]: 前台点击仍未结束");
                if (allowBack) backPress(tag + "/p4");
            } else {
                onEnded(tag + "/p4");
            }
        }, 3600);
        MH.postDelayed(() -> logScan(tag + "/final"), 4800);
    }

    /** 判定已结束：若这次是我们强行把地图拉前台的，结束完把用户送回桌面 */
    private static void onEnded(String phase) {
        HookRoot.log("EndRemote[" + phase + "]: 结束导航成功");
        if (!sBroughtFront || sReturnedHome) return;
        sReturnedHome = true;
        MH.postDelayed(() -> {
            Activity a = topAct;
            if (a == null) return;
            try {
                Intent home = new Intent(Intent.ACTION_MAIN);
                home.addCategory(Intent.CATEGORY_HOME);
                home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.startActivity(home);
                HookRoot.log("EndRemote: 已结束，回到桌面");
            } catch (Throwable t) {
                HookRoot.log("EndRemote: go home fail " + t);
            }
        }, 500);
    }

    /**
     * 把本进程的任务调到前台：高德/百度都声明了 android.permission.REORDER_TASKS
     * （真机 dumpsys 已确认 granted=true），moveTaskToFront 不需要任何运行时授权，
     * 也不会触发 Android 12+ 的后台启动 Activity 限制。
     */
    private static void bringToFront(String phase) {
        Activity a = topAct;
        if (a == null) {
            HookRoot.log("EndRemote[" + phase + "]: 无可拉起的 activity");
            return;
        }
        try {
            int tid = a.getTaskId();
            android.app.ActivityManager am =
                    (android.app.ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE);
            am.moveTaskToFront(tid, android.app.ActivityManager.MOVE_TASK_NO_USER_ACTION);
            sBroughtFront = true;
            HookRoot.log("EndRemote[" + phase + "]: moveTaskToFront task=" + tid);
            return;
        } catch (Throwable t) {
            HookRoot.log("EndRemote[" + phase + "]: moveTaskToFront fail " + t);
        }
        try {
            Intent i = new Intent(a, a.getClass());
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            a.startActivity(i);
            sBroughtFront = true;
            HookRoot.log("EndRemote[" + phase + "]: startActivity 兜底拉起");
        } catch (Throwable t) {
            HookRoot.log("EndRemote[" + phase + "]: 拉起失败 " + t);
        }
    }

    /** 当前窗口里是否还有「结束导航/退出导航」这类按钮 */
    private static boolean hasExit() {
        for (View root : roots(false)) {
            Cand c = scanView(root);
            if (c != null && c.score >= 90) return true;
        }
        return false;
    }

    /** 在窗口里找最佳候选并点击；返回是否点中 */
    private static boolean clickBest(int minScore, String phase, boolean dialogsOnly) {
        List<View> roots = roots(dialogsOnly);
        Cand best = null;
        for (View root : roots) {
            Cand c = scanView(root);
            if (c != null && c.score >= minScore && (best == null || c.score >= best.score)) {
                best = c;
            }
        }
        if (best == null) {
            HookRoot.log("EndRemote[" + phase + "]: no candidate (roots=" + roots.size() + ")");
            return false;
        }
        boolean ok = clickUp(best);
        if (ok && best.score >= 90) {
            sClickedNavi = true;
        }
        return ok;
    }

    private static void backPress(String phase) {
        Activity a = topAct;
        if (a == null) {
            HookRoot.log("EndRemote[" + phase + "]: no resumed activity");
            return;
        }
        final Activity act = a;
        try {
            HookRoot.log("EndRemote[" + phase + "]: onBackPressed on " + act.getClass().getName());
            act.runOnUiThread(() -> {
                try {
                    act.onBackPressed();
                } catch (Throwable t) {
                    HookRoot.log("EndRemote[" + phase + "]: back fail " + t);
                }
            });
        } catch (Throwable t) {
            HookRoot.log("EndRemote[" + phase + "]: back throw " + t);
        }
    }

    // ───────────────────────── 窗口 / 控件遍历 ─────────────────────────

    private static List<View> roots(boolean dialogsOnly) {
        List<View> out = new ArrayList<>();
        synchronized (DLGS) {
            for (int i = DLGS.size() - 1; i >= 0; i--) {
                Dialog d = DLGS.get(i).get();
                if (d == null) {
                    DLGS.remove(i);
                    continue;
                }
                if (!d.isShowing()) continue;
                try {
                    View dv = d.getWindow() == null ? null : d.getWindow().peekDecorView();
                    if (dv != null) out.add(dv);
                } catch (Throwable ignored) {
                }
            }
        }
        if (!dialogsOnly) {
            List<Activity> acts = new ArrayList<>();
            Activity t = topAct;
            if (t != null) acts.add(t);
            synchronized (ACTS) {
                for (int i = ACTS.size() - 1; i >= 0 && acts.size() < 3; i--) {
                    Activity a = ACTS.get(i).get();
                    if (a != null && a != t) acts.add(a);
                }
            }
            for (int i = acts.size() - 1; i >= 0; i--) {
                try {
                    Activity a = acts.get(i);
                    View dv = a.getWindow() == null ? null : a.getWindow().peekDecorView();
                    if (dv != null) out.add(0, dv);
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
    }

    private static Cand scanView(View v) {
        if (v == null) return null;
        Cand best = null;
        try {
            if (visibleInTree(v)) {
                best = scoreOf(v);
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                int n = g.getChildCount();
                for (int i = 0; i < n; i++) {
                    Cand c = scanView(g.getChildAt(i));
                    if (c != null && (best == null || c.score > best.score)) best = c;
                }
            }
        } catch (Throwable ignored) {
        }
        return best;
    }

    /**
     * v1.6.68：地图 App 在后台时 Activity 窗口不可见，isShown() 全为 false，
     * 导致脚本一个候选都找不到（日志 "no candidate"）。这里改成只看控件自身
     * 可见性 + 已测量出宽高，后台也能定位到「结束导航」这类按钮。
     * v1.6.70：把地图拉到前台之后改用 strict 模式（额外要求 isShown），
     * 否则会点到页面上已隐藏/离屏的同名残留控件（点了被消费但没反应）。
     */
    private static volatile boolean STRICT;

    private static boolean visibleInTree(View v) {
        try {
            if (v.getVisibility() != View.VISIBLE) return false;
            if (v.getWidth() <= 0 || v.getHeight() <= 0) return false;
            if (STRICT && !v.isShown()) return false;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Cand scoreOf(View v) {
        String t = textOf(v);
        String d = descOf(v);
        if (t.length() > 18) t = "";
        if (d.length() > 18) d = "";
        String probe = t + "|" + d;
        if (probe.length() <= 1) {
            // 无文字时只看 id 语义
        } else {
            for (String k : DENY) {
                if (probe.contains(k)) return null;
            }
        }
        int sc = 0;
        String label = "";
        String low = probe.toLowerCase(Locale.US);
        for (int i = 0; i < NAVI_EXIT.length; i++) {
            String k = NAVI_EXIT[i];
            if (t.contains(k) || d.contains(k) || low.contains(k.toLowerCase(Locale.US))) {
                sc = 100 - i * 3;
                label = k;
                break;
            }
        }
        if (sc == 0) {
            for (String k : DIALOG_OK) {
                if (t.equals(k) || d.equals(k)) {
                    sc = 70;
                    label = k;
                    break;
                }
            }
        }
        if (sc == 0) {
            String id = idOf(v);
            if (id.length() > 0) {
                String lid = id.toLowerCase(Locale.US);
                // v1.6.72：去掉泛化的 "close" ——百度首页/导航页里广告条的关闭按钮
                // 就是 #yellow_banner_close，旧规则会误点它（真机日志实测），
                // 真正的退导航控件靠文案命中，id 兜底只认导航语义。
                if (lid.contains("exit") || lid.contains("quit") || lid.contains("navi_end")
                        || lid.contains("end_navi") || lid.contains("navi_close")
                        || lid.contains("close_navi")) {
                    sc = 45;
                    label = "#" + id;
                }
            }
        }
        if (sc == 0) return null;
        return new Cand(v, label, sc, t);
    }

    private static boolean clickUp(Cand c) {
        View target = c.v;
        View cur = target;
        for (int i = 0; i < 6 && cur != null; i++) {
            if (cur.isClickable()) break;
            android.view.ViewParent p = cur.getParent();
            cur = p instanceof View ? (View) p : null;
        }
        boolean ok = false;
        // v1.6.70：退导航按钮（score>=90）优先「真实触摸注入」——真机上
        // performClick 虽然返回 true，但高德 Dt 控件的点击逻辑挂在触摸链上，
        // 走 performClick 只会命中别的监听、导航不会真的结束（实测）。
        if (c.score >= 90) {
            View tv = cur != null ? cur : target;
            ok = touchClick(tv);
            if (!ok && tv != target) ok = touchClick(target);
        }
        if (!ok && cur != null && cur.isClickable()) {
            try {
                ok = cur.performClick();
            } catch (Throwable t) {
                HookRoot.log("EndRemote: performClick throw " + t);
            }
            if (!ok) {
                try {
                    cur.callOnClick();
                } catch (Throwable ignored) {
                }
            }
        }
        if (!ok) {
            View tv = cur != null ? cur : target;
            ok = touchClick(tv);
            if (!ok && tv != target) ok = touchClick(target);
        }
        HookRoot.log("EndRemote: click " + c.label + " on " + (cur == null ? "null" : cur.getClass().getSimpleName())
                + " text=" + c.text + " score=" + c.score + " ok=" + ok);
        return ok;
    }

    /** 在控件中心注入一次真实触摸（down/up），返回是否被消费 */
    private static boolean touchClick(View v) {
        if (v == null) return false;
        try {
            long now = android.os.SystemClock.uptimeMillis();
            int[] loc = new int[2];
            int[] rootLoc = new int[2];
            v.getLocationOnScreen(loc);
            View root = v.getRootView();
            if (root == null) return false;
            root.getLocationOnScreen(rootLoc);
            float x = loc[0] - rootLoc[0] + v.getWidth() / 2f;
            float y = loc[1] - rootLoc[1] + v.getHeight() / 2f;
            HookRoot.log("EndRemote: touchTarget " + v.getClass().getSimpleName() + " w=" + v.getWidth()
                    + " h=" + v.getHeight() + " screen=" + loc[0] + "," + loc[1]
                    + " center=" + (int) (loc[0] + v.getWidth() / 2f) + ","
                    + (int) (loc[1] + v.getHeight() / 2f) + " shown=" + v.isShown()
                    + " vis=" + v.getVisibility() + " focus=" + root.hasWindowFocus());
            // ① 先走完整窗口分发链（最接近真实手指点击）
            boolean r1 = dispatchTo(root, now, x, y);
            HookRoot.log("EndRemote: touchRoot consumed=" + r1 + " at " + (int) x + "," + (int) y);
            if (r1) return true;
            // ② 兜底：把事件直接发给控件自身（局部坐标，绕开窗口级拦截）
            float lx = v.getWidth() / 2f;
            float ly = v.getHeight() / 2f;
            boolean s1 = dispatchTo(v, now, lx, ly);
            HookRoot.log("EndRemote: touchLo consumed=" + s1);
            return s1;
        } catch (Throwable t) {
            HookRoot.log("EndRemote: touch fail " + t);
            return false;
        }
    }

    /**
     * 往 host 注入一组 DOWN → MOVE → UP。
     * source 必须显式设成手指触摸屏，否则部分自绘控件（高德 Dt 系列）
     * 会在入口处按事件来源过滤掉，表现为「事件被消费但什么都不发生」。
     */
    private static boolean dispatchTo(View host, long downTime, float x, float y) {
        boolean used = false;
        android.view.MotionEvent d = null;
        android.view.MotionEvent m = null;
        android.view.MotionEvent u = null;
        try {
            d = ev(downTime, downTime, android.view.MotionEvent.ACTION_DOWN, x, y);
            m = ev(downTime, downTime + 40, android.view.MotionEvent.ACTION_MOVE, x, y);
            u = ev(downTime, downTime + 80, android.view.MotionEvent.ACTION_UP, x, y);
            used = host.dispatchTouchEvent(d) || used;
            used = host.dispatchTouchEvent(m) || used;
            used = host.dispatchTouchEvent(u) || used;
        } finally {
            if (d != null) d.recycle();
            if (m != null) m.recycle();
            if (u != null) u.recycle();
        }
        return used;
    }

    private static android.view.MotionEvent ev(long downTime, long when, int action, float x, float y) {
        android.view.MotionEvent e = android.view.MotionEvent
                .obtain(downTime, when, action, x, y, 0);
        e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        return e;
    }

    /** 把当前所有窗口里可点击候选打出来（真机分析用） */
    private static void logScan(String phase) {
        try {
            List<View> roots = roots(false);
            StringBuilder sb = new StringBuilder();
            for (View r : roots) collectLog(r, sb, 0);
            HookRoot.log("EndRemote[" + phase + "]: top="
                    + (topAct == null ? "null" : topAct.getClass().getSimpleName())
                    + " roots=" + roots.size() + " cands=" + sb);
        } catch (Throwable t) {
            HookRoot.log("EndRemote[" + phase + "]: scan fail " + t);
        }
    }

    private static void collectLog(View v, StringBuilder sb, int depth) {
        if (sb.length() > 2600 || depth > 26) return;
        try {
            String t = textOf(v);
            String d = descOf(v);
            if (t.length() > 0 || d.length() > 0) {
                sb.append('{').append(v.getClass().getSimpleName());
                if (t.length() > 0) sb.append(':').append(t.length() > 14 ? t.substring(0, 14) : t);
                if (d.length() > 0) sb.append('/').append(d.length() > 10 ? d.substring(0, 10) : d);
                sb.append('}');
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) collectLog(g.getChildAt(i), sb, depth + 1);
            }
        } catch (Throwable ignored) {
        }
    }

    private static String textOf(View v) {
        if (v instanceof TextView) {
            try {
                CharSequence cs = ((TextView) v).getText();
                return cs == null ? "" : cs.toString().trim();
            } catch (Throwable ignored) {
            }
        }
        return "";
    }

    private static String descOf(View v) {
        try {
            CharSequence cs = v.getContentDescription();
            return cs == null ? "" : cs.toString().trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String idOf(View v) {
        try {
            int id = v.getId();
            if (id <= 0) return "";
            return v.getResources().getResourceEntryName(id);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static Object selfOf(Object chain) {
        try {
            java.lang.reflect.Method m = chain.getClass().getMethod("getThisObject");
            return m.invoke(chain);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void trackAct(Activity a) {
        if (a == null) return;
        synchronized (ACTS) {
            for (WeakReference<Activity> w : ACTS) {
                if (w.get() == a) return;
            }
            ACTS.add(new WeakReference<>(a));
            if (ACTS.size() > 10) ACTS.remove(0);
        }
    }

    private static final class Cand {
        final View v;
        final String label;
        final int score;
        final String text;

        Cand(View v, String label, int score, String text) {
            this.v = v;
            this.label = label;
            this.score = score;
            this.text = text;
        }
    }
}
