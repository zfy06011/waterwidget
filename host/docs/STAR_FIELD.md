# 星域进度、构建与验收

## v74 会话与成绩

2026-12-13。星域测试版 `com.water.widget.clientfix`，版本码 74，版本名 `5.7.0-v34.4.27-archive`。修复失焦触发的重复加载，调整喜鹊儿学期身份参数与错误处理，增加到梦空间同账号活动授权。喜鹊儿与到梦空间为 3.0.1。真实教务和活动服务待真机验证。[说明](../android/flutter_ui/README.md#v74-会话与成绩)

## v73 附近设备

2026-12-13。星域测试版 `com.water.widget.clientfix`，版本码 73，版本名 `5.7.0-v34.4.26-archive`。蔚来校园 3.0.1 新增楼层分组和原编号显示。与 v72 同签名，其余四个插件字节一致。未连接真机，实际校园设备与覆盖升级待验。[界面说明](../android/flutter_ui/README.md#v73-附近设备) · [构建和迁移](OFFICIAL_PLUGINS.md#构建)

## v72 插件功能页

2026-12-13。星域测试版 `com.water.widget.clientfix`，版本码 72，版本名 `5.7.0-v34.4.25-archive`。五个插件共 32 个功能页更新。星域首页、插件详情、底栏、课表、成绩、考试安排和课程签到与 v71 的 113 张离屏基线截图逐文件一致。[实现与复查](../android/flutter_ui/README.md#v72-插件功能页)

Flutter 静态分析无问题。127 项 Flutter 回归、661 项 Android JVM 测试通过。新页面已检查浅色、深色及 320 dp 大字号。APK 与 v71 同签名，五个内置插件与 v71 逐字节一致。未连接手机，覆盖升级与实际服务待验证。

## v71 喜鹊儿课程签到

2026-12-13。星域测试版 `com.water.widget.clientfix`，版本码 71，版本名 `5.7.0-v34.4.24-archive`。默认今日签到，点右上角「本周课程」按日查看。支持本人确认定位、刷新状态及核对考勤。[实现与复查](../android/flutter_ui/README.md#v71-喜鹊儿课程签到)

Flutter 静态分析无问题。119 项回归、22 项联合预览、661 项 Android JVM 测试通过。签名和五个插件与 v70 一致。已核对插件签名、宿主引用、Flutter 产物、ZIP 和原生库 16 KB 对齐。未连接手机，覆盖升级、定位授权和真实考勤回查待实机验证。

## v70 喜鹊儿考试安排

2026-12-13。星域测试版 `com.water.widget.clientfix`，版本码 70，版本名 `5.7.0-v34.4.23-archive`。默认考试清单，点右上角「月历」按日查看。包含倒计时、同日多场、考场、座位及待定信息。[实现与复查](../android/flutter_ui/README.md#v70-喜鹊儿考试安排)

Flutter 静态分析无问题。109 项回归、16 项联合预览、661 项 Android JVM 测试通过。签名和五个插件与 v69 一致，APK 签名及插件签名、宿主引用、ZIP 和原生库 16 KB 对齐通过。未连接手机，实际考试数据和覆盖升级待实机验证。

## v69 喜鹊儿学业成绩

2026-12-13。星域测试版 `com.water.widget.clientfix`，版本码 69，版本名 `5.7.0-v34.4.22-archive`。默认学期总览，点右上角「对比」按需读取参照学期。支持学期交换、成绩隐藏、课程排序、课程详情与统计说明。[实现与复查](../android/flutter_ui/README.md#v69-喜鹊儿学业成绩)

Flutter 静态分析无问题。99 项回归、12 项联合预览、661 项 Android JVM 测试通过。签名和五个插件与 v68 一致，APK 签名及插件签名、宿主引用、ZIP 和原生库 16 KB 对齐通过。未连接手机，升级、实际教务成绩及动效待实机验证。

## v68 喜鹊儿课表

2026-12-12。星域测试版 `com.water.widget.clientfix`，版本码 68，版本名 `5.7.0-v34.4.21-archive`。默认整周，点日期查看单日时间轴，包含下一节课、课间空档、选周、自动显示周末、课程详情及冲突处理。[实现与复查](../android/flutter_ui/README.md#v68-喜鹊儿课表)

Flutter 静态分析无问题，91 项回归、10 项课表预览和 661 项 Android JVM 测试通过。签名与 v67 一致，五个插件逐字节一致，APK 及插件签名、宿主引用、ZIP 和原生库 16 KB 对齐均通过。未连接设备，真机升级、真实教务接口与帧率未验。

## v67 交付与验收

2026-12-12。测试版 `com.water.widget.clientfix`，版本名 `5.7.0-v34.4.20-archive`，签名证书与 v66 相同，五个官方插件与 v66 逐字节相同。[逐页检查与复查命令](V67_UI.md)

| 项目 | 结果 |
|---|---|
| Flutter | 静态分析无问题，86 项回归、145 项预览、41 项窄屏检查通过。长列表基准中 3,000 条记录挂载 7 行 |
| Android | JVM 测试 661 项通过，零跳过。Release 构建成功，保留 Gradle 旧 API 和既有 Kotlin 警告 |
| 发行包 | APK 签名、插件签名、584 个插件类与 378 处宿主成员引用、ZIP 与 7 个原生库 16 KB 对齐通过 |
| 实机 | ADB 未发现设备。尚未验证覆盖安装、系统窗口、真实账号、硬件交互和支付 |

## v66 交付与验收

2026-12-12 的星域测试包使用 `5.7.0-v34.4.19-archive`，版本码 66，包名 `com.water.widget.clientfix`，与 v65 同签名。安装 v66 时直接覆盖旧测试版。五个官方插件随 APK 分发，统一使用 WPlug v3，每个插件版本均为 3.0.0。第三方脚本插件沿用 Runtime V2。

| 验证项 | 结果 |
|---|---|
| Flutter | 静态分析无问题，83 项测试通过。管理页模拟五个插件的移除和重新安装 |
| Android JVM | 661 项通过，零跳过。含五包独立更新、回滚、篡改拒绝和旧入口包停用状态迁移 |
| 发行包 | 5 个插件共 36 个功能入口、584 个插件类。检查了 140 个宿主类型和 378 处成员引用。APK 签名、ZIP 和原生库 16 KB 对齐检查通过 |
| 真机 | 未连接设备。仍需验证覆盖安装、ART 加载、账号迁移、真实业务和动效流畅度 |

[插件目录](../../plugins/README.md) · [构建步骤](OFFICIAL_PLUGINS.md#构建) · [手机验收清单](OFFICIAL_PLUGINS.md#手机验收)

### 包名与历史基线

普通版和独立测试版都从 Flutter 星域启动，界面和宿主桥接使用同一份源码。两种包名各自保存导入的插件、账号和设置。

| 构建 | 应用包名 | 版本码 | 用途 |
| --- | --- | --- | --- |
| v74 独立测试版（Release） | `com.water.widget.clientfix` | 74 | 会话、成绩、我的活动 |
| v73 独立测试版（Release） | `com.water.widget.clientfix` | 73 | 蔚来校园附近设备分层 |
| v72 独立测试版（Release） | `com.water.widget.clientfix` | 72 | 五个插件内的 32 个功能页 |
| v71 独立测试版（Release） | `com.water.widget.clientfix` | 71 | 喜鹊儿今日签到与本周课程 |
| v70 独立测试版（Release） | `com.water.widget.clientfix` | 70 | 喜鹊儿考试清单和月历 |
| v69 独立测试版（Release） | `com.water.widget.clientfix` | 69 | 喜鹊儿成绩总览和学期对比 |
| v68 独立测试版（Release） | `com.water.widget.clientfix` | 68 | 喜鹊儿整周课表与单日时间轴 |
| v67 独立测试版（Release） | `com.water.widget.clientfix` | 67 | 五个星图、36 个功能和原生界面优化 |
| v66 独立测试版（Release） | `com.water.widget.clientfix` | 66 | 五个可独立管理的官方后端包 |
| 普通版 | `com.water.widget` | 33 | 正式应用身份 |
| v46 独立测试版（Debug） | `com.water.widget.clientfix` | 46 | 与 v45 同签名，满足覆盖条件。可与普通版并存 |
| v52 独立测试版（Release） | `com.water.widget.clientfix` | 52 | v51 后端基线上的星域界面改版；与 v51 同签名，可覆盖安装 |

安装需要 Android 13 及以上的 ARM64 设备。版本码与签名需要同时满足 Android 的升级条件。

## Runtime V2 进度

截至 2026-12-03，五期代码已整理为公开源码快照，尚未发布正式版。表里的版本是各期测试包首次交付时使用的版本。

| 阶段 | 已完成的开发工作 | 待真机验收 |
| --- | --- | --- |
| 一期 · v42 | 一个签名 `.wplug` 打包页面、脚本和资源。用蔚来校园与扫码笔记验证同一个宿主可运行两个独立的包 | Android 上导入、切换两个包，检查网页显示、短信和相机 |
| 二期 · v43 | 蔚来校园 2.1.0 增加设备控制、充值、打开收银台和查单 | 本人设备启停、支付确认、支付返回及实际到账 |
| 三期 · v44 | 慧生活和宿舍门禁 2.0.0 接入通用取水和蓝牙门锁能力 | 启停水、账单收尾和本人已绑定门锁的实际回执 |
| 四期 · v45 | 慧生活 2.1.0 接入每日积分计划和桌面取水状态 | 手动积分任务、定时触发和重启恢复，组件随取水状态刷新 |
| 五期 · v46 | 到梦空间 2.0.0 的扫码登录、账号核验、活动列表和详情都迁到插件包里 | 覆盖安装、官方 App 扫码、真实账号核验与会话恢复 |

## 本地交付位置

以下路径相对于保存本机归档的 WaterWidget 根目录。单独的开发工作树可能不含这些目录。`archive/` 由 Git 忽略。按批次保留 APK、插件包和 `SHA256SUMS.txt`。

| 版本 | 目录 |
| --- | --- |
| v74 会话与成绩 | `archive/runtime-v2-deliveries/dynamic-dock-v34.4.27/` |
| v73 附近设备 | `archive/runtime-v2-deliveries/dynamic-dock-v34.4.26/` |
| v72 功能页 | `archive/runtime-v2-deliveries/dynamic-dock-v34.4.25/` |
| v71 课程签到 | `archive/runtime-v2-deliveries/dynamic-dock-v34.4.24/` |
| v70 考试安排 | `archive/runtime-v2-deliveries/dynamic-dock-v34.4.23/` |
| v69 成绩改版 | `archive/runtime-v2-deliveries/dynamic-dock-v34.4.22/` |
| v68 课表改版 | `archive/runtime-v2-deliveries/dynamic-dock-v34.4.21/` |
| v67 界面更新 | `archive/runtime-v2-deliveries/dynamic-dock-v34.4.20/` |
| v66 独立插件 | `archive/runtime-v2-deliveries/dynamic-dock-v34.4.19/` |
| v65 统一管理页 | `archive/runtime-v2-deliveries/dynamic-dock-v34.4.18/` |
| v64 统一后端调用 | `archive/runtime-v2-deliveries/dynamic-dock-v34.4.17/` |
| v40 升级基线 | `archive/host-deliveries/v40/` |
| v41 免安装插件交付 | `archive/host-deliveries/v41/preview/v41/` |
| v42 第一期 | `archive/runtime-v2-deliveries/runtime-v2/` |
| v43 第二期 | `archive/runtime-v2-deliveries/runtime-v2-phase2/` |
| v44 第三期 | `archive/runtime-v2-deliveries/runtime-v2-phase3/` |
| v45 第四期 | `archive/runtime-v2-deliveries/runtime-v2-phase4/` |
| v46 第五期 | `archive/runtime-v2-deliveries/runtime-v2-phase5/` |
| v52 界面改版 | `archive/runtime-v2-deliveries/dynamic-dock-v34.4.5/` |

在交付目录用 `Get-FileHash -Algorithm SHA256 -LiteralPath '<文件名>'` 逐项核对清单。校验通过后，再按相应版本的说明检查安装和插件导入。

### v46 本地交付

| 文件 | 用途 |
| --- | --- |
| `WW-Flutter-StarField-V2-WaterWidget-runtime-v2-v46-debug.apk` | 覆盖 v45 的独立测试宿主 |
| `DaoMengSpace-v2-2.0.0.wplug` | 到梦空间 V2 签名插件包 |
| `SHA256SUMS.txt` | 核对两个交付文件的 SHA-256 |

本地构建、629 项 Android JVM 测试和 4 项到梦空间 Worker 回归测试通过。Android 仪器测试包已编译。用真实签名包验证了 V1 升级到 V2 和回滚。公开活动列表和详情接口返回 HTTP 200 和有效数据。v45、v46 的包名、版本码、签名及 v46 的 APK 对齐均已核对。ADB 未发现设备，当前分支尚无 GitHub CI 结果。

### v52 界面改版交付

v52 在 v51 三插件后端基线上完成了星域界面改版：统一深浅主题组件、首页搜索与常用入口、星卡和星图信息层次、业务状态卡/加载骨架/错误提示、取水悬浮状态、底栏玻璃面和“我的”账号概览。Flutter 静态分析通过，65 项 Flutter 测试通过；Android Release 单元测试 161 项通过。Release APK 使用与 v51 相同的 Android Debug 证书，包名为 `com.water.widget.clientfix`，版本码 52，已通过非 debuggable 和 16 KB 对齐核验。设计预览位于交付目录的 `preview/`，使用虚构数据。尚未连接 Android 手机，真实账号和业务流程仍需真机验收。

目录调整后复验了宿主 Debug 和仪器测试 APK 构建，629 项 Android JVM 测试、Flutter 测试和 16 项插件脚本测试通过。10 个 V1/V2 插件从新路径打包验签通过，慧生活和宿舍门禁的旧 AIDL 示例完成编译。v40–v46 档案中的交付校验清单已逐项核对，真机验证状态见上表。

### v46 历史验收流程

以下步骤仅用于复查 v46。v66 已收回旧版到梦空间扩展入口。

1. 覆盖安装 v46，确认原测试版仍能打开，普通版可同时打开。
2. 从「星域 → 添加插件」导入到梦空间 V2 并确认授权。先在未登录时翻页、打开一项活动详情。
3. 在插件里获取二维码，用另一台设备的到梦空间官方 App 扫码确认。回到插件点「我已扫码，检查登录」，再点「核验账号」。关闭后重开插件，检查登录是否保留。
4. 到梦空间通过后，按上表复测蔚来校园、慧生活与门禁，重点记录真机操作和服务端结果。

## 历史界面预览

| 白天 | 夜晚 |
| --- | --- |
| ![白天模式下的慧生活详情](preview/star-field-light.png) | ![夜晚模式下的慧生活详情](preview/star-field-dark.png) |

截图使用模拟业务状态，由 Flutter 离屏渲染生成。

## 界面回归检查

1. 在星域展开慧生活或宿舍门禁，滚到列表中段后进入详情。星体和标题沿星轨接入，正文分段显现。
2. 从详情打开功能页。只有点中的项目接续到功能标题，并在标题附近留下短光迹。搜索直达时使用短转场。
3. 返回详情，再返回星域，核对两层滚动位置和插件卡片的展开状态。
4. 检查底栏切页、快速返回、系统返回手势与「减少动态效果」。真机覆盖安装、帧率和原生转场仍需实测。

## v41 插件验收记录

先安装宿主，再从「星域 → 添加插件」导入签名的 `.wplug`。蔚来校园 1.4.6 支持短信登录、扫码、设备和充值，首次从免安装入口使用需要重新短信登录。

本地验证通过了 35 项 Flutter 测试、619 项 Android 单元测试和 Release 构建。Android lint 为 0 个错误、117 个警告。已核对 v40 和 v41 的包名、签名及版本码，并验证 APK 的 16 KB 对齐。真机覆盖安装、短信、相机、设备操作、充值跳转和到账待验。

[工程入口](../../README.md) · [插件开发指南](PLUGIN_DEVELOPMENT.md) · [历史书架版](archive/bookshelf-v31/)
