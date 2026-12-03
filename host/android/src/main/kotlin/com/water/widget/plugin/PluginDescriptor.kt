package com.water.widget.plugin

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Optional display and capability metadata. The package name is the stable plugin ID.
 * Metadata is self-declared by the APK and never grants trust or permissions by itself.
 */
data class PluginDescriptor(
    val id: String,
    val title: String,
    val versionName: String?,
    val versionCode: Long,
    val category: String?,
    val declaredProtocol: Int?,
    val signerIdentity: String,
    val requestedCapabilities: List<String>,
    val installTime: Long = 0,
    val updateTime: Long = 0,
    internal val currentSigners: Set<String> = emptySet(),
    internal val signingHistory: Set<String> = emptySet(),
    val loginActivity: String? = null
) {
    companion object {
        internal const val LOGIN_ACTION = "com.water.widget.plugin.action.LOGIN"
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
                    PackageManager.PackageInfoFlags.of(
                        (PackageManager.GET_META_DATA or PackageManager.GET_SIGNING_CERTIFICATES).toLong()
                    )
                )
                val app = requireNotNull(info.applicationInfo)
                val signingInfo = requireNotNull(info.signingInfo)
                val currentSigners = signingInfo.apkContentsSigners.orEmpty()
                    .mapTo(mutableSetOf()) { PluginImporter.fingerprint(it.toByteArray()) }
                val signerIdentity = requireNotNull(PluginCapabilities.signerIdentity(currentSigners))
                val metadata = app.metaData
                PluginDescriptor(
                    id = info.packageName,
                    title = displayText(manager.getApplicationLabel(app), 80) ?: info.packageName,
                    versionName = displayText(info.versionName, 40),
                    versionCode = info.longVersionCode,
                    category = category(metadata?.getString(CATEGORY_KEY)),
                    declaredProtocol = metadata?.getInt(PROTOCOL_KEY, 0)?.takeIf { it > 0 },
                    signerIdentity = signerIdentity,
                    requestedCapabilities = PluginCapabilities.parse(
                        metadata?.getString(PluginCapabilities.METADATA_KEY)
                    ),
                    loginActivity = manager.queryIntentActivities(
                        Intent(LOGIN_ACTION).setPackage(packageName).addCategory(Intent.CATEGORY_DEFAULT),
                        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                    ).mapNotNull { it.activityInfo }.filter {
                        it.packageName == packageName && it.exported && it.enabled && it.permission.isNullOrEmpty()
                    }.map { it.name }.distinct().singleOrNull(),
                    installTime = info.firstInstallTime,
                    updateTime = info.lastUpdateTime,
                    currentSigners = currentSigners,
                    signingHistory = signingInfo.signingCertificateHistory.orEmpty()
                        .mapTo(mutableSetOf()) { PluginImporter.fingerprint(it.toByteArray()) }
                )
            }.getOrNull()
    }
}
