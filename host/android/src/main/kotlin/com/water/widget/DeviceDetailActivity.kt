package com.water.widget

import com.water.widget.ui.StarNativeHeader

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.water.widget.ui.WaterShapeTokens
import com.water.widget.ui.WaterTheme
import com.water.widget.ui.showStarNotice

/**
 * 设备详情页。
 *
 * 数据来自官方的 `/ui/app/dev/home/1?apply=6`——这是设备信息的正源，
 * 里面有：
 *   - `bm.parts[].mode`：水温模式列表（温水/热水/冷水），issue #18 要的就是这个
 *   - `payItems[].type`：可用支付方式
 *   - `wallet.total`：该商户余额
 *   - `prepay`：是否预付费
 *
 * 页面在前台时按 2 秒轮询 `/ui/app/dev/status`，只取状态位并入详情，
 * 绝不拿状态快照当完整设备用（快照没有 bm/name）。
 */
class DeviceDetailActivity : ComponentActivity() {

    private var detail by mutableStateOf<DeviceDetail?>(null)
    private var loading by mutableStateOf(true)
    private var message by mutableStateOf<String?>(null)
    private var showNoteEditor by mutableStateOf(false)
    private var noteDraft by mutableStateOf("")

    private val handler = Handler(Looper.getMainLooper())
    private var polling = false
    private var generation = 0
    private lateinit var did: String
    private var isPinned by mutableStateOf(false)
    private var noteText by mutableStateOf("")

    companion object {
        private const val EXTRA_DID = "extra_did"
        private const val POLL_INTERVAL_MS = 2_000L

        fun intent(context: Context, deviceId: String): Intent =
            Intent(context, DeviceDetailActivity::class.java).putExtra(EXTRA_DID, deviceId)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UI.applySystemBarAppearance(this, ThemeSettings.isDark(this))
        did = intent.getStringExtra(EXTRA_DID).orEmpty()
        if (did.isBlank()) {
            finish()
            return
        }
        generation++
        refreshLocalState()
        render()
        load(generation)
    }

    override fun onResume() {
        super.onResume()
        if (did.isNotBlank()) {
            refreshLocalState()
            startPolling()
        }
    }

    override fun onPause() {
        stopPolling()
        super.onPause()
    }

    override fun onDestroy() {
        stopPolling()
        generation++
        super.onDestroy()
    }

    private fun refreshLocalState() {
        val account = AccountStore.getCurrent(this) ?: return
        isPinned = account.isPinned(did)
        noteText = account.deviceNote(did)
    }

    private fun render() {
        setContent {
            WaterTheme(mode = ThemeSettings.mode(this)) {
                DetailScreen(
                    detail = detail,
                    loading = loading,
                    message = message,
                    deviceLabel = AccountStore.getCurrent(this)
                        ?.deviceDisplayName(did) ?: did,
                    pinned = isPinned,
                    note = noteText,
                    showNoteEditor = showNoteEditor,
                    noteDraft = noteDraft,
                    onNoteDraftChange = { noteDraft = it },
                    onOpenNoteEditor = {
                        noteDraft = noteText
                        showNoteEditor = true
                    },
                    onDismissNoteEditor = { showNoteEditor = false },
                    onSaveNote = { saveNote(noteDraft) },
                    onTogglePin = { togglePin() },
                    onRetry = { load(++generation) },
                    onBack = { finish() }
                )
            }
        }
    }

    private fun load(token: Int) {
        val account = AccountStore.getCurrent(this)
        if (account == null || !account.hasAppToken()) {
            loading = false
            message = "请先完成用水登录"
            return
        }
        loading = true
        message = null
        IlifeApi.deviceDetailWithToken(account.appToken, did) { json, err ->
            runOnUiThread {
                if (token != generation || isFinishing || isDestroyed) return@runOnUiThread
                loading = false
                if (json == null) {
                    message = "获取设备详情失败：${err ?: "网络错误"}"
                    return@runOnUiThread
                }
                val parsed = DeviceDetail.from(json)
                if (parsed == null) {
                    message = json.optString("msg").ifBlank { "获取设备详情失败" }
                } else {
                    detail = parsed
                    // 服务端返回的设备名同步到本地，便于列表显示
                    parsed.name.takeIf { it.isNotBlank() }?.let { name ->
                        runCatching {
                            account.rememberDevice(parsed.id.ifBlank { did }, name)
                            AccountStore.addOrUpdateKeepingCurrent(this, account)
                        }
                    }
                }
            }
        }
    }

