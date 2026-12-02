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

/** Shared policy for the app UI and Android entry points, including a cold process start. */
object WplugOfficial {
    const val WATER = "builtin.water"
    const val DOOR = "builtin.door"
    private val signers = BuildConfig.WPLUG_OFFICIAL_FINGERPRINT.takeIf { it.isNotEmpty() }
        ?.let { mapOf(WATER to it, DOOR to it) }.orEmpty()
    @Volatile private var instance: WplugStore? = null

    internal fun store(context: Context): WplugStore = instance ?: synchronized(this) {
        instance ?: WplugStore(File(context.applicationContext.noBackupFilesDir, "wplug"), signers)
            .also { instance = it }
    }

    @JvmStatic
    fun enabled(context: Context, id: String): Boolean = runCatching {
        val record = store(context).loadEnabled(id)?.record ?: return false
        record.manifest.official && capability(id) in record.grants
    }.getOrDefault(false)

    internal fun capability(id: String) = when (id) {
        WATER -> "official.water"
        DOOR -> "official.door"
        else -> ""
    }

    internal fun ownsRoute(id: String, route: String) = when (id) {
        WATER -> route in setOf("water.start", "water.devices", "water.wallet", "water.tasks", "water.account")
        DOOR -> route in setOf("door.open", "door.history")
        else -> false
    }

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
