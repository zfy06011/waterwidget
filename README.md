# WaterWidget

Android 校园服务客户端。普通版和星域测试版共用 Flutter 插件星域。慧生活提供取水、设备、钱包与账单、积分任务和账户管理，宿舍门禁提供开门及操作回执。已启用的第三方插件出现在星域中。通过插件列表上方的「添加插件」可从本地或 GitHub 导入。

## 界面

每颗星卡独立展开，可设置两个快捷功能。界面支持深浅主题、减少动效、省电及三档背景粒子强度。安装适用 Android 13（API 33）及以上、arm64-v8a。

当前星域分支对应 R7。预览包使用 `com.water.widget.clientfix`，版本码 38。普通版使用 `com.water.widget`。[界面预览与验收](docs/STAR_FIELD.md)

## 工程结构

| 路径 | 内容 |
| --- | --- |
| [android/](android/) | Android 宿主、业务界面、Gradle Wrapper 及回归测试 |
| [android/flutter_ui/](android/flutter_ui/) | Flutter 星域界面、宿主桥接客户端和界面回归 |
| [plugins/water/](plugins/water/) · [plugins/door/](plugins/door/) | 两个插件示例，使用本地示例数据 |
| [plugins/weilai/](plugins/weilai/) | 插件试验结构 |
| [插件开发指南](docs/PLUGIN_DEVELOPMENT.md) | 从独立 APK、AIDL 卡片到 GitHub Release 发布与导入 |
| [星域 R7 说明](docs/STAR_FIELD.md) | 界面预览、构建变体与验收 |
| [书架版 v31 存档](docs/archive/bookshelf-v31/) | 历史实现记录与截图 |
| [安全与隐私](SECURITY.md) | 配置、签名、日志和公开附件的处理 |

## 本地构建

使用 JDK 21、Android SDK（compile SDK 37、Build Tools 36.0.0、NDK 28.2.13676358）、Flutter 3.47.7 和 PowerShell 7。将 `JAVA_HOME`、`ANDROID_HOME` 配好，并将 Flutter 加到 PATH 或设置 `FLUTTER_ROOT`。

在 `android` 内按需复制 [配置模板](android/secrets.properties.example) 生成本地 `secrets.properties`。模板用于离线构建及测试。需要实际服务时，请使用获授权的配置。

```powershell
# Flutter 静态检查与界面测试
Push-Location android/flutter_ui
flutter pub get
flutter analyze --no-pub lib test
flutter test --no-pub
Pop-Location

# Android 普通版验证及本机调试 APK
Push-Location android
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
Pop-Location

# 独立测试包签名构建，需要本机签名配置
pwsh -File .\build.ps1 -ArchiveUi
```

签名构建用 `ANDROID_KEYSTORE_PATH`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 或本地 `signing.local.psd1`。覆盖既有安装时用对应的签名验证。详情见 [Android 说明](android/README.md) 与 [Flutter 模块](android/flutter_ui/README.md)。

## 许可

原有 Android 源码保留其 [MIT 许可](android/LICENSE)。档案界面的 Wenku8 Flutter 来源、GPL 许可及独立第三方组件与字体声明见 [档案版许可说明](android/flutter_ui/assets/licenses/WaterWidget-archive.txt)。公开分发 APK 时，按所分发的组合核对对应源码和许可声明。
