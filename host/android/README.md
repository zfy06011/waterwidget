# WaterWidget

WaterWidget 是星域的 Android 宿主，负责加载五个签名插件，并提供设备、权限、账号、系统窗口与后台服务。下文的设备和积分说明主要适用于慧生活与一休门锁。其余业务入口见[插件源码目录](../../plugins/README.md)。

> 非官方项目，与慧生活798服务提供方无关。请仅使用你本人有权访问的账户和设备，并遵守相关服务规则。

## 功能

- 饮水设备一键启动 / 停止，接水结束后通知本次消费与估算水量
- 自动同步设备名称，支持设备别名、快捷移除和控制中心默认设备切换
- 短信登录与账户管理，分别检测用水与积分登录状态，支持重新验证对应端
- 查看校园钱包余额、通过支付宝充值，并核对服务端充值订单
- 通过二维码、NFC 标签或手动输入添加设备编号
- 宿舍门禁：用校园账号绑定的手机号完成短信登录，获取本人已有授权的门锁。页面显示最近一次回执和电量记录。
- 每日签到、积分任务与按账号分组的执行记录，通知栏显示进度及已核验积分变化
- 本地优先的今日 / 本月 / 本年消费统计，支持按账号翻页查看消费记录
- 可隐藏预估水量或自定义金额与水量的统一兑换比例（不区分账号与设备）
- 桌面小部件、设备启动快捷设置磁贴
- 浅色、深色和跟随系统的显示模式

## 积分任务风险

首次进入积分任务页需阅读并确认风险提示。平台可能限制账号、扣除 / 清零 / 冻结积分，任务也可能失败或无法获得奖励；请求成功不等于奖励到账。本项目会核验执行期间的积分变化，但不能保证收益、到账或账号安全，也不能解除平台限制。

积分冻结、部分任务不到账与平台侧的对账规则有关，客户端无法自行解除。出现异常时请停止任务并向官方核实，勿反复运行期待自动恢复。

## NFC 与钱包充值

完成用水登录后，点击设备列表右上角的加号，选择「扫描 NFC 标签」。识别后核对设备编号，再点「保存设备」。保存会更新控制中心默认设备，出水仍需手动启动。

Android 16 起，网页型 NFC 标签会由系统按网页链接处理。应用内扫描可直接读取这类标签。若希望由系统从应用外打开，可在应用信息的「打开支持的链接」中尝试设置已支持的设备链接，具体选项取决于手机系统。应用支持 `cloud.hnkzy.com/h5/` 和 `i.hnkzy.com/q/` 两类设备链接，系统打开链接后仍会显示保存确认页。

充值时，订单渠道列表明确包含支付宝才继续预支付。渠道查询失败、无可用渠道或没有支付宝时，页面会显示相应提示。打开支付宝前，应用会按账号保存待查询的订单号。返回钱包后可查询该订单，重新打开页面或重新登录同一账号也能继续查询。最终状态以服务端订单为准。

上游更新检查面向使用原项目发布证书的安装包。独立签名的本地修复版通过原交付渠道获取更新。

## 历史问题与客户端处理

| 现象 | 处理方式 |
| --- | --- |
| 点击「启动」提示「设备启动失败：验签失败」（#29） | 当前用水请求使用 3.1.10 协议，并根据会话资料生成签名。会话资料不完整且服务端拒绝验签时，客户端可尝试补取资料后重试一次 |
| 积分任务「一开始就显示全部完成、已确认增加 0 分」（#27 #28 #17） | 任务进度改用与任务清单同一次响应里的 `accScoreRsp`，不再用可能过期的 `acc-score` 快照覆盖；只有同响应缺失时才回落 |
| 周一或跨周后必须先去官方小程序手动签到才能刷分（#33） | 签名状态位图按 `daily.ltime` 判断归属周，跨周即视为本周未签到，不再把上周的 `week=127` 当成本周已签 |
| 短信登录提示「请升级最新版应用」（#30 #31 #32 #36） | 用水与积分分别提供短信登录表单，分别保存 App 与小程序会话。实际能否登录需以服务端验证结果为准 |
| 未完成积分登录时（#35） | 主页与账号页分别显示用水和积分的登录状态。积分登录用于小程序侧积分任务，用水使用独立会话 |
| 账号状态检测触发频限（-98）被误判成「登录失效」（#35） | 用水账号通过 `/acc/view-info` 检查，积分账号通过小程序任务清单检查。用水检查遇到 -98 时，页面仍在运行则 60 秒后自动重试一次 |
| `scoreLstWithToken` 固定发 1,5 头（#35） | 改为按 token 实际所属通道（App 1,1 / 小程序 1,5）发请求 |
| 关水后无法再次启动取水、设备退出不同步（#26） | 关水使用当前用水会话的账号信息。停止请求成功后释放占用并继续查账。新会话按订单创建时间核对归属，未匹配到订单时提示暂未获取本次花费 |
| 任务结束文案「已完成」与实际到账不符（#19 #25） | 结束后统一显示「任务结束」，未核验到积分时提示「暂未确认有积分增加」，不再出现「已完成 0 分」 |

