# 星域官方插件的构建与维护

[插件源码目录](../../plugins/README.md) · [星域交付与验收](STAR_FIELD.md) · [第三方脚本插件](PLUGIN_DEVELOPMENT.md)

## 交付边界

星域 v66 使用五个签名的 WPlug v3 包。每个包携带 `plugin.json`、`backend.dex` 和 `signature.ed25519`。首次启动从 APK 的 `assets/builtin-wplug` 安装。插件管理通过同一个 `WplugStore` 完成启停、升级、回滚、移除和重装。

| 插件 | 持久化 ID | 源目录 | 功能数 |
|---|---|---|---:|
| 慧生活 | builtin.water | plugins/huilife/official/src | 5 |
| 一休门锁 | builtin.door | plugins/dorm-door/official/src | 2 |
| 喜鹊儿 | builtin.xiqueer | plugins/xiqueer/official/src | 12 |
| 蔚来校园 | builtin.weilai | plugins/weilai-campus/official/src | 11 |
| 到梦空间 | builtin.daomeng | plugins/daomeng-space/official/src | 6 |

每个包的 Entry 实现 OfficialEntry。三个联网插件分别提供业务模块和自己的服务接口、存储或仓库实现。慧生活和门锁提供页面状态生成与操作分发，调用宿主的设备控制、账号、系统界面和后台服务。取水中的紧急停水保留在宿主，移除插件也可停水。

宿主仍编译 Flutter 页面和动效、路由表、系统组件、共享接口及 Android 权限处理。现有页面内的后端逻辑可以单独升级。新增 Flutter 页面、新插件 ID、新权限或改变共享接口需要同步发布宿主。移除会撤销安装和使用入口，原 APK 中的重装副本仍在。

## 信任和数据

官方后端在宿主进程中运行，具有宿主权限。仅对固定的官方 ID、发布者公钥指纹、签名、DEX 哈希、接口版本、能力和页面集合全部相符的包开启该加载路径。普通导入包沿用原有脚本沙箱和授权流程。不得将发布密钥、含本机服务配置的 APK、签名插件包或真实账号资料提交到公共仓库。

安装记录保存在应用私有目录。原三个入口包升级时沿用 ID 和启用状态。原喜鹊儿、到梦空间首次迁移读取 embedded_plugins 的历史开关。已主动移除的官方插件在冷启动时不会自动装回。停用或移除保留官方插件的账号、缓存、绑定、收藏和未决订单，用户可以在「我的 → 管理」重新安装。

到梦空间官方包安装后移除 org.waterwidget.daomeng 的旧扩展记录，保留旧加密数据。若只有旧网页会话，在到梦空间登录后使用「账号核验 → 恢复旧版网页会话」。仅当服务端返回的用户 ID 与当前账号一致时才写入。已有网页会话不会被覆盖。

## 构建

v74 使用喜鹊儿、到梦空间和蔚来校园 3.0.1，慧生活、一休门锁 3.0.0。从 v73 交付资产开始时，第 2 步对 xiqueer 与 daomeng 分别使用 `--only` 和 `--version 3.0.1`。备份原两包到 `build/design-check/v74-base/` 以验证升级和回滚。只有哈希、来源和授权均符合预期的原内置包会在首次启动时升级，保留用户的停用、移除与回滚选择。

v73 的蔚来校园包版本为 3.0.1，其他四个为 3.0.0。从零构建时先按下文生成五包，再在第 2 步使用相同工具和签名参数，将版本和目标参数改成 `--only weilai --version 3.0.1` 单独生成蔚来校园。已有 v72 资产时只需替换蔚来校园。回归测试使用 `build/design-check/v73-base/weilai.wplug` 中的原 v72 包核对升级和回滚。

首次启动会检查是否为原 v72 内置蔚来校园包。仅对哈希一致、来源为空且授权未变的包进行一次升级，保留启停状态。已移除、其他版本或用户回滚后的包不会反复自动安装。

