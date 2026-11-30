# WaterWidget

Android 校园服务客户端。慧生活支持取水、设备管理、账户、钱包与账单、积分任务。宿舍门禁支持授权账户的绑定管理和最近操作回执。档案版通过 Flutter 立体书架提供插件目录与收藏，普通版沿用 Android 原生首页。

## 界面

[插件书架](docs/preview/01-shelf-light.png) · [慧生活](docs/preview/02-water-plugin.png) · [宿舍门禁](docs/preview/06-door-plugin.png) · [显示偏好](docs/preview/03-profile.png)

预览由离屏测试使用示例数据渲染。当前档案版版本码为 `31`。安装适用 Android 13（API 33）及以上、arm64-v8a。

## 工程结构

| 路径 | 内容 |
| --- | --- |
| [android/](android/) | Android 宿主、业务界面、Gradle Wrapper 及回归测试 |
| [android/flutter_ui/](android/flutter_ui/) | 档案版 Flutter 界面和测试 |
| [plugins/water/](plugins/water/) · [plugins/door/](plugins/door/) | 两个插件示例，使用本地示例数据 |
| [plugins/weilai/](plugins/weilai/) | 插件试验结构 |
| [插件开发指南](docs/PLUGIN_DEVELOPMENT.md) | 从独立 APK、AIDL 卡片到 GitHub Release 发布与导入 |
| [docs/PLAN.md](docs/PLAN.md) | 当前界面优化及待真机验收项 |

## 本地构建

使用 JDK 21、Android SDK（compile SDK 37、Build Tools 36.0.0、NDK 28.2.13676358）。构建档案版需要 Flutter 3.47.7 和 PowerShell 7。将 `JAVA_HOME`、`ANDROID_HOME` 配好，并将 Flutter 加到 PATH 或设置 `FLUTTER_ROOT`。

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

# 档案版签名构建，需要本机签名配置
pwsh -File .\build.ps1 -ArchiveUi
```

签名构建用 `ANDROID_KEYSTORE_PATH`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 或本地 `signing.local.psd1`。覆盖既有安装时用对应的签名验证。详情见 [Android 说明](android/README.md) 与 [Flutter 模块](android/flutter_ui/README.md)。

## 许可

原有 Android 源码保留其 [MIT 许可](android/LICENSE)。档案界面的 Wenku8 Flutter 来源、GPL 许可及独立第三方组件与字体声明见 [档案版许可说明](android/flutter_ui/assets/licenses/WaterWidget-archive.txt)。将仓库转为公开或发布 APK 前，按所分发的组合核对对应源码和许可声明。
