package com.water.widget.plugin

import android.content.Context
import android.content.pm.PackageManager

/**
 * Optional display metadata. The package name remains the stable plugin ID.
 * These fields are supplied by the APK author; they confer no permissions or trust.
 */
data class PluginDescriptor(
    val id: String,
    val title: String,
    val versionName: String?,
    val versionCode: Long,
    val category: String?,
    val declaredProtocol: Int?
) {
    companion object {
        internal const val CATEGORY_KEY = "com.water.widget.plugin.CATEGORY"
        internal const val PROTOCOL_KEY = "com.water.widget.plugin.PROTOCOL_VERSION"
        private val categories = setOf("campus", "productivity", "tools", "media", "other")

        internal fun displayText(value: CharSequence?, limit: Int): String? =
            value?.toString()?.filterNot {
                it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt()
            }?.trim()?.take(limit)?.takeIf { it.isNotBlank() }

        internal fun category(value: String?): String? = value?.takeIf { it in categories }

        internal fun read(context: Context, packageName: String): PluginDescriptor? =
            runCatching {
                val manager = context.packageManager
                val info = manager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_META_DATA.toLong())
                )
                val app = requireNotNull(info.applicationInfo)
                val metadata = app.metaData
                PluginDescriptor(
                    id = info.packageName,
                    title = displayText(manager.getApplicationLabel(app), 80) ?: info.packageName,
                    versionName = displayText(info.versionName, 40),
                    versionCode = info.longVersionCode,
                    category = category(metadata?.getString(CATEGORY_KEY)),
                    declaredProtocol = metadata?.getInt(PROTOCOL_KEY, 0)?.takeIf { it > 0 }
                )
            }.getOrNull()
    }
}
