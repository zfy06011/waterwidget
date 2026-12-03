# WaterWidget

Android 校园服务客户端。普通版和星域测试版都使用 Flutter 星域界面。星域「添加插件」支持从公开 GitHub 发行版或本地文件导入签名的 `.wplug`，插件直接在应用内启用。

## 当前进度

`feature/runtime-v2` 已完成五期开发，最新本地交付为 **星域 v46 测试 APK**和**到梦空间 V2 2.0.0**。蔚来校园、慧生活和宿舍门禁也已有 V2 测试包。v46 与 v45 同包名、同签名，可与普通版并存。实际覆盖安装和账号、设备、支付等流程待真机验收。本仓库提供 Runtime V2 源码，真机验收仍待完成。[五期进度、交付位置和真机验收清单](host/docs/STAR_FIELD.md)

## 界面

每颗星卡独立展开，可设置两个快捷功能。界面支持深浅主题、减少动效、省电及三档背景粒子强度。安装适用 Android 13（API 33）及以上、arm64-v8a。

独立星域测试版使用 `com.water.widget.clientfix`，普通版使用 `com.water.widget`。[界面预览与验收](host/docs/STAR_FIELD.md)

## 工程结构

| 路径 | 内容 |
| --- | --- |
| [项目文件规范](AGENTS.md) | 文件归属、签名材料、归档和清理规则 |
| [host/android/](host/android/) | Android 宿主、业务界面、Gradle Wrapper 及回归测试 |
| [host/android/flutter_ui/](host/android/flutter_ui/) | Flutter 星域界面、宿主桥接客户端和界面回归 |
| [plugins/](plugins/) | 一个插件一个文件夹，V2 和 V1 源码分别放在该插件的 v2 和 v1 目录 |
| [插件开发指南](host/docs/PLUGIN_DEVELOPMENT.md) | V2 插件结构、签名打包和 GitHub Release 导入 |
| [V2 架构](host/docs/RUNTIME_V2_ARCHITECTURE.md) | 插件运行、通用能力及五期技术记录 |
| [星域构建与验收](host/docs/STAR_FIELD.md) | 当前进度、安装顺序与真机待验项目 |
| [旧 AIDL 协议](host/plugin-api/README.md) | 独立 APK 示例及旧协议参考 |
| [书架版 v31 存档](host/docs/archive/bookshelf-v31/) | 历史实现记录与截图 |
| [安全与隐私](SECURITY.md) | 配置、签名、日志和公开附件的处理 |

本机插件签名材料放在 `host/signing/`，其他 Git 工作树放在 `host/worktrees/`。历史 APK、设计原稿和各期交付保存在 `archive/`。这些目录由 Git 忽略，发布前按 [安全与隐私](SECURITY.md) 核对附件。

## 本地构建

使用 JDK 21、Android SDK（compile SDK 37、Build Tools 36.0.0、NDK 28.2.13676358、CMake 3.22.1）、Flutter 3.47.7 和 PowerShell 7。将 `JAVA_HOME`、`ANDROID_HOME` 配好，并将 Flutter 加到 PATH 或设置 `FLUTTER_ROOT`。

离线验证可以直接指定 [配置模板](host/android/secrets.properties.example)。访问实际服务时，使用放在 `host/android/secrets.properties` 中的授权配置，或用 `-PwaterwidgetServiceConfigFile=<路径>` 指定文件。

```powershell
# Flutter 静态检查与界面测试
Push-Location host/android/flutter_ui
flutter pub get
flutter analyze --no-pub lib test
flutter test --no-pub
Pop-Location

# Android 普通版单测及本机调试 APK，使用示例服务配置
Push-Location host/android
.\gradlew.bat '-PwaterwidgetServiceConfigFile=secrets.properties.example' :app:testDebugUnitTest :app:assembleDebug
Pop-Location

# Release 方式构建独立星域测试包，需要对应的本机签名配置
pwsh -File ./host/build.ps1 -ArchiveUi
```

Gradle 的 APK 默认输出到 `host/android/app/build/outputs/apk/`，`host/build.ps1` 另外把宿主 APK 复制到 `host/dist/`。验收后按 [星域交付说明](host/docs/STAR_FIELD.md#本地交付位置)整理归档。

APK 签名构建用 `ANDROID_KEYSTORE_PATH`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 或本地 `host/signing.local.psd1`。覆盖既有安装时核对对应的包名、版本码和签名。详情见 [Android 说明](host/android/README.md) 与 [Flutter 模块](host/android/flutter_ui/README.md)。

## 许可

原有 Android 源码保留其 [MIT 许可](host/android/LICENSE)。档案界面的 Wenku8 Flutter 来源、GPL 许可及独立第三方组件与字体声明见 [档案版许可说明](host/android/flutter_ui/assets/licenses/WaterWidget-archive.txt)。公开分发 APK 时，按所分发的组合核对对应源码和许可声明。