在 `host/android` 使用 PowerShell 7，先按[宿主说明](../android/README.md#配置参数)设置服务配置与签名环境。安装 Python 的 `cryptography` 依赖。下面的 `$serviceConfig` 是授权配置文件路径，`$builderJar` 是 AGP 9.3.0 的 builder JAR，`$publisherKey` 是原发布者私钥路径。请通过本地环境提供这些值，不要将其写入项目。确认 `JAVA_HOME`、`ANDROID_HOME`、`WPLUG_OFFICIAL_FINGERPRINT`、APK 签名和教务服务配置已加载。

发布者编译与宿主打包分开执行。不要在两次调用之间执行 `clean`。下面的示例使用同一 PowerShell 会话，任一步报错即停止。

1. 按宿主发行配置调用 Gradle，传入 `-PcompileOfficialPlugins=true :app:compileReleaseKotlin`。这一步编译插件源码，禁止产出包含两套后端的 APK。
2. 在同一目录运行下方打包命令。D8 使用与项目相同的 AGP 9.3 builder JAR。插件签名使用对应的本机 Ed25519 私钥。工具默认将五个包写入 `app/build/official-assets/builtin-wplug`。

```powershell
$common = @('-PclientFixPreview=true', '-Ptarget-platform=android-arm64', "-PwaterwidgetServiceConfigFile=$serviceConfig")
$javaExe = Join-Path $env:JAVA_HOME 'bin/java.exe'
$androidSdk = $env:ANDROID_HOME
.\gradlew.bat @common '-PcompileOfficialPlugins=true' :app:compileReleaseKotlin
if ($LASTEXITCODE -ne 0) { throw "插件编译失败 $LASTEXITCODE" }
python -B ../tools/official_plugins.py --java $javaExe --sdk $androidSdk --d8 $builderJar --key $publisherKey --version 3.0.0
if ($LASTEXITCODE -ne 0) { throw "插件打包失败 $LASTEXITCODE" }
```

3. 去掉 `-PcompileOfficialPlugins=true`，按原发行配置调用 `:app:testDebugUnitTest :app:assembleRelease`。核对官方插件测试结果，包括跳过数。迁移测试需要旧的三个入口包放在 `build/design-check/v65-original-packages`，升级和回滚测试读取 `build/design-check/v66-fixtures` 中用于版本比较的签名测试包。测试包仅用于测试。
4. 对生成的 APK 运行 `python -B ../tools/check_official_apk.py app/build/outputs/apk/release/app-release.apk`，再用 Android 构建工具核对 APK 签名和对齐。该脚本检查 APK 中的签名包和压缩后的符号引用。设备端仍需验证 ART 加载、系统权限、登录和业务行为。

以下命令对应第 3、4 步。签名包输出在 `app/build/outputs/apk/release/`。验收时将输出的签名证书摘要与现有安装包逐项比对。

```powershell
.\gradlew.bat @common :app:testDebugUnitTest :app:assembleRelease
if ($LASTEXITCODE -ne 0) { throw "宿主构建失败 $LASTEXITCODE" }
$apk = 'app/build/outputs/apk/release/app-release.apk'
python -B ../tools/check_official_apk.py $apk
if ($LASTEXITCODE -ne 0) { throw "接口校验失败 $LASTEXITCODE" }
& "$androidSdk/build-tools/36.0.0/apksigner.bat" verify --verbose --print-certs $apk
if ($LASTEXITCODE -ne 0) { throw "签名校验失败 $LASTEXITCODE" }
& "$androidSdk/build-tools/36.0.0/zipalign.exe" -c -P 16 4 $apk
if ($LASTEXITCODE -ne 0) { throw "对齐校验失败 $LASTEXITCODE" }
```

[打包工具](../tools/official_plugins.py)读取发布者编译产物。[APK 检查工具](../tools/check_official_apk.py)检查签名、插件代码与宿主的分离情况及压缩后的方法引用。

单独升级一个插件时，在第二步加上 `--only xiqueer --version 3.0.1 --out $privateOutput` 等参数，保持发布者和接口兼容。把生成的单个文件通过「插件管理 → ⋮ → 从文件更新」导入。版本号必须比当前版本高。原入口包没有可执行后端，不会作为回滚目标。官方插件迁移到 v3 后安装过新版本才会出现「恢复上一版本」。

## 手机验收

1. 从旧版覆盖安装，确认五个官方插件顺序、开关和菜单，检查旧版到梦空间扩展已消失。
2. 核对首页折叠、长按拖动、底栏切页、夜间模式和历史快捷入口。
3. 用已有账号检查课表、学分与附近设备，核对门锁绑定、取水设备及账单。避免触发实际开锁、出水、下单、签到或报名。
4. 逐个停用、移除、冷启动和重新安装，核对其他插件可用及原账号数据保留。使用高版本签名包检查更新和回滚。
