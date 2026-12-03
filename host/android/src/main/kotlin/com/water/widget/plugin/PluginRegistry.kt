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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RegisteredPlugin(
    val packageName: String,
    val enabled: Boolean,
    val installed: Boolean = true,
    val trusted: Boolean = false,
    val descriptor: PluginDescriptor? = null,
    val capabilities: List<PluginCapabilityState> = emptyList()
) {
    internal val loginActivity: String?
        get() = descriptor?.takeIf { installed && enabled && trusted && it.id == packageName }?.loginActivity
}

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
            runCatching {
                AndroidPluginTransport.requireTrustedService(
                    context,
                    packageName,
                    preferences.trustedSigners(packageName)
                )
            }.isSuccess
        },
        { packageName -> PluginDescriptor.read(context, packageName) }
    )

    private val importMutex = Mutex()
    private var pendingTrust: Pair<PluginImportResult.NeedsTrust, TimeMark>? = null

    suspend fun installedPlugins(): List<RegisteredPlugin> = readPlugins(includeImported = false)

    internal suspend fun listedPlugins(): List<RegisteredPlugin> = readPlugins(includeImported = true)

    private suspend fun readPlugins(includeImported: Boolean): List<RegisteredPlugin> =
        withContext(Dispatchers.IO) {
            synchronized(registryLock) {
                val enabled = preferences.enabledPackages()
                val installed = discoverPackages()
                val trusted = installed.filterTo(mutableSetOf()) { packageName ->
                    runCatching { isInstalledTrusted(packageName) }.getOrDefault(false)
                }
                // Revoke activation when the installed signer or service no longer passes admission.
                val untrustedInstalled = installed - trusted
                untrustedInstalled.forEach { packageName ->
                    if (packageName in enabled) preferences.setEnabled(packageName, false)
                    preferences.clearCapabilityGrants(packageName)
                }
                val active = enabled - untrustedInstalled
                val imported = preferences.importedPackages()
                (imported - installed).forEach(preferences::clearCapabilityGrants)
                val listed = if (includeImported) installed + imported else installed
                listed.sorted().map { packageName ->
                    val descriptor = if (packageName in trusted) {
                        readDescriptor(packageName)?.takeIf { isInstalledTrusted(packageName) }
                    } else null
                    val identity = descriptor?.let { syncCapabilityIdentity(packageName, it) }
                    val grants = identity?.let {
                        preferences.grantedCapabilities(packageName, it)
                    }.orEmpty()
                    RegisteredPlugin(
                        packageName = packageName,
                        enabled = packageName in active && packageName in trusted,
                        installed = packageName in installed,
                        trusted = packageName in trusted,
                        descriptor = descriptor,
                        capabilities = descriptor?.let {
                            PluginCapabilities.states(it.requestedCapabilities, grants)
                        }.orEmpty()
                    )
                }
            }
        }

    internal suspend fun importPlugin(context: Context, uri: Uri): PluginImportResult =
        importPlugin(context) { AndroidPluginApkReader.read(context, uri) }

    internal suspend fun importGitHubPlugin(context: Context, asset: GitHubPluginSource.Asset): PluginImportResult =
        importPlugin(context) {
            val coroutineContext = currentCoroutineContext()
            GitHubPluginSource.withApk(asset, coroutineContext::ensureActive) { input ->
                AndroidPluginApkReader.read(context) { input }
            }
        }

    private suspend fun importPlugin(
        context: Context,
        read: suspend () -> PluginApkFacts?
    ): PluginImportResult =
        withContext(Dispatchers.IO) {
            importMutex.withLock {
                cancelPendingTrust()
                val apk = read()
                    ?: return@withLock PluginImportResult.Rejected("无法读取有效的 APK 文件")
                currentCoroutineContext().ensureActive()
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
            synchronized(registryLock) {
                synchronized(importLock) {
                    val pending = pendingTrust
                    require(pending != null && pending.second.elapsedNow() <= 5.minutes &&
                        pending.first.packageName == packageName &&
                        pending.first.signerCertificateSha256 == signerCertificateSha256
                    ) { "信任请求已失效或不匹配，请重新导入 APK" }
                    val existing = preferences.trustedSigners(packageName)
                    if (existing != signerCertificateSha256) {
                        // A new signer identity never inherits enablement or capability grants.
                        preferences.setEnabled(packageName, false)
                        preferences.clearCapabilityGrants(packageName)
                    }
                    preferences.setTrustedSigners(packageName, signerCertificateSha256)
                    preferences.addImportedPackage(packageName)
                    pendingTrust = null
                }
            }
        }

    suspend fun enabledPackages(): Set<String> =
        withContext(Dispatchers.IO) { preferences.enabledPackages() }

    internal suspend fun setCapabilityGranted(
        packageName: String,
        capability: String,
        granted: Boolean
    ) = withContext(Dispatchers.IO) {
        synchronized(registryLock) {
            require(packageName in discoverPackages()) { "请先安装插件" }
            require(isInstalledTrusted(packageName)) { "插件签名未获信任" }
            val descriptor = requireNotNull(readDescriptor(packageName)) { "无法读取插件身份资料" }
            require(isInstalledTrusted(packageName)) { "插件签名在授权期间发生变化" }
            val identity = requireNotNull(syncCapabilityIdentity(packageName, descriptor)) {
                "无法确认插件的安装身份"
            }
            require(capability in descriptor.requestedCapabilities) { "插件未声明此能力" }
            val definition = PluginCapabilities.definition(capability)
            if (granted) require(definition.grantable) { "此能力属于禁止授权范围" }
            preferences.setCapabilityGranted(packageName, identity, capability, granted)
        }
    }

    /** Future host APIs must call this gate before performing a capability-backed action. */
    internal suspend fun hasCapability(packageName: String, capability: String): Boolean =
        withContext(Dispatchers.IO) {
            synchronized(registryLock) {
                if (packageName !in discoverPackages() || !isInstalledTrusted(packageName)) {
                    return@synchronized false
                }
                val descriptor = readDescriptor(packageName) ?: return@synchronized false
                if (!isInstalledTrusted(packageName)) return@synchronized false
                val identity = syncCapabilityIdentity(packageName, descriptor) ?: return@synchronized false
                if (capability !in descriptor.requestedCapabilities) return@synchronized false
                if (!PluginCapabilities.definition(capability).grantable) return@synchronized false
                capability in preferences.grantedCapabilities(packageName, identity)
            }
        }

    /** A file picker session is tied to one enabled, trusted installation. */
    internal suspend fun selectedFileTarget(packageName: String): SelectedFileTarget? =
        withContext(Dispatchers.IO) {
            synchronized(registryLock) {
                if (packageName !in preferences.enabledPackages() ||
                    packageName !in discoverPackages() || !isInstalledTrusted(packageName)
                ) return@synchronized null
                val descriptor = readDescriptor(packageName) ?: return@synchronized null
                if (descriptor.id != packageName ||
                    descriptor.declaredProtocol != PluginContract.FILE_VERSION ||
                    SelectedPluginFile.CAPABILITY !in descriptor.requestedCapabilities ||
                    !PluginImporter.signerMatches(
                        descriptor.currentSigners,
                        descriptor.signingHistory,
                        preferences.trustedSigners(packageName)
                    )
                ) return@synchronized null
                val identity = syncCapabilityIdentity(packageName, descriptor) ?: return@synchronized null
                if (SelectedPluginFile.CAPABILITY !in preferences.grantedCapabilities(packageName, identity)) {
                    return@synchronized null
                }
                SelectedFileTarget(
                    packageName, descriptor.signerIdentity, descriptor.versionCode,
                    descriptor.installTime, descriptor.updateTime
                )
            }
        }

    internal suspend fun importSelectedFile(
        target: SelectedFileTarget,
        bytes: ByteArray,
        mimeType: String
    ): PluginResult {
        if (selectedFileTarget(target.packageName) != target) {
            return PluginResult.Failure(PluginFailure.PERMISSION_DENIED)
        }
        return client.importSelectedFile(
            target.packageName, bytes, SelectedPluginFile.safeMimeType(mimeType)
        ) { selectedFileTarget(target.packageName) == target }
    }

    internal suspend fun requireCapability(packageName: String, capability: String) {
        if (!hasCapability(packageName, capability)) {
            throw SecurityException("插件未获宿主能力授权：$capability")
        }
    }

    private fun syncCapabilityIdentity(packageName: String, descriptor: PluginDescriptor): String? {
        // A same-signer update keeps firstInstallTime. Uninstall and reinstall changes it.
        val identity = descriptor.installTime.takeIf { it > 0 }
            ?.let { "${descriptor.signerIdentity}:$it" }
        if (preferences.capabilityIdentity(packageName) != identity) {
            preferences.resetCapabilityGrants(packageName, identity)
        }
        return identity
    }

    suspend fun setEnabled(packageName: String, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            synchronized(registryLock) {
                if (enabled) {
                    require(packageName in discoverPackages()) { "请先安装插件" }
                    require(isInstalledTrusted(packageName)) { "插件签名或服务入口未通过校验，请检查安装包并确认信任" }
                }
                preferences.setEnabled(packageName, enabled)
            }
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
        val registryLock = Any()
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
    fun grantedCapabilities(packageName: String, installationIdentity: String): Set<String> = emptySet()
    fun setCapabilityGranted(
        packageName: String,
        installationIdentity: String,
        capability: String,
        granted: Boolean
    ) = Unit
    fun clearCapabilityGrants(packageName: String) = resetCapabilityGrants(packageName, null)
    fun capabilityIdentity(packageName: String): String? = null
    fun resetCapabilityGrants(packageName: String, installationIdentity: String?) = Unit
}

internal class AndroidPluginPreferences(context: Context) : PluginPreferences {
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

    private fun grantsKey(packageName: String, installationIdentity: String) =
        "capability_grants:$packageName:$installationIdentity"

    override fun grantedCapabilities(packageName: String, installationIdentity: String): Set<String> =
        preferences.getStringSet(grantsKey(packageName, installationIdentity), null).orEmpty().toSet()

    override fun setCapabilityGranted(
        packageName: String,
        installationIdentity: String,
        capability: String,
        granted: Boolean
    ) {
        val current = grantedCapabilities(packageName, installationIdentity)
        val next = if (granted) current + capability else current - capability
        val editor = preferences.edit()
        val key = grantsKey(packageName, installationIdentity)
        if (next.isEmpty()) editor.remove(key)
        else editor.putStringSet(key, next)
        check(editor.commit()) { "无法保存插件能力授权记录" }
    }

    override fun resetCapabilityGrants(packageName: String, installationIdentity: String?) {
        val prefix = "capability_grants:$packageName:"
        val editor = preferences.edit()
        preferences.all.keys.filter { it.startsWith(prefix) }.forEach(editor::remove)
        val key = "capability_identity:$packageName"
        if (installationIdentity == null) editor.remove(key)
        else editor.putString(key, installationIdentity)
        check(editor.commit()) { "无法清理插件能力授权记录" }
    }

    override fun capabilityIdentity(packageName: String): String? =
        preferences.getString("capability_identity:$packageName", null)
}
