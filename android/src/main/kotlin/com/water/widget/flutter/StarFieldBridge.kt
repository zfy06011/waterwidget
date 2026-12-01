package com.water.widget.flutter

import android.app.Activity.RESULT_OK
import android.content.Context
import android.content.Intent
import com.water.widget.AccountStore
import com.water.widget.PendingRechargeOrders
import com.water.widget.AccountsActivity
import com.water.widget.AppThemeMode
import com.water.widget.BuildConfig
import com.water.widget.ConfigActivity
import com.water.widget.ThemeSettings
import com.water.widget.WalletActivity
import com.water.widget.WaterControlState
import com.water.widget.builtin.builtinPlugins
import com.water.widget.builtin.migrateBuiltinFavorites
import com.water.widget.plugin.PluginDescriptor
import com.water.widget.plugin.PluginImportResult
import com.water.widget.plugin.PluginRegistry
import com.water.widget.plugin.PluginResult
import com.water.widget.plugin.SelectedFileTarget
import com.water.widget.plugin.SelectedPluginFile
import com.water.widget.plugin.PluginCallException
import kotlinx.coroutines.withContext
import com.water.widget.ui.description
import com.water.widget.ui.DashboardSection
import com.water.widget.ui.chooseGitHubPlugin
import com.water.widget.ui.openGitHubPluginDownload
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray

