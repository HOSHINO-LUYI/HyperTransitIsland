# HyperTransitIsland R8/ProGuard rules
# 目标：开启代码压缩与混淆，同时保留 Xposed、穿戴 SDK、IPC/Provider 与反射兼容入口。

-keepattributes RuntimeVisibleAnnotations
-keepattributes RuntimeInvisibleAnnotations
-keepattributes Signature
-keepattributes InnerClasses
-keepattributes EnclosingMethod

# LSPosed 现代 API 通过 resources/META-INF/xposed/java_init.list 按类名加载入口。
-keep class com.xiaomi.transitisland.hook.HookEntry { *; }
-keep class * extends io.github.libxposed.api.XposedModule { *; }

# Hook 模块运行在地图/系统进程，包含大量按系统版本变化的反射与回调；
# 保留包内类名和成员，降低 R8 full mode 对动态查找、堆栈定位和回调适配的影响。
-keep class com.xiaomi.transitisland.hook.** { *; }

# 穿戴 SDK 回调、消息模型与跨进程桥接保留。
-keep class com.xiaomi.transitisland.watch.** { *; }
-keep class com.xiaomi.xms.wearable.** { *; }

# Shizuku Provider 与 Binder 交互。
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**

# 本工程主要使用 org.json 手工解析，不依赖 Gson/Jackson 反射模型；
# 但保留枚举相关方法，避免后续接入序列化模型时出现 valueOf/values 被裁剪。
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

-dontwarn io.github.libxposed.api.**
-dontwarn com.xiaomi.xms.wearable.**
