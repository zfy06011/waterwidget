package com.water.widget.flutter

import com.water.widget.ConfigActivity
import com.water.widget.wplug.WplugBundle
import com.water.widget.wplug.WplugOfficial
import com.water.widget.wplug.WplugStore
import dalvik.system.InMemoryDexClassLoader
import java.nio.ByteBuffer

/** Only the pinned publisher's signed v3 packages can implement this in-process ABI.
 * Third-party scripts continue to use the isolated WPlug service. */
internal class OfficialPackages(
    private val activity: ConfigActivity,
    private val screens: ModuleSystemScreens,
    private val runtime: ModuleRuntime,
) {
    private val store get() = WplugOfficial.store(activity)
    private val failures = mutableSetOf<String>()

    private fun create(id: String, hash: String, dex: ByteArray): ModuleBackend {
        val plugin = requireNotNull(ModulePlugin.forId(id.removePrefix("builtin.")))
        val entry = synchronized(factories) {
            factories[id]?.takeIf { it.first == hash }?.second ?: run {
                val loader = InMemoryDexClassLoader(ByteBuffer.wrap(dex), OfficialEntry::class.java.classLoader)
                val type = loader.loadClass("com.water.widget.official.${plugin.id}.Entry")
                check(type.classLoader === loader)
                val factory = type.asSubclass(OfficialEntry::class.java).getDeclaredConstructor().newInstance()
                factories[id] = hash to factory
                factory
            }
        }
        return entry.create(activity, screens).also {
            check(it.plugin == plugin && (it is HostModule) == (plugin == ModulePlugin.WATER || plugin == ModulePlugin.DOOR))
        }
    }

    fun validate(bundle: WplugBundle) {
        require(bundle.manifest.executable && bundle.manifest.official)
        try {
            create(bundle.manifest.id, bundle.hash, bundle.assets.getValue("backend.dex"))
        } catch (e: LinkageError) {
            throw IllegalArgumentException("插件接口不兼容", e)
        }
    }

    @Synchronized fun failed(id: String) = id in failures

    @Synchronized fun refresh(id: String) {
        val plugin = ModulePlugin.forId(id.removePrefix("builtin.")) ?: return
        failures.remove(id)
        val backend = try {
            val loaded = store.loadEnabled(id)
            if (loaded == null) {
                synchronized(factories) { factories.remove(id) }
                null
            } else {
                check(loaded.record.manifest.executable && loaded.record.manifest.official)
                create(id, loaded.record.bundleHash, loaded.assets.getValue("backend.dex")).also {
                    if (it is HostModule) it.refreshAccess()
                }
            }
        } catch (e: Exception) {
            reject(id, e)
        } catch (e: LinkageError) {
            reject(id, e)
        }
        runtime.bind(plugin, backend)
    }

    private fun reject(id: String, error: Throwable): ModuleBackend? {
        failures.add(id)
        android.util.Log.e("WaterWidget", "Cannot load $id: ${error.javaClass.simpleName}")
        return null
    }

    private companion object {
        // Factory objects contain no activity or account data. Each activity gets a fresh backend.
        val factories = mutableMapOf<String, Pair<String, OfficialEntry>>()
    }
}
