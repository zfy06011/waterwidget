package com.water.widget

import com.water.widget.ui.StarNativeHeader

import android.content.Intent
import android.os.Bundle
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alipay.sdk.app.PayTask
import com.water.widget.ui.PullRefreshOffsetContent
import com.water.widget.ui.WaterPullRefresh
import com.water.widget.ui.WaterShapeTokens
import com.water.widget.ui.WaterTheme
import java.util.Locale
import java.security.MessageDigest

class WalletActivity : ComponentActivity() {
    private var state by mutableStateOf(WalletUiState())
    private var scoreGeneration = 0
    private var walletGeneration = 0
    private var hasLoaded = false
    private var lastAccountKey = ""
    @Volatile private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val account = AccountStore.getCurrent(this)
        val phone = account?.phone.orEmpty()
        if (savedInstanceState?.getString("rechargeAccountKey") == walletAccountKey(account)) {
            savedInstanceState.getString("rechargeOrderId")?.takeIf(String::isNotBlank)?.let { orderId ->
                PendingRechargeOrders.save(this, phone, orderId)
            }
        }
        UI.applySystemBarAppearance(this, ThemeSettings.isDark(this))
        render()
    }

    override fun onResume() {
        super.onResume()
        val account = AccountStore.getCurrent(this)
        val accountKey = walletAccountKey(account)
        val missingWaterLogin = !LoginStatusStore.canUseWater(account)
        if (!hasLoaded || accountKey != lastAccountKey || state.missingAppToken != missingWaterLogin) {
            loadWallets()
        }
    }

    override fun onDestroy() {
        destroyed = true
        super.onDestroy()
    }

    private fun loadWallets(messageAfterRefresh: String? = null) {
        hasLoaded = true
        val account = AccountStore.getCurrent(this)
        val appToken = account?.appToken.orEmpty()
        val accountKey = walletAccountKey(account)
        val accountChanged = accountKey != lastAccountKey
        val pendingOrder = PendingRechargeOrders.read(this, account?.phone.orEmpty())
        lastAccountKey = accountKey
        val generation = ++walletGeneration
        if (account == null || !LoginStatusStore.canUseWater(account)) {
            scoreGeneration++
            state = WalletUiState(
                accountName = account?.displayName().orEmpty(),
                missingAppToken = true,
                pendingRechargeOrderId = pendingOrder
            )
            return
        }

        if (accountChanged) state = WalletUiState(accountName = account.displayName())

        state = state.copy(
            accountName = account.displayName(),
            missingAppToken = false,
            loading = true,
            refreshing = true,
            pendingRechargeOrderId = pendingOrder,
            errorMessage = null,
            statusMessage = null
        )
        refreshAvailableScore(appToken)
        IlifeApi.walletOwnerWithToken(appToken) { response, error ->
            runOnUiThread {
                if (!canContinue(generation)) return@runOnUiThread
                if (handleWaterExpiry(response)) return@runOnUiThread
                if (response == null) {
                    showError(listOfNotNull(messageAfterRefresh, "加载钱包失败：${error ?: "网络错误"}").joinToString("；"))
                    return@runOnUiThread
                }
                try {
                    val wallets = WalletResponseParser.parseWallets(response)
                    val selectedWallet = wallets.firstOrNull {
                        it.endpointId == state.selectedEndpointId &&
                            it.ownerId == state.selectedOwnerId
                    } ?: wallets.firstOrNull()
                    if (selectedWallet == null) {
                        state = state.copy(
                            loading = false,
                            refreshing = false,
                            wallets = wallets,
                            selectedEndpointId = null,
                            selectedOwnerId = null,
                            products = emptyList(),
                            selectedProductId = null,
                            statusMessage = messageAfterRefresh,
                            errorMessage = null
                        )
                    } else {
                        state = state.copy(
                            wallets = wallets,
                            selectedEndpointId = selectedWallet.endpointId,
                            selectedOwnerId = selectedWallet.ownerId,
                            products = emptyList(),
                            selectedProductId = null,
                            loading = true,
                            statusMessage = messageAfterRefresh,
                            errorMessage = null
                        )
                        loadProducts(appToken, selectedWallet, generation, messageAfterRefresh)
                    }
                } catch (e: IllegalArgumentException) {
                    showError(listOfNotNull(messageAfterRefresh, e.message ?: "钱包响应格式错误").joinToString("；"))
                }
            }
        }
    }

    private fun selectWallet(wallet: RechargeWallet) {
        if (
            wallet.endpointId == state.selectedEndpointId &&
            wallet.ownerId == state.selectedOwnerId &&
            state.products.isNotEmpty()
        ) return
        val generation = ++walletGeneration
        val appToken = AccountStore.getCurrent(this)?.appToken.orEmpty()
        state = state.copy(
            selectedEndpointId = wallet.endpointId,
            selectedOwnerId = wallet.ownerId,
            products = emptyList(),
            selectedProductId = null,
            loading = true,
            refreshing = false,
            statusMessage = null,
            errorMessage = null
        )
        loadProducts(appToken, wallet, generation)
    }

    private fun loadProducts(appToken: String, wallet: RechargeWallet, generation: Int, resultMessage: String? = null) {
        IlifeApi.rechargeProductsWithToken(appToken, wallet.endpointId) { response, error ->
            runOnUiThread {
                if (!canContinue(generation)) return@runOnUiThread
                if (response == null) {
                    showError(listOfNotNull(resultMessage, "加载充值金额失败：${error ?: "网络错误"}").joinToString("；"))
                    return@runOnUiThread
                }
                try {
                    state = state.copy(
                        loading = false,
                        refreshing = false,
                        products = WalletResponseParser.parseProducts(response),
                        errorMessage = null
                    )
                } catch (e: IllegalArgumentException) {
                    showError(listOfNotNull(resultMessage, e.message ?: "充值产品响应格式错误").joinToString("；"))
                }
            }
        }
    }

    private fun refreshAvailableScore(appToken: String) {
        val generation = ++scoreGeneration
        state = state.copy(availableScore = null, scoreLoading = true, scoreError = null)
        IlifeApi.accountScoreWithToken(appToken) { response, _ ->
            runOnUiThread {
                if (!canContinue() || generation != scoreGeneration || AccountStore.getCurrent(this)?.appToken != appToken) return@runOnUiThread
                val score = try {
                    response?.let(ScoreExchangeParser::availableScore)
                } catch (_: IllegalArgumentException) {
                    null
                }
                state = state.copy(
                    availableScore = score,
                    scoreLoading = false,
                    scoreError = TokenValidity.expiredMessage(response, true)
                        ?: if (score == null) "可用积分加载失败，请下拉刷新后重试" else null
                )
            }
        }
    }

    private fun startExchange(quantity: Int) {
        val unitScore = state.exchangeScore ?: return
        state = state.copy(exchangeScore = null)
        if (state.loading || state.exchangeInProgress) return
        val score = ScoreExchangeParser.totalScore(unitScore, quantity, state.availableScore ?: 0)
        if (score == null) {
            state = state.copy(exchangeMessage = "份数无效或积分不足，请重新选择")
            return
        }
        val account = AccountStore.getCurrent(this) ?: return
        if (!LoginStatusStore.canUseWater(account)) { loadWallets(); return }
        val appToken = account.appToken.orEmpty()
        if (walletAccountKey(account) != lastAccountKey) {
            loadWallets("账户已变化，请重新选择兑换钱包")
            return
        }
        val wallet = state.wallets.firstOrNull {
            it.endpointId == state.selectedEndpointId && it.ownerId == state.selectedOwnerId
        } ?: return
        val generation = walletGeneration
        state = state.copy(exchangeInProgress = true, exchangeMessage = "正在兑换并更新余额，请稍候…")
        IlifeApi.exchangeScoreWithToken(appToken, wallet.endpointId, score) { response, _ ->
            runOnUiThread {
                if (!canContinue(generation)) return@runOnUiThread
                if (handleWaterExpiry(response)) return@runOnUiThread
                if (response != null && response.has("code") && response.optInt("code", -1) != 0) {
                    refreshAfterExchange(appToken, "兑换未成功：${response.optString("msg", "请刷新后核对积分")}", generation)
                    return@runOnUiThread
                }
                val billId = try {
                    response?.let(ScoreExchangeParser::billId)
                } catch (_: IllegalArgumentException) {
                    null
                }
                if (billId == null) {
                    refreshAfterExchange(appToken, "兑换结果待确认，请先核对官方记录，勿重复兑换", generation)
                    return@runOnUiThread
                }
                IlifeApi.exchangeBillWithToken(appToken, billId) { billResponse, _ ->
                    runOnUiThread {
                        if (!canContinue(generation)) return@runOnUiThread
                        val completed = try {
                            billResponse?.let { ScoreExchangeParser.isCompleted(it, billId) } == true
                        } catch (_: IllegalArgumentException) {
                            false
                        }
                        refreshAfterExchange(appToken,
                            if (completed) "兑换已完成，¥${(score / 1000.0).money()} 已兑换至「${wallet.name}」"
                            else "兑换结果待确认，请先核对官方记录，勿重复兑换",
                            generation
                        )
                    }
                }
            }
        }
    }

    /** 兑换只更新余额和积分，不重载充值产品，也不改变页面加载布局。 */
    private fun refreshAfterExchange(appToken: String, message: String, generation: Int) {
        IlifeApi.walletOwnerWithToken(appToken) { walletResponse, _ ->
            IlifeApi.accountScoreWithToken(appToken) { scoreResponse, _ ->
                runOnUiThread {
                    if (!canContinue(generation)) return@runOnUiThread
                    val wallets = try {
                        walletResponse?.let(WalletResponseParser::parseWallets)
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                    val score = try {
                        scoreResponse?.let(ScoreExchangeParser::availableScore)
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                    val refreshError = if (wallets == null || score == null) "；部分数据未刷新，请下拉刷新" else ""
                    state = state.copy(
                        wallets = wallets ?: state.wallets,
                        availableScore = score,
                        scoreError = if (score == null) "可用积分加载失败，请下拉刷新" else null,
                        exchangeInProgress = false,
                        exchangeMessage = message + refreshError
                    )
                }
            }
        }
    }

    private fun startRecharge() {
        if (state.loading || state.exchangeInProgress || state.pendingRechargeOrderId != null) return
        val account = AccountStore.getCurrent(this) ?: return
        if (!LoginStatusStore.canUseWater(account)) { loadWallets(); return }
        val appToken = account.appToken.orEmpty()
        if (walletAccountKey(account) != lastAccountKey) {
            loadWallets("账号已变化，请重新选择充值钱包")
            return
        }
        val wallet = state.wallets.firstOrNull {
            it.endpointId == state.selectedEndpointId && it.ownerId == state.selectedOwnerId
        } ?: return
        val product = state.products.firstOrNull { it.id == state.selectedProductId } ?: return
        val generation = walletGeneration
        state = state.copy(loading = true, refreshing = false, statusMessage = "正在创建充值订单…", errorMessage = null)
        IlifeApi.createRechargeOrderWithToken(
            appToken,
            wallet.endpointId,
            wallet.ownerId,
            product.id
        ) { response, error ->
            runOnUiThread {
                if (!canContinue(generation)) return@runOnUiThread
                if (handleWaterExpiry(response)) return@runOnUiThread
                if (response == null) {
                    showError("创建充值订单失败：${error ?: "网络错误"}")
                    return@runOnUiThread
                }
                try {
                    val orderId = WalletResponseParser.parseOrderId(response)
                    resolvePayChannel(appToken, orderId, generation)
                } catch (e: IllegalArgumentException) {
                    showError(e.message ?: "创建充值订单失败")
                }
            }
        }
    }

    private fun resolvePayChannel(appToken: String, orderId: String, generation: Int) {
        state = state.copy(statusMessage = "正在获取支付方式…")
        IlifeApi.payChannelsWithToken(appToken, orderId) { response, error ->
            runOnUiThread {
                if (!canContinue(generation)) return@runOnUiThread
                if (handleWaterExpiry(response)) return@runOnUiThread
                val types = try {
                    requireNotNull(response) { error?.takeIf(String::isNotBlank) ?: "网络错误" }
                    WalletResponseParser.parsePaymentChannels(response)
                } catch (e: IllegalArgumentException) {
                    showError("获取支付方式失败：${e.message ?: "响应格式错误"}")
                    return@runOnUiThread
                }
                when {
                    types.isEmpty() -> showError("这笔订单当前没有可用支付方式")
                    PAY_ALIPAY in types -> requestAlipay(appToken, orderId, generation)
                    else -> showError(
                        "该商户当前不支持支付宝充值（可用渠道：" +
                            types.joinToString("、") { payTypeName(it) } + "）"
                    )
                }
            }
        }
    }

    private fun requestAlipay(appToken: String, orderId: String, generation: Int) {
        state = state.copy(statusMessage = "正在打开支付宝…")
        IlifeApi.prepayAlipayWithToken(appToken, orderId) { response, error ->
            runOnUiThread {
                if (!canContinue(generation)) return@runOnUiThread
                if (handleWaterExpiry(response)) return@runOnUiThread
                if (response == null) {
                    showError("发起支付宝支付失败：${error ?: "网络错误"}")
                    return@runOnUiThread
                }
                try {
                    val paymentString = WalletResponseParser.parsePaymentString(response)
                    val phone = AccountStore.getCurrent(this)?.phone.orEmpty()
                    if (!PendingRechargeOrders.save(this, phone, orderId)) {
                        val existing = PendingRechargeOrders.read(this, phone)?.takeIf { it != orderId }
                        state = state.copy(pendingRechargeOrderId = existing)
                        showError("无法保存本次充值订单，请刷新钱包后重试")
                        return@runOnUiThread
                    }
                    state = state.copy(pendingRechargeOrderId = orderId)
                    launchAlipay(appToken, orderId, paymentString, generation)
                } catch (e: IllegalArgumentException) {
                    showError(e.message ?: "发起支付宝支付失败")
                }
            }
        }
    }

    private fun launchAlipay(appToken: String, orderId: String, paymentString: String, generation: Int) {
        Thread {
            if (!canContinue()) return@Thread
            val result = try {
                AlipayResultParser.parse(PayTask(this).payV2(paymentString, true))
            } catch (e: Exception) {
                AlipayResult(AlipayResultKind.PROCESSING, "未能确认支付结果，请查询充值订单")
            }
            runOnUiThread {
                if (!canContinue(generation)) return@runOnUiThread
                val note = result.message.takeIf {
                    result.kind == AlipayResultKind.CANCELLED || result.kind == AlipayResultKind.FAILED
                }.orEmpty()
                checkRecharge(appToken, orderId, generation, note)
            }
        }.start()
    }

    private fun checkRecharge() {
        if (state.loading || state.exchangeInProgress) return
        val orderId = state.pendingRechargeOrderId ?: return
        val account = AccountStore.getCurrent(this) ?: return
        if (!LoginStatusStore.canUseWater(account)) { loadWallets(); return }
        if (walletAccountKey(account) != lastAccountKey) {
            loadWallets("账号已变化，请核对当前账号的充值记录")
            return
        }
        checkRecharge(account.appToken, orderId, walletGeneration)
    }

    /**
     * 查询充值订单结果。
     *
     * 关键修复：支付宝 SDK 回调成功只代表"用户付了款"，并不代表服务端已经记账。
     * 必须再调 `/trans/confirm?id=` 让服务端去支付宝查单并落账，否则账单会一直
     * 停在"未确认付款"。以前这里只查账单、不确认，用户看到的永远是
     * "充值订单尚未确认付款"。
     *
     * 顺序：confirm → 再读账单，用账单的最终 status 作为结论。
     */
    private fun checkRecharge(appToken: String, orderId: String, generation: Int, providerNote: String = "") {
        state = state.copy(loading = true, statusMessage = "正在确认充值结果…", errorMessage = null)
        IlifeApi.confirmPaymentWithToken(appToken, orderId) { confirmResponse, confirmError ->
            // confirm 失败不直接判死：仍去读账单，账单状态才是最终依据
            val confirmNote = confirmResponse?.optString("msg").orEmpty().ifBlank { confirmError.orEmpty() }
            val confirmMsg = listOf(providerNote, confirmNote).filter(String::isNotBlank).distinct().joinToString("；")
            readRechargeStatus(appToken, orderId, generation, confirmMsg)
        }
    }

    private fun readRechargeStatus(appToken: String, orderId: String, generation: Int, confirmNote: String) {
        IlifeApi.exchangeBillWithToken(appToken, orderId) { response, error ->
            runOnUiThread {
                if (!canContinue(generation)) return@runOnUiThread
                if (handleWaterExpiry(response)) return@runOnUiThread
                val status = try {
                    requireNotNull(response) { "查询充值订单失败：${error ?: "网络错误"}" }
                    WalletResponseParser.rechargeStatus(response, orderId)
                } catch (e: IllegalArgumentException) {
                    showError(e.message ?: "查询充值订单失败，请稍后重试")
                    return@runOnUiThread
                }
                if (status == 3 || status == 4 || status == 9) {
                    val phone = AccountStore.getCurrent(this)?.phone.orEmpty()
                    if (!PendingRechargeOrders.clear(this, phone, orderId)) {
                        showError("已核验支付结果，暂未清除待查询订单，请刷新后重试")
                        return@runOnUiThread
                    }
                }
                when (status) {
                    3 -> {
                        state = state.copy(pendingRechargeOrderId = null)
                        loadWallets("充值订单已付款")
                    }
                    4, 9 -> state = state.copy(
                        pendingRechargeOrderId = null, loading = false,
                        statusMessage = if (status == 4) "充值订单付款失败" else "充值订单已取消"
                    )
                    else -> state = state.copy(
                        loading = false,
                        statusMessage = buildString {
                            append("充值订单尚未确认付款，请稍后查询；如已付款，请勿重复充值")
                            if (confirmNote.isNotBlank()) append("（").append(confirmNote).append("）")
                        }
                    )
                }
            }
        }
    }

    private fun handleWaterExpiry(response: org.json.JSONObject?): Boolean {
        if (TokenValidity.from(response) != TokenValidity.EXPIRED) return false
        val account = AccountStore.getCurrent(this) ?: return false
        LoginStatusStore.record(account, true, TokenValidity.EXPIRED)
        loadWallets()
        return true
    }

    private fun showError(message: String) {
        state = state.copy(loading = false, refreshing = false, statusMessage = null, errorMessage = message)
    }

    private fun canContinue(): Boolean = !destroyed && !isFinishing

    private fun canContinue(generation: Int): Boolean {
        val account = AccountStore.getCurrent(this)
        return canContinue() && generation == walletGeneration &&
            lastAccountKey == walletAccountKey(account)
    }

    private fun render() {
        setContent {
            WaterTheme(mode = ThemeSettings.mode(this)) {
                WalletScreen(
                    state = state,
                    onBack = ::finish,
                    onOpenAccounts = { startActivity(Intent(this, AccountsActivity::class.java)) },
                    onOpenRecords = if (BuildConfig.ARCHIVE_UI) {
                        { startActivity(Intent(this, ScoreActivity::class.java)) }
                    } else null,
                    onRefresh = { loadWallets() },
                    onSelectWallet = ::selectWallet,
                    onSelectProduct = { product ->
                        state = state.copy(selectedProductId = product.id, statusMessage = null)
                    },
                    onRequestRecharge = {
                        state = state.copy(showRechargeConfirmation = true)
                    },
                    onDismissRecharge = {
                        state = state.copy(showRechargeConfirmation = false)
                    },
                    onRequestExchange = { score -> state = state.copy(exchangeScore = score) },
                    onDismissExchange = { state = state.copy(exchangeScore = null) },
                    onConfirmExchange = ::startExchange,
                    onConfirmRecharge = {
                        state = state.copy(showRechargeConfirmation = false)
                        startRecharge()
                    },
                    onCheckRecharge = ::checkRecharge
                )
            }
        }
    }
    companion object {
        /** 支付渠道类型。 */
        private const val PAY_WALLET = 91
        private const val PAY_ALIPAY = 21
        private const val PAY_UNIONPAY = 41
        private const val PAY_CARD = 93
        private const val PAY_ABC = 52

        private fun payTypeName(type: Int): String = when (type) {
            PAY_WALLET -> "钱包"
            PAY_ALIPAY -> "支付宝"
            PAY_UNIONPAY -> "云闪付"
            PAY_CARD -> "一卡通"
            PAY_ABC -> "农行"
            else -> "渠道 $type"
        }
    }
}

internal object PendingRechargeOrders {
    private fun preferences(context: Context) =
        context.getSharedPreferences("wallet_pending_recharges", Context.MODE_PRIVATE)

    fun read(context: Context, phone: String): String? =
        phone.takeIf(String::isNotBlank)?.let { preferences(context).getString(it, null) }

    @Synchronized
    fun save(context: Context, phone: String, orderId: String): Boolean {
        if (phone.isBlank() || orderId.isBlank()) return false
        val prefs = preferences(context)
        val existing = prefs.getString(phone, null)
        if (existing != null) return existing == orderId

        // Persist the order before handing control to another app.
        if (prefs.edit().putString(phone, orderId).commit()) return true
        prefs.edit().remove(phone).apply()
        return false
    }

    @Synchronized
    fun clear(context: Context, phone: String, orderId: String): Boolean {
        if (phone.isBlank()) return false
        val prefs = preferences(context)
        val existing = prefs.getString(phone, null) ?: return true
        if (existing != orderId) return false
        if (prefs.edit().remove(phone).commit()) return true
        prefs.edit().putString(phone, existing).apply()
        return false
    }
}

internal data class WalletUiState(
    val accountName: String = "",
    val missingAppToken: Boolean = false,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val wallets: List<RechargeWallet> = emptyList(),
    val selectedEndpointId: String? = null,
    val selectedOwnerId: String? = null,
    val products: List<RechargeProduct> = emptyList(),
    val selectedProductId: String? = null,
    val availableScore: Int? = null,
    val scoreLoading: Boolean = false,
    val scoreError: String? = null,
    val exchangeScore: Int? = null,
    val exchangeInProgress: Boolean = false,
    val exchangeMessage: String = "选择档位后可调整兑换份数",
    val showRechargeConfirmation: Boolean = false,
    val pendingRechargeOrderId: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

private fun walletAccountKey(account: Account?): String {
    val tokenHash = MessageDigest.getInstance("SHA-256")
        .digest(account?.appToken.orEmpty().toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    return "${account?.phone.orEmpty()}\u0000$tokenHash"
}

private fun Account.displayName(): String = name?.takeIf { it.isNotBlank() }
    ?: phone?.takeIf { it.isNotBlank() }
    ?: "当前账户"

@Composable
internal fun WalletScreen(
    state: WalletUiState,
    onBack: () -> Unit,
    onOpenAccounts: () -> Unit,
    onRefresh: () -> Unit,
    onSelectWallet: (RechargeWallet) -> Unit,
    onSelectProduct: (RechargeProduct) -> Unit,
    onRequestRecharge: () -> Unit,
    onDismissRecharge: () -> Unit,
    onConfirmRecharge: () -> Unit,
    onRequestExchange: (Int) -> Unit,
    onDismissExchange: () -> Unit,
    onConfirmExchange: (Int) -> Unit,
    onCheckRecharge: () -> Unit = {},
    onOpenRecords: (() -> Unit)? = null
) {
    var showingExchange by rememberSaveable { mutableStateOf(false) }
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val headerHeight = with(LocalDensity.current) { headerHeightPx.toDp() }
    val indicatorTopOffset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 12.dp + headerHeight
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        WaterPullRefresh(
            isRefreshing = state.refreshing,
            onRefresh = { if (!state.loading && !state.exchangeInProgress) onRefresh() },
            modifier = Modifier.fillMaxSize(),
            indicatorTopOffset = indicatorTopOffset
        ) { pullOffset ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    StarNativeHeader(
                        title = if (onOpenRecords != null) "钱包与账单" else if (showingExchange) "积分兑换" else "钱包充值",
                        onBack = onBack,
                        modifier = Modifier.onSizeChanged { headerHeightPx = it.height },
                        detail = state.accountName
                    )
                }

                if (onOpenRecords != null) {
                    item {
                        TextButton(onClick = onOpenRecords) { Text("账单与积分明细") }
                    }
                }

                if (state.loading && !state.refreshing) {
                    item {
                        PullRefreshOffsetContent(pullOffset) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }

                state.errorMessage?.let { message ->
                    item {
                        PullRefreshOffsetContent(pullOffset) {
                            MessageCard(message, error = true)
                        }
                    }
                }
                state.statusMessage?.let { message ->
                    item {
                        PullRefreshOffsetContent(pullOffset) {
                            MessageCard(message, error = false)
                        }
                    }
                }

                if (state.pendingRechargeOrderId != null) {
                    item {
                        PullRefreshOffsetContent(pullOffset) {
                            OutlinedButton(
                                onClick = onCheckRecharge,
                                enabled = !state.loading && !state.exchangeInProgress && !state.missingAppToken,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("查询本次充值结果") }
                        }
                    }
                }

                if (state.missingAppToken) {
                    item {
                        PullRefreshOffsetContent(pullOffset) {
                            Card(
                                shape = WaterShapeTokens.card,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text("需要用水登录", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                    if (onOpenRecords == null) {
                                        Text(
                                            "钱包与充值使用用水登录信息，请先在账户管理中为当前账号完成用水登录。",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Button(onClick = onOpenAccounts) { Text("前往账户管理") }
                                }
                            }
                        }
                    }
                } else {
                    item {
                        PullRefreshOffsetContent(pullOffset) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                FilterChip(
                                    selected = !showingExchange,
                                    onClick = { showingExchange = false },
                                    label = { Text("充值") },
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = showingExchange,
                                    onClick = { showingExchange = true },
                                    label = { Text("积分兑换") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    item {
                        PullRefreshOffsetContent(pullOffset) {
                            Text("选择钱包", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (!state.loading && state.wallets.isEmpty()) {
                        item {
                            PullRefreshOffsetContent(pullOffset) {
                                Text("暂无可充值钱包", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    items(state.wallets) { wallet ->
                        PullRefreshOffsetContent(pullOffset) {
                            WalletCard(
                                wallet = wallet,
                                selected = wallet.endpointId == state.selectedEndpointId &&
                                    wallet.ownerId == state.selectedOwnerId,
                                enabled = !state.loading && !state.exchangeInProgress,
                                onClick = { onSelectWallet(wallet) }
                            )
                        }
                    }

                    if (showingExchange && state.selectedEndpointId != null) {
                        item {
                            PullRefreshOffsetContent(pullOffset) {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = WaterShapeTokens.card,
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text("积分兑换", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            if (state.scoreLoading) "正在查询可用积分…"
                                            else state.availableScore?.let { "可用积分：$it" }
                                                ?: state.scoreError.orEmpty(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        state.wallets.firstOrNull {
                                            it.endpointId == state.selectedEndpointId && it.ownerId == state.selectedOwnerId
                                        }?.let { Text("兑换到：${it.name}") }
                                        ScoreExchangeParser.amounts.forEach { score ->
                                            OutlinedButton(
                                                onClick = { onRequestExchange(score) },
                                                enabled = !state.loading && !state.exchangeInProgress && !state.scoreLoading &&
                                                    (state.availableScore ?: 0) >= score,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text("$score 积分兑 ¥${(score / 1000.0).money()} / 份")
                                            }
                                        }
                                        Text(
                                            state.exchangeMessage,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!showingExchange) {
                        if (state.selectedEndpointId != null) {
                            item {
                                PullRefreshOffsetContent(pullOffset) {
                                    Text("选择充值金额", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (!state.loading && state.products.isEmpty()) {
                                item {
                                    PullRefreshOffsetContent(pullOffset) {
                                        Text("该钱包暂无充值产品", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            items(state.products) { product ->
                                PullRefreshOffsetContent(pullOffset) {
                                    ProductCard(
                                        product = product,
                                        selected = product.id == state.selectedProductId,
                                        enabled = !state.loading && !state.exchangeInProgress,
                                        onClick = { onSelectProduct(product) }
                                    )
                                }
                            }
                        }

                        val selectedProduct = state.products.firstOrNull { it.id == state.selectedProductId }
                        item {
                            PullRefreshOffsetContent(pullOffset) {
                                Button(
                                    onClick = onRequestRecharge,
                                    enabled = !state.loading && !state.exchangeInProgress && selectedProduct != null && state.pendingRechargeOrderId == null,
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(vertical = 16.dp)
                                ) {
                                    if (state.loading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Text(
                                            selectedProduct?.let { "充值  ¥${it.price.money()}" }
                                                ?: "请选择充值金额"
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    state.exchangeScore?.let { unitScore ->
        val wallet = state.wallets.firstOrNull {
            it.endpointId == state.selectedEndpointId && it.ownerId == state.selectedOwnerId
        }
        if (wallet != null) {
            var quantityText by rememberSaveable(unitScore) { mutableStateOf("1") }
            val quantity = quantityText.toIntOrNull()
            val available = state.availableScore ?: 0
            val maxQuantity = available / unitScore
            val total = quantity?.let { ScoreExchangeParser.totalScore(unitScore, it, available) }
            AlertDialog(
                onDismissRequest = onDismissExchange,
                title = { Text("确认积分兑换") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("兑换到：${wallet.name}")
                        Text("每份 $unitScore 积分 = ¥${(unitScore / 1000.0).money()}")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { quantityText = ((quantity ?: 1) - 1).toString() },
                                enabled = quantity != null && quantity > 1
                            ) { Text("−") }
                            OutlinedTextField(
                                value = quantityText,
                                onValueChange = { quantityText = it },
                                modifier = Modifier.weight(1f),
                                label = { Text("份数") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                isError = total == null
                            )
                            TextButton(
                                onClick = { quantityText = ((quantity ?: 0) + 1).toString() },
                                enabled = quantity != null && quantity < maxQuantity
                            ) { Text("＋") }
                        }
                        Text("可用积分：$available，最多 $maxQuantity 份")
                        Text(
                            total?.let { "合计消耗 $it 积分，兑换 ¥${(it / 1000.0).money()}" }
                                ?: "请输入 1～$maxQuantity 之间的整数份数",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { quantity?.let(onConfirmExchange) },
                        enabled = total != null && !state.loading && !state.exchangeInProgress
                    ) { Text("确认兑换") }
                },
                dismissButton = { TextButton(onClick = onDismissExchange) { Text("取消") } }
            )
        }
    }

    if (state.showRechargeConfirmation) {
        val wallet = state.wallets.firstOrNull {
            it.endpointId == state.selectedEndpointId && it.ownerId == state.selectedOwnerId
        }
        val product = state.products.firstOrNull { it.id == state.selectedProductId }
        if (wallet != null && product != null) {
            AlertDialog(
                onDismissRequest = onDismissRecharge,
                title = { Text("确认充值") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("钱包：${wallet.name}")
                        Text("充值金额：¥${product.price.money()}", fontWeight = FontWeight.SemiBold)
                        if (onOpenRecords == null) {
                            Text("确认后将前往支付宝完成付款。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = onConfirmRecharge, enabled = !state.loading && !state.exchangeInProgress && state.pendingRechargeOrderId == null) { Text(if (onOpenRecords == null) "确认并前往支付宝" else "前往支付宝") }
                },
                dismissButton = {
                    TextButton(onClick = onDismissRecharge) { Text("取消") }
                }
            )
        }
    }
}

@Composable
private fun WalletCard(
    wallet: RechargeWallet,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().semantics {
            this.selected = selected
            role = Role.RadioButton
        },
        shape = WaterShapeTokens.card,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = null)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(wallet.name, fontWeight = FontWeight.SemiBold)
                Text("余额 ¥${wallet.balance.money()}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RadioButton(selected = selected, onClick = null, enabled = enabled)
        }
    }
}

@Composable
private fun ProductCard(
    product: RechargeProduct,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().semantics {
            this.selected = selected
            role = Role.RadioButton
        },
        shape = WaterShapeTokens.card,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = selected, onClick = null, enabled = enabled)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(product.displayName, fontWeight = FontWeight.SemiBold)
                product.displayDescription?.let { description ->
                    Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("¥${product.price.money()}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (product.hasDiscount) {
                    Text(
                        "¥${product.originalPrice!!.money()}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textDecoration = TextDecoration.LineThrough
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageCard(message: String, error: Boolean) {
    Surface(
        shape = WaterShapeTokens.compact,
        color = if (error) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.tertiaryContainer
        }
    ) {
        Text(message, modifier = Modifier.padding(14.dp))
    }
}

/** 金额格式化：把分转换为「12.34」这样的两位小数字符串。 */
private fun Double.money(): String = String.format(java.util.Locale.CHINA, "%.2f", this)