## 运行环境

- Android 13（API 33）及以上
- 仅提供 `arm64-v8a` 安装包，适用于现代 64 位 Android 设备

## 构建

项目采用 Gradle Kotlin DSL、Gradle 9.5、AGP 9.3.0、JDK 21、内置 Kotlin 2.4.0 和 Jetpack Compose。普通版和星域测试版均通过 add-to-app 接入 Flutter 3.47.7。当前 compileSdk 为 Android API 37，targetSdk 为 API 35。宿主保留旧 DSL 兼容模式以适配 Flutter 3.47.7。Android 主源码和单元测试位于 `src/main` 和 `src/test`。星域读取签名的 `.wplug`，旧 APK 的 AIDL 接口见[历史协议](../plugin-api/README.md)。

### Android SDK 依赖

宿主的 `compileSdk` 为 API 37。安装 `platforms;android-37.0`、Build Tools 36.0.0、NDK 28.2.13676358 与 CMake 3.22.1。

Android Studio 中可在 SDK Manager 安装 Android 17 / Cinnamon Bun 平台、Build Tools 36.0.0 和对应 NDK。CI 会预先安装这些包，再执行 Gradle 构建。

## 配置参数

实际服务配置默认读取 `host/android/secrets.properties`，该文件由 Git 忽略。可根据 [示例配置](secrets.properties.example) 创建本地配置，或用 `-PwaterwidgetServiceConfigFile=<路径>` 指向授权配置。执行离线测试时可用 `-PwaterwidgetServiceConfigFile=secrets.properties.example` 直接引用示例文件。

配置项为 `API_GATEWAY`、`SIGN_SALT`、`APP_SIGN_SALT`、`MINI_SIGN_SALT` 与 `API_CID`。App 与支付宝小程序使用各自的积分签名盐值，不可混用。示例值仅用于离线构建和测试，不可用于实际服务请求。

### 宿舍门禁

在「我的 → 管理」启用一休门锁后，从星域的插件详情进入绑定页面。界面由 `OfficialLoginActivity` 承接，采用校园手机号短信登录和已有授权的本地门锁绑定。操作回执区分「已确认」「未确认」「失败」。

### 独立星域测试版

星域 v74 使用 `com.water.widget.clientfix`，发布版本名为 `5.7.0-v34.4.27-archive`。Gradle 参数 `-PclientFixPreview=true` 选择这个变体。APK 采用和 v73 相同的签名。不要卸载旧版再安装。

