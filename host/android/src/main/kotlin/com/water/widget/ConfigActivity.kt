package com.water.widget

import android.Manifest
import android.appwidget.AppWidgetManager
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import com.water.widget.ble.DoorFailure
import com.water.widget.flutter.StarFieldBridge
import io.flutter.embedding.android.FlutterEngineConfigurator
import io.flutter.embedding.android.FlutterFragment
import io.flutter.embedding.engine.FlutterEngine
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.ComposeView
import androidx.compose.runtime.remember
import com.water.widget.ui.AutoTaskSettings
import com.water.widget.ui.TaskRiskDialog
import com.water.widget.ui.showStarNotice
import com.water.widget.ui.WaterUsageSettingsDialog
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.water.widget.ui.DashboardScreen
import com.water.widget.ui.DashboardSection
import com.water.widget.ui.DashboardViewModel
import com.water.widget.ble.DormDoorViewModel
import com.water.widget.ui.WaterTheme
import com.water.widget.ui.WaterShapeTokens
import com.water.widget.ui.UsageHistoryStore
import com.water.widget.ui.WaterBillUiStateFactory
import kotlinx.coroutines.launch
import com.water.widget.wplug.WplugOfficial

class ConfigActivity : FragmentActivity(), FlutterEngineConfigurator {
    companion object {
        const val EXTRA_OPEN_WATER_RECOVERY = "com.water.widget.EXTRA_OPEN_WATER_RECOVERY"
        internal const val EXTRA_DEVICE_SAVED = "com.water.widget.EXTRA_DEVICE_SAVED"

        /** 首页门锁开关自身的轻量偏好，与饮水账号、门锁绑定完全隔离。 */
        private const val BLE_PREFS = "dorm_door_prompt"
        private const val KEY_BLE_PERMISSION_ASKED = "ble_permission_asked"
        private const val KEY_BLE_REQUEST_IN_FLIGHT = "ble_request_in_flight"
    }

    private val viewModel: DashboardViewModel by viewModels()
    private val archiveSection: DashboardSection?
        get() = intent.getStringExtra("archive.section")?.let { value ->
            val route = DashboardSection.entries.firstOrNull { it.name == value } ?: return@let null
            val plugin = if (route in setOf(DashboardSection.DOOR, DashboardSection.BATTERY, DashboardSection.HISTORY))
                WplugOfficial.DOOR else WplugOfficial.WATER
            route.takeIf { WplugOfficial.enabled(this, plugin) }
        }

