package com.water.widget.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
    val importing: Boolean,
    val importFailure: String?,
    val onImport: (Uri) -> Unit,
    val onEnabledChange: (String, Boolean) -> Unit
)

@Composable
internal fun rememberDashboardPlugins(registry: PluginRegistry, coreRendered: Deferred<Unit>): DashboardPlugins {
    var listed by remember(registry) { mutableStateOf<List<RegisteredPlugin>?>(null) }
    var discoveryFailed by remember(registry) { mutableStateOf(false) }
    var refresh by remember(registry) { mutableStateOf(0) }
    var importing by remember(registry) { mutableStateOf(false) }
    var importFailure by remember(registry) { mutableStateOf<String?>(null) }
    val results = remember(registry) { mutableStateMapOf<String, PluginResult>() }
    val saving = remember(registry) { mutableStateListOf<String>() }
    val saveFailures = remember(registry) { mutableStateListOf<String>() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext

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

    val onImport: (Uri) -> Unit = { uri ->
        if (!importing) {
            importing = true
            importFailure = null
            scope.launch {
                try {
                    when (val result = registry.importPlugin(context, uri)) {
                        is PluginImportResult.Accepted -> refresh++
                        is PluginImportResult.Rejected -> importFailure = result.reason
                    }
                } catch (_: RuntimeException) {
                    currentCoroutineContext().ensureActive()
                    importFailure = "无法保存插件登记"
                } finally {
                    importing = false
                }
            }
        }
    }
    return DashboardPlugins(
        listed, discoveryFailed, results, saving, saveFailures, importing, importFailure, onImport
    ) { packageName, enabled ->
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
    }
}

@Composable
internal fun PluginPage(state: DashboardPlugins) {
    val colors = MaterialTheme.colorScheme
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(state.onImport)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { picker.launch(arrayOf("application/vnd.android.package-archive")) },
            enabled = !state.importing
        ) {
            Text(if (state.importing) "正在校验…" else "本地导入")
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
                            }
                        }
                        Switch(
                            checked = plugin.enabled,
                            enabled = plugin.installed && packageName !in state.saving,
                            onCheckedChange = { state.onEnabledChange(packageName, it) },
                            modifier = Modifier.semantics { contentDescription = "启用插件 $packageName" }
                        )
                    }
                }
                if (packageName in state.saveFailures) {
                    Text("无法保存启用状态", color = colors.error)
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
    PluginFailure.NOT_INSTALLED -> "插件已卸载"
    PluginFailure.PROTOCOL_INCOMPATIBLE -> "插件协议版本不兼容"
    PluginFailure.TIMEOUT -> "插件响应超时"
    PluginFailure.RESPONSE_TOO_LARGE -> "插件响应超出大小限制"
    PluginFailure.TOO_MANY_COMPONENTS -> "插件返回的卡片过多"
    PluginFailure.MALFORMED -> "插件返回的卡片格式无效"
    PluginFailure.PLUGIN_DIED -> "插件已停止运行"
    PluginFailure.UNKNOWN -> "无法连接到插件或读取卡片"
}
