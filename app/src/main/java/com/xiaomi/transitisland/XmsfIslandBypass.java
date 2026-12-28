package com.xiaomi.transitisland;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.IBinder;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;
import rikka.shizuku.ShizukuRemoteProcess;
import rikka.shizuku.SystemServiceHelper;

/**
 * v1.0：Shizuku 绕过小米超级岛云端白名单。
 *
 * 原理：HyperOS SystemUI 判断"包名是否在焦点通知云端白名单"依赖
 * com.xiaomi.xmsf（小米服务框架）从云端同步的白名单数据。本类在发布
 * 焦点通知前，通过 Shizuku 授权临时把 com.xiaomi.xmsf 断网，使云端
 * 白名单校验失效（系统走本地降级/放行），在断网窗口内立即发布通知上岛，
 * 随后恢复 xmsf 联网。
 *
 * 断网实现（v1.0 第二版，移植 limczhh/HyperLyric 弹性反射方案）：
 *  1) 隐藏接口反射（ShizukuBinderWrapper 提权）：弹性匹配方法签名——
 *     链参数同时尝试 int 9（FIREWALL_CHAIN_OEM_DENY）与 String "oem_deny"，
 *     方法名尝试 setFirewallChainEnabled / setUidFirewallRule / setFirewallUidRule，
 *     后端尝试 Connectivity 与 NetworkManagement 两个系统服务。
 *     （此前固定 (int,boolean) 签名在 HyperOS 上 NoSuchMethodException，
 *     导致断网动作未真正执行。）
 *  2) 备选：cmd connectivity 命令（新系统接口）
 *
 * 适用场景：无 root、无 Xposed 模块，但已安装 Shizuku（ADB/无线调试授权）
 * 的设备；设置页可切换"模块解锁白名单 / Shizuku 授权"两种方式。
 */
public final class XmsfIslandBypass {

    private static final String XMSF_PACKAGE = "com.xiaomi.xmsf";
    /** IConnectivityManager FIREWALL_CHAIN_OEM_DENY */
    private static final int FIREWALL_CHAIN_OEM_DENY = 9;
    private static final int RULE_ALLOW = 0;
    private static final int RULE_DENY = 2;

    private static final Object LOCK = new Object();

    private XmsfIslandBypass() {}

    // ── Shizuku 状态 ───────────────────────────────────────

