# Retain the scanner classes covered by the PR author's device tests for this R8 rollout.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }

# The isolated plugin service loads this bridge by its JNI symbol.
-keep class com.water.widget.wplug.runtime.QuickJsNative {
    native <methods>;
}

# Signed plugin code is linked after R8. Keep the API, its Kotlin superclasses and runtime symbols.
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class com.google.gson.stream.** { *; }
-keep class com.google.gson.Strictness { *; }
-keep,includedescriptorclasses class com.water.widget.flutter.** { *; }
-keep,includedescriptorclasses class com.water.widget.network.** { *; }
-keep,includedescriptorclasses class com.water.widget.wplug.WplugNetwork** { *; }
-keep class com.water.widget.wplug.WplugOfficial { *; }
-keep,includedescriptorclasses class com.water.widget.* { *; }
-keep,includedescriptorclasses class com.water.widget.ble.* { *; }
-keep,includedescriptorclasses class com.water.widget.ui.*UiState { *; }
-keep,includedescriptorclasses class com.water.widget.ui.DashboardViewModel { *; }
-keep,includedescriptorclasses class com.water.widget.campus.OfficialLoginActivity** { *; }
-keep class com.water.widget.plugin.weilai.model.PayLaunch** { *; }
-keep class com.water.widget.plugin.weilai.util.* { *; }
