package com.water.widget.plugin

import android.content.Context
import android.net.Uri
import kotlin.time.TimeSource
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RegisteredPlugin(
    val packageName: String,
    val enabled: Boolean,
    val installed: Boolean = true,
    val trusted: Boolean = false
)

data class PluginCardUpdate(val packageName: String, val result: PluginResult)

class PluginRegistry internal constructor(
    private val client: PluginClient,
    private val preferences: PluginPreferences,
    private val discoverPackages: () -> Set<String>,
    private val isInstalledTrusted: (String) -> Boolean = { false }
) {
    constructor(context: Context) : this(
        context.applicationContext,
        AndroidPluginPreferences(context.applicationContext)
    )

    private constructor(context: Context, preferences: AndroidPluginPreferences) : this(
        PluginClient(AndroidPluginTransport(context, preferences::trustedSigners)),
        preferences,
        {
            AndroidPluginTransport.services(context)
                .mapTo(mutableSetOf()) { it.packageName }
        },
        { packageName ->
            AndroidPluginTransport.isTrustedInstalled(
                context,
                packageName,
                preferences.trustedSigners(packageName)
            )
        }
    )

    suspend fun installedPlugins(): List<RegisteredPlugin> = readPlugins(includeImported = false)

    internal suspend fun listedPlugins(): List<RegisteredPlugin> = readPlugins(includeImported = true)

    private suspend fun readPlugins(includeImported: Boolean): List<RegisteredPlugin> =
        withContext(Dispatchers.IO) {
            val enabled = preferences.enabledPackages()
            val installed = discoverPackages()
            val trusted = installed.filterTo(mutableSetOf()) { packageName ->
                runCatching { isInstalledTrusted(packageName) }.getOrDefault(false)
            }
            // A package whose signer changed without a verified Android rotation lineage must
            // not remain enabled from a previous installation.
            val revoked = enabled.intersect(installed) - trusted
            revoked.forEach { preferences.setEnabled(it, false) }
            val active = enabled - revoked
            val listed = if (includeImported) installed + preferences.importedPackages() else installed
            listed.sorted().map { packageName ->
                RegisteredPlugin(
                    packageName = packageName,
                    enabled = packageName in active && packageName in trusted,
                    installed = packageName in installed,
                    trusted = packageName in trusted
                )
            }
        }

    internal suspend fun importPlugin(context: Context, uri: Uri): PluginImportResult =
        withContext(Dispatchers.IO) {
            val apk = AndroidPluginApkReader.read(context, uri)
                ?: return@withContext PluginImportResult.Rejected("无法读取有效的 APK 文件")
            synchronized(importLock) {
                when (val result = PluginImporter.validate(apk, context.packageName)) {
                    is PluginImportResult.NeedsTrust -> {
                        val existing = preferences.trustedSigners(result.packageName)
                        if (PluginImporter.signerMatches(
                                apk.signerCertificateSha256,
                                apk.signingCertificateHistorySha256,
                                existing
                            )
                        ) {
                            preferences.addImportedPackage(result.packageName)
                            PluginImportResult.Accepted(result.packageName)
                        } else {
                            result.copy(previouslyTrusted = existing.isNotEmpty())
                        }
                    }
                    else -> result
                }
            }
        }

    internal suspend fun confirmPluginTrust(packageName: String, signerCertificateSha256: Set<String>) =
        withContext(Dispatchers.IO) {
            require(PluginImporter.isPluginPackage(packageName)) { "包名不符合插件命名规则" }
            require(PluginImporter.isValidSignerSet(signerCertificateSha256)) { "插件签名指纹无效" }
            synchronized(importLock) {
                preferences.setTrustedSigners(packageName, signerCertificateSha256)
                preferences.addImportedPackage(packageName)
            }
        }

    suspend fun enabledPackages(): Set<String> =
        withContext(Dispatchers.IO) { preferences.enabledPackages() }

    suspend fun setEnabled(packageName: String, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            if (enabled) {
                require(packageName in discoverPackages()) { "请先安装插件" }
                require(isInstalledTrusted(packageName)) { "插件签名未获信任，请重新导入并确认签名" }
            }
            preferences.setEnabled(packageName, enabled)
        }
    }

    suspend fun fetchCards(packageName: String, requestJson: String = "{}"): PluginResult =
        client.fetchCards(packageName, requestJson)

    /**
     * The home screen completes coreRendered after displaying the core content. Each enabled
     * package then emits independently. Replace its cards with each update, including PLUGIN_DIED.
     * Cancelling the collector releases its bindings. A package-specific collector lets the UI
     * start or stop one plugin without interrupting the others.
     */
    fun observeEnabledCards(
        coreRendered: Deferred<Unit>,
        requestJson: String = "{}",
        packageName: String? = null
    ): Flow<PluginCardUpdate> = channelFlow {
        coreRendered.await()
        val started = TimeSource.Monotonic.markNow()
        for (enabledPackage in enabledPackages()) {
            if (packageName != null && enabledPackage != packageName) continue
            launch {
                client.watchCards(enabledPackage, requestJson, started).collect { result ->
                    send(PluginCardUpdate(enabledPackage, result))
                }
            }
        }
    }

    private companion object {
        val importLock = Any()
    }
}

internal interface PluginPreferences {
    fun enabledPackages(): Set<String>
    fun setEnabled(packageName: String, enabled: Boolean)
    fun importedPackages(): Set<String>
    fun addImportedPackage(packageName: String)
    fun trustedSigners(packageName: String): Set<String> = emptySet()
    fun setTrustedSigners(packageName: String, signers: Set<String>) = Unit
}

private class AndroidPluginPreferences(context: Context) : PluginPreferences {
    private val preferences by lazy {
        context.getSharedPreferences("third_party_plugins", Context.MODE_PRIVATE)
    }

    override fun enabledPackages(): Set<String> =
        preferences.all.filterValues { it == true }.keys.toSet()

    override fun setEnabled(packageName: String, enabled: Boolean) {
        val editor = preferences.edit()
        if (enabled) editor.putBoolean(packageName, true) else editor.remove(packageName)
        editor.apply()
    }

    override fun importedPackages(): Set<String> =
        preferences.getStringSet("imported_packages", null).orEmpty().toSet()

    override fun addImportedPackage(packageName: String) {
        preferences.edit().putStringSet("imported_packages", importedPackages() + packageName).apply()
    }

    override fun trustedSigners(packageName: String): Set<String> =
        preferences.getStringSet("trusted_signers:$packageName", null).orEmpty().toSet()

    override fun setTrustedSigners(packageName: String, signers: Set<String>) {
        check(
            preferences.edit()
                .putStringSet("trusted_signers:$packageName", signers.toSet())
                .commit()
        ) { "无法保存插件签名信任记录" }
    }
}
