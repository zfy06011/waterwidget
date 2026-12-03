package com.water.widget.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.water.widget.builtin.builtinPlugins
import com.water.widget.plugin.PluginCard
import com.water.widget.plugin.PluginFailure
import com.water.widget.plugin.PluginImportException
import com.water.widget.plugin.PluginImportResult
import com.water.widget.plugin.PluginRegistry
import com.water.widget.plugin.PluginResult
import com.water.widget.plugin.RegisteredPlugin
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

internal class DashboardPlugins(
    val listed: List<RegisteredPlugin>?,
    val discoveryFailed: Boolean,
    val results: Map<String, PluginResult>,
    val saving: List<String>,
    val saveFailures: List<String>,
    val savingCapabilities: List<String>,
    val importing: Boolean,
    val importFailure: String?,
    val pendingTrust: PluginImportResult.NeedsTrust?,
    val trusting: Boolean,
    val onImport: (Uri) -> Unit,
    val onImportGitHub: () -> Unit,
    val onDownload: (() -> Unit)?,
    val onTrustConfirm: (PluginImportResult.NeedsTrust) -> Unit,
    val onTrustCancel: () -> Unit,
    val onEnabledChange: (String, Boolean) -> Unit,
    val onCapabilityChange: (String, String, Boolean) -> Unit
)

@Composable
internal fun rememberDashboardPlugins(registry: PluginRegistry, coreRendered: Deferred<Unit>): DashboardPlugins {
    var listed by remember(registry) { mutableStateOf<List<RegisteredPlugin>?>(null) }
    var discoveryFailed by remember(registry) { mutableStateOf(false) }
    var refresh by remember(registry) { mutableStateOf(0) }
    var importing by remember(registry) { mutableStateOf(false) }
    var importFailure by remember(registry) { mutableStateOf<String?>(null) }
    var pendingTrust by remember(registry) { mutableStateOf<PluginImportResult.NeedsTrust?>(null) }
    var trusting by remember(registry) { mutableStateOf(false) }
    var downloadLink by remember(registry) { mutableStateOf<String?>(null) }
    val results = remember(registry) { mutableStateMapOf<String, PluginResult>() }
    val saving = remember(registry) { mutableStateListOf<String>() }
    val saveFailures = remember(registry) { mutableStateListOf<String>() }
    val savingCapabilities = remember(registry) { mutableStateListOf<String>() }
    val scope = rememberCoroutineScope()
    val activityContext = LocalContext.current
    val context = activityContext.applicationContext
    val newImportAllowed = !importing && !trusting && pendingTrust == null

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    LaunchedEffect(registry, coreRendered, refresh) {
        coreRendered.await()
        try {
            listed = registry.listedPlugins()
            discoveryFailed = false
        } catch (_: RuntimeException) {
            currentCoroutineContext().ensureActive()
            discoveryFailed = true
        }
    }
    for (plugin in listed.orEmpty()) {
        if (!plugin.installed || !plugin.enabled) continue
        val packageName = plugin.packageName
        key(packageName) {
            LaunchedEffect(registry, coreRendered) {
                registry.observeEnabledCards(coreRendered, packageName = packageName)
                    .catch { results[packageName] = PluginResult.Failure(PluginFailure.UNKNOWN) }
                    .collect { update -> results[update.packageName] = update.result }
            }
        }
    }

    val runImport: (suspend () -> Pair<PluginImportResult, String?>?) -> Unit = { load ->
        if (!importing && !trusting && pendingTrust == null) {
            importing = true
            importFailure = null
            downloadLink = null
            scope.launch {
                try {
                    val (result, link) = load() ?: return@launch
                    when (result) {
                        is PluginImportResult.Accepted -> {
                            downloadLink = link
                            refresh++
                        }
                        is PluginImportResult.NeedsTrust -> {
                            downloadLink = link
                            pendingTrust = result
                        }
                        is PluginImportResult.Rejected -> importFailure = result.reason
                    }
                } catch (error: PluginImportException) {
                    importFailure = error.message
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    importFailure = "插件导入失败，请检查 APK 文件和大小限制"
                } finally {
                    importing = false
                }
            }
        }
    }
    val onTrustConfirm: (PluginImportResult.NeedsTrust) -> Unit = { request ->
        if (!trusting) {
            trusting = true
            scope.launch {
                try {
                    registry.confirmPluginTrust(request.packageName, request.signerCertificateSha256)
                    pendingTrust = null
                    refresh++
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    importFailure = "无法保存插件签名信任记录"
                } finally {
                    trusting = false
                }
            }
        }
    }

    val onCapabilityChange: (String, String, Boolean) -> Unit = { packageName, capability, granted ->
        val key = "$packageName::$capability"
        if (key !in savingCapabilities) {
            savingCapabilities.add(key)
            scope.launch {
                try {
                    registry.setCapabilityGranted(packageName, capability, granted)
                    listed = registry.listedPlugins()
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    importFailure = "无法保存插件权限，请重新检查插件签名和能力声明"
                } finally {
                    savingCapabilities.remove(key)
                }
            }
        }
    }

    return DashboardPlugins(
        listed = listed,
        discoveryFailed = discoveryFailed,
        results = results,
        saving = saving,
        saveFailures = saveFailures,
        savingCapabilities = savingCapabilities,
        importing = importing,
        importFailure = importFailure,
        pendingTrust = pendingTrust,
        trusting = trusting,
        onImport = { uri -> runImport { registry.importPlugin(context, uri) to null } },
        onImportGitHub = {
            runImport {
                val asset = chooseGitHubPlugin(activityContext)
                asset?.let { registry.importGitHubPlugin(context, it) to it.url.toString() }
            }
        },
        onDownload = downloadLink?.takeIf { newImportAllowed }?.let { link ->
            {
                if (!openGitHubPluginDownload(activityContext, link)) {
                    importFailure = "无法打开 GitHub 下载链接"
                }
            }
        },
        onTrustConfirm = onTrustConfirm,
        onTrustCancel = {
            if (!trusting) {
                registry.cancelPendingTrust()
                pendingTrust = null
                downloadLink = null
            }
        },
        onEnabledChange = { packageName, enabled ->
        if (packageName !in saving) {
            saving.add(packageName)
            saveFailures.remove(packageName)
            scope.launch {
                try {
                    registry.setEnabled(packageName, enabled)
                    results.remove(packageName)
                    listed = listed?.map { plugin ->
                        if (plugin.packageName == packageName) plugin.copy(enabled = enabled) else plugin
                    }
                    refresh++
                } catch (_: RuntimeException) {
                    currentCoroutineContext().ensureActive()
                    saveFailures.add(packageName)
                } finally {
                    saving.remove(packageName)
                }
            }
        }
    },
        onCapabilityChange = onCapabilityChange
    )
}