internal class StarFieldBridge(private val activity: ConfigActivity, engine: FlutterEngine) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val registry by lazy { PluginRegistry(activity.applicationContext) }
    private val prefs by lazy { activity.getSharedPreferences("waterwidget_archive_ui", Context.MODE_PRIVATE) }
    private var channel: MethodChannel? = null
    private var watch: Job? = null
    private var importReply: MethodChannel.Result? = null
    private var importingApk = false
    private var fileReply: Pair<SelectedFileTarget, MethodChannel.Result>? = null
    private var choosingFile = false
    private var pluginLogin: CompletableDeferred<Unit>? = null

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
            "starCards" -> async(result) {
                val id = call.argument<String>("id") ?: error("缺少插件标识")
                require(registry.installedPlugins().any { it.packageName == id && it.enabled && it.trusted }) {
                    "请启用并信任插件"
                }
                when (val cards = registry.fetchCards(id)) {
                    is PluginResult.Success -> cards.cards.map {
                        mapOf("id" to it.id, "title" to it.title, "description" to it.body)
                    }
                    is PluginResult.Failure -> error(cards.reason.description())
                }
            }
            "pluginLogin" -> async(result) {
                val id = requireNotNull(call.argument<String>("id"))
                check(pluginLogin == null) { "已有插件登录页打开" }
                val returned = CompletableDeferred<Unit>()
                pluginLogin = returned
                try {
                    val target = registry.installedPlugins().find { it.packageName == id }?.loginActivity
                        ?: error("此插件未启用或未提供登录页")
                    activity.openPluginLogin(
                        Intent(PluginDescriptor.LOGIN_ACTION).setClassName(id, target)
                            .addCategory(Intent.CATEGORY_DEFAULT)
                    )
                    returned.await()
                } finally {
                    pluginLogin = null
                }
                null
            }
            "starAction" -> async(result) {
                activity.starAction(call.argument<String>("action"), call.argument<String>("id"))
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
                    "books" to builtinPlugins().mapIndexed { index, plugin ->
                        mapOf("id" to plugin.id, "title" to plugin.title.removeSuffix("（内置）"),
                            "publisher" to (if (plugin.id == "builtin.water") "慧生活798" else "校园服务"),
                            "status" to "已内置", "code" to "WW-0000${index + 1}",
                            "features" to plugin.cards.map { mapOf("id" to it.id, "title" to it.title, "description" to it.body) })
                    },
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
            "catalog" -> async(result) {
                registry.listedPlugins().map { plugin ->
                    val descriptor = plugin.descriptor
                    mapOf("id" to plugin.packageName,
                        "title" to (descriptor?.title ?: plugin.packageName),
                        "publisher" to plugin.packageName,
                        "versionName" to descriptor?.versionName,
                        "versionCode" to descriptor?.versionCode,
                        "category" to descriptor?.category,
                        "declaredProtocol" to descriptor?.declaredProtocol,
                        "hasLogin" to (plugin.loginActivity != null),
                        "capabilities" to plugin.capabilities.map { capability ->
                            mapOf(
                                "id" to capability.id,
                                "title" to capability.title,
                                "description" to capability.description,
                                "risk" to capability.risk,
                                "granted" to capability.granted,
                                "grantable" to capability.grantable
                            )
                        },
                        "status" to when {
                            !plugin.installed -> "待安装"
                            !plugin.trusted -> "未信任"
                            plugin.enabled -> "已启用"
                            else -> "已停用"
                        },
                        "enabled" to (plugin.enabled && plugin.installed && plugin.trusted), "code" to "EXT")
                }
            }
            "favorites" -> {
                val ids = migrateBuiltinFavorites(call.argument<List<String>>("ids").orEmpty())
                prefs.edit().putString("favorites", JSONArray(ids).toString()).apply()
                result.success(null)
            }
            "theme" -> {
                val mode = AppThemeMode.fromStorage(call.argument("value"))
                ThemeSettings.setMode(activity, mode)
                result.success(null)
            }
            "motion" -> {
                prefs.edit().putBoolean("reduced", call.argument<Boolean>("value") == true).apply()
                result.success(null)
            }
            "enable" -> async(result) {
                val id = call.argument<String>("id") ?: error("缺少插件标识")
                require(registry.installedPlugins().any { it.packageName == id && it.trusted }) {
                    "请先安装插件，并导入 APK 确认签名信任"
                }
                registry.setEnabled(id, call.argument<Boolean>("value") == true)
                null
            }
            "cancelTrust" -> {
                registry.cancelPendingTrust()
                result.success(null)
            }
            "setCapability" -> async(result) {
                val packageName = call.argument<String>("id") ?: error("缺少插件标识")
                val capability = call.argument<String>("capability") ?: error("缺少能力标识")
                val granted = call.argument<Boolean>("granted") == true
                registry.setCapabilityGranted(packageName, capability, granted)
                null
            }
            "trust" -> async(result) {
                val packageName = call.argument<String>("packageName") ?: error("缺少插件包名")
                val signers = call.argument<List<String>>("signers")?.toSet().orEmpty()
                registry.confirmPluginTrust(packageName, signers)
                "已信任并登记插件，请通过系统安装后启用"
            }
            "watch" -> {
                watch?.cancel()
                val id = call.argument<String>("id")
                if (id != null) watch = scope.launch {
                    try {
                        registry.observeEnabledCards(CompletableDeferred(Unit), packageName = id).collect { update ->
                            val payload = when (val cards = update.result) {
                                is PluginResult.Success -> mapOf("features" to cards.cards.map {
                                    mapOf("id" to it.id, "title" to it.title, "description" to it.body)
                                })
                                is PluginResult.Failure -> mapOf("error" to cards.reason.description())
                            }
                            channel?.invokeMethod("cards", payload + ("id" to id))
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { channel?.invokeMethod("cards", mapOf("id" to id, "error" to "无法读取插件内容")) }
                }
                result.success(null)
            }
            "open" -> {
                val id = call.argument<String>("id")
                val screen = when (id) {
                    "water.start" -> section(DashboardSection.WATER)
                    "water.devices" -> section(DashboardSection.DEVICES)
                    "water.tasks" -> section(DashboardSection.TASKS)
                    "water.wallet" -> Intent(activity, WalletActivity::class.java)
                    "door.open", "door.battery", "door.binding" -> section(DashboardSection.DOOR)
                    "door.history" -> section(DashboardSection.HISTORY)
                    "water.account", "account" -> Intent(activity, AccountsActivity::class.java)
                    else -> null
                }
                if (screen == null) result.error("destination", "当前版本没有此入口", null)
                else {
                    try { activity.startActivity(screen); result.success(null) }
                    catch (_: android.content.ActivityNotFoundException) { result.error("destination", "此页面暂不可用", null) }
                }
            }
            "selectPluginFile" -> {
                if (choosingFile || importReply != null || importingApk) {
                    result.error("busy", "已有文件选择操作", null)
                    return
                }
                val id = call.argument<String>("id")
                if (id == null) {
                    result.error("plugin", "缺少插件标识", null)
                    return
                }
                choosingFile = true
                scope.launch {
                    try {
                        val target = registry.selectedFileTarget(id)
                            ?: throw SecurityException("请先启用插件，并确认其支持文件协议及已授权")
                        fileReply = target to result
                        activity.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }, 7614)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        fileReply = null
                        choosingFile = false
                        result.error("plugin_file", e.localizedMessage ?: "无法选择文件", null)
                    }
                }
            }
            "import" -> {
                if (importReply != null || choosingFile || importingApk) {
                    result.error("busy", "已有文件选择操作", null)
                    return
                }
                importReply = result
                try {
                    activity.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/vnd.android.package-archive"
                    }, 7613)
                } catch (_: android.content.ActivityNotFoundException) {
                    importReply = null
                    result.error("picker", "设备没有可用的文件选择器", null)
                }
            }
            "importGitHub" -> {
                if (importReply != null || choosingFile || importingApk) {
                    result.error("busy", "已有文件选择操作", null)
                    return
                }
                runApkImport(result) {
                    val asset = chooseGitHubPlugin(activity) ?: return@runApkImport null
                    importResult(registry.importGitHubPlugin(activity, asset), asset.url.toString())
                }
            }
            "openPluginDownload" -> async(result) {
                val link = call.argument<String>("url") ?: error("缺少 GitHub 下载链接")
                check(openGitHubPluginDownload(activity, link)) { "无法打开 GitHub 下载链接" }
                null
            }
            else -> result.notImplemented()
        }
    }

    private fun section(page: DashboardSection) =
        Intent(activity, ConfigActivity::class.java).putExtra("archive.section", page.name)

    private fun async(reply: MethodChannel.Result, block: suspend () -> Any?) {
        scope.launch {
            try { reply.success(block()) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { reply.error("archive", e.localizedMessage ?: "操作失败", null) }
        }
    }

    private fun runApkImport(reply: MethodChannel.Result, block: suspend () -> Any?) {
        importingApk = true
        async(reply) {
            try { block() }
            finally { importingApk = false }
        }
    }

    private fun importResult(result: PluginImportResult, downloadUrl: String? = null): Map<String, Any?> =
        when (result) {
            is PluginImportResult.Accepted -> mapOf(
                "status" to "accepted",
                "message" to "插件已登记，请通过系统安装后启用",
                "downloadUrl" to downloadUrl
            )
            is PluginImportResult.NeedsTrust -> mapOf(
                "status" to "needsTrust",
                "packageName" to result.packageName,
                "signers" to result.signerCertificateSha256.sorted(),
                "previouslyTrusted" to result.previouslyTrusted,
                "downloadUrl" to downloadUrl
            )
            is PluginImportResult.Rejected -> throw IllegalArgumentException(result.reason)
        }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == 7614) {
            val (target, reply) = fileReply ?: return
            fileReply = null
            val uri = data?.data
            if (resultCode != RESULT_OK || uri == null) {
                choosingFile = false
                reply.success(null)
                return
            }
            scope.launch {
                try {
                    require(uri.scheme == "content") { "请选择系统文件选择器提供的文件" }
                    require(registry.selectedFileTarget(target.packageName) == target) {
                        "插件身份或授权已变化，请重新选择"
                    }
                    val (bytes, mime) = withContext(Dispatchers.IO) {
                        val mime = SelectedPluginFile.safeMimeType(activity.contentResolver.getType(uri))
                        val input = activity.contentResolver.openInputStream(uri)
                            ?: error("无法读取所选文件")
                        input.use { SelectedPluginFile.readBounded(it) } to mime
                    }
                    when (val response = registry.importSelectedFile(target, bytes, mime)) {
                        is PluginResult.Success -> reply.success(response.cards.map {
                            mapOf("id" to it.id, "title" to it.title, "description" to it.body)
                        })
                        is PluginResult.Failure ->
                            reply.error("plugin_file", response.reason.description(), null)
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: PluginCallException) {
                    reply.error("plugin_file", e.reason.description(), null)
                } catch (_: Exception) {
                    reply.error("plugin_file", "无法读取或交付所选文件，请检查授权及文件", null)
                } finally {
                    choosingFile = false
                }
            }
            return
        }
        if (requestCode != 7613) return
        val reply = importReply ?: return
        importReply = null
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) { reply.success(null); return }
        runApkImport(reply) {
            importResult(registry.importPlugin(activity, uri))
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

    fun onPluginLoginReturned() { pluginLogin?.complete(Unit) }

    fun close() {
        channel?.setMethodCallHandler(null)
        channel = null
        scope.cancel()
    }
}
