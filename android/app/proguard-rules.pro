# Retain the scanner classes covered by the PR author's device tests for this R8 rollout.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }

# The isolated plugin service loads this bridge by its JNI symbol.
-keep class com.water.widget.wplug.runtime.QuickJsNative {
    native <methods>;
}