@Composable
internal fun PluginPage(state: DashboardPlugins) {
    val colors = MaterialTheme.colorScheme
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(state.onImport)
    }
    state.pendingTrust?.let { request ->
        AlertDialog(
            onDismissRequest = state.onTrustCancel,
            title = { Text(if (request.previouslyTrusted) "插件签名发生变化" else "确认信任插件") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("插件包名：${request.packageName}")
                    Text(
                        "请核对开发者来源。信任后，WaterWidget 才会连接这个插件并读取它提供的卡片数据。"
                    )
                    if (request.previouslyTrusted) {
                        Text("此包名之前使用过不同签名。只有你确认这是可信的新版本时才继续。")
                    }
                    Text("SHA-256 签名指纹：")
                    request.signerCertificateSha256.sorted().forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { state.onTrustConfirm(request) },
                    enabled = !state.trusting
                ) { Text(if (state.trusting) "正在保存…" else "信任并登记") }
            },
            dismissButton = {
                TextButton(onClick = state.onTrustCancel, enabled = !state.trusting) {
                    Text("取消")
                }
            }
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { picker.launch(arrayOf("application/vnd.android.package-archive")) },
                enabled = !state.importing && state.pendingTrust == null
            ) {
                Text("本地导入")
            }
            OutlinedButton(
                onClick = state.onImportGitHub,
                enabled = !state.importing && state.pendingTrust == null
            ) {
                Text("GitHub 导入")
            }
        }
        if (state.importing) Text("正在获取或校验 APK…")
        state.onDownload?.let { open ->
            TextButton(onClick = open) { Text("在浏览器下载已登记的 APK") }
        }
        Text(
            "导入仅校验和登记插件，不会自动安装。请自行安装该 APK。",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant
        )
    }
    state.importFailure?.let { PluginContentCard("导入失败", it, error = true) }
    Text("已安装插件", style = MaterialTheme.typography.titleMedium)
    val listed = state.listed
    when {
        state.discoveryFailed -> Text("无法读取插件列表", color = colors.error)
        listed == null -> Text("正在读取插件列表…", color = colors.onSurfaceVariant)
        listed.isEmpty() -> Text("暂无外部插件", color = colors.onSurfaceVariant)
        else -> for (plugin in listed) {
            val packageName = plugin.packageName
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Card(
                    shape = WaterShapeTokens.card,
                    colors = CardDefaults.cardColors(containerColor = colors.surface)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(packageName, style = MaterialTheme.typography.titleSmall)
                            if (!plugin.installed) {
                                Text(
                                    "待安装",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            } else if (!plugin.trusted) {
                                Text(
                                    "未信任 · 重新导入并确认签名",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.error
                                )
                            }
                        }
                        Switch(
                            checked = plugin.enabled,
                            enabled = plugin.installed && plugin.trusted && packageName !in state.saving,
                            onCheckedChange = { state.onEnabledChange(packageName, it) },
                            modifier = Modifier.semantics { contentDescription = "启用插件 $packageName" }
                        )
                    }
                }
                if (packageName in state.saveFailures) {
                    Text("无法保存启用状态", color = colors.error)
                }
                if (plugin.capabilities.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("插件能力与权限", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "这里只管理 WaterWidget 宿主接口的授权记录，不限制插件独立进程自身的 Android 权限。尚未开放的宿主接口不会因保存授权而自动可用。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        for (capability in plugin.capabilities) {
                            val key = "$packageName::${capability.id}"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(capability.title, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "${capability.id} · 风险：${capability.risk}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                    Text(
                                        capability.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                                if (capability.grantable) {
                                    Switch(
                                        checked = capability.granted,
                                        enabled = plugin.installed && plugin.trusted && key !in state.savingCapabilities,
                                        onCheckedChange = {
                                            state.onCapabilityChange(packageName, capability.id, it)
                                        }
                                    )
                                } else {
                                    Text("禁止授权", color = colors.error, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                if (plugin.installed && plugin.enabled) {
                    when (val result = state.results[packageName]) {
                        null -> Text("正在加载插件卡片…", color = colors.onSurfaceVariant)
                        is PluginResult.Success -> {
                            if (result.cards.isEmpty()) {
                                Text("此插件暂无卡片", color = colors.onSurfaceVariant)
                            }
                            PluginCards(result.cards)
                        }
                        is PluginResult.Failure -> PluginContentCard(
                            title = "插件加载失败",
                            body = result.reason.description(),
                            error = true
                        )
                    }
                }
            }
        }
    }

    Text("内置插件", style = MaterialTheme.typography.titleMedium)
    for (plugin in builtinPlugins()) {
        key(plugin.id) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(plugin.title, style = MaterialTheme.typography.titleSmall)
                PluginCards(plugin.cards)
            }
        }
    }
}

