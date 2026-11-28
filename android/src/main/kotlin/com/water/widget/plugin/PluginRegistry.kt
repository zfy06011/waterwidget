package com.water.widget.plugin

import android.content.Context
import android.net.Uri
import com.water.widget.BuildConfig
import kotlin.time.TimeSource
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RegisteredPlugin(val packageName: String, val enabled: Boolean, val installed: Boolean = true)

data class PluginCardUpdate(val packageName: String, val result: PluginResult)

class PluginRegistry internal constructor(
    private val client: PluginClient,
    private val preferences: PluginPreferences,
    private val discoverPackages: () -> Set<String>
) {
    constructor(context: Context) : this(
        PluginClient(context),
        AndroidPluginPreferences(context.applicationContext),
        {
            AndroidPluginTransport.services(context.applicationContext)
                .mapTo(mutableSetOf()) { it.packageName }
        }
    )

    suspend fun installedPlugins(): List<RegisteredPlugin> = readPlugins(includeImported = false)

    internal suspend fun listedPlugins(): List<RegisteredPlugin> = readPlugins(includeImported = true)

    private suspend fun readPlugins(includeImported: Boolean): List<RegisteredPlugin> = withContext(Dispatchers.IO) {
        val enabled = preferences.enabledPackages()
        val installed = discoverPackages()
        val listed = if (includeImported) installed + preferences.importedPackages() else installed
        listed.sorted().map { RegisteredPlugin(it, it in enabled, it in installed) }
    }

    internal suspend fun importPlugin(context: Context, uri: Uri): PluginImportResult = withContext(Dispatchers.IO) {
        val apk = AndroidPluginApkReader.read(context, uri)
        val trusted = if (BuildConfig.DEBUG) PluginImporter.PREVIEW_TRUSTED_CERTIFICATES else emptySet()
        synchronized(importLock) {
            val result = PluginImporter.validate(
                apk,
                context.packageName,
                preferences.importedPackages() + preferences.enabledPackages(),
                trusted
            )
            if (result is PluginImportResult.Accepted) preferences.addImportedPackage(result.packageName)
            result
        }
    }

    suspend fun enabledPackages(): Set<String> =
        withContext(Dispatchers.IO) { preferences.enabledPackages() }

    suspend fun setEnabled(packageName: String, enabled: Boolean) {
        withContext(Dispatchers.IO) { preferences.setEnabled(packageName, enabled) }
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
}