    /**
     * 轮询：只在页面可见时跑，间隔 2 秒。
     * 拿到快照后**只更新状态位**，其余字段保留详情里的值。
     */
    private fun startPolling() {
        if (polling) return
        polling = true
        val token = generation
        val tick = object : Runnable {
            override fun run() {
                if (!polling || token != generation) return
                val account = AccountStore.getCurrent(this@DeviceDetailActivity)
                if (account == null || !account.hasAppToken()) return
                IlifeApi.deviceStatusWithToken(account.appToken, did) { json, _ ->
                    val snapshot = json?.let { DeviceStatusSnapshot.from(it) }
                    if (snapshot != null && snapshot.id.isNotBlank() && snapshot.id != did) {
                        return@deviceStatusWithToken
                    }
                    runOnUiThread {
                        if (!polling || token != generation || isFinishing || isDestroyed) return@runOnUiThread
                        val current = detail
                        if (snapshot != null && current != null) {
                            detail = current.copy(
                                online = snapshot.online,
                                geneStatus = snapshot.geneStatus
                            )
                        }
                    }
                }
                handler.postDelayed(this, POLL_INTERVAL_MS)
            }
        }
        handler.post(tick)
    }

    private fun stopPolling() {
        polling = false
        handler.removeCallbacksAndMessages(null)
    }

    private fun togglePin() {
        val account = AccountStore.getCurrent(this) ?: return
        account.setPinned(did, !isPinned)
        AccountStore.addOrUpdateKeepingCurrent(this, account)
        isPinned = !isPinned
    }

    private fun saveNote(text: String) {
        val account = AccountStore.getCurrent(this) ?: return
        account.setDeviceNote(did, text)
        AccountStore.addOrUpdateKeepingCurrent(this, account)
        noteText = account.deviceNote(did)
        showNoteEditor = false
        showStarNotice(this, if (noteText.isBlank()) "已清除备注" else "备注已保存")
    }
}

@Composable
private fun DetailScreen(
    detail: DeviceDetail?,
    loading: Boolean,
    message: String?,
    deviceLabel: String,
    pinned: Boolean,
    note: String,
    showNoteEditor: Boolean,
    noteDraft: String,
    onNoteDraftChange: (String) -> Unit,
    onOpenNoteEditor: () -> Unit,
    onDismissNoteEditor: () -> Unit,
    onSaveNote: () -> Unit,
    onTogglePin: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        StarNativeHeader(deviceLabel, onBack, detail = "设备详情") {
            IconButton(onClick = onTogglePin) {
                Icon(
                    if (pinned) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (pinned) "取消置顶" else "置顶",
                    tint = if (pinned) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (loading && detail == null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                CircularProgressIndicator(Modifier.height(28.dp))
            }
            return@Column
        }

        message?.let { text ->
            Card(
                shape = WaterShapeTokens.card,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text, color = MaterialTheme.colorScheme.onErrorContainer)
                    TextButton(onClick = onRetry) { Text("重试") }
                }
            }
        }

        detail?.let { d ->
            InfoCard("状态") {
                InfoRow("连接", if (d.online) "在线" else "离线")
                InfoRow("运行状态", d.statusText)
                InfoRow("设备编号", d.id)
                if (d.dtype > 0) InfoRow("设备类型", "dtype ${d.dtype}")
                if (d.prepay) InfoRow("计费", "预付费")
            }

            if (d.modes.size > 1) {
                InfoCard("模式（${d.modes.size} 个可选）") {
                    d.modes.forEach { mode ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (mode.mode == d.mode) "● ${mode.name}" else "○ ${mode.name}",
                                fontSize = 14.sp,
                                fontWeight = if (mode.mode == d.mode) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (mode.mode == d.mode) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.weight(1f))
                            val s = mode.summary()
                            if (s.isNotBlank()) {
                                Text(s, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Text(
                        "切换模式需要官方客户端的 dev/mode/start 接口，本版暂未接入；" +
                            "当前模式以服务端返回为准。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (d.payTypes.isNotEmpty()) {
                InfoCard("支付方式") {
                    d.payTypes.forEach { t ->
                        InfoRow(payLabel(t), "可用")
                    }
                }
            }

            d.walletTotal?.let { total ->
                InfoCard("余额") {
                    InfoRow("该商户钱包", String.format(java.util.Locale.CHINA, "¥%.2f", total))
                    Text(
                        "余额以服务端返回为准；充值请到「钱包」页。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            InfoCard("备注") {
                if (note.isBlank()) {
                    Text("还没有备注", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(note, fontSize = 14.sp)
                }
                TextButton(onClick = onOpenNoteEditor) {
                    Text(if (note.isBlank()) "添加备注" else "编辑备注")
                }
            }
        }

        if (showNoteEditor) {
            Card(shape = WaterShapeTokens.card) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("编辑备注", fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = noteDraft,
                        onValueChange = onNoteDraftChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("例如：图书馆 4 层冷水机") },
                        singleLine = false,
                        maxLines = 3
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(onClick = onDismissNoteEditor, modifier = Modifier.weight(1f)) {
                            Text("取消")
                        }
                        Button(onClick = onSaveNote, modifier = Modifier.weight(1f)) {
                            Text("保存")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(
        shape = WaterShapeTokens.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, modifier = Modifier.weight(1f).padding(start = 12.dp), textAlign = TextAlign.End, fontSize = 14.sp)
    }
}

private fun payLabel(type: Int): String = when (type) {
    91 -> "钱包"
    21 -> "支付宝"
    41 -> "云闪付"
    93 -> "一卡通"
    52 -> "农行"
    else -> "渠道 $type"
}
