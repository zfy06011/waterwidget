package com.water.widget.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.water.widget.ThemeSettings
import com.water.widget.plugin.GitHubPluginSource
import com.water.widget.plugin.PluginImportException
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

internal suspend fun chooseGitHubPlugin(context: Context): GitHubPluginSource.Asset? {
    val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>().firstOrNull()
        ?: throw PluginImportException("无法打开 GitHub 导入")
    val source = starImportDialog<GitHubPluginSource.Source>(activity) { complete ->
        var link by rememberSaveable { mutableStateOf("") }
        var invalid by rememberSaveable { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { complete(null) },
            title = { Text("GitHub 导入") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("粘贴公开仓库、Release 页面或 APK 下载链接")
                    OutlinedTextField(
                        value = link,
                        onValueChange = { link = it; invalid = false },
                        label = { Text("GitHub 链接") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        singleLine = true,
                        isError = invalid,
                        supportingText = if (invalid) ({ Text("请输入有效的 GitHub 链接") }) else null,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            dismissButton = { TextButton(onClick = { complete(null) }) { Text("取消") } },
            confirmButton = {
                FilledTonalButton(enabled = link.isNotBlank(), onClick = {
                    val parsed = GitHubPluginSource.parse(link)
                    if (parsed == null) invalid = true else complete(parsed)
                }) { Text("查看 APK") }
            }
        )
    } ?: return null

    val assets = GitHubPluginSource.assets(source)
    if (assets.isEmpty()) throw PluginImportException("此发行版没有可导入的 APK（上限 100 MB）")
    return starImportDialog(activity) { complete ->
        AlertDialog(
            onDismissRequest = { complete(null) },
            title = { Text("选择 APK") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(source.label)
                    assets.forEach { asset ->
                        val tag = GitHubPluginSource.parse(asset.url.toString())?.tag ?: "latest"
                        val size = asset.size?.let { Formatter.formatShortFileSize(context, it) }
                        OutlinedAsset(asset.name, listOfNotNull(tag, size).joinToString(" · ")) { complete(asset) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { complete(null) }) { Text("取消") } }
        )
    }
}

@Composable
private fun OutlinedAsset(name: String, details: String, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(details, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Uses the host's Compose theme for the Flutter bridge and the native plugin screen. */
private suspend fun <T> starImportDialog(
    activity: Activity,
    content: @Composable ((T?) -> Unit) -> Unit
): T? = suspendCancellableCoroutine { continuation ->
    val root = activity.findViewById<FrameLayout>(android.R.id.content)
    val view = ComposeView(activity).apply { id = View.generateViewId() }
    val complete: (T?) -> Unit = { result ->
        if (continuation.isActive) {
            root.removeView(view)
            continuation.resume(result)
        }
    }
    root.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    view.setContent { WaterTheme(mode = ThemeSettings.mode(activity)) { content(complete) } }
    continuation.invokeOnCancellation { root.post { root.removeView(view) } }
}

internal fun openGitHubPluginDownload(context: Context, link: String): Boolean {
    val asset = GitHubPluginSource.parse(link)?.asset ?: return false
    return runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(asset.url.toString())).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }.isSuccess
}
