package com.water.widget.flutter

import android.app.Activity.RESULT_OK
import android.content.Context
import android.content.Intent
import com.water.widget.AccountStore
import com.water.widget.AppThemeMode
import com.water.widget.BuildConfig
import com.water.widget.ConfigActivity
import com.water.widget.PendingRechargeOrders
import com.water.widget.ThemeSettings
import com.water.widget.WaterControlState
import com.water.widget.WalletActivity
import com.water.widget.AccountsActivity
import com.water.widget.builtin.migrateBuiltinFavorites
import com.water.widget.plugin.GitHubPluginSource
import com.water.widget.plugin.weilai.WeilaiActivity
import com.water.widget.plugin.weilai.auth.SessionStore
import com.water.widget.plugin.weilai.repository.FavoriteStore
import com.water.widget.ui.DashboardSection
import com.water.widget.wplug.WplugHost
import com.water.widget.wplug.WplugImport
import com.water.widget.wplug.WplugOfficial
import com.water.widget.wplug.WplugRecord
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

internal class StarFieldBridge(private val activity: ConfigActivity, engine: FlutterEngine) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val registry by lazy { WplugOfficial.store(activity) }
    private val host by lazy { WplugHost(activity.applicationContext, registry) }
    private val prefs by lazy { activity.getSharedPreferences("waterwidget_archive_ui", Context.MODE_PRIVATE) }
    private var channel: MethodChannel? = null
    private var importReply: MethodChannel.Result? = null
    private var importing = false

    init {
        channel = MethodChannel(engine.dartExecutor.binaryMessenger, "waterwidget/archive").also {
            it.setMethodCallHandler(::handle)
        }
        scope.launch {
            WaterControlState.state.collect { channel?.invokeMethod("water", it != null) }
        }
    }

    private fun handle(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "starSnapshot" -> result.success(activity.starSnapshot())
            "starCards" -> async(result) { io { cards(requireEnabled(call.id()).record) } }
            "starAction" -> async(result) {
                val action = call.argument<String>("action")
                val official = if (action in doorActions) WplugOfficial.DOOR else WplugOfficial.WATER
                if (action != "stopWater") io { check(WplugOfficial.enabled(activity, official)) { "请先导入并启用官方插件" } }
                activity.starAction(action, call.argument<String>("id"))
                null
            }
            "starPreferences" -> {
                val shortcuts = call.argument<List<String>>("shortcuts").orEmpty()
                    .filter { '|' in it }.distinct().groupBy { it.substringBefore('|') }
                    .values.flatMap { it.take(2) }
                val expanded = call.argument<List<String>>("expanded").orEmpty().distinct()
                val intensity = call.argument<String>("intensity").takeIf { it in setOf("soft", "normal", "vivid") } ?: "normal"
                prefs.edit().putString("starShortcuts", JSONArray(shortcuts).toString())
                    .putString("starExpanded", JSONArray(expanded).toString())
                    .putString("starMigratedCards", JSONArray(call.argument<List<String>>("migratedCards").orEmpty()).toString())
                    .putBoolean("starPower", call.argument<Boolean>("power") == true)
                    .putString("starIntensity", intensity).apply()
                result.success(null)
            }
            "bootstrap" -> {
                val saved = runCatching { JSONArray(prefs.getString("favorites", "[]")) }.getOrElse { JSONArray() }
                val original = List(saved.length()) { saved.optString(it) }
                val favorites = migrateBuiltinFavorites(original)
                if (favorites != original) {
                    prefs.edit().putString("favorites", JSONArray(favorites).toString()).apply()
                }
                val account = AccountStore.getCurrent(activity)
                val pending = PendingRechargeOrders.read(activity, account?.phone.orEmpty()) != null
                result.success(mapOf(
                    "books" to emptyList<Any>(),
                    "favorites" to favorites, "pendingRecharge" to pending,
                    "starShortcuts" to readStarList("starShortcuts"),
                    "starExpanded" to readStarList("starExpanded"),
                    "starMigratedCards" to readStarList("starMigratedCards"),
                    "starPower" to prefs.getBoolean("starPower", false),
                    "starIntensity" to prefs.getString("starIntensity", "normal"),
                    "snapshot" to activity.starSnapshot(),
                    "recovery" to activity.takeStarRecovery(),
                    "theme" to ThemeSettings.mode(activity).storageValue, "reduced" to prefs.getBoolean("reduced", false),
                    "water" to (WaterControlState.state.value != null), "version" to BuildConfig.VERSION_NAME
                ))
            }
            "catalog" -> async(result) { io { registry.list().map(::catalog) } }
            "favorites" -> {
                val ids = migrateBuiltinFavorites(call.argument<List<String>>("ids").orEmpty())
                prefs.edit().putString("favorites", JSONArray(ids).toString()).apply()
                result.success(null)
            }
            "theme" -> {
                ThemeSettings.setMode(activity, AppThemeMode.fromStorage(call.argument("value")))
                result.success(null)
            }
            "motion" -> {
                prefs.edit().putBoolean("reduced", call.argument<Boolean>("value") == true).apply()
                result.success(null)
            }
            "enable" -> async(result) {
                val id = call.id()
                io { registry.setEnabled(id, call.argument<Boolean>("value") == true) }
                systemChanged(id)
                null
            }
            "cancelTrust" -> async(result) {
                call.argument<String>("token")?.let { token -> io { registry.cancel(token) } }
                null
            }
            "setCapability" -> async(result) {
                val id = call.id()
                val capability = requireNotNull(call.argument<String>("capability"))
                val granted = call.argument<Boolean>("granted") == true
                io {
                    synchronized(registry) {
                        val current = registry.list().firstOrNull { it.manifest.id == id } ?: error("插件未导入")
                        val grants = if (granted) current.grants + capability else current.grants - capability
                        registry.setGrants(id, grants)
                        if (!granted && capability in setOf("auth.session", "auth.daomeng", "vault.session")) host.clearSessions(id)
                    }
                }
                systemChanged(id)
                null
            }
            "trust" -> async(result) {
                val token = requireNotNull(call.argument<String>("token")) { "确认已失效，请重新选择插件" }
                try {
                    host.validateCandidate(token)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    io { registry.cancel(token) }
                    throw IllegalArgumentException("插件入口校验失败，原版本可继续使用", error)
                }
                val record = io { registry.confirm(token, call.argument<List<String>>("grants").orEmpty().toSet()) }
                systemChanged(record.manifest.id)
                if (record.enabled) "已启用 ${record.manifest.name}" else "已保存 ${record.manifest.name}"
            }
            "watch" -> result.success(null)
            "wplug.page" -> async(result) {
                host.render(call.id(), requireNotNull(call.argument<String>("page")),
                    call.argument<String>("action"), call.argument<Map<String, String>>("fields").orEmpty())
            }
            "wplug.openHtml" -> async(result) {
                val id = call.id()
                val page = requireNotNull(call.argument<String>("page"))
                io {
                    val record = requireEnabled(id).record
                    require(record.manifest.runtime != null && record.manifest.pages.any { it.id == page }) {
                        "插件页面不可用"
                    }
                }
                activity.startActivity(com.water.widget.wplug.V2PluginActivity.intent(activity, id, page))
                null
            }
            "open" -> async(result) {
                val route = call.id()
                val owner = WplugOfficial.routeOwner(route) ?: error("当前版本没有此入口")
                io {
                    require(WplugOfficial.enabled(activity, owner)) {
                        "请先启用对应的官方插件"
                    }
                }
                val screen = when (route) {
                    "water.start" -> section(DashboardSection.WATER)
                    "water.devices" -> section(DashboardSection.DEVICES)
                    "water.tasks" -> section(DashboardSection.TASKS)
                    "water.wallet" -> Intent(activity, WalletActivity::class.java)
                    "water.account" -> Intent(activity, AccountsActivity::class.java)
                    "door.open" -> section(DashboardSection.DOOR)
                    "door.history" -> section(DashboardSection.HISTORY)
                    else -> {
                        check(owner == WplugOfficial.WEILAI)
                        WeilaiActivity.intent(
                            activity,
                            route,
                            ThemeSettings.mode(activity).storageValue,
                            prefs.getBoolean("reduced", false)
                        )
                    }
                }
                activity.startActivity(screen)
                null
            }
            "import" -> openFilePicker(result)
            "importGitHub" -> runImport(result) {
                fromGitHub(requireNotNull(call.argument<String>("url")), call.argument("updateId"))
            }
            "wplug.update" -> runImport(result) {
                val current = io { registry.list().firstOrNull { it.manifest.id == call.id() } }
                    ?: error("插件未导入")
                val source = current.sourceUrl?.let(GitHubPluginSource::parseWplug)
                    ?: error("请选取该插件的新 .wplug 文件")
                fromGitHub("https://github.com/${source.owner}/${source.repository}", current.manifest.id)
            }
            "wplug.rollback" -> async(result) {
                val id = call.id()
                io { registry.rollback(id) }
                systemChanged(id)
                null
            }
            "wplug.remove" -> async(result) {
                val id = call.id()
                io {
                    synchronized(registry) {
                        registry.remove(id)
                        host.clearSessions(id)
                        host.clearLocalData(id)
                        if (id == WplugOfficial.WEILAI) {
                            SessionStore(activity).clear()
                            FavoriteStore(activity).clear()
                        }
                    }
                }
                systemChanged(id)
                null
            }
            else -> result.notImplemented()
        }
    }

    private fun MethodCall.id(): String = requireNotNull(argument<String>("id")) { "缺少插件标识" }

    private fun requireEnabled(id: String) = registry.loadEnabled(id) ?: error("请先启用插件")

    private fun cards(record: WplugRecord) = record.manifest.pages
        .filter { it.id != record.manifest.loginPage && it.id != "detail" }
        .map { mapOf("id" to it.id, "title" to it.title, "description" to it.description) }

    private fun catalog(record: WplugRecord): Map<String, Any?> {
        val manifest = record.manifest
        return mapOf(
            "id" to manifest.id, "title" to manifest.name, "publisher" to if (manifest.official) "WaterWidget" else manifest.id,
            "status" to if (record.enabled) "已启用" else "已停用", "enabled" to record.enabled,
            "wplug" to true, "official" to manifest.official, "versionName" to manifest.version,
            "category" to manifest.category, "hasLogin" to (manifest.loginPage != null), "loginPage" to manifest.loginPage,
            "hasRollback" to record.hasRollback, "sourceUrl" to record.sourceUrl, "code" to "EXT",
            "features" to cards(record), "capabilities" to capabilities(record.manifest, record.grants)
        )
    }

    private fun capabilities(manifest: com.water.widget.wplug.WplugManifest, grants: Set<String>) = manifest.capabilities.map {
        val title = when (it.id) {
            "net.https" -> "联网访问"
            "auth.session" -> "插件登录与会话"
            "auth.daomeng" -> "到梦空间扫码登录"
            "storage.local" -> "插件本地存储"
            "camera.scan" -> "打开扫码相机"
            "code.qr" -> "生成二维码"
            "vault.session" -> "插件登录会话"
            "device.control" -> "提交设备操作"
            "payment.request" -> "提交订单与打开收银台"
            "local.flow" -> "控制已配置的出水设备"
            "local.lock" -> "打开已绑定的蓝牙门锁"
            "local.tasks" -> "运行已授权的账号任务"
            "background.schedule" -> "设置每日后台计划"
            "widget.status" -> "展示桌面组件状态"
            "official.water" -> "慧生活原生功能"
            "official.door" -> "宿舍门禁原生功能"
            "official.weilai" -> "蔚来校园原生功能"
            else -> it.id
        }
        val detail = when (it.id) {
            "net.https" -> manifest.domains.joinToString("、")
            "device.control" -> "设备启停、暂停或取消需在宿主确认。"
            "payment.request" -> "下单、发起支付和打开收银台需在宿主确认。"
            "local.flow", "local.lock" -> "仅限宿主已配置的设备，每次操作需要确认。"
            "local.tasks" -> "手动运行或启用定时计划前需要确认风险。"
            "background.schedule" -> "仅在用户启用计划后按本地时间执行。"
            "auth.session" -> manifest.auth?.domain.orEmpty()
            "official.weilai" -> "短信登录、相机扫码、设备操作和充值"
            else -> title
        }
        mapOf("id" to it.id, "title" to title, "description" to detail,
            "risk" to if (it.id.startsWith("official.") || it.id.startsWith("local.") || it.id == "background.schedule") "高" else "普通",
            "required" to it.required,
            "granted" to (it.id in grants), "grantable" to true)
    }

    private fun preview(import: WplugImport): Map<String, Any?> {
        val manifest = import.manifest
        return mapOf(
            "status" to "needsTrust", "token" to import.token, "packageName" to manifest.id,
            "name" to manifest.name, "signers" to listOf(manifest.fingerprint), "versionName" to manifest.version,
            "official" to manifest.official, "previouslyTrusted" to import.update, "domains" to manifest.domains.sorted(),
            "capabilities" to capabilities(manifest, import.suggestedGrants)
        )
    }

    private fun systemChanged(id: String) {
        scope.launch(Dispatchers.IO) {
            runCatching { com.water.widget.wplug.V2Schedules(activity).reconcile(id) }
            runCatching { com.water.widget.wplug.V2WidgetRenderer(activity).refresh() }
        }
        if (id == WplugOfficial.WATER || id == WplugOfficial.DOOR) {
            runCatching { WplugOfficial.refreshSystemEntries(activity, id) }.onFailure {
                android.util.Log.w("Wplug", "System entry refresh deferred")
            }
            updateSnapshot()
        }
    }

    private suspend fun fromGitHub(url: String, updateId: String?): Map<String, Any?> {
        val source = GitHubPluginSource.parseWplug(url)
            ?: error("请输入 GitHub 仓库、发行版或 .wplug 下载链接")
        val assets = GitHubPluginSource.wplugAssets(source)
        require(assets.isNotEmpty()) { "该发行版没有 .wplug 文件" }
        if (assets.size > 1) return mapOf("status" to "chooseAsset", "updateId" to updateId,
            "assets" to assets.map { mapOf("name" to it.name, "url" to it.url.toString()) })
        return io {
            val context = currentCoroutineContext()
            val asset = assets.single()
            val pending = GitHubPluginSource.withWplug(asset, context::ensureActive) { input ->
                registry.stage(input, asset.url.toString())
            }
            if (updateId != null && pending.manifest.id != updateId) {
                registry.cancel(pending.token)
                error("所选文件属于另一个插件")
            }
            preview(pending)
        }
    }

    private fun section(page: DashboardSection) =
        Intent(activity, ConfigActivity::class.java).putExtra("archive.section", page.name)

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    private fun async(reply: MethodChannel.Result, block: suspend () -> Any?) {
        scope.launch {
            try { reply.success(block()) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { reply.error("archive", e.localizedMessage ?: "操作失败", null) }
        }
    }

    private fun runImport(reply: MethodChannel.Result, block: suspend () -> Any?) {
        if (importing || importReply != null) {
            reply.error("busy", "已有插件导入操作", null)
            return
        }
        importing = true
        async(reply) {
            try { block() }
            finally { importing = false }
        }
    }

    private fun openFilePicker(reply: MethodChannel.Result) {
        if (importing || importReply != null) {
            reply.error("busy", "已有插件导入操作", null)
            return
        }
        importReply = reply
        try {
            activity.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }, 7613)
        } catch (_: android.content.ActivityNotFoundException) {
            importReply = null
            reply.error("picker", "设备没有可用的文件选择器", null)
        }
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != 7613) return
        val reply = importReply ?: return
        importReply = null
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            reply.success(null)
            return
        }
        runImport(reply) {
            io {
                require(uri.scheme == "content") { "请选择系统文件选择器提供的文件" }
                val input = activity.contentResolver.openInputStream(uri) ?: error("无法读取所选文件")
                input.use { preview(registry.stage(it)) }
            }
        }
    }

    private fun readStarList(key: String): List<String>? {
        val saved = prefs.getString(key, null) ?: return null
        return runCatching { JSONArray(saved) }.getOrNull()?.let { list ->
            List(list.length()) { list.optString(it) }.filter(String::isNotBlank)
        }
    }

    fun updateSnapshot() {
        channel?.invokeMethod("starSnapshot", activity.starSnapshot())
    }

    fun recoverWater() {
        channel?.invokeMethod("starRecovery", null)
    }

    fun close() {
        channel?.setMethodCallHandler(null)
        channel = null
        scope.cancel()
    }

    private companion object {
        val doorActions = setOf("doorBinding", "doorPermission", "doorBluetooth", "doorOpen")
    }
}