    /** 宿舍特供版：首页门锁开关。内置绑定，不依赖任何账号登录。 */
    private val dormDoorViewModel: DormDoorViewModel by viewModels {
        DormDoorViewModel.factory(application)
    }
    private var bleRequestInFlight = false
    private val blePermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        bleRequestInFlight = false
        dormDoorViewModel.refresh()
        if (missingDoorPermissions().isNotEmpty()) toast("未授予「附近的设备」权限")
    }
    private val enableBluetooth = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { dormDoorViewModel.refresh() }
    private val ui = Handler(Looper.getMainLooper())
    private var scoreGeneration = 0
    private var historyGeneration = 0
    private var hasLoadedHistory = false
    private var deviceSyncGeneration = 0
    private var destroyed = false
    private var starBridge: StarFieldBridge? = null
    private var starRecovery = false
    private var starSetting: String? = null
    private var recentBills = emptyList<Map<String, String>>()
    private var recentBillsMessage: String? = null
    private var recentBillOwner: String? = null
    private val starFragment get() =
        supportFragmentManager.findFragmentByTag("star-field") as? FlutterFragment
    private var notificationRequestInFlight = false
    private val requestNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationRequestInFlight = false
        if (!granted) {
            toast("未开启通知权限，功能仍会运行，但通知栏不会显示进度")
        }
    }
    private val addDevice = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            viewModel.reloadAccounts()
            updateWidgets()
            toast("设备已保存")
        }
    }

    private val login = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) result.data?.getStringExtra(LoginActivity.EXTRA_NOTICE)?.let(::toast)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bleRequestInFlight = savedInstanceState?.getBoolean(KEY_BLE_REQUEST_IN_FLIGHT) == true
        val section = archiveSection
        UI.applySystemBarAppearance(this, ThemeSettings.isDark(this))
        AppNotifications.ensureChannels(this)
        if (section == null) {
            setContentView(FrameLayout(this).apply { id = R.id.star_field_container })
            if (starFragment == null) {
                val fragment = FlutterFragment.withNewEngine()
                    .shouldAutomaticallyHandleOnBackPressed(true)
                    .shouldDelayFirstAndroidViewDraw(true)
                    .build<FlutterFragment>()
                supportFragmentManager.beginTransaction()
                    .add(R.id.star_field_container, fragment, "star-field").commit()
            }
            savedInstanceState?.getString("star.setting")?.let(::showStarSetting)
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    launch { viewModel.uiState.collect { starBridge?.updateSnapshot() } }
                    launch { dormDoorViewModel.state.collect { starBridge?.updateSnapshot() } }
                }
            }
        } else {
            setContent {
                WaterTheme(mode = ThemeSettings.mode(this)) {
                    val state by viewModel.uiState.collectAsStateWithLifecycle()
                    val dormDoorState by dormDoorViewModel.state.collectAsStateWithLifecycle()
                    DashboardScreen(
                        archiveSection = section,
                        onArchiveBack = ::finish,
                        state = state,
                        onStopDevice = viewModel::stopDevice,
                        onLogin = ::openWaterLogin,
                        onAccounts = { startActivity(Intent(this, AccountsActivity::class.java)) },
                        themeMode = ThemeSettings.mode(this),
                        onThemeModeChange = { mode ->
                            ThemeSettings.setMode(this, mode)
                            UI.applySystemBarAppearance(this, ThemeSettings.isDark(this))
                            recreate()
                        },
                        onRunTasks = { runWithNotificationPermission(::runTasksInHome) },
                        onScores = { startActivity(Intent(this, ScoreActivity::class.java)) },
                        onWallet = { startActivity(Intent(this, WalletActivity::class.java)) },
                        // 「宿舍门禁」是唯一入口：手机号 + 短信验证码 → 自动获取门锁。
                        onOfficialLogin = {
                            startActivity(com.water.widget.campus.OfficialLoginActivity.intent(this))
                        },
                        doorBindingSubtitle = dormDoorState.bindingSummary,
                        dormDoor = dormDoorState,
                        onDormDoorUnlock = {
                            if (missingDoorPermissions().isEmpty()) dormDoorViewModel.requestUnlock()
                            else requestDoorPermissions()
                        },
                        onDormDoorPermission = { requestDoorPermissions() },
                        onDormDoorEnableBluetooth = ::requestEnableBluetooth,
                        onDormDoorManage = {
                            startActivity(com.water.widget.campus.OfficialLoginActivity.intent(this))
                        },
                        onSelectAccount = { phone -> switchAccount(phone) },
                        onFetchDevices = { fetchDevices(showFeedback = true, showProgress = true) },
                        onRefreshHome = ::refreshHome,
                        onAddDevice = { openAddDevice() },
                        onEditDevice = { deviceId, alias, note -> editDevice(deviceId, alias, note) },
                        onRemoveDevice = { deviceId -> removeDevice(deviceId) },
                        onSelectDevice = { deviceId -> selectControlCenterDevice(deviceId) },
                        onOpenDeviceDetail = { deviceId ->
                            startActivity(DeviceDetailActivity.intent(this, deviceId))
                        },
                        onTogglePin = { deviceId -> toggleDevicePin(deviceId) },
                        onStartDevice = { deviceId ->
                            runWithNotificationPermission { startDevice(deviceId) }
                        }
                    )
                }
            }
        }
        observeTaskCompletion()
        observeWaterSettlement()
        consumeRecoveryIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEY_BLE_REQUEST_IN_FLIGHT, bleRequestInFlight)
        outState.putString("star.setting", starSetting)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        starFragment?.onNewIntent(intent)
        consumeRecoveryIntent(intent)
    }

    private fun consumeRecoveryIntent(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_DEVICE_SAVED, false)) {
            intent.removeExtra(EXTRA_DEVICE_SAVED)
            toast("设备已保存")
        }
        val openedForRecovery = intent.getBooleanExtra(EXTRA_OPEN_WATER_RECOVERY, false)
        if (openedForRecovery) {
            intent.removeExtra(EXTRA_OPEN_WATER_RECOVERY)
            if (starFragment != null || archiveSection == null && intent.action != Intent.ACTION_VIEW) {
                starRecovery = true
                starBridge?.recoverWater()
            }
            ui.post { toast("控制中心出水失败，请检查用水登录信息、设备与签约状态") }
        }
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        TaskForegroundService.clearIdleProgressNotification(this)
        if (WplugOfficial.enabled(this, WplugOfficial.DOOR)) dormDoorViewModel.refresh()
        if (archiveSection == DashboardSection.DOOR) requestDoorPermissions(automatic = true)
        val accountChanged = viewModel.reloadAccounts()
        if (accountChanged) {
            recentBills = emptyList()
            recentBillsMessage = null
        }
        if (WplugOfficial.enabled(this, WplugOfficial.WATER)) {
            if (accountChanged || !hasLoadedHistory) refreshRecentWaterBills()
            refreshCurrentScore()
            fetchDevices(showFeedback = false)
        }
        starBridge?.updateSnapshot()
        updateWidgets()
    }

    override fun onDestroy() {
        destroyed = true
        scoreGeneration++
        historyGeneration++
        invalidateDeviceSync()
        starBridge?.close()
        starBridge = null
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        starBridge = StarFieldBridge(this, flutterEngine)
    }

    override fun cleanUpFlutterEngine(flutterEngine: FlutterEngine) {
        starBridge?.close()
        starBridge = null
    }

    override fun onPostResume() {
        super.onPostResume()
        starFragment?.onPostResume()
    }

    @Deprecated("Forward legacy picker results to Flutter")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        starFragment?.onActivityResult(requestCode, resultCode, data)
        starBridge?.onActivityResult(requestCode, resultCode, data)
    }

    @Deprecated("Forward Android permissions to Flutter")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        starFragment?.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        starFragment?.onUserLeaveHint()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        starFragment?.onTrimMemory(level)
    }

    internal fun takeStarRecovery(): Boolean = starRecovery.also { starRecovery = false }

    internal fun starSnapshot(): Map<String, Any?> {
        val state = viewModel.uiState.value
        val summary = state.summary
        val door = dormDoorViewModel.state.value
        val session = WaterControlState.state.value
        val account = AccountStore.getCurrent(this)
        return mapOf(
            "accountTitle" to summary.accountTitle, "accountSubtitle" to summary.accountSubtitle,
            "hasAccount" to summary.hasAccount,
            "hasAppToken" to LoginStatusStore.canUseWater(account),
            "waterLoginExpired" to (account != null && account.hasAppToken() &&
                LoginStatusStore.status(account, true) == TokenValidity.EXPIRED),
            "accounts" to state.accounts.map { mapOf(
                "id" to it.phone, "title" to it.title, "subtitle" to it.subtitle,
                "detail" to it.tokenSummary, "selected" to it.isCurrent
            ) },
            "devices" to summary.devices.map { mapOf(
                "id" to it.id, "name" to it.name, "note" to it.note,
                "selected" to it.isControlCenterDevice
            ) },
            "deviceSyncing" to state.deviceSyncing, "refreshing" to state.homeRefreshing,
            "session" to session?.let { mapOf(
                "starting" to it.starting, "startedAt" to it.startedAtMillis,
                "device" to (summary.devices.firstOrNull { device -> device.id == it.deviceId }?.name ?: "正在使用的设备")
            ) },
            "stopping" to (state.stoppingDeviceId != null), "stopMessage" to state.deviceStopMessage,
            "todayWater" to summary.usage.todayWaterText.takeIf { summary.usage.showWaterEstimate },
            "walletBalance" to state.walletBalance, "walletMessage" to state.walletMessage,
            "bills" to recentBills.takeIf { account?.phone == recentBillOwner }.orEmpty(),
            "billsMessage" to recentBillsMessage.takeIf { account?.phone == recentBillOwner },
            "pendingRecharge" to (PendingRechargeOrders.read(this, account?.phone.orEmpty()) != null),
            "points" to state.points,
            "tasks" to mapOf("running" to state.tasks.running, "canRun" to state.tasks.canRun,
                "summary" to state.tasks.summary, "logs" to state.tasks.logs.takeLast(12)),
            "door" to mapOf(
                "bound" to door.hasBinding, "label" to door.label, "battery" to door.batteryText,
                "needsPermission" to door.needsPermission, "needsBluetooth" to door.needsBluetooth,
                "action" to door.action.name, "message" to door.message,
                "receipts" to door.stats.attempts.asReversed().map {
                    mapOf("status" to when {
                        it.opened -> "已确认"
                        it.failure == DoorFailure.UNCONFIRMED -> "未确认"
                        else -> "失败"
                    }, "elapsedMillis" to it.elapsedMillis)
                }
            )
        )
    }

    private fun showStarSetting(setting: String) {
        val owner = if (setting == "doorConfirm") WplugOfficial.DOOR else WplugOfficial.WATER
        if (starSetting != null || !WplugOfficial.enabled(this, owner)) return
        val content = findViewById<FrameLayout>(android.R.id.content)
        val overlay = ComposeView(this).apply { id = R.id.star_settings_dialog }
        starSetting = setting
        val close = {
            starSetting = null
            content.removeView(overlay)
        }
        content.addView(overlay, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        overlay.setContent {
            WaterTheme(mode = ThemeSettings.mode(this)) {
                when (setting) {
                    "doorConfirm" -> AlertDialog(
                        onDismissRequest = close,
                        title = { Text("确认打开宿舍门锁") },
                        text = { Text("将操作当前绑定的设备。") },
                        dismissButton = { TextButton(onClick = close) { Text("取消") } },
                        confirmButton = {
                            Button(onClick = {
                                close()
                                if (WplugOfficial.enabled(this, WplugOfficial.DOOR)) dormDoorViewModel.requestUnlock()
                            }) { Text("确认开门") }
                        },
                        shape = WaterShapeTokens.prominent
                    )
                    "autoTasks" -> AutoTaskSettings(onDismiss = close)
                    "taskRisk" -> TaskRiskDialog(onDismiss = close, onConfirm = {
                        TaskRiskConsent.confirm(this)
                        close()
                        runWithNotificationPermission(::runTasksInHome)
                    })
                    "waterEstimate" -> {
                        val estimate = remember { WaterUsageSettings.read(this) }
                        WaterUsageSettingsDialog(estimate, onSave = {
                            WaterUsageSettings.save(this, it)
                            close()
                        }, onDismiss = close)
                    }
                }
            }
        }
    }

    private fun openWaterLogin() {
        val account = AccountStore.getCurrent(this)
        login.launch(if (account != null && LoginStatusStore.status(account, true) == TokenValidity.EXPIRED)
            LoginActivity.reloginIntent(this, account.phone, true)
            else Intent(this, LoginActivity::class.java))
    }

    internal fun starAction(action: String?, id: String?) {
        when (action) {
            "refresh" -> refreshHome()
            "login" -> openWaterLogin()
            "accounts" -> startActivity(Intent(this, AccountsActivity::class.java))
            "selectAccount" -> switchAccount(requireNotNull(id))
            "addDevice" -> openAddDevice()
            "deviceDetail" -> startActivity(DeviceDetailActivity.intent(this, requireNotNull(id)))
            "selectDevice" -> selectControlCenterDevice(requireNotNull(id))
            "startWater" -> {
                val device = viewModel.uiState.value.summary.devices.firstOrNull { it.isControlCenterDevice }
                if (LoginStatusStore.canUseWater(AccountStore.getCurrent(this))) {
                    runWithNotificationPermission { startDevice(device?.id.orEmpty()) }
                } else openWaterLogin()
            }
            "stopWater" -> WaterControlState.state.value?.let { viewModel.stopDevice(it.deviceId) }
            "wallet" -> if (LoginStatusStore.canUseWater(AccountStore.getCurrent(this))) {
                startActivity(Intent(this, WalletActivity::class.java))
            } else openWaterLogin()
            "records" -> startActivity(Intent(this, ScoreActivity::class.java))
            "waterEstimate", "autoTasks" -> showStarSetting(action)
            "tasks" -> {
                if (TaskRiskConsent.isConfirmed(this)) runWithNotificationPermission(::runTasksInHome)
                else showStarSetting("taskRisk")
            }
            "doorBinding" -> startActivity(com.water.widget.campus.OfficialLoginActivity.intent(this))
            "doorPermission" -> requestDoorPermissions()
            "doorBluetooth" -> requestEnableBluetooth()
            "doorOpen" -> {
                if (missingDoorPermissions().isNotEmpty()) requestDoorPermissions()
                else showStarSetting("doorConfirm")
            }
            else -> error("当前版本没有此入口")
        }
    }

    /** 页面只发送启动请求，真正的任务生命周期由 TaskForegroundService 持有。 */
    private fun runTasksInHome(): Boolean =
        when (TaskForegroundService.start(this)) {
            TaskForegroundService.StartResult.STARTED -> true
            TaskForegroundService.StartResult.ALREADY_RUNNING -> {
                toast("积分任务正在运行，请勿重复启动")
                true
            }
            TaskForegroundService.StartResult.RISK_NOT_CONFIRMED -> {
                if (starFragment != null) showStarSetting("taskRisk")
                else toast("请先进入积分任务页，阅读风险提示并确认")
                false
            }
            TaskForegroundService.StartResult.NO_ACCOUNTS -> {
                toast("没有可运行账号，请先完成用水登录或积分登录")
                false
            }
            TaskForegroundService.StartResult.FAILED -> {
                toast("积分任务启动失败，请保持应用在前台后重试")
                false
            }
        }

    /**
     * 先启动用户请求，再申请通知权限；即使权限弹窗期间页面重建，任务也不会丢失。
     */
    private fun runWithNotificationPermission(action: () -> Boolean) {
        if (!action()) return
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED &&
            !notificationRequestInFlight
        ) {
            notificationRequestInFlight = true
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun missingDoorPermissions(): List<String> =
        listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }

    /** 首次进入门禁操作页发起申请，后续由用户按需重试。 */
    private fun requestDoorPermissions(automatic: Boolean = false) {
        if (bleRequestInFlight) return
        val missing = missingDoorPermissions()
        if (missing.isEmpty()) return

        val prefs = getSharedPreferences(BLE_PREFS, MODE_PRIVATE)
        val alreadyAsked = prefs.getBoolean(KEY_BLE_PERMISSION_ASKED, false)
        if (automatic && alreadyAsked) return
        if (alreadyAsked && missing.none(::shouldShowRequestPermissionRationale)) {
            val appSettings = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            )
            if (runCatching { startActivity(appSettings) }.isFailure) {
                toast("请在系统设置中为本应用允许「附近的设备」")
            }
            return
        }
        bleRequestInFlight = true
        if (runCatching { blePermissions.launch(missing.toTypedArray()) }.isSuccess) {
            prefs.edit().putBoolean(KEY_BLE_PERMISSION_ASKED, true).apply()
        } else {
            bleRequestInFlight = false
            toast("无法打开系统权限弹窗，请重试")
        }
    }

    /**
     * 拉起系统蓝牙开关。
     *
     * 应用无法自己打开蓝牙（Android 13 起必须由用户确认），所以只发系统请求。
     * 未授予 `BLUETOOTH_CONNECT` 时先要权限，否则这次请求会被系统直接丢弃。
     */
    private fun requestEnableBluetooth() {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestDoorPermissions()
            return
        }
        val launched = runCatching {
            enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        }.isSuccess
        if (!launched) toast("无法打开系统蓝牙开关，请手动打开蓝牙后重试")
    }

    private fun observeTaskCompletion() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                var wasRunning = TaskRunRepository.state.value.running
                var gained = TaskRunRepository.state.value.totalGained
                TaskRunRepository.state.collect { state ->
                    val finished = wasRunning && !state.running &&
                        (state.result == TaskRunResult.COMPLETED || state.result == TaskRunResult.PARTIAL)
                    if (state.totalGained > gained || finished) {
                        refreshCurrentScore()
                    }
                    wasRunning = state.running
                    gained = state.totalGained
                }
            }
        }
    }

    private fun switchAccount(phone: String) {
        val account = viewModel.selectAccount(phone)
        if (account == null) {
            toast("账号不存在")
            return
        }
        recentBills = emptyList()
        recentBillsMessage = null
        toast("已切换到 $account")
        refreshRecentWaterBills()
        refreshCurrentScore()
        updateWidgets()
    }

    private fun refreshHome() {
        var pendingRequests = 2
        val onRequestComplete = {
            pendingRequests--
            if (pendingRequests == 0) viewModel.setHomeRefreshing(false)
        }

        viewModel.setHomeRefreshing(true)
        refreshRecentWaterBills()
        refreshCurrentScore(onRequestComplete)
        fetchDevices(showFeedback = false, showProgress = true, onComplete = onRequestComplete)
    }

    private fun refreshCurrentScore(onComplete: () -> Unit = {}) {
        val generation = ++scoreGeneration
        val account = AccountStore.getCurrent(this)
        val token = account?.token?.takeIf { it.isNotBlank() } ?: account?.appToken?.takeIf { it.isNotBlank() }
        if (account == null || token.isNullOrBlank()) {
            viewModel.setCurrentScoreData(null, null, null)
            onComplete()
            return
        }
        val (onMission, onLogs, onWallet) = scoreRefreshCallbacks(generation, account, onComplete)
        IlifeApi.missionLstWithToken(token, !account.hasToken(), onMission)
        IlifeApi.scoreLstWithToken(token, !account.hasToken(), onLogs)
        if (LoginStatusStore.canUseWater(account)) {
            IlifeApi.walletOwnerWithToken(account.appToken, onWallet)
        } else onWallet.onResult(null, null)
    }

    private fun scoreRefreshCallbacks(
        generation: Int,
        account: Account,
        onComplete: () -> Unit
    ): Triple<IlifeApi.JsonCallback, IlifeApi.JsonCallback, IlifeApi.JsonCallback> {
        var pending = 3
        val shownLoginMessages = mutableSetOf<String>()
        fun callback(useApp: Boolean, checkLogin: Boolean, store: (org.json.JSONObject?) -> Unit) = IlifeApi.JsonCallback { json, _ ->
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                val current = AccountStore.getCurrent(this)
                if (generation == scoreGeneration && current?.phone == account.phone &&
                    current.token == account.token && current.appToken == account.appToken) {
                    if (checkLogin) LoginStatusStore.record(current, useApp, TokenValidity.from(json))
                    store(json)
                    TokenValidity.expiredMessage(json, useApp)?.let {
                        if (shownLoginMessages.add(it)) toast(it)
                    }
                }
                pending--
                if (pending == 0) onComplete()
            }
        }
        return Triple(
            callback(!account.hasToken(), checkLogin = true) { json ->
                val score = json?.takeIf { it.optInt("code", -1) == 0 }?.optJSONObject("data")
                    ?.optJSONObject("accScoreRsp")?.optInt("validScore")
                viewModel.setCurrentScoreData(score = score)
            },
            callback(!account.hasToken(), checkLogin = false) { json -> viewModel.setCurrentScoreData(logs = json) },
            callback(useApp = true, checkLogin = account.hasAppToken()) { json ->
                val balance = try {
                    json?.let { WalletResponseParser.dashboardBalance(it, account.eid) }
                } catch (_: IllegalArgumentException) {
                    null
                }
                viewModel.setCurrentWalletData(balance,
                    if (balance == null) "钱包刷新失败，请下拉重试" else null)
            }
        )
    }

    private fun observeWaterSettlement() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                UsageHistoryStore.waterSettled.collect { accountKey ->
                    val account = AccountStore.getCurrent(this@ConfigActivity)
                    val currentKey = account?.phone?.takeIf(String::isNotBlank) ?: account?.uid
                    if (accountKey == currentKey) refreshCurrentScore()
                }
            }
        }
    }

    private fun refreshRecentWaterBills() {
        hasLoadedHistory = true
        val generation = ++historyGeneration
        val account = AccountStore.getCurrent(this)
        val token = account?.appToken?.takeIf(String::isNotBlank)
        val accountKey = account?.phone?.takeIf(String::isNotBlank) ?: account?.uid
        if (token == null || accountKey.isNullOrBlank()) {
            recentBills = emptyList()
            recentBillsMessage = null
            viewModel.setHistorySyncNote("仅统计已获取的记录")
            return
        }
        fun isCurrent(): Boolean {
            val current = AccountStore.getCurrent(this)
            return !destroyed && generation == historyGeneration && current != null &&
                current.phone == account.phone && current.appToken == token
        }
        recentBillOwner = account.phone
        fun failed() {
            recentBillsMessage = "部分账单暂不可用，请刷新重试"
            viewModel.setHistorySyncNote("部分记录未同步，下拉可重试")
        }
        // 列表仅提供最近 20 笔订单；逐笔读详情才能包含积分抵扣，不阻塞余额展示。
        fun loadDetails(ids: List<String>, index: Int) {
            if (!isCurrent()) return
            if (index == ids.size) {
                viewModel.setHistorySyncNote("近期账单已同步")
                return
            }
            val id = ids[index]
            IlifeApi.exchangeBillWithToken(token, id) { json, err ->
                runOnUiThread {
                    if (!isCurrent()) return@runOnUiThread
                    if (err != null) {
                        failed()
                        return@runOnUiThread
                    }
                    val consumption = try {
                        val payment = WaterBillUiStateFactory.payment(json, id)
                        recentBills = recentBills.map { row ->
                            if (row["id"] == id) row + ("amount" to payment.totalText) else row
                        }
                        starBridge?.updateSnapshot()
                        WaterBillUiStateFactory.consumption(json, id)
                    } catch (_: IllegalArgumentException) {
                        failed()
                        return@runOnUiThread
                    }
                    if (consumption != null) UsageHistoryStore.record(this, accountKey, consumption)
                    loadDetails(ids, index + 1)
                }
            }
        }
        viewModel.setHistorySyncNote("正在补齐近期消费记录…")
        IlifeApi.billListWithToken(token) { json, err ->
            runOnUiThread {
                if (!isCurrent()) return@runOnUiThread
                if (err != null) {
                    failed()
                    return@runOnUiThread
                }
                val ids = try {
                    val records = WaterBillUiStateFactory.records(json)
                    recentBills = records.map { mapOf("id" to it.id, "title" to it.title, "time" to it.timeText) }
                    recentBillsMessage = null
                    starBridge?.updateSnapshot()
                    records.map { it.id }
                } catch (_: IllegalArgumentException) {
                    failed()
                    return@runOnUiThread
                }
                loadDetails(ids, 0)
            }
        }
    }

    private fun openAddDevice() {
        addDevice.launch(Intent(this, DeviceAddActivity::class.java))
    }

    private fun editDevice(deviceId: String, alias: String, note: String) {
        val account = AccountStore.getCurrent(this)
        if (account == null || deviceId.isBlank()) return
        account.setDeviceAlias(deviceId, alias)
        account.setDeviceNote(deviceId, note)
        AccountStore.updateCurrent(this, account)
        viewModel.reloadAccounts()
        toast("设备信息已保存")
    }

    private fun removeDevice(deviceId: String) {
        val account = AccountStore.getCurrent(this)
        if (account == null || deviceId.isBlank()) return
        if (WaterControlState.state.value?.deviceId == deviceId || viewModel.uiState.value.stoppingDeviceId == deviceId) {
            toast("请先停止接水，再移除设备")
            return
        }
        invalidateDeviceSync()
        account.forgetDevice(deviceId)
        AccountStore.updateCurrent(this, account)
        viewModel.reloadAccounts()
        updateWidgets()
        toast("设备已从本地移除")

        IlifeApi.deviceFavorite(this, deviceId, true) { _, err ->
            if (err != null) runOnUiThread {
                if (!destroyed) toast("本地已移除，服务器收藏未同步")
            }
        }
    }

    /** 置顶/取消置顶设备；只影响本地列表顺序。 */
    private fun toggleDevicePin(deviceId: String) {
        val account = AccountStore.getCurrent(this) ?: return
        val next = !account.isPinned(deviceId)
        account.setPinned(deviceId, next)
        AccountStore.addOrUpdateKeepingCurrent(this, account)
        viewModel.reloadAccounts()
        toast(if (next) "已置顶" else "已取消置顶")
    }

    private fun selectControlCenterDevice(deviceId: String) {
        val account = AccountStore.getCurrent(this)
        if (account == null || deviceId.isBlank()) return
        if (account.selectedDeviceId() == deviceId) {
            toast("已是控制中心默认设备")
            return
        }
        account.selectDevice(deviceId)
        AccountStore.updateCurrent(this, account)
        viewModel.reloadAccounts()
        updateWidgets()
        toast("已设为控制中心默认设备")
    }

    private fun invalidateDeviceSync(): Int {
        viewModel.setDeviceSyncing(false)
        return ++deviceSyncGeneration
    }

    /** 拉取主页收藏设备列表；首次同步时自动选择第一台设备。 */
    private fun fetchDevices(
        showFeedback: Boolean,
        showProgress: Boolean = false,
        onComplete: () -> Unit = {}
    ) {
        val generation = invalidateDeviceSync()
        val account = AccountStore.getCurrent(this)
        if (account == null || (!account.hasToken() && !account.hasAppToken())) {
            if (showFeedback) toast("请先登录")
            onComplete()
            return
        }

        if (showFeedback) toast("正在同步设备…")
        if (showProgress) viewModel.setDeviceSyncing(true)
        val useApp = account.hasAppToken()
        val token = if (useApp) account.appToken else account.token
        IlifeApi.masterWithToken(token, useApp) { json, err ->
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                try {
                    val current = AccountStore.getCurrent(this)
                    if (generation == deviceSyncGeneration && useApp &&
                        current != null && current.phone == account.phone && current.appToken == token &&
                        TokenValidity.from(json) == TokenValidity.EXPIRED
                    ) LoginStatusStore.record(current, true, TokenValidity.EXPIRED)
                    applyDeviceSyncResult(generation, account.phone, json, err, showFeedback)
                } finally {
                    if (generation == deviceSyncGeneration) viewModel.setDeviceSyncing(false)
                    onComplete()
                }
            }
        }
    }

    private fun applyDeviceSyncResult(
        generation: Int,
        accountPhone: String,
        json: org.json.JSONObject?,
        err: String?,
        showFeedback: Boolean
    ) {
        if (generation != deviceSyncGeneration) return
        // 使用最新本地账户，保留同步期间新增的设备、别名和默认选择。
        val account = AccountStore.get(this, accountPhone) ?: return
        val feedback = showFeedback && AccountStore.getCurrent(this)?.phone == accountPhone
        if (json == null) {
            if (feedback) toast("同步失败：${err ?: "未知错误"}")
            return
        }
        val code = json.optInt("code", -999)
        when {
            code == -99 -> {
                if (feedback) toast(requireNotNull(TokenValidity.expiredMessage(json, account.hasAppToken())))
                return
            }
            code != 0 -> {
                if (feedback) toast("同步失败：code=$code")
                return
            }
        }
        val favos = json.optJSONObject("data")?.optJSONArray("favos")
        if (favos == null || favos.length() == 0) {
            if (feedback) toast("暂无已收藏设备")
            return
        }
        val devices = mutableListOf<Pair<String, String>>()
        for (index in 0 until favos.length()) {
            favos.optJSONObject(index)?.let { device ->
                device.optString("id", "").takeIf(String::isNotBlank)?.let { id ->
                    devices += id to device.optString("name", "")
                }
            }
        }
        val selectedDevice = account.selectedDeviceId()
        devices.asReversed().forEach { (id, name) -> account.rememberDevice(id, name) }
        (selectedDevice.takeIf(String::isNotBlank) ?: devices.firstOrNull()?.first)
            ?.let(account::selectDevice)
        AccountStore.addOrUpdateKeepingCurrent(this, account)
        if (feedback) toast("已同步 ${devices.size} 台设备")
        viewModel.reloadAccounts()
        updateWidgets()
    }

    private fun startDevice(deviceId: String): Boolean {
        if (viewModel.uiState.value.stoppingDeviceId != null) {
            toast("停止请求正在处理，请稍后再启动")
            return false
        }
        val account = AccountStore.getCurrent(this)
        if (account == null) {
            toast("请先登录")
            return false
        }
        if (!LoginStatusStore.canUseWater(account)) {
            openWaterLogin()
            return false
        }

        if (deviceId.isBlank()) {
            toast("请先选择设备")
            return false
        }

        return when (
            WaterService.start(this, deviceId, AppWidgetManager.INVALID_APPWIDGET_ID)
        ) {
            WaterService.StartResult.STARTED -> true
            WaterService.StartResult.ALREADY_RUNNING -> {
                toast("已有接水会话正在监测，请勿重复启动")
                true
            }
            WaterService.StartResult.FAILED -> {
                toast("设备启动失败，请稍后重试")
                false
            }
        }
    }

    private fun updateWidgets() {
        val manager = AppWidgetManager.getInstance(this)
        val ids = manager.getAppWidgetIds(ComponentName(this, WaterWidgetProvider::class.java))
        ids.forEach { id -> manager.updateAppWidget(id, WaterWidgetProvider.buildViews(this, id, null)) }
    }

    private fun toast(message: String) {
        showStarNotice(this, message)
    }
}
