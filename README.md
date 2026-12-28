# HyperTransitIsland

把「高德地图 / 百度地图」里的公交、地铁、步行导航行程，实时同步到小米澎湃OS 的**超级岛**、**焦点通知**与桌面小组件，并可通过蓝牙把行程推给**红米手表端的快应用**。

本仓库是**手机端 App（LSPosed 模块）**源码。手表端快应用是独立工程、独立版本线，不在本仓库内。

- 包名：`com.xiaomi.transitisland`
- 当前版本：**1.7.1**（versionCode 701）
- 运行方式：LSPosed 模块（Xposed），支持 Root / Shizuku 免 Root 两种运行模式

---

## 功能

**行程上岛**

- 从高德、百度地图发起的公交、地铁行程中读取站序、当前站/下一站、剩余站数、到站时间、线路官方色、换乘信息，生成超级岛大卡/小卡与焦点通知。
- 高德侧挂的是 AJX 模块 `NativesModuleWearable` 的公开方法（版本无关，地图更新小版本不用重新适配）；百度侧按快照反推线路与站序。
- 三种形态：步行进站、候车、乘车中；候车显示方向与下一班时刻，乘车显示当前站与剩余站。

**「结束行程」联动地图**

- 大卡上的「结束行程」会**回到发起这条行程的地图 App**（高德/百度），并在 App 内同步结束导航：注入触摸（DOWN→MOVE→UP，带 `SOURCE_TOUCHSCREEN`）后再复查界面状态，避免"假成功"。
- 结束后若曾强行把地图拉到前台，会自动回桌面，岛不再回弹。

**站序与换乘**

- 站点上方显示可换乘线路徽标（线路官方色），步行/骑行帧会按本线过滤，避免出现灰色空换乘块。
- 环线保留「内环/外环」方向（支持线路名与百度 `dir` 字段）。

**手表同步**

- 通过小米穿戴互联 SDK（`MessageApi` / `NodeApi`）把行程帧推给红米手表端；新行程首帧会用行程指纹去重后自动拉起手表快应用。

**记忆场景**

- 取餐码、排队号等「记忆」类内容同样走焦点通知上岛，带品牌色与品类图标。

**界面**

- 主页 / 设置 / 关于三页，底部悬浮玻璃导航栏（实时模糊 + 三图标高亮 + 左右滑动切页）。
- 深浅色双套资源、Aurora 渐变光斑背景、毛玻璃卡片。
- 关于页按滚动进度让主视觉塌陷成标题，含检查更新、更新日志、QQ 群、运行日志、开源致谢。

---

## 运行前提

| 项 | 要求 |
| --- | --- |
| 系统 | 小米澎湃OS（支持超级岛 / 焦点通知的小米、红米机型） |
| 框架 | LSPosed（现代 libxposed API 102），或 Shizuku 免 Root 模式 |
| 作用域 | `com.autonavi.minimap`、`com.baidu.BaiduMap`、`com.android.systemui`、`com.xiaomi.xmsf`、`com.miui.voiceassist`、`com.miui.personalassistant`、`com.mi.health` |

首次使用请在 LSPosed 中勾选全部作用域并重启对应 App；地图 App 的行程要在**开始导航之后**才会产生可读取的帧。

---

## 目录结构

```
app/src/main/java/com/xiaomi/transitisland
├── MainActivity / SettingsActivity / AboutActivity   主页 / 设置 / 关于
├── hook/                                             注入层
│   ├── HookEntry, HookRoot                           模块入口与作用域分发
│   ├── TripSession, BaiduSession, BaiduHook          高德 / 百度的行程帧会话
│   ├── EndRemote                                     结束导航的跨进程通道
│   ├── SmartAssistantHook, VoiceAssistantHook        小爱 / 智能助理
│   └── WearableHook, OppoBridge                      穿戴与 OPPO 卡握手
├── LinkedTripAdapter                                 统一行程快照 → 渲染模型
├── RouteConfig, RoutePlan, RoutePlanner              线路/方向/换乘与到站推演
├── FocusParamBuilder, IslandSender                   超级岛协议与焦点通知下发
├── CityStations, CityPalette, CityColors             城市站点库、线路配色
├── watch/                                            WatchBridge, WatchProvider（手机 ↔ 手表）
├── MemoryFocusSender, MemorySceneAdapter             取餐/排队等记忆场景
└── TransitService, StationTracker, MotionSensor      前台服务、站点盯防、运动态判定
```

`app/src/main/resources/META-INF/xposed/` 下是模块元数据（`module.prop`、`scope.list`、`java_init.list`）。

---

## 构建

```bash
# 1) 准备 JDK 17 与 Android SDK（compileSdk 36），在项目根写 local.properties：
#    sdk.dir=/path/to/android-sdk
# 2) 构建
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

- Gradle 8.13（wrapper）+ AGP 8.13.2，`minSdk 28` / `targetSdk 36`。
- `io.github.libxposed:api:102.0.0` 为 `compileOnly`，运行时由 LSPosed 提供。
- **`app/libs/xms-wearable-lib_1.4_release.aar`（小米穿戴互联 SDK）不随本仓库分发**，需要自行从官方渠道获取后放入 `app/libs/`。没有这个 AAR 时，请把 `app/build.gradle` 里对应的 `implementation files(...)` 与 `watch/` 相关调用一并移除，其余功能可正常编译运行。

---

## 版本沿革（近期）

| 版本 | 内容 |
| --- | --- |
| 1.7.1 | 新增「关于」独立页面 + 底部导航三图标；设置页关于卡片移除 |
| 1.7.0 | 移除主页临时测试卡片与全部测试注入通道 |
| 1.6.73 | 百度候车帧站序兜底、伪 0 回填、静默看门狗分级 |
| 1.6.72 | 百度「结束行程」修正：内部 `requestEnd` 返回成功也仍走界面确认 |
| 1.6.71 | 「结束行程」联动地图 App（注入触摸 + 状态复查 + 回桌面） |
| 1.6.66 | 修复步行进站帧上方灰色空换乘块 |
| 1.6.65 | 环线保留「内环/外环」方向 |

---

## 交流

QQ 群：**1063055807**

---

## 免责声明

- 本项目仅用于个人学习与本地效率用途：通过 Xposed 在**本机**读取地图 App 行程界面上的数据并渲染到系统通知，不修改、不拦截、不上传第三方数据，也不绕过任何付费或权限校验。
- 与小米、高德、百度均无关联；文中出现的商标、图标归各自权利人所有，仓库内品牌图标仅用于在通知中标识来源。
- 请遵守所使用 App 的用户协议与当地法律法规，自行承担使用风险。

## 致谢

- [libxposed/api](https://github.com/libxposed/api)、[LSPosed](https://github.com/LSPosed/LSPosed)：模块框架 API
- HyperIsland ToolKit（`io.github.d4viddf:hyperisland_kit`）：超级岛协议与六行布局参考
- [HyperMusicCover](https://github.com/zy16932/HyperMusicCover)：小岛信息逻辑与关于页版式参考
- 高德地图、百度地图：行程数据来源

## 许可证

[GPL-3.0](LICENSE)
