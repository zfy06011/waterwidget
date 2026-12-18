import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseKeystorePath = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull
val releaseKeystorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
val releaseSigningConfigured = listOf(
    releaseKeystorePath,
    releaseKeystorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).all { !it.isNullOrBlank() }

// 敏感配置：签名盐值、API 地址等从 secrets.properties 读取，不提交到版本控制。
val secretsFile = rootProject.file(
    providers.gradleProperty("waterwidgetServiceConfigFile").orElse("secrets.properties").get()
)
val secretsProps = Properties()
if (secretsFile.exists()) {
    secretsProps.load(secretsFile.inputStream())
}
val apiGateway = secretsProps.getProperty("API_GATEWAY", "")
val signSalt = secretsProps.getProperty("SIGN_SALT", "")
val appSignSalt = secretsProps.getProperty("APP_SIGN_SALT", "")
val miniSignSalt = secretsProps.getProperty("MINI_SIGN_SALT", "")
val apiCid = secretsProps.getProperty("API_CID", "")

val clientFixPreview = providers.gradleProperty("clientFixPreview").orNull == "true"
// Compile the publisher artifacts in a separate invocation. The APK must never link these classes.
val publisherBuild = providers.gradleProperty("compileOfficialPlugins").orNull == "true"
val pluginSources = listOf("huilife","dorm-door","weilai-campus","xiqueer","daomeng-space")
    .map { rootProject.file("../../plugins/$it/official/src") }
val officialPluginFingerprint = providers.environmentVariable("WPLUG_OFFICIAL_FINGERPRINT").orElse("").get()
require(officialPluginFingerprint.isEmpty() || Regex("[0-9a-f]{64}").matches(officialPluginFingerprint)) {
    "WPLUG_OFFICIAL_FINGERPRINT must be a lowercase SHA-256 fingerprint"
}

android {
    namespace = "com.water.widget"
    compileSdk = 37
    buildToolsVersion = "36.0.0"
    // 必须显式声明 NDK 版本：不声明时 AGP 8 会跳过 native 库的 strip，
    // Flutter 的 libflutter.so 会以未剥离形态进包（实测 157.5 MB，剥后 11.2 MB）。
    // 这是构建缺陷而非体积取舍，不属于可以调的参数。
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.water.widget"
        // 正式包名保持固定；仅显式构建的本地预览使用独立包名。
        minSdk = 33
        targetSdk = 35
        versionCode = if (clientFixPreview) 74 else 33
        manifestPlaceholders["appLabel"] = if (clientFixPreview) "星域测试版" else "@string/app_name"
        buildConfigField("boolean", "ARCHIVE_UI", clientFixPreview.toString())
        buildConfigField("String", "WPLUG_OFFICIAL_FINGERPRINT", "\"$officialPluginFingerprint\"")
        versionName = if (clientFixPreview) "5.7.0-v34.4.27" else "5.7.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 敏感配置注入 BuildConfig，源码不包含实际值。
        buildConfigField("String", "API_GATEWAY", "\"${apiGateway}\"")
        buildConfigField("String", "SIGN_SALT", "\"${signSalt}\"")
        buildConfigField("String", "APP_SIGN_SALT", "\"${appSignSalt}\"")
        buildConfigField("String", "MINI_SIGN_SALT", "\"${miniSignSalt}\"")
        buildConfigField("String", "API_CID", "\"${apiCid}\"")
        for (key in listOf("XQ_ENVELOPE_KEY", "XQ_RESPONSE_KEY", "XQ_RESPONSE_IV", "XQ_ENCRYPTED_SECRET", "DM_AES_KEY", "DM_AES_IV", "DM_DES_KEY", "DM_DATA_KEY")) {
            val value = providers.environmentVariable(key).orElse("").get()
            require(value.none { it == '\n' || it == '\r' }) { "$key must be a single line" }
            buildConfigField("String", key, "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
        }



        // 宿舍特供版换成自己的应用名，便于在桌面上和标准版区分。

        // 面向现代安卓真机分发；移除 32 位 ARM 与 x86 系列原生库以缩减 bundled ML Kit 扫码库体积。
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("../src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("../src/main/AndroidManifest.xml")
            assets.srcDir("../src/main/assets")
            assets.srcDir("build/official-assets")
            java.directories += "../src/main/java"
            kotlin.directories += "../src/main/kotlin"
            if (publisherBuild) kotlin.directories.addAll(pluginSources.map { it.absolutePath })
            res.directories += "../src/main/res"
            aidl.srcDir("../../plugin-api/src/main/aidl")
        }
        getByName("test") {
            kotlin.directories += "../src/test/kotlin"
            if (!publisherBuild) kotlin.directories.addAll(pluginSources.map { it.absolutePath })
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    packaging {
        dex {
            useLegacyPackaging = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    signingConfigs {
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = file(requireNotNull(releaseKeystorePath))
                storePassword = requireNotNull(releaseKeystorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (clientFixPreview) {
                applicationIdSuffix = ".clientfix"
                versionNameSuffix = "-archive"
            }
            // 验收构建：环境里给了密钥库就复用同一把，避免依赖 ~/.android/debug.keystore。
            if (releaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        getByName("release") {
            if (releaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
            // 预览构建需要在 release 变体里也带上 Flutter 与预览包名，
            // 否则 profile 性能测量只能跑 debug（帧率数据不可用）。
            if (clientFixPreview) {
                applicationIdSuffix = ".clientfix"
                versionNameSuffix = "-archive"
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.configureEach {
    if (!publisherBuild && clientFixPreview && name in setOf("mergeReleaseAssets", "mergeDebugAssets")) {
        val path = layout.buildDirectory.dir("official-assets/builtin-wplug")
        doFirst {
            for (id in listOf("water","door","xiqueer","weilai","daomeng")) {
                check(path.get().file("$id.wplug").asFile.isFile) { "Missing signed package for $id" }
            }
        }
    }
    if (publisherBuild && name in setOf("packageRelease", "packageDebug", "bundleRelease", "bundleDebug")) {
        doFirst { error("Publisher compilation must not package backend classes in the host") }
    }
}

dependencies {
    implementation(project(":flutter"))
    implementation("org.bouncycastle:bcprov-jdk18on:1.84")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("androidx.webkit:webkit:1.15.0")
    implementation("androidx.fragment:fragment:1.7.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    val composeBom = platform("androidx.compose:compose-bom:2026.05.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:0.9.3")
    implementation("com.alipay.sdk:alipaysdk-android:15.8.16")
    // 与 ImageToolbox 相同的 CameraX + ML Kit 扫码路线；bundled 模型无需依赖 Google Play 服务。
    implementation("com.github.T8RIN.QuickieExtended:quickie-bundled:1.18.1")
    implementation("androidx.camera:camera-core:1.5.3")
    implementation("androidx.camera:camera-camera2:1.5.3")
    implementation("androidx.camera:camera-lifecycle:1.5.3")
    implementation("com.google.zxing:core:3.5.3")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
