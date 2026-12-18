# WaterWidget · 星域 v74

公开源码仅包含源文件与界面资源。签名插件、安装包及私有配置留在本机。到梦空间客户端参数通过构建环境变量 DM_AES_KEY、DM_AES_IV、DM_DES_KEY、DM_DATA_KEY 注入，缺少配置时相关登录功能不可用。

校园服务 Android 客户端。五个官方插件共提供 36 个功能入口，Flutter 负责界面和动效，Android 宿主负责插件加载、权限和系统服务。

## 安装和使用

星域测试版使用 `com.water.widget.clientfix`，版本码 74，版本名 `5.7.0-v34.4.27-archive`，适用于 Android 13 及以上 ARM64 设备。v74 与 v73 测试版同签名，可覆盖安装。请勿先卸载。普通版包名为 `com.water.widget`，数据与测试版分开。

APK 自带慧生活、一休门锁、喜鹊儿、蔚来校园和到梦空间。在「星域 → 插件管理」或「我的 → 管理」启停插件，或点「⋮」查看信息、从文件更新和移除。移除官方插件会保留数据，可重新安装 APK 随附的版本。旧版到梦空间扩展由宿主迁移，账号核验与恢复步骤见[官方插件说明](host/docs/OFFICIAL_PLUGINS.md#信任和数据)。

[v74 会话与成绩](host/android/flutter_ui/README.md#v74-会话与成绩) 修正了短暂失焦触发的重新读取，支持成绩失败后切换学期、到梦空间账号登录并授权我的活动。

[v73 附近设备](host/android/flutter_ui/README.md#v73-附近设备) 先按楼栋和楼层分组，再分页。网格和列表均显示原始设备编号。

[v72 插件功能页](host/android/flutter_ui/README.md#v72-插件功能页) 更新五个插件内的 32 个功能页。星域首页、插件详情、底栏以及以下四个教务页面保持原样。

[v71 喜鹊儿课程签到](host/android/flutter_ui/README.md#v71-喜鹊儿课程签到) 默认显示今日签到，点右上角「本周课程」按日期查看。定位签到需本人确认，提交后可核对考勤。

[v70 喜鹊儿考试安排](host/android/flutter_ui/README.md#v70-喜鹊儿考试安排) 默认进入清单，点右上角「月历」按日期查看考试。[v69 喜鹊儿学业成绩](host/android/flutter_ui/README.md#v69-喜鹊儿学业成绩) 默认显示学期总览，点右上角「对比」查看两学期差值。[v68 喜鹊儿课表](host/android/flutter_ui/README.md#v68-喜鹊儿课表) 默认显示周表，点击日期进入单日时间轴。保留 [v67 逐页检查记录](host/docs/V67_UI.md)。本机交付目录为 `archive/runtime-v2-deliveries/dynamic-dock-v34.4.27/`，其中 `index.html` 为离线图册。交付目录和签名材料由本机保存。没有连接手机，本版的覆盖安装、设备端插件加载和真实账号迁移待验。[构建和验收记录](host/docs/STAR_FIELD.md)

## 工程导航

| 工作 | 从这里开始 |
|---|---|
| 修改五个插件 | [插件源码与入口表](plugins/README.md) |
| 修改 Android 宿主 | [宿主说明](host/android/README.md) · [桥接层](host/android/src/main/kotlin/com/water/widget/flutter/) |
| 修改星卡、底栏和页面 | [Flutter 界面](host/android/flutter_ui/README.md) |
| 打包和核验官方插件 | [WPlug v3 构建步骤](host/docs/OFFICIAL_PLUGINS.md#构建) |
| 开发第三方扩展 | [Runtime V2 开发指南](host/docs/PLUGIN_DEVELOPMENT.md) · [架构](host/docs/RUNTIME_V2_ARCHITECTURE.md) |
| 查找旧版资料 | [历史 AIDL 协议](host/plugin-api/README.md) · [书架版 v31](host/docs/archive/bookshelf-v31/) |
| 管理本地文件和凭据 | [文件规范](AGENTS.md) · [安全与隐私](SECURITY.md) |

## 构建和测试

使用 PowerShell 7、JDK 21、Flutter 3.47.7 和[宿主要求的 Android SDK](host/android/README.md#android-sdk-依赖)。先在 `host/android/flutter_ui` 准备依赖并检查前端。

```powershell
flutter pub get
flutter analyze --no-pub lib test benchmark design_preview
flutter test --no-pub --concurrency=2 --reporter expanded test
```

本次 v74 将喜鹊儿和到梦空间升级到 3.0.1，其他三个签名插件与 v73 相同。全新构建时，先编译插件并用发布者私钥签出五个包，再单独构建宿主。两步之间不要执行 `clean`。仅运行旧的 `host/build.ps1 -ArchiveUi` 不会生成这五个包。具体参数、测试夹具和检查命令见[官方插件构建与维护](host/docs/OFFICIAL_PLUGINS.md)。

## 许可

原有 Android 源码保留其 [MIT 许可](host/android/LICENSE)。档案界面的 Wenku8 Flutter 来源、GPL 许可及独立第三方组件与字体声明见 [档案版许可说明](host/android/flutter_ui/assets/licenses/WaterWidget-archive.txt)。公开分发 APK 时，按所分发的组合核对对应源码和许可声明。
