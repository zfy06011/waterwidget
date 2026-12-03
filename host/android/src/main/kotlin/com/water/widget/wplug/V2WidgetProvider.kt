package com.water.widget.wplug

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.water.widget.LocalDeviceEndpoints
import com.water.widget.LocalDeviceType
import com.water.widget.R
import com.water.widget.wplug.runtime.WplugSandbox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal class V2WidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { withTimeoutOrNull(7500) { V2WidgetRenderer(context).refresh(ids) } }
            finally { pending.finish() }
        }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val renderer = V2WidgetRenderer(context)
        ids.forEach(renderer::remove)
    }
}

internal class V2WidgetRenderer(context: Context) {
    private data class Binding(val plugin: String, val widget: String)
    private val app = context.applicationContext
    private val manager = AppWidgetManager.getInstance(app)
    private val store = WplugOfficial.store(app)
    private val prefs = app.getSharedPreferences("wplug_v2_widgets", Context.MODE_PRIVATE)
    private val component = ComponentName(app, V2WidgetProvider::class.java)

    fun valid(id: Int): Boolean =
        id != AppWidgetManager.INVALID_APPWIDGET_ID && manager.getAppWidgetInfo(id)?.provider == component

    fun remove(id: Int) { prefs.edit().remove(id.toString()).apply() }

    fun bind(id: Int, plugin: String, widget: String) {
        require(valid(id))
        check(prefs.edit().putString(id.toString(), "$plugin|$widget").commit())
    }

    private fun binding(id: Int): Binding? = prefs.getString(id.toString(), null)?.split('|', limit = 2)
        ?.takeIf { it.size == 2 }?.let { (plugin, widget) -> Binding(plugin, widget) }

    suspend fun refresh(ids: IntArray = manager.getAppWidgetIds(component)) = refreshGate.withLock {
        for (id in ids) if (valid(id)) refreshOne(id)
    }

    private suspend fun refreshOne(id: Int) {
        val binding = binding(id)
        val installed = binding?.let { runCatching { store.loadEnabled(it.plugin) }.getOrNull() }
            ?.takeIf { "widget.status" in it.record.grants }
        val entry = binding?.let { installed?.record?.manifest?.runtime?.widgets?.get(it.widget) }
        val view = RemoteViews(app.packageName, R.layout.v2_widget_status)
        if (installed == null || entry == null || binding == null || entry.page == null) {
            if (binding != null) view.setTextViewText(R.id.v2_widget_body, "插件暂不可用，点击重新选择")
            view.setOnClickPendingIntent(R.id.v2_widget_root, configure(id))
            manager.updateAppWidget(id, view)
            return
        }
        val record = installed.record
        val status = try {
            withTimeoutOrNull(5800) {
                val raw = WplugSandbox(app).evaluate(binding.plugin, installed.script,
                    JSONObject().put("action", entry.action).put("widget", binding.widget).toString()) { message ->
                    val call = JSONObject(message)
                    val active = store.loadEnabled(binding.plugin)?.record
                    if (call.optString("method") != "localDevice.state" || active == null ||
                        active.bundleHash != record.bundleHash || "widget.status" !in active.grants) {
                        """{"ok":false,"error":"组件不允许主动操作"}"""
                    } else {
                        withContext(Dispatchers.IO) {
                            val type = LocalDeviceType.parse(call.getJSONObject("params").getString("type"))
                            require(type.capability in active.grants)
                            JSONObject().put("ok", true).put("result", LocalDeviceEndpoints(app).state(type)).toString()
                        }
                    }
                }
                JSONObject(raw).optString("text").filterNot { it.isISOControl() }.take(95)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        val current = runCatching { store.loadEnabled(binding.plugin) }.getOrNull()?.record
        if (!valid(id) || binding(id) != binding || current == null || current.bundleHash != record.bundleHash ||
            "widget.status" !in current.grants) return
        view.setTextViewText(R.id.v2_widget_title, entry.title)
        view.setTextViewText(R.id.v2_widget_body, status?.takeIf(String::isNotBlank) ?: "状态待刷新")
        val open = V2PluginActivity.intent(app, binding.plugin, entry.page)
        view.setOnClickPendingIntent(R.id.v2_widget_root, PendingIntent.getActivity(
            app, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        manager.updateAppWidget(id, view)
    }

    private fun configure(id: Int): PendingIntent = PendingIntent.getActivity(app, id,
        Intent(app, V2WidgetConfigActivity::class.java).setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private companion object {
        val refreshGate = Mutex()
    }
}

internal class V2WidgetConfigActivity : ComponentActivity() {
    private data class Item(val plugin: String, val widget: String, val label: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val renderer = V2WidgetRenderer(this)
        if (intent.action != AppWidgetManager.ACTION_APPWIDGET_CONFIGURE || !renderer.valid(id)) {
            finish()
            return
        }
        lifecycleScope.launch {
            val store = WplugOfficial.store(this@V2WidgetConfigActivity)
            val items = withContext(Dispatchers.IO) {
                runCatching { store.list() }.getOrElse { emptyList() }.filter { it.enabled && "widget.status" in it.grants }
                    .flatMap { record -> record.manifest.runtime?.widgets.orEmpty().map { (key, item) ->
                        Item(record.manifest.id, key, "${record.manifest.name} · ${item.title}")
                    } }
            }
            if (items.isEmpty()) {
                setContentView(TextView(this@V2WidgetConfigActivity).apply {
                    text = "请先在星域导入启用支持组件的 V2 插件"
                    setPadding(32, 110, 32, 30)
                })
            } else {
                val list = ListView(this@V2WidgetConfigActivity)
                ViewCompat.setOnApplyWindowInsetsListener(list) { view, insets ->
                    val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                    insets
                }
                list.adapter = ArrayAdapter(this@V2WidgetConfigActivity, android.R.layout.simple_list_item_1, items.map { it.label })
                list.setOnItemClickListener { _, _, index, _ ->
                    val item = items[index]
                    if (renderer.valid(id)) {
                        renderer.bind(id, item.plugin, item.widget)
                        CoroutineScope(Dispatchers.IO).launch { renderer.refresh(intArrayOf(id)) }
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                    }
                    finish()
                }
                setContentView(list)
            }
        }
    }
}