从干净的工作树开始时，先按[官方插件打包步骤](../docs/OFFICIAL_PLUGINS.md#构建)生成五个签名包。预览构建从 `app/build/official-assets/builtin-wplug/` 读取它们。发布者编译和宿主编译使用不同的源码集合。宿主的 `src/main` 包含共享接口，业务入口位于各插件的 `official/src/Entry.kt`。

APK 签名和插件发布者签名各自核对。宿主需要与固定发布者匹配的 `WPLUG_OFFICIAL_FINGERPRINT`。喜鹊儿所需的四项 `XQ_*` 配置从本机构建环境提供，配置值请勿写入仓库。[交付和验收](../docs/STAR_FIELD.md) · [Flutter 模块](flutter_ui/README.md)

### 构建命令

以下为普通版命令，在 `host/android/` 下执行。Linux CI 使用同目录的 `./gradlew`。制作 v74 测试包请使用上节的官方插件构建流程。

```powershell
# JVM 单测、Debug APK 和仪器测试 APK
.\gradlew.bat '-PwaterwidgetServiceConfigFile=secrets.properties.example' :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
# 正式 Release（需设置签名环境变量）
.\gradlew.bat :app:assembleRelease
```

Release 构建读取 `ANDROID_KEYSTORE_PATH`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS` 和 `ANDROID_KEY_PASSWORD`。使用 `host/build.ps1` 时也可以通过 Git 忽略的 `host/signing.local.psd1` 提供这些值。

`host/build.ps1` 将构建产物复制到 `host/dist/`，并在 SDK 工具可用时校验签名、检查 Release 的调试标记。Release 覆盖验收另用 `host/verify-upgrade.ps1`，显式传入候选 APK、对应的基线 APK 和基线证书指纹。Debug 测试版使用 `aapt2` 和 `apksigner` 分别核对包名、版本码和签名。

### 已知环境坑：Windows 完整性标签

**如果 JDK 放在低完整性（Low integrity）目录下，Flutter 相关的 Gradle 任务会永久挂起，且没有任何报错。**

现象：`:flutter:compileFlutterBuildDebug` 卡住数十分钟，日志停在 `Successfully started process 'flutter.bat'` 之后再无输出，进程树里 `cmd.exe` 存在但没有 `dart.exe` 子进程。

原因：Flutter 的 `bin/internal/shared.bat` 用 `9>` 重定向打开 `bin\cache\flutter.bat.lock` 作为互斥锁。Low 完整性进程无法写入 Medium 完整性文件，`CreateFileW` 返回 `ERROR_ACCESS_DENIED`，批处理在 `:acquire_lock` 里无 sleep 忙等自旋，永远到不了启动 dart 的那一行。

检查方法：

```powershell
icacls "C:\path\to\jdk\bin\java.exe" | Select-String "Mandatory Label"
```

看到 `Mandatory Label\Low Mandatory Level` 就是中招了。

规避方法：把 JDK 放到不带 Low 标签的目录。注意标签会从父目录继承，所以要看整条路径。

> 纯 Android 构建（不含 Flutter）不受影响 —— 它不经过 Flutter 的批处理锁。

### 接入 Flutter 模块时的版本约束

若要在这个工程里嵌入 Flutter（add-to-app），实测约束如下：

| 项 | 约束 |
|---|---|
| AGP | 固定为 **9.3.0**，支持 API 37，最低 Gradle 为 9.5.0。宿主使用 AGP 内置 Kotlin，不再应用 `org.jetbrains.kotlin.android`。 |
| `gradle.properties` | 设置 `android.builtInKotlin=true` 启用 AGP 内置 Kotlin；暂设 `android.newDsl=false`，让 Flutter 3.47.7 add-to-app 继续使用旧 DSL 兼容层。升级 Flutter 至支持新 DSL 的版本后，再单独验证并移除该兼容标志。 |
| Build Tools | 固定为 **36.0.0**，与 AGP 9.3.0 的默认版本一致；CI 显式安装 API 36（插件样例）和 API 37（宿主）。 |

GitHub PR 验证使用示例配置，运行 Flutter analyze/test、宿主 JVM 测试与 Lint、Debug 和星域预览构建，并检查离线样例的 `.wplug` 打包。标签发布还需配置 API Secrets 和 APK 签名 Secrets。推送 `v*` 标签会触发发布流水线。已有同名 Release 时，流水线保留既有附件。

APK 默认输出位置：

```text
app/build/outputs/apk/debug/app-debug.apk
app/build/outputs/apk/release/app-release.apk
```

## 隐私与数据

应用的账户和设备配置保存在本机。请不要将设备控制登录信息、账户数据或二维码内容分享给他人。

## 致谢与第三方项目

- [miuix](https://github.com/compose-miuix-ui/miuix)：使用 `miuix-ui` 的下拉刷新组件和 `miuix-blur` 的模糊能力，并在应用内适配刷新布局与状态衔接；Apache-2.0 License。
- [QuickieExtended](https://github.com/T8RIN/QuickieExtended)：提供基于 CameraX 与 ML Kit 的二维码扫描能力；MIT License。
- 感谢 [wasdwx](https://github.com/wasdwx) 在 [PR #5](https://github.com/nocookies111/life-798/pull/5) 中贡献底部导航栏避让系统导航栏的修复。
- 感谢 [zhuying66](https://github.com/zhuying66) 在 [PR #22](https://github.com/nocookies111/life-798/pull/22) 中提出刷新验证码后的焦点改进；已结合异步加载流程适配整合。
- 感谢 [luckjokerwang](https://github.com/luckjokerwang) 在 [PR #24](https://github.com/nocookies111/life-798/pull/24) 中提供官方版本兼容问题的分析与修复建议；当前修复由本项目独立分析实现，未直接合并该 PR。

上述项目及其代码继续遵循各自的许可证，本项目的 MIT License 不替代其许可证。

## 免责声明

本项目按现状提供，不对可用性、准确性或使用结果作任何保证，使用风险由使用者自行承担；不免除或限制法律规定不得免除或限制的责任。

## 许可证

Android 工程原有源码保留 [MIT License](LICENSE)。档案版引入的 Wenku8 界面源码及各组件、字体的许可与出处随模块提供。[档案版许可说明](flutter_ui/assets/licenses/WaterWidget-archive.txt)
