package com.water.widget

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.water.widget.ui.AccountCardState
import com.water.widget.ui.AccountsScreen
import com.water.widget.ui.TextEntryDialog
import com.water.widget.ui.WaterTheme
import com.water.widget.ui.showStarNotice
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AccountsActivity : ComponentActivity() {
    private var accounts by mutableStateOf<List<AccountCardState>>(emptyList())
    private var dialog by mutableStateOf<DialogState?>(null)
    private class LoginCheck(val token: String)
    private val pendingLoginChecks = mutableMapOf<Pair<String, Boolean>, LoginCheck>()
    private val pendingImports = mutableMapOf<String, Any>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UI.applySystemBarAppearance(this, ThemeSettings.isDark(this))
        refresh()
        setContent {
            WaterTheme(mode = ThemeSettings.mode(this)) {
                val login = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                    if (it.resultCode == RESULT_OK) {
                        toast(it.data?.getStringExtra(LoginActivity.EXTRA_NOTICE) ?: "登录已保存")
                    }
                    refresh()
                }
                AccountsScreen(
                    accounts = accounts,
                    onSmsLogin = { login.launch(Intent(this, LoginActivity::class.java)) },
                    onAddToken = { dialog = DialogState.AddToken },
                    onSetCurrent = { AccountStore.setCurrent(this, it); refresh(); toast("已切换当前账户") },
                    onSetAppToken = { phone -> dialog = DialogState.SetAppToken(phone) },
                    onRevealToken = { phone, app -> dialog = DialogState.Reveal(phone, app) },
                    onDelete = { phone -> dialog = DialogState.Delete(phone) },
                    onCheckLogin = { phone -> AccountStore.get(this, phone)?.let(::checkLogins) },
                    onRelogin = { phone, app -> login.launch(LoginActivity.reloginIntent(this, phone, app)) },
                    onBack = { finish() }
                )
                RenderDialog()
            }
        }
        lifecycleScope.launch { LoginStatusStore.changes.collect { refresh() } }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        AccountStore.list(this).forEach(::checkLogins)
    }

    @androidx.compose.runtime.Composable
    private fun RenderDialog() {
        when (val state = dialog) {
            DialogState.AddToken -> TextEntryDialog(
                title = "手动添加登录信息",
                message = "用水登录用于接水、钱包和 App 侧积分；积分登录可选，用于小程序侧积分任务。保存前会检查登录信息，请勿分享给他人。",
                fields = listOf(
                    "手机号" to "",
                    "积分登录（小程序，可选）" to "",
                    "用水登录（App）" to ""
                ),
                sensitiveFields = setOf(1, 2),
                onDismiss = { dialog = null },
                onConfirm = { dialog = null; addByToken(it) }
            )
            is DialogState.SetAppToken -> {
                val account = AccountStore.get(this, state.phone)
                TextEntryDialog(
                    title = "手动填写用水登录",
                    message = "用于接水、钱包和查看 App 积分。保存前会检查是否属于当前账号。",
                    fields = listOf("用水登录（App）" to account?.appToken.orEmpty()),
                    sensitiveFields = setOf(0),
                    onDismiss = { dialog = null },
                    onConfirm = { values ->
                        dialog = null
                        val token = values.firstOrNull().orEmpty().trim()
                        if (account == null || token.isBlank()) toast("登录信息不能为空")
                        else verifyAndSaveTokens(account.phone, "", token, account, setCurrent = false)
                    }
                )
            }
            is DialogState.Reveal -> {
                val account = AccountStore.get(this, state.phone)
                val token = if (state.app) account?.appToken.orEmpty() else account?.token.orEmpty()
                AlertDialog(
                    onDismissRequest = { dialog = null },
                    shape = com.water.widget.ui.WaterShapeTokens.prominent,
                    containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface,
                    title = { Text(if (state.app) "用水登录信息" else "积分登录信息") },
                    text = { Text("这是一段敏感登录信息，请勿发送给他人或粘贴到不可信应用。\n\n$token") },
                    confirmButton = { TextButton(onClick = { copySensitive(token); dialog = null }) { Text("复制登录信息") } },
                    dismissButton = { TextButton(onClick = { dialog = null }) { Text("关闭") } }
                )
            }
            is DialogState.Delete -> AlertDialog(
                onDismissRequest = { dialog = null },
                shape = com.water.widget.ui.WaterShapeTokens.prominent,
                containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface,
                title = { Text("删除账户") },
                text = { Text("确认删除 ${state.phone}？将移除本机保存的登录信息和设备，不影响官方账号。") },
                confirmButton = { TextButton(onClick = { AccountStore.remove(this, state.phone); dialog = null; refresh(); toast("已删除") }) { Text("删除") } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("取消") } }
            )
            null -> Unit
        }
    }

    private fun refresh() {
        val current = AccountStore.getCurrent(this)?.phone
        accounts = AccountStore.list(this).map { account ->
            AccountCardState(
                phone = account.phone.orEmpty(),
                title = account.toString(),
                current = account.phone == current,
                scoreToken = account.token.orEmpty(),
                appToken = account.appToken.orEmpty(),
                scoreStatus = LoginStatusStore.status(account, false),
                appStatus = LoginStatusStore.status(account, true),
                deviceSummary = account.rememberedDevices()
                    .takeIf { it.isNotEmpty() }
                    ?.let { "${it.size} 台设备" }
                    ?: "暂无设备"
            )
        }
    }

    private fun checkLogins(account: Account) {
        listOf(false, true).forEach { app ->
            val token = (if (app) account.appToken else account.token).orEmpty()
            if (token.isBlank()) return@forEach
            val key = account.phone to app
            if (pendingLoginChecks[key]?.token == token) return@forEach
            val checking = LoginCheck(token)
            pendingLoginChecks[key] = checking
            LoginStatusStore.record(account, app, TokenValidity.CHECKING)
            fun currentAccount(): Account? {
                if (isDestroyed || isFinishing || pendingLoginChecks[key] !== checking) return null
                val current = AccountStore.get(this, account.phone)
                if ((if (app) current?.appToken else current?.token) == token) return current
                pendingLoginChecks.remove(key)
                return null
            }
            fun request(canRetry: Boolean) {
                val current = currentAccount() ?: return
                val callback = IlifeApi.JsonCallback { json, _ ->
                    runOnUiThread {
                        val latest = currentAccount() ?: return@runOnUiThread
                        val status = TokenValidity.from(json)
                        if (app && canRetry && status == TokenValidity.RATE_LIMITED) {
                            lifecycleScope.launch {
                                delay(60_000L)
                                request(canRetry = false)
                            }
                        } else {
                            pendingLoginChecks.remove(key)
                            LoginStatusStore.record(latest, app, status)
                        }
                    }
                }
                if (app) {
                    // 用水登录的有效性用 /acc/view-info 判断，而不是 /acc/stat。
                    // /acc/stat 需要按官方 OctUtil 规则签名，签名格式只要有一点偏差
                    // 服务端就返回非 -99 的业务错误，界面上就会显示成「检测失败，请重试」，
                    // 而账号其实是好的。view-info 只校验 Authorization，是判断登录态最稳的接口。
                    IlifeApi.viewInfoWithToken(token, true, callback)
                } else {
                    IlifeApi.missionLstWithToken(token, false, callback)
                }
            }
            request(canRetry = true)
        }
    }

    override fun onDestroy() {
        pendingLoginChecks.forEach { (key, check) ->
            val (phone, app) = key
            val account = AccountStore.get(this, phone) ?: return@forEach
            val token = if (app) account.appToken else account.token
            if (token == check.token && LoginStatusStore.status(account, app) == TokenValidity.CHECKING) {
                LoginStatusStore.record(account, app, TokenValidity.UNCHECKED)
            }
        }
        pendingLoginChecks.clear()
        super.onDestroy()
    }

    private fun addByToken(values: List<String>) {
        val phone = values.getOrElse(0) { "" }.trim()
        val token = values.getOrElse(1) { "" }.trim()
        val appToken = values.getOrElse(2) { "" }.trim()
        if (phone.isBlank() || (token.isBlank() && appToken.isBlank())) {
            toast("请填写手机号和至少一条登录信息")
            return
        }
        verifyAndSaveTokens(phone, token, appToken, null, setCurrent = true)
    }

    private fun verifyAndSaveTokens(
        phone: String,
        mainInput: String,
        appInput: String,
        fixedAccount: Account?,
        setCurrent: Boolean
    ) {
        val requested = linkedMapOf<String, MutableSet<ImportedTokenPlatform>>()
        fun add(token: String, platform: ImportedTokenPlatform) {
            if (token.isBlank()) return
            requested.getOrPut(token) { linkedSetOf() } += platform
        }
        add(mainInput, ImportedTokenPlatform.MAIN)
        add(appInput, ImportedTokenPlatform.APP)
        if (requested.isEmpty()) {
            toast("登录信息不能为空")
            return
        }

        val original = fixedAccount ?: AccountStore.get(this, phone)
            ?: AccountStore.list(this).firstOrNull { account ->
                requested.keys.any { it == account.token || it == account.appToken }
            }
        val requestKey = original?.phone ?: phone
        val request = Any()
        pendingImports[requestKey] = request

        toast("正在检查登录信息…")
        val inspected = ConcurrentHashMap<String, InspectedToken>()
        val remaining = AtomicInteger(requested.size)
        requested.keys.forEach { token ->
            IlifeApi.probeToken(token) { probe, err ->
                inspected[token] = TokenImportResolver.inspect(token, probe, err)
                if (remaining.decrementAndGet() == 0) {
                    runOnUiThread {
                        if (isDestroyed || isFinishing || pendingImports[requestKey] !== request) return@runOnUiThread
                        pendingImports.remove(requestKey)
                        val existing = AccountStore.get(this, requestKey)
                        if (original == null && existing != null || original != null &&
                            (existing == null || existing.token != original.token || existing.appToken != original.appToken)) {
                            toastLong("账号或登录信息已变化，请重新检查后保存")
                            return@runOnUiThread
                        }
                        val candidates = requested.map { (candidateToken, platforms) ->
                            TokenImportCandidate(
                                inspection = inspected.getValue(candidateToken),
                                requestedPlatforms = platforms
                            )
                        }
                        val resolution = TokenImportResolver.resolve(
                            candidates = candidates,
                            expectedPhone = phone,
                            existingMainToken = existing?.token.orEmpty(),
                            existingAppToken = existing?.appToken.orEmpty()
                        )
                        if (!resolution.success) {
                            toastLong("验证失败：${resolution.error}")
                            return@runOnUiThread
                        }

                        val account = existing ?: Account(phone)
                        val oldPhone = account.phone.orEmpty()
                        account.phone = phone
                        account.token = resolution.mainToken
                        account.appToken = resolution.appToken
                        resolution.uid.takeIf(String::isNotBlank)?.let { account.uid = it }
                        resolution.eid.takeIf(String::isNotBlank)?.let { account.eid = it }
                        resolution.name.takeIf(String::isNotBlank)?.let { account.name = it }
                        if (oldPhone.isNotBlank() && oldPhone != phone) {
                            AccountStore.remove(this, oldPhone)
                        }
                        if (setCurrent) AccountStore.addOrUpdate(this, account)
                        else AccountStore.addOrUpdateKeepingCurrent(this, account)
                        refresh()
                        checkLogins(account)

                        val details = buildList {
                            addAll(resolution.notices)
                            if (resolution.appToken.isBlank()) add("仍需完成用水登录，才能使用设备")
                        }.distinct()
                        toastLong(
                            if (details.isEmpty()) "登录信息验证并保存成功"
                            else "已保存：${details.joinToString("；")}"
                        )
                    }
                }
            }
        }
    }

    private fun copySensitive(text: String) {
        val clip = ClipData.newPlainText("sensitive credential", text)
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        toast("已复制敏感凭据")
    }

    private fun toast(message: String) = showStarNotice(this, message)
    private fun toastLong(message: String) = showStarNotice(this, message, long = true)

    private sealed interface DialogState {
        data object AddToken : DialogState
        data class SetAppToken(val phone: String) : DialogState
        data class Reveal(val phone: String, val app: Boolean) : DialogState
        data class Delete(val phone: String) : DialogState
    }
}
