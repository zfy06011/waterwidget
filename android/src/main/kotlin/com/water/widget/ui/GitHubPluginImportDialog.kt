package com.water.widget.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.format.Formatter
import android.widget.EditText
import com.water.widget.plugin.GitHubPluginSource
import com.water.widget.plugin.PluginImportException
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

internal suspend fun chooseGitHubPlugin(context: Context): GitHubPluginSource.Asset? {
    val source = suspendCancellableCoroutine<GitHubPluginSource.Source?> { continuation ->
        val field = EditText(context).apply {
            hint = "https://github.com/owner/repository"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle("GitHub 导入")
            .setMessage("粘贴公开仓库、Release 页面或 APK 下载链接")
            .setView(field)
            .setNegativeButton("取消", null)
            .setPositiveButton("查看 APK", null)
            .create()
        dialog.setOnDismissListener {
            if (continuation.isActive) continuation.resume(null)
        }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val parsed = GitHubPluginSource.parse(field.text.toString())
            if (parsed == null) {
                field.error = "请输入 GitHub 仓库、Release 或 APK 链接"
            } else if (continuation.isActive) {
                continuation.resume(parsed)
                dialog.dismiss()
            }
        }
        continuation.invokeOnCancellation { Handler(Looper.getMainLooper()).post(dialog::dismiss) }
    } ?: return null

    val assets = GitHubPluginSource.assets(source)
    if (assets.isEmpty()) throw PluginImportException("此发行版没有可导入的 APK（上限 100 MB）")
    return suspendCancellableCoroutine { continuation ->
        val labels = assets.map { asset ->
            val release = GitHubPluginSource.parse(asset.url.toString())?.tag ?: "latest"
            val size = asset.size?.let { "  ·  " + Formatter.formatShortFileSize(context, it) }.orEmpty()
            "$release  ·  ${asset.name}$size"
        }.toTypedArray()
        val dialog = AlertDialog.Builder(context)
            .setTitle("选择 APK · " + source.label)
            .setItems(labels) { _, index ->
                if (continuation.isActive) continuation.resume(assets[index])
            }
            .setNegativeButton("取消", null)
            .create()
        dialog.setOnDismissListener {
            if (continuation.isActive) continuation.resume(null)
        }
        dialog.show()
        continuation.invokeOnCancellation { Handler(Looper.getMainLooper()).post(dialog::dismiss) }
    }
}

internal fun openGitHubPluginDownload(context: Context, link: String): Boolean {
    val asset = GitHubPluginSource.parse(link)?.asset ?: return false
    return runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(asset.url.toString())).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }.isSuccess
}