@Composable
private fun PluginCards(cards: List<PluginCard>) {
    for (card in cards) PluginContentCard(card.title, card.body)
}

@Composable
private fun PluginContentCard(title: String, body: String, error: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = WaterShapeTokens.card,
        colors = CardDefaults.cardColors(
            containerColor = if (error) colors.errorContainer else colors.surface,
            contentColor = if (error) colors.onErrorContainer else colors.onSurface
        )
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

internal fun PluginFailure.description(): String = when (this) {
    PluginFailure.PERMISSION_DENIED -> "插件未获文件授权或身份已变化"
    PluginFailure.FILE_TOO_LARGE -> "所选文件超过 128 KiB 上限"
    PluginFailure.NOT_INSTALLED -> "插件已卸载"
    PluginFailure.UNTRUSTED -> "插件签名未获信任，请重新导入并确认"
    PluginFailure.PROTOCOL_INCOMPATIBLE -> "插件协议版本不兼容"
    PluginFailure.TIMEOUT -> "插件响应超时"
    PluginFailure.RESPONSE_TOO_LARGE -> "插件响应超出大小限制"
    PluginFailure.TOO_MANY_COMPONENTS -> "插件返回的卡片过多"
    PluginFailure.MALFORMED -> "插件返回的卡片格式无效"
    PluginFailure.PLUGIN_DIED -> "插件已停止运行"
    PluginFailure.UNKNOWN -> "无法连接到插件或读取卡片"
}
