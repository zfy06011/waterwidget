# WaterWidget 插件开发指南

WaterWidget 插件是独立的 Android APK。宿主通过 Binder/AIDL 调用插件服务，由宿主展示插件返回的卡片。第一个插件可以只返回一张卡片，再按需增加 v2 的文件处理入口。

## 1. 创建 Android 插件工程

使用 Android Studio 创建一个 Kotlin Android 应用。选择自己稳定且唯一的 `applicationId`，格式为 `com.water.widget.plugin.<标识>`，例如 `com.water.widget.plugin.hello`。以下配置与仓库示例的 SDK 范围一致。在支持这些 SDK 的 Android Gradle Plugin 上启用 AIDL。

```kotlin
android {
    namespace = "com.water.widget.plugin.hello"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.water.widget.plugin.hello"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }
    buildFeatures { aidl = true }
}
```

在独立工程的 `app/src/main/aidl/com/water/widget/plugin/IPluginService.aidl` 放入以下接口。它与[宿主的共享接口](../plugin-api/src/main/aidl/com/water/widget/plugin/IPluginService.aidl)一致。包名、方法顺序和参数是跨 APK 的协议，发布后要保持兼容。

```aidl
package com.water.widget.plugin;

interface IPluginService {
    int protocolVersion();
    String fetchCards(String requestJson);
    String importSelectedFile(in byte[] data, String mimeType);
}
```

## 2. 注册服务并返回卡片

合并以下内容到 `app/src/main/AndroidManifest.xml` 的 `<application>`。每个插件只声明一个能够响应该 action 的导出服务。给应用配置容易识别的名称。应用的启动页可以用来展示版本或插件设置，在部分厂商系统上也方便用户首次主动打开插件。

```xml
<meta-data android:name="com.water.widget.plugin.CATEGORY" android:value="tools" />
<meta-data android:name="com.water.widget.plugin.PROTOCOL_VERSION" android:value="1" />
<service android:name=".HelloService" android:exported="true">
    <intent-filter>
        <action android:name="com.water.widget.plugin.ACTION_PLUGIN" />
    </intent-filter>
</service>
```

在 `app/src/main/java/com/water/widget/plugin/hello/HelloService.kt` 实现服务。这个示例返回 v1 协议，并使用共享 AIDL 生成的 `Stub`。

```kotlin
package com.water.widget.plugin.hello

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.water.widget.plugin.IPluginService

class HelloService : Service() {
    private val binder = object : IPluginService.Stub() {
        override fun protocolVersion() = 1

        override fun fetchCards(requestJson: String?): String =
            """{"cards":[{"id":"hello","title":"你好","body":"来自独立 APK 的第一张卡片"}]}"""

        override fun importSelectedFile(data: ByteArray?, mimeType: String?): String =
            throw UnsupportedOperationException("Protocol v1")
    }

    override fun onBind(intent: Intent): IBinder = binder
}
```

`cards` 是 JSON 数组，`id`、`title`、`body` 都是字符串。响应上限为 64 KiB UTF-8、20 张卡片、JSON 深度 4。把取卡做成快速、可重复的读取操作，优先返回本地数据。宿主对每次 RPC 有 2 秒响应时限，首次连接与取卡总预算为 5 秒。

### 插件自己的登录页（可选，v1 和 v2 均可用）

需要账号的插件在自己的 APK 中提供一个登录 Activity。在 `<application>` 内声明一个已启用、可导出、无需调用方权限的入口，类名替换为实际实现。

```xml
<activity android:name=".AccountActivity" android:exported="true">
    <intent-filter>
        <action android:name="com.water.widget.plugin.action.LOGIN" />
        <category android:name="android.intent.category.DEFAULT" />
    </intent-filter>
</activity>
```

启用并信任插件后，详情页会显示「登录此插件」。宿主只在该插件包内查找唯一匹配的 Activity，点击后以显式 Intent 打开。插件负责身份验证、保存会话以及调用 `finish()` 返回。宿主在返回后重新读取卡片，登录结果以插件自己的会话为准。用户取消也能正常返回。没有账号功能的插件可以省略此声明。此操作不传递账号、令牌或文件授权，不需要改动 AIDL。

## 3. 可选的 v2 文件能力

只有需要处理用户主动选择的文件时，才把清单里的协议和 `protocolVersion()` 一起改为 `2`，并在应用级增加以下声明。

```xml
<meta-data android:name="com.water.widget.plugin.CAPABILITIES"
    android:value="host.storage.selected.read" />
```

在同一个 `Stub` 中实现 `importSelectedFile`。当前档案版会在插件启用、用户已授权并通过系统选择器明确选中文件时，交付最多 128 KiB 的字节和参考 MIME 类型。返回值仍为卡片 JSON。宿主账号、支付、门禁等由宿主独立处理；插件自身的 Android 权限由 Android 管理。

```kotlin
override fun importSelectedFile(data: ByteArray?, mimeType: String?): String {
    val bytes = requireNotNull(data)
    require(bytes.size <= 128 * 1024)
    return """{"cards":[{"id":"file.summary","title":"已读取文件","body":"${bytes.size} 字节"}]}"""
}
```

完整的能力、签名轮换及重装授权规则见[协议说明](../plugin-api/README.md)。

## 4. 构建、签名与发布

1. 用 Android Studio 的 **Generate Signed App Bundle or APK → APK** 生成签名 release APK。日常本机调试也可以先用 `:app:assembleDebug` 验证。分发使用独立可安装的 APK。
2. 后续版本继续使用相同包名和签名，并递增 `versionCode`。用 `apksigner verify --print-certs app-release.apk` 核对签名证书 SHA-256，并在 Release 说明里公布指纹。
3. 在公开 GitHub 仓库创建 Release，把 APK 上传到 **Assets**。单个 APK 上限为 100 MiB。用带版本号的文件名，并在 Release 说明写明最低 Android 版本、适用架构和首次启动步骤。
4. 分享仓库 URL、某个 Release 页面或 `.apk` 下载直链。指定版本的链接便于复现。仓库 URL 和 `/releases/latest` 读取 GitHub 的最新正式 Release，预发布版本可分享其 `/releases/tag/<tag>` 页面。

```text
https://github.com/OWNER/REPO
https://github.com/OWNER/REPO/releases/tag/v1.0.0
https://github.com/OWNER/REPO/releases/download/v1.0.0/hello-1.0.0.apk
```

[GitHub Release 链接说明](https://docs.github.com/en/repositories/releasing-projects-on-github/linking-to-releases)

## 5. 在 WaterWidget 验收

1. 在「星域」点「添加插件」，选择「GitHub 导入」，粘贴链接并选中 APK。也可以从系统文件选择器本地导入。
2. 核对提示中的包名和证书指纹，确认信任。登记后可从浏览器下载对应 APK，交给 Android 安装，再回 WaterWidget 启用。已装过同一 APK 时，可直接在宿主启用。当前 GitHub 导入面向可公开访问的 Release，不使用 GitHub 登录凭据。
3. 从宿主验证卡片。v2 再使用合成文件测试授权、128 KiB 边界、取消和撤权。同签覆盖更新应保留授权，同签卸载重装则需重新授予。
4. 如果 HyperOS 等系统拦截跨应用服务冷启动，先正常打开插件，再回宿主重试，以区分系统启动限制和协议问题。

仓库中的[水插件](../plugins/water/)和[门插件](../plugins/door/)是可单独构建的 v1 示例，使用本地演示数据。
