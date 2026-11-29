package com.water.widget.plugin

import android.content.Context
import android.net.Uri
import kotlin.time.TimeSource
import kotlin.time.TimeMark
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    val trusted: Boolean = false,
    val descriptor: PluginDescriptor? = null
)

data class PluginCardUpdate(val packageName: String, val result: PluginResult)

class PluginRegistry internal constructor(
    private val client: PluginClient,
    private val preferences: PluginPreferences,
    private val discoverPackages: () -> Set<String>,
    private val isInstalledTrusted: (String) -> Boolean = { false },
    private val readDescriptor: (String) -> PluginDescriptor? = { null }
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
        },
        { packageName -> PluginDescriptor.read(context, packageName) }
    )

    private val importMutex = Mutex()
    private var pendingTrust: Pair<PluginImportResult.NeedsTrust, TimeMark>? = null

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
                    trusted = packageName in trusted,
                    descriptor = if (packageName in trusted) readDescriptor(packageName) else null
                )
            }
        }

    internal suspend fun importPlugin(context: Context, uri: Uri): PluginImportResult =
        withContext(Dispatchers.IO) {
            importMutex.withLock {
                cancelPendingTrust()
                val apk = AndroidPluginApkReader.read(context, uri)
                    ?: return@withLock PluginImportResult.Rejected("无法读取有效的 APK 文件")
                stageImport(apk, context.packageName)
            }
        }

    // Only facts read from an APK by the host can stage a trust request.
    internal fun stageImport(apk: PluginApkFacts, hostPackageName: String): PluginImportResult =
        synchronized(importLock) {
            pendingTrust = null
            when (val result = PluginImporter.validate(apk, hostPackageName)) {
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
                        val request = result.copy(previouslyTrusted = existing.isNotEmpty())
                        pendingTrust = request to TimeSource.Monotonic.markNow()
                        request
                    }
                }
                else -> result
            }
        }

    internal fun cancelPendingTrust() {
        synchronized(importLock) { pendingTrust = null }
    }

    internal suspend fun confirmPluginTrust(packageName: String, signerCertificateSha256: Set<String>) =
        withContext(Dispatchers.IO) {
            synchronized(importLock) {
                val pending = pendingTrust
                require(pending != null && pending.second.elapsedNow() <= 5.minutes &&
                    pending.first.packageName == packageName &&
                    pending.first.signerCertificateSha256 == signerCertificateSha256
                ) { "信任请求已失效或不匹配，请重新导入 APK" }
                val existing = preferences.trustedSigners(packageName)
                if (existing != signerCertificateSha256) {
                    // A manually replaced identity must never inherit an enabled state.
                    preferences.setEnabled(packageName, false)
                }
                preferences.setTrustedSigners(packageName, signerCertificateSha256)
                preferences.addImportedPackage(packageName)
                pendingTrust = null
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
