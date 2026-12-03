package com.water.widget.wplug

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.water.widget.AutoTasks
import com.water.widget.TaskForegroundService
import com.water.widget.TaskRiskConsent
import com.water.widget.nextAutoTaskTime
import com.water.widget.wplug.runtime.WplugSandbox
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal object V2LocalTask {
    fun status(context: Context): JSONObject = JSONObject()
        .put("consented", TaskRiskConsent.isConfirmed(context))
        .put("running", com.water.widget.TaskRunRepository.state.value.running)
        .put("legacyEnabled", AutoTasks.enabled(context))

    fun authorize(context: Context) = TaskRiskConsent.confirm(context)

    fun start(context: Context): JSONObject = JSONObject()
        .put("status", TaskForegroundService.start(context).name.lowercase())
}

internal class V2Schedules(context: Context) {
    private val app = context.applicationContext
    private val store = WplugOfficial.store(app)
    private val prefs = app.getSharedPreferences("wplug_v2_schedules", Context.MODE_PRIVATE)
    private val alarm = app.getSystemService(AlarmManager::class.java)

    fun permitted(): Boolean = alarm.canScheduleExactAlarms()

    fun state(record: WplugRecord, job: String): JSONObject = synchronized(lock) {
        contribution(record, job)
        val saved = read(record.manifest.id, job).takeIf { it?.optString("hash") == record.bundleHash }
        JSONObject().put("enabled", saved != null).put("permitted", permitted())
            .put("minute", saved?.optInt("minute", 540) ?: 540)
            .put("last", saved?.optString("last").orEmpty())
    }

    fun configure(record: WplugRecord, job: String, minute: Int) = synchronized(lock) {
        require(minute in 0..1439)
        contribution(record, job)
        check(permitted()) { "请先开启闹钟权限" }
        val plugin = record.manifest.id
        val saved = JSONObject().put("hash", record.bundleHash).put("minute", minute)
        arm(plugin, job, saved)
    }

    fun disable(plugin: String, job: String) = synchronized(lock) {
        alarm.cancel(pending(plugin, job, 0))
        check(prefs.edit().remove(key(plugin, job)).commit())
    }

    fun reconcile(plugin: String? = null) = synchronized(lock) {
        for (saved in prefs.all.keys.toList()) {
            val (id, job) = split(saved) ?: continue
            if (plugin != null && id != plugin) continue
            val record = activeRecord(id)
            val entry = read(id, job)
            if (record?.manifest?.runtime?.jobs?.containsKey(job) != true || entry == null ||
                record.bundleHash != entry.optString("hash")) {
                disable(id, job)
            } else if (permitted()) {
                arm(id, job, entry)
            }
        }
    }

    fun claim(intent: Intent): Pair<WplugInstalled, String>? = synchronized(lock) {
        val uri = intent.data ?: return null
        if (intent.action != ACTION || uri.scheme != "wplug-job" || uri.authority != app.packageName) return null
        val parts = uri.pathSegments
        if (parts.size != 2) return null
        val (plugin, job) = parts
        val saved = read(plugin, job) ?: return null
        val due = intent.getLongExtra("due", 0L)
        if (due <= 0L || due != saved.optLong("due") || System.currentTimeMillis() < due) return null
        val installed = active(plugin)
        val entry = installed?.record?.manifest?.runtime?.jobs?.get(job)
        if (installed == null || entry == null || installed.record.bundleHash != saved.optString("hash")) {
            disable(plugin, job)
            return null
        }
        // Replace the consumed occurrence before running it. Never replay one on reboot.
        if (permitted()) arm(plugin, job, saved.put("last", "triggered")) else disable(plugin, job)
        installed to entry.action
    }

    fun recordResult(intent: Intent, hash: String, status: String) = synchronized(lock) {
        val parts = intent.data?.pathSegments ?: return@synchronized
        if (parts.size != 2) return@synchronized
        val (plugin, job) = parts
        val saved = read(plugin, job) ?: return@synchronized
        if (saved.optString("hash") == hash) {
            prefs.edit().putString(key(plugin, job), saved.put("last", status.take(40)).toString()).apply()
        }
    }

    private fun contribution(record: WplugRecord, job: String): V2Contribution {
        val active = activeRecord(record.manifest.id)
        require(active != null && active.bundleHash == record.bundleHash) { "插件计划不可用" }
        return requireNotNull(active.manifest.runtime?.jobs?.get(job)) { "插件未声明该任务" }
    }

    private fun activeRecord(id: String): WplugRecord? = active(id)?.record

    private fun active(id: String): WplugInstalled? =
        runCatching { store.loadEnabled(id) }.getOrNull()?.takeIf { "background.schedule" in it.record.grants }

    private fun read(id: String, job: String): JSONObject? =
        prefs.getString(key(id, job), null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun arm(plugin: String, job: String, saved: JSONObject) {
        val due = nextAutoTaskTime(ZonedDateTime.now(), LocalTime.ofSecondOfDay(saved.getInt("minute") * 60L))
            .toInstant().toEpochMilli()
        check(prefs.edit().putString(key(plugin, job), saved.put("due", due).toString()).commit())
        try {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pending(plugin, job, due))
        } catch (error: RuntimeException) {
            disable(plugin, job)
            throw error
        }
    }

    private fun pending(plugin: String, job: String, due: Long): PendingIntent =
        PendingIntent.getBroadcast(app, 0,
            Intent(app, V2ScheduleReceiver::class.java).setAction(ACTION).setData(
                Uri.Builder().scheme("wplug-job").authority(app.packageName).appendPath(plugin).appendPath(job).build()
            ).putExtra("due", due), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val ACTION = "com.water.widget.action.V2_JOB"
        private val lock = Any()
        private fun key(plugin: String, job: String) = "$plugin|$job"
        private fun split(value: String): List<String>? = value.split('|').takeIf { it.size == 2 }
    }
}

internal class V2ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val schedules = V2Schedules(app)
                if (intent.action != V2Schedules.ACTION) {
                    schedules.reconcile()
                } else {
                    val (installed, action) = schedules.claim(intent) ?: return@launch
                    val record = installed.record
                    var submitted = false
                    val status = try {
                        withTimeoutOrNull(6800) {
                            val result = WplugSandbox(app).evaluate(record.manifest.id, installed.script,
                                JSONObject().put("action", action).put("background", true).toString()) { raw ->
                                val request = JSONObject(raw)
                                val active = WplugOfficial.store(app).loadEnabled(record.manifest.id)?.record
                                if (submitted || request.optString("method") != "localTask.run" || active == null ||
                                    active.bundleHash != record.bundleHash || !active.grants.containsAll(setOf("local.tasks", "background.schedule")) ||
                                    AutoTasks.enabled(app) || !schedules.permitted()) {
                                    """{"ok":false,"error":"后台任务未获授权或旧计划已启用"}"""
                                } else {
                                    submitted = true
                                    JSONObject().put("ok", true).put("result", V2LocalTask.start(app)).toString()
                                }
                            }
                            JSONObject(result).optString("status", "finished")
                        } ?: "unconfirmed"
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        if (submitted) "unconfirmed" else "blocked"
                    }
                    schedules.recordResult(intent, record.bundleHash, status)
                }
            } catch (_: Exception) {
                // A failing delivery never resubmits the same external operation.
            } finally {
                pending.finish()
            }
        }
    }
}