    /** Shizuku 服务是否在运行 */
    public static boolean isShizukuRunning() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Shizuku 是否已授权（运行中且权限已授予） */
    public static boolean isShizukuReady() {
        try {
            return isShizukuRunning()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 请求 Shizuku 授权（结果在 Activity.onRequestPermissionsResult 中返回） */
    public static boolean requestPermission(int requestCode) {
        try {
            if (!isShizukuRunning()) return false;
            Shizuku.requestPermission(requestCode);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 打开 Shizuku 管理器（未安装 Shizuku 时引导用户安装） */
    public static boolean openShizukuManager(Context context) {
        try {
            Intent intent = context.getPackageManager().getLaunchIntentForPackage(
                    "moe.shizuku.privileged.api");
            if (intent == null) {
                intent = new Intent("moe.shizuku.manager.MANAGE_APPLICATIONS")
                        .setPackage("moe.shizuku.privileged.api");
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 按当前设置执行"断 xmsf 网 → 发布通知 → 恢复联网"。
     * @param enabled 是否启用 Shizuku 绕过（设置页选择 Shizuku 授权时 true）
     * @param block   通知发布动作
     */
    public static void runWithBypass(Context context, boolean enabled, Runnable block) {
        if (block == null) return;
        if (!enabled) {
            block.run();
            return;
        }
        if (!isShizukuReady()) {
            AppLog.w("XmsfIslandBypass: 已选 Shizuku 但未授权，直接发布通知（无法上岛）");
            block.run();
            return;
        }
        synchronized (LOCK) {
            AppLog.i("XmsfIslandBypass: 1/3 断开 com.xiaomi.xmsf 联网");
            boolean disconnected = setXmsfNetworkingEnabled(context, false);
            if (!disconnected) {
                AppLog.w("XmsfIslandBypass: 断开 xmsf 联网失败，直接发布通知");
                block.run();
                return;
            }
            try {
                // 断网后短暂等待，让 xmsf / SystemUI 感知断网状态（白名单查询走降级路径）
                Thread.sleep(250);
                AppLog.i("XmsfIslandBypass: 2/3 断网窗口内发布焦点通知");
                block.run();
                // 保持断网窗口稍长，避免 SystemUI 异步查询时网络已恢复
                Thread.sleep(800);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                AppLog.i("XmsfIslandBypass: 3/3 恢复 com.xiaomi.xmsf 联网");
                setXmsfNetworkingEnabled(context, true);
            }
        }
    }

    // ── 断网实现 ───────────────────────────────────────────

    private static boolean setXmsfNetworkingEnabled(Context context, boolean enabled) {
        if (setByConnectivityBinder(context, enabled)) return true;
        return setByConnectivityCommand(context, enabled);
    }

    /**
     * 隐藏接口反射（弹性签名，移植 HyperLyric）：
     * 后端 = Connectivity + NetworkManagement；链参数 = int 9 / String "oem_deny"；
     * 方法名 = setFirewallChainEnabled + setUidFirewallRule / setFirewallUidRule。
     */
    private static boolean setByConnectivityBinder(Context context, boolean enabled) {
        try {
            int uid = context.getPackageManager().getPackageUid(XMSF_PACKAGE, 0);
            if (uid <= 0) return false;
            int rule = enabled ? RULE_ALLOW : RULE_DENY;
            Object[] chains = new Object[]{FIREWALL_CHAIN_OEM_DENY, "oem_deny"};
            String[] backends = new String[]{
                    "android.net.IConnectivityManager$Stub", "connectivity",
                    "android.os.INetworkManagementService$Stub", "network_management"
            };
            List<String> failures = new ArrayList<>();
            for (int b = 0; b < backends.length; b += 2) {
                String stubClass = backends[b];
                String svcName = backends[b + 1];
                try {
                    IBinder raw = SystemServiceHelper.getSystemService(svcName);
                    if (raw == null) {
                        failures.add(svcName + " binder null");
                        continue;
                    }
                    Object service = Class.forName(stubClass)
                            .getMethod("asInterface", IBinder.class)
                            .invoke(null, new ShizukuBinderWrapper(raw));
                    Throwable last = null;
                    for (Object chain : chains) {
                        try {
                            if (!enabled) {
                                callResilient(service, new String[]{"setFirewallChainEnabled"},
                                        chain, true);
                            }
                            callResilient(service,
                                    new String[]{"setUidFirewallRule", "setFirewallUidRule"},
                                    chain, uid, rule);
                            AppLog.i("XmsfIslandBypass: " + svcName + " 接口设置 xmsf 联网"
                                    + " enabled=" + enabled + " ok, chain=" + chain);
                            return true;
                        } catch (Throwable t) {
                            last = t;
                        }
                    }
                    failures.add(svcName + " 链参数均失败: " + last);
                } catch (Throwable t) {
                    failures.add(svcName + " 后端失败: " + t);
                }
            }
            AppLog.e("XmsfIslandBypass: binder 接口全部失败，走 cmd fallback: " + failures);
            return false;
        } catch (Throwable t) {
            AppLog.e("XmsfIslandBypass: binder 接口失败，走 cmd fallback: " + t);
            return false;
        }
    }

    /**
     * 弹性反射调用：按"方法名列表 + 参数个数"查找，参数类型智能转换。
     * 适配 HyperOS 上不同签名的隐藏接口（int 链号 / String 链名 / 参数顺序差异）。
     */
    private static void callResilient(Object obj, String[] names, Object... args) throws Throwable {
        for (String name : names) {
            for (Method m : obj.getClass().getMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
                Object[] finalArgs = new Object[args.length];
                boolean matched = true;
                for (int i = 0; i < args.length; i++) {
                    Class<?> pt = m.getParameterTypes()[i];
                    Object a = args[i];
                    if (pt == int.class || pt == Integer.class) {
                        if (a instanceof Number) {
                            finalArgs[i] = ((Number) a).intValue();
                        } else if (a instanceof Boolean) {
                            finalArgs[i] = ((Boolean) a) ? 1 : 0;
                        } else {
                            matched = false;
                            break;
                        }
                    } else if (pt == boolean.class || pt == Boolean.class) {
                        if (a instanceof Boolean) {
                            finalArgs[i] = a;
                        } else if (a instanceof Number) {
                            finalArgs[i] = ((Number) a).intValue() != 0;
                        } else {
                            matched = false;
                            break;
                        }
                    } else if (pt == String.class && a instanceof String) {
                        finalArgs[i] = a;
                    } else {
                        matched = false;
                        break;
                    }
                }
                if (!matched) continue;
                try {
                    m.setAccessible(true);
                    m.invoke(obj, finalArgs);
                    return;
                } catch (InvocationTargetException e) {
                    throw (e.getTargetException() != null) ? e.getTargetException() : e;
                }
            }
        }
        throw new NoSuchMethodException("no matching method: " + Arrays.toString(names));
    }

    /** 备选：cmd connectivity 命令（新系统接口） */
    private static boolean setByConnectivityCommand(Context context, boolean enabled) {
        try {
            ShizukuRemoteProcess chain = newProcess(new String[]{
                    "cmd", "connectivity", "set-chain3-enabled", "true"});
            if (chain == null || chain.waitFor() != 0) return false;
            ShizukuRemoteProcess pkg = newProcess(new String[]{
                    "cmd", "connectivity", "set-package-networking-enabled",
                    Boolean.toString(enabled), XMSF_PACKAGE});
            if (pkg == null) return false;
            boolean ok = pkg.waitFor() == 0;
            AppLog.i("XmsfIslandBypass: cmd 接口设置 xmsf 联网 enabled=" + enabled + " ok=" + ok);
            return ok;
        } catch (Throwable t) {
            AppLog.e("XmsfIslandBypass: cmd 接口失败: " + t);
            return false;
        }
    }

    /** 反射调用 Shizuku.newProcess（部分版本为非公开 API） */
    private static ShizukuRemoteProcess newProcess(String[] cmd) {
        try {
            Method m = Shizuku.class.getDeclaredMethod(
                    "newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            return (ShizukuRemoteProcess) m.invoke(null, cmd, null, null);
        } catch (Throwable t) {
            AppLog.e("XmsfIslandBypass: newProcess: " + t);
            return null;
        }
    }

    // ── 环境自检 ───────────────────────────────────────────

    /**
     * 上岛环境自检结果行（设置页展示）。
     * v1.0：优先用 SystemUI 实时判定（content://miui.statusbar.notification.public
     * 的 canShowFocus）——它直接反映"系统当前是否放行本应用焦点通知"，
     * 比 Xposed/Shizuku 静态检测更接近实际上岛结果。
     */
    public static String envCheckSummary(Context ctx) {
        int proto = FocusParamBuilder.focusProtocol(ctx);
        boolean perm = hasFocusPermission(ctx);
        int custom = hasCustomFocusPermission(ctx);
        if (perm) {
            if (custom == 1) {
                return "SystemUI 已全面放行（标准+自定义），六行布局可用";
            }
            if (custom == 0) {
                return "SystemUI 已放行（仅标准通道），使用系统标准布局";
            }
            return "SystemUI 已放行焦点通知，可直接上岛";
        }
        if (proto <= 0) {
            return "系统不支持焦点通知协议，无法上岛";
        }
        if (isXposedActive(ctx)) {
            return "Xposed 已激活但 SystemUI 未放行：请在设置开启「移除焦点通知白名单」并重启系统界面组件";
        }
        if (isShizukuReady()) {
            return "Shizuku 已授权，可尝试绕过；SystemUI 当前未放行（是否上岛以实际显示为准）";
        }
        return "未解锁白名单：需 Xposed 模块或 Shizuku 授权，否则仅显示普通通知";
    }

    /**
     * Xposed 框架是否激活（模块解锁白名单的前置条件）。
     * v1.0：本应用自身不是 Xposed 模块，进程内查 XposedBridge 永远 false；
     * 改为多路径检测：
     *  1) 进程内 XposedBridge（应用自身是模块时才有）；
     *  2) 框架痕迹目录（需 root 读取，用户环境已 root）：
     *     /data/adb/lspd（LSPosed 1.8+）、/data/adb/riru（Riru）、
     *     /data/adb/modules/zygisk_lsposed（Zygisk 版）；
     *  3) LSPosed 管理器包名（默认隐藏自身，查不到不代表未装）。
     */
    public static boolean isXposedActive(Context ctx) {
        try {
            Class.forName("de.robv.android.xposed.XposedBridge");
            return true;
        } catch (Throwable t) {
            // 本应用非模块，正常会走到这里，继续查框架痕迹
        }
        if (suPathExists("/data/adb/lspd")
                || suPathExists("/data/adb/riru")
                || suPathExists("/data/adb/modules/zygisk_lsposed")
                || suPathExists("/data/adb/modules/zygisk")) {
            return true;
        }
        try {
            if (ctx != null) {
                ctx.getPackageManager().getPackageInfo("org.lsposed.manager", 0);
                return true;
            }
        } catch (Throwable t) {
            // 管理器默认隐藏自身，查不到属正常
        }
        return false;
    }

    /** 通过 su 判断路径是否存在（框架痕迹目录普通进程读不到，需 root） */
    private static boolean suPathExists(String path) {
        try {
            Process p = Runtime.getRuntime().exec(
                    new String[]{"su", "-c", "ls", "-d", path});
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream()));
            String line = br.readLine();
            br.close();
            p.waitFor();
            return line != null && line.contains(path);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 实时查询 SystemUI 是否允许本应用显示焦点通知（白名单判定结果）。
     * Maling-Island 同款：content://miui.statusbar.notification.public 的
     * canShowFocus 方法。true=已放行（可上岛）；false=未放行（白名单拦截）。
     */
    public static boolean hasFocusPermission(Context ctx) {
        try {
            android.net.Uri uri =
                    android.net.Uri.parse("content://miui.statusbar.notification.public");
            android.os.Bundle args = new android.os.Bundle();
            args.putString("package", ctx.getPackageName());
            android.os.Bundle ret = ctx.getContentResolver()
                    .call(uri, "canShowFocus", null, args);
            return ret != null && ret.getBoolean("canShowFocus", false);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * v1.0：查询 SystemUI 是否放行"自定义焦点通知"通道（canCustomFocus）。
     * 标准通道 miui.focus.param 走 canShowFocus；自定义通道 miui.focus.param.custom
     * + rv 走 canCustomFocus（HyperLyric hook 点）。二者独立：
     * HyperCeiler「移除白名单」可能只放行前者，导致标准上岛、自定义不上岛。
     * 若 provider 不支持该方法（返回 null）则返回 -1（未知）。
     */
    public static int hasCustomFocusPermission(Context ctx) {
        try {
            android.net.Uri uri =
                    android.net.Uri.parse("content://miui.statusbar.notification.public");
            android.os.Bundle args = new android.os.Bundle();
            args.putString("package", ctx.getPackageName());
            android.os.Bundle ret = ctx.getContentResolver()
                    .call(uri, "canCustomFocus", null, args);
            if (ret == null) {
                AppLog.w("canCustomFocus: provider 无此方法（未知）");
                return -1;
            }
            boolean ok = ret.getBoolean("canCustomFocus", false);
            AppLog.i("canCustomFocus=" + ok);
            return ok ? 1 : 0;
        } catch (Throwable t) {
            AppLog.w("canCustomFocus 查询失败: " + t);
            return -1;
        }
    }
}
