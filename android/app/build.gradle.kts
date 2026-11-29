import java.util.Properties
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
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
val secretsFile = rootProject.file("secrets.properties")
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

android {
    namespace = "com.water.widget"
    compileSdk = 37
    buildToolsVersion = "36.0.0"
    // Pin the NDK for reproducible packaging of Android native dependencies.
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.water.widget"
        // 正式包名保持固定；仅显式构建的本地预览使用独立包名。
        minSdk = 33
        targetSdk = 35
        versionCode = if (clientFixPreview) 32 else 28
        buildConfigField("boolean", "ARCHIVE_UI", clientFixPreview.toString())
        buildConfigField("boolean", "STARDRIVE_UI", clientFixPreview.toString())
        versionName = "5.7.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["starDriveEnabled"] = "false"

        // 敏感配置注入 BuildConfig，源码不包含实际值。
        buildConfigField("String", "API_GATEWAY", "\"${apiGateway}\"")
        buildConfigField("String", "SIGN_SALT", "\"${signSalt}\"")
        buildConfigField("String", "APP_SIGN_SALT", "\"${appSignSalt}\"")
        buildConfigField("String", "MINI_SIGN_SALT", "\"${miniSignSalt}\"")
        buildConfigField("String", "API_CID", "\"${apiCid}\"")



        // 宿舍特供版换成自己的应用名，便于在桌面上和标准版区分。

        // 面向现代安卓真机分发；移除 32 位 ARM 与 x86 系列原生库以缩减 bundled ML Kit 扫码库体积。
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("../src/main/AndroidManifest.xml")
            java.directories += "../src/main/java"
            kotlin.directories += "../src/main/kotlin"
            res.directories += "../src/main/res"
            assets.directories += "../src/main/assets"
        }
        getByName("test") {
            kotlin.directories += "../src/test/kotlin"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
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
                manifestPlaceholders["starDriveEnabled"] = "true"
                applicationIdSuffix = ".stardrive"
                versionNameSuffix = "-stardrive"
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
            // Keep the StarDrive preview package isolated from the production application.
            if (clientFixPreview) {
                manifestPlaceholders["starDriveEnabled"] = "true"
                applicationIdSuffix = ".stardrive"
                versionNameSuffix = "-stardrive"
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

tasks.withType<KotlinCompile>().configureEach {
    // The old Flutter shelf preview is retained as source reference but is not part
    // of the StarDrive WebView APK.
    exclude("**/ShelfPreviewActivity.kt")
}

dependencies {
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

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
