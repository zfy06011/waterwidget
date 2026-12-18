package com.water.widget.wplug

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import com.water.widget.AutoTasks
import com.water.widget.BuildConfig
import com.water.widget.WaterTileService
import com.water.widget.WaterWidgetProvider
import com.water.widget.ble.DoorTileService
import java.io.File
import com.water.widget.flutter.BuiltinModuleRoutes

/** Shared policy for the app UI and Android entry points, including a cold process start. */
object WplugOfficial {
    const val WATER = "builtin.water"
    const val DOOR = "builtin.door"
    const val WEILAI = "builtin.weilai"
    const val XIQUEER = "builtin.xiqueer"
    const val DAOMENG = "builtin.daomeng"
    internal const val BUNDLED_SIGNER = "eaed5d161f2dec937a4502e32bc101453f7e90637a1e80c37a0b5e01a4f06c98"
    internal val names = linkedMapOf(
        WATER to "慧生活", DOOR to "一休门锁", XIQUEER to "喜鹊儿", WEILAI to "蔚来校园", DAOMENG to "到梦空间",
    )
    internal fun known(id: String) = names.containsKey(id)
    internal fun pages(id: String) = BuiltinModuleRoutes.pages(id.removePrefix("builtin."))
    private val signers = if (BuildConfig.WPLUG_OFFICIAL_FINGERPRINT == BUNDLED_SIGNER)
        names.keys.associateWith { BUNDLED_SIGNER } else emptyMap()
    private val verified = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile private var instance: WplugStore? = null

    internal fun store(context: Context): WplugStore = instance ?: synchronized(this) {
        instance ?: WplugStore(File(context.applicationContext.noBackupFilesDir, "wplug"), signers)
            .also { instance = it }
    }

    internal fun restore(context: Context, id: String, upgrade: Boolean = false): WplugRecord {
        require(known(id))
        val registry = store(context)
        val active = !upgrade || context.getSharedPreferences("embedded_plugins", Context.MODE_PRIVATE).getBoolean(id, true)
        return install(registry, id, active) {
            context.assets.open("builtin-wplug/${id.removePrefix("builtin.")}.wplug")
        }
    }

    internal fun install(store: WplugStore, id: String, active: Boolean, open: () -> java.io.InputStream): WplugRecord =
        synchronized(store) {
            val staged = open().use { store.stage(it) }
            try {
                require(staged.manifest.id == id && staged.manifest.executable) { "官方插件与安装目标不符" }
                store.confirm(staged.token, setOf(capability(id)), active)
            } finally {
                store.cancel(staged.token)
            }
        }

    // Migrate only the exact bundled v72 package once. Do not replace imports,
    // restore a removed package or reapply the update after a manual rollback.
    internal fun needsFloorUpdate(record: WplugRecord?, applied: Boolean): Boolean =
        !applied && record?.manifest?.id == WEILAI && record.sourceUrl == null &&
            record.grants == setOf(capability(WEILAI)) &&
            record.bundleHash == "0dd6072e38e5b9c77fdf5b9bc41df592e801488df4b03919f213fe60f33bb0d2"

    private val v73Packages = mapOf(
        XIQUEER to "740bbe080dc1705ae179f7812c4cdc9ba7288707f006b45db97fbc57281134bc",
        DAOMENG to "6eab782faadcaf690f9b37e22337e440602ddb9612b20716c33a97e07c46372c",
    )

    internal fun needsSessionUpdate(record: WplugRecord?, applied: Boolean): Boolean {
        if (record == null || applied || record.sourceUrl != null) return false
        val id = record.manifest.id
        return record.bundleHash == v73Packages[id] && record.grants == setOf(capability(id))
    }

    @Synchronized
    internal fun installBundled(context: Context): List<String> {
        if (signers.isEmpty()) return emptyList()
        val state = context.getSharedPreferences("bundled_wplug", Context.MODE_PRIVATE)
        val registry = store(context)
        val installed = registry.list().associateBy { it.manifest.id }
        val changed = mutableListOf<String>()
        for (id in names.keys) {
            val current = installed[id]
            // A missing package with a completed install marker was deliberately removed.
            if (current == null && state.getBoolean(id, false) && !registry.contains(id)) continue
            val floorUpdate = needsFloorUpdate(current, state.getBoolean("weilai_floors_301", false))
            val marker = "sessions_301_$id"
            val sessionUpdate = needsSessionUpdate(current, state.getBoolean(marker, false))
            if (current?.manifest?.executable != true || floorUpdate || sessionUpdate) {
                try {
                    restore(context, id, upgrade = true)
                } catch (error: Exception) {
                    android.util.Log.e("WaterWidget", "Failed to install $id: ${error.javaClass.simpleName}")
                    continue
                }
                if (floorUpdate) check(state.edit().putBoolean("weilai_floors_301", true).commit())
                if (sessionUpdate) check(state.edit().putBoolean(marker, true).commit())
                changed += id
            }
            if (!state.getBoolean(id, false)) check(state.edit().putBoolean(id, true).commit())
        }
        return changed
    }

    @Synchronized
    internal fun retireLegacy(context: Context) {
        val registry = store(context)
        val legacy = "org.waterwidget.daomeng"
        if (!registry.contains(legacy)) return
        val rows = registry.list()
        if (rows.none { it.manifest.id == DAOMENG && it.manifest.executable }) return
        val old = rows.firstOrNull { it.manifest.id == legacy } ?: return
        // Keep the encrypted vault and local storage intact. Only migrate the lookup key.
        val key = if (old.manifest.runtime != null)
            "$legacy:v2:${old.manifest.fingerprint}:www.5idream.net"
            else "$legacy:${old.manifest.fingerprint}:0"
        val prefs = context.getSharedPreferences("wplug_sessions", Context.MODE_PRIVATE)
        if (prefs.contains(key)) check(prefs.edit().putString("migration.daomeng", key).commit())
        registry.remove(legacy)
    }

    @JvmStatic
    fun enabled(context: Context, id: String): Boolean = runCatching {
        if (!known(id)) return false
        val registry = store(context)
        val hash = registry.activeHash(id) ?: return false
        if (verified[id] == hash) return true
        val record = registry.loadEnabled(id)?.record ?: return false
        if (!record.manifest.executable || capability(id) !in record.grants) return false
        verified[id] = record.bundleHash
        true
    }.getOrDefault(false)

    internal fun capability(id: String) = if (known(id)) "official.${id.removePrefix("builtin.")}" else ""
    internal fun ownsRoute(id: String, route: String) = routeOwner(route) == id
    internal fun routeOwner(route: String): String? = BuiltinModuleRoutes.destination(route)
        ?.takeIf { '/' in it }?.let { "builtin." + it.substringBefore('/') }

    internal fun refreshSystemEntries(context: Context, id: String) {
        when (id) {
            WATER -> {
                val manager = AppWidgetManager.getInstance(context)
                val provider = ComponentName(context, WaterWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(provider)
                WaterWidgetProvider().onUpdate(context, manager, ids)
                TileService.requestListeningState(context, ComponentName(context, WaterTileService::class.java))
                AutoTasks.schedule(context)
            }
            DOOR -> TileService.requestListeningState(context, ComponentName(context, DoorTileService::class.java))
        }
    }
}
