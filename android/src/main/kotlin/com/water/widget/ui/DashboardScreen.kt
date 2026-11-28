package com.water.widget.ui

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.withoutVisualEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.water.widget.AppThemeMode
import com.water.widget.BuildConfig
import com.water.widget.TaskRiskConsent
import com.water.widget.WaterControlSession
import com.water.widget.ble.DormDoorUiState
import com.water.widget.plugin.PluginRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal enum class DashboardTab(val label: String, val title: String) {
    CONTROL("控制", "饮水控制中心"),
    TASK("任务", "积分任务"),
    PLUGIN("插件", "插件"),
    MINE("我的", "我的")
}

enum class DashboardSection(val heading: String) {
    WATER("饮水控制"), DEVICES("我的设备"), TASKS("积分任务"), DOOR("宿舍门禁"),
    BATTERY("门锁电量"), HISTORY("最近记录"), PREFERENCES("业务设置")
}

private val BottomTabsHeight = 68.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DashboardScreen(
    state: DashboardUiState,
    onLogin: () -> Unit,
    onAccounts: () -> Unit,
    themeMode: AppThemeMode,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onRunTasks: () -> Unit,
    onScores: () -> Unit,
    onWallet: () -> Unit,
    onSelectAccount: (String) -> Unit,
    onFetchDevices: () -> Unit,
    onRefreshHome: () -> Unit,
    onAddDevice: () -> Unit,
    onEditDevice: (String, String, String) -> Unit,
    onRemoveDevice: (String) -> Unit,
    onSelectDevice: (String) -> Unit,
    onStartDevice: (String) -> Unit,
    onOpenDeviceDetail: (String) -> Unit = {},
    onTogglePin: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    onStopDevice: (String) -> Unit = {},
    // 宿舍门禁入口：手机号 + 短信验证码 → 自动获取门锁。
    onOfficialLogin: () -> Unit = {},
    // 首页门锁动作。沿用 Activity 的门锁回调。
    dormDoor: DormDoorUiState = DormDoorUiState(),
    onDormDoorUnlock: () -> Unit = {},
    onDormDoorPermission: () -> Unit = {},
    onDormDoorEnableBluetooth: () -> Unit = {},
    onDormDoorManage: () -> Unit = {},
    doorBindingSubtitle: String? = null,
    pluginRegistry: PluginRegistry? = null,
    archiveSection: DashboardSection? = null,
    onArchiveBack: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var taskRiskConfirmed by remember { mutableStateOf(TaskRiskConsent.isConfirmed(context)) }
    var showTaskRiskDialog by rememberSaveable { mutableStateOf(false) }
    val pagerState = rememberPagerState(
        initialPage = when (archiveSection) {
            DashboardSection.TASKS -> DashboardTab.TASK.ordinal
            DashboardSection.PREFERENCES -> DashboardTab.MINE.ordinal
            else -> DashboardTab.CONTROL.ordinal
        },
        pageCount = { DashboardTab.entries.size }
    )
    val coroutineScope = rememberCoroutineScope()
    val selectedTab = DashboardTab.entries[pagerState.currentPage]
    val controlScrollState = rememberScrollState()
    val taskScrollState = rememberScrollState()
    val pluginScrollState = rememberScrollState()
    val mineScrollState = rememberScrollState()
    val mineOverscrollEffect = rememberOverscrollEffect()
    val blurBackdrop = rememberLayerBackdrop {
        drawRect(colors.background)
        drawContent()
    }
    val pageTopPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 28.dp
    val runningWater = state.waterControl?.takeUnless { it.starting }
    var waterStopHeightPx by remember { mutableIntStateOf(0) }
    val waterStopHeight = with(LocalDensity.current) { waterStopHeightPx.toDp() }
    val dockHeight = if (archiveSection == null) BottomTabsHeight else 0.dp
    val bottomContentPadding = dockHeight + 24.dp +
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        if (runningWater != null) waterStopHeight else 0.dp
    var controlHeaderHeightPx by remember { mutableIntStateOf(0) }
    val controlHeaderHeight = with(LocalDensity.current) { controlHeaderHeightPx.toDp() }
    var showAccountSwitcher by rememberSaveable { mutableStateOf(false) }
    var showAppearanceSettings by rememberSaveable { mutableStateOf(false) }
    val appContext = context.applicationContext
    val registry = pluginRegistry ?: remember(appContext) { PluginRegistry(appContext) }
    // 分页器可能在控制页已经绘制后才恢复到其它页；插件卡片的发现与取卡必须等首屏核心渲染完成，
    // 避免第三方 APK 拖慢首屏导航。
    var hasRenderedCore by rememberSaveable { mutableStateOf(false) }
    val coreRendered = remember {
        CompletableDeferred<Unit>().apply { if (hasRenderedCore) complete(Unit) }
    }
    LaunchedEffect(coreRendered) {
        coreRendered.await()
        hasRenderedCore = true
    }
    val plugins = rememberDashboardPlugins(registry, coreRendered)

    Box(modifier = modifier.fillMaxSize().background(colors.background)) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = archiveSection == null,
            modifier = Modifier
                .fillMaxSize()
                .overscroll(mineOverscrollEffect)
                .layerBackdrop(blurBackdrop)
        ) { page ->
            when (DashboardTab.entries[page]) {
                DashboardTab.CONTROL -> {
                    WaterPullRefresh(
                        isRefreshing = state.homeRefreshing,
                        onRefresh = onRefreshHome,
                        modifier = Modifier.fillMaxSize().drawWithContent {
                            drawContent()
                            // 首屏核心一旦真正绘制完成，就放行插件发现与取卡。
                            if (!coreRendered.isCompleted) coreRendered.complete(Unit)
                        },
                        indicatorTopOffset = pageTopPadding + controlHeaderHeight
                    ) { pullOffset ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(controlScrollState)
                                .padding(start = 20.dp, top = pageTopPadding, end = 20.dp, bottom = bottomContentPadding),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            if (archiveSection == null) {
                                DashboardTitle(DashboardTab.CONTROL.title, Modifier.onSizeChanged { controlHeaderHeightPx = it.height })
                            } else ArchiveNativeHeader(archiveSection.heading, onArchiveBack)
                            Column(
                                modifier = Modifier.offset(y = pullOffset),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                HomeTab(
                                    state = state.summary,
                                    syncing = state.deviceSyncing,
                                    onLogin = onLogin,
                                    onSwitchAccount = { showAccountSwitcher = true },
                                    onFetchDevices = onFetchDevices,
                                    onAddDevice = onAddDevice,
                                    onEditDevice = onEditDevice,
                                    onRemoveDevice = onRemoveDevice,
                                    onSelectDevice = onSelectDevice,
                                    onStartDevice = onStartDevice,
                                    onOpenDeviceDetail = onOpenDeviceDetail,
                                    onTogglePin = onTogglePin,
                                    stoppingDeviceId = state.stoppingDeviceId,
                                    waterControl = state.waterControl,
                                    stopMessage = state.deviceStopMessage.takeIf { runningWater == null },
                                    dormDoor = dormDoor,
                                    onDormDoorUnlock = onDormDoorUnlock,
                                    onDormDoorPermission = onDormDoorPermission,
                                    onDormDoorEnableBluetooth = onDormDoorEnableBluetooth,
                                    onDormDoorManage = onDormDoorManage,
                                    section = archiveSection,
                                    currentAccountId = state.accounts.firstOrNull(DashboardAccountUiState::isCurrent)?.phone
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                }

                DashboardTab.TASK -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(taskScrollState)
                            .padding(start = 20.dp, top = pageTopPadding, end = 20.dp, bottom = bottomContentPadding),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (archiveSection == null) DashboardTitle(DashboardTab.TASK.title)
                        else ArchiveNativeHeader(archiveSection.heading, onArchiveBack)
                        TaskScreen(state = state.tasks, onRun = {
                            if (taskRiskConfirmed) onRunTasks() else showTaskRiskDialog = true
                        }, compactCopy = archiveSection == DashboardSection.TASKS)
                        if (archiveSection == DashboardSection.TASKS) AutoTaskSettings()
                        Spacer(Modifier.height(8.dp))
                    }
                }

                DashboardTab.PLUGIN -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(pluginScrollState)
                            .padding(start = 20.dp, top = pageTopPadding, end = 20.dp, bottom = bottomContentPadding),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        DashboardTitle(DashboardTab.PLUGIN.title)
                        if (context.packageName == "com.water.widget.clientfix") {
                            OutlinedButton(onClick = {
                                context.startActivity(
                                    android.content.Intent().setClassName(
                                        context,
                                        "com.water.widget.flutter.ShelfPreviewActivity"
                                    )
                                )
                            }) {
                                Text("书架预览")
                            }
                        }
                        PluginPage(plugins)
                        Spacer(Modifier.height(8.dp))
                    }
                }

                DashboardTab.MINE -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(
                                state = mineScrollState,
                                overscrollEffect = mineOverscrollEffect?.withoutVisualEffect()
                            )
                            .padding(start = 20.dp, top = pageTopPadding, end = 20.dp, bottom = bottomContentPadding),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (archiveSection == null) DashboardTitle(DashboardTab.MINE.title)
                        else ArchiveNativeHeader(archiveSection.heading, onArchiveBack)
                        MineTab(
                            state = state.summary,
                            onLogin = onLogin,
                            onAccounts = onAccounts,
                            onScores = onScores,
                            onWallet = onWallet,
                            onOfficialLogin = onOfficialLogin,
                            doorBindingSubtitle = doorBindingSubtitle,
                            themeMode = themeMode,
                            onOpenAppearanceSettings = { showAppearanceSettings = true }
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
        if (runningWater != null) {
            RunningWaterAction(
                stopping = state.stoppingDeviceId == runningWater.deviceId,
                stopMessage = state.deviceStopMessage,
                onStop = { onStopDevice(runningWater.deviceId) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = dockHeight)
                    .onSizeChanged { waterStopHeightPx = it.height }
            )
        }
        if (archiveSection == null) BottomTabs(
            selectedTab = selectedTab,
            pagerState = pagerState,
            onSelect = { tab ->
                coroutineScope.launch {
                    pagerState.animateScrollToPage(tab.ordinal)
                }
            },
            backdrop = blurBackdrop,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    if (showAccountSwitcher) {
        AccountSwitcherDialog(
            accounts = state.accounts,
            onDismiss = { showAccountSwitcher = false },
            onSelect = { phone ->
                showAccountSwitcher = false
                onSelectAccount(phone)
            }
        )
    }
    if (showAppearanceSettings) {
        AppearanceSettingsDialog(
            mode = themeMode,
            onDismiss = { showAppearanceSettings = false },
            onModeSelect = { mode ->
                showAppearanceSettings = false
                onThemeModeChange(mode)
            }
        )
    }
    if (!taskRiskConfirmed && (pagerState.settledPage == DashboardTab.TASK.ordinal || showTaskRiskDialog)) {
        TaskRiskDialog(onConfirm = {
            TaskRiskConsent.confirm(context)
            taskRiskConfirmed = true
            showTaskRiskDialog = false
        })
    }
}

@Composable
private fun HomeTab(
    state: DashboardSummaryUiState,
    syncing: Boolean,
    onLogin: () -> Unit,
    onSwitchAccount: () -> Unit,
    onFetchDevices: () -> Unit,
    onAddDevice: () -> Unit,
    onEditDevice: (String, String, String) -> Unit,
    onRemoveDevice: (String) -> Unit,
    onSelectDevice: (String) -> Unit,
    onStartDevice: (String) -> Unit,
    stoppingDeviceId: String?,
    onOpenDeviceDetail: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    waterControl: WaterControlSession? = null,
    stopMessage: String? = null,
    dormDoor: DormDoorUiState = DormDoorUiState(),
    onDormDoorUnlock: () -> Unit = {},
    onDormDoorPermission: () -> Unit = {},
    onDormDoorEnableBluetooth: () -> Unit = {},
    onDormDoorManage: () -> Unit = {},
    section: DashboardSection? = null,
    currentAccountId: String? = null
) {
    // ViewModel 继续提供绑定信息和回执文案，动作状态来自协调器当前快照。
    if (section == DashboardSection.BATTERY) {
        InfoCard(title = "最近一次观测", subtitle = dormDoor.label.ifBlank { "宿舍门锁" }) {
            Text(dormDoor.batteryText.ifBlank { "暂无读数" }, style = MaterialTheme.typography.headlineSmall)
            Text("靠近门锁并操作后更新", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    if (section == DashboardSection.HISTORY) {
        InfoCard(title = "操作回执", subtitle = dormDoor.stats.summary()) {
            if (dormDoor.stats.attempts.isEmpty()) Text("暂无操作记录")
            for (attempt in dormDoor.stats.attempts.asReversed()) {
                val result = when {
                    attempt.opened -> "已确认"
                    attempt.failure == com.water.widget.ble.DoorFailure.UNCONFIRMED -> "未确认"
                    else -> "失败"
                }
                StatusRow(result, com.water.widget.ble.DormDoorText.seconds(attempt.elapsedMillis))
            }
        }
        return
    }
    if (section == null || section == DashboardSection.DOOR) {
        val snapshot = if (dormDoor.hasBinding) observeDoorUnlockSnapshot() else null
        DormDoorCard(
            state = dormDoor.copy(unlockSnapshot = snapshot),
            onUnlock = onDormDoorUnlock, onRequestPermission = onDormDoorPermission,
            onEnableBluetooth = onDormDoorEnableBluetooth, onManage = onDormDoorManage,
            showPermissionBeforeBinding = section == DashboardSection.DOOR
        )
        if (section == DashboardSection.DOOR) return
    }
    if (section == DashboardSection.WATER || section == DashboardSection.DEVICES) {
        if (!state.hasAppToken) {
            InfoCard(title = "需要用水登录", subtitle = null) {
                Button(onClick = onLogin) { Text("去登录") }
            }
            return
        }
        if (section == DashboardSection.WATER) {
            ArchiveWaterControls(
                state, currentAccountId, waterControl, stoppingDeviceId, stopMessage,
                onStartDevice, onSwitchAccount, onAddDevice
            )
            TodayOverviewCard(usage = state.usage, compactCopy = true)
            WaterUsageSettingsRow()
            return
        }
    } else {
        HeroCard(state = state, onAccountAction = if (state.hasAccount) onSwitchAccount else onLogin)
    }
    DeviceCard(
        state = state,
        syncing = syncing,
        onFetchDevices = onFetchDevices,
        onAddDevice = onAddDevice,
        onEditDevice = onEditDevice,
        onRemoveDevice = onRemoveDevice,
        onSelectDevice = onSelectDevice,
        onStartDevice = onStartDevice,
        onOpenDeviceDetail = onOpenDeviceDetail,
        onTogglePin = onTogglePin,
        stoppingDeviceId = stoppingDeviceId,
        waterControl = waterControl,
        stopMessage = stopMessage,
        managementOnly = section == DashboardSection.DEVICES
    )
    if (state.hasAccount && section != DashboardSection.DEVICES) TodayOverviewCard(usage = state.usage)
}

@Composable
private fun ArchiveWaterControls(
    state: DashboardSummaryUiState,
    currentAccountId: String?,
    session: WaterControlSession?,
    stoppingDeviceId: String?,
    stopMessage: String?,
    onStart: (String) -> Unit,
    onSwitchAccount: () -> Unit,
    onAddDevice: () -> Unit
) {
    var selectedId by rememberSaveable(currentAccountId) { mutableStateOf<String?>(null) }
    val device = if (session != null) {
        state.devices.firstOrNull { it.id == session.deviceId }
    } else {
        state.devices.firstOrNull { it.id == selectedId }
            ?: state.devices.firstOrNull(DeviceUiState::isControlCenterDevice)
    }
    var choosing by remember { mutableStateOf(false) }
    InfoCard(
        title = device?.name ?: session?.deviceId ?: if (state.devices.isEmpty()) "暂无设备" else "未选择设备",
        subtitle = device?.id
    ) {
        if (session?.starting == true) Text("正在启动")
        if (session == null && state.devices.isEmpty()) {
            TextButton(onClick = onAddDevice) { Text("添加设备") }
        } else if (session == null) {
            Box {
                TextButton(onClick = { choosing = true }, enabled = stoppingDeviceId == null) {
                    Text(if (device == null) "选择设备" else "切换设备")
                }
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    for (item in state.devices) {
                        DropdownMenuItem(
                            text = { Text(item.name) },
                            onClick = {
                                choosing = false
                                selectedId = item.id
                            }
                        )
                    }
                }
            }
        }
        if (device != null && session == null) {
            Button(onClick = { onStart(device.id) }, enabled = stoppingDeviceId == null) { Text("开始取水") }
        }
        stopMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (session == null) TextButton(onClick = onSwitchAccount) { Text("切换账号") }
    }
}

@Composable
internal fun RunningWaterAction(
    stopping: Boolean,
    stopMessage: String?,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            Button(
                onClick = onStop,
                enabled = !stopping,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("停止取水")
            }
            stopMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun DashboardTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        modifier = modifier,
        color = MaterialTheme.colorScheme.onBackground,
        fontSize = 28.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 34.sp
    )
}

@Composable
private fun HeroCard(state: DashboardSummaryUiState, onAccountAction: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val cardColor = colors.secondaryContainer
    val contentColor = colors.onSecondaryContainer
    Card(
        shape = WaterShapeTokens.card,
        colors = CardDefaults.cardColors(containerColor = cardColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("账号", color = contentColor.copy(alpha = 0.70f), fontSize = 12.sp)
                    Text(
                        state.accountTitle,
                        color = contentColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (state.hasAccount) {
                        Text(state.accountSubtitle, color = contentColor, fontSize = 12.sp)
                    }
                }
                TextButton(onClick = onAccountAction) {
                    Text(if (state.hasAccount) "切换账号" else "去登录", fontWeight = FontWeight.SemiBold)
                    if (state.hasAccount) Icon(Icons.Default.KeyboardArrowDown, contentDescription = null,
                        modifier = Modifier.size(18.dp))
                }
            }
            if (state.hasAccount) {
                HorizontalDivider(color = contentColor.copy(alpha = 0.12f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("可用额度", Modifier.weight(1f), color = contentColor, fontSize = 13.sp)
                    Text(state.scoreTitle, color = contentColor, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
                Text(state.scoreSubtitle, color = contentColor, fontSize = 12.sp)
            } else {
                Text("登录后添加设备，即可使用出水控制。", color = contentColor, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun TodayOverviewCard(usage: WaterUsageUiState, compactCopy: Boolean = false) {
    InfoCard(title = "今天概览", subtitle = usage.syncNote.takeUnless { compactCopy && it == "仅统计已获取的记录" }) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            UsageMetric(
                label = "今日用水花费",
                value = usage.todayCostText,
                accent = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f)
            )
            if (usage.showWaterEstimate) {
                UsageMetric(
                    label = "今日估算水量",
                    value = usage.todayWaterText,
                    accent = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (usage.showWaterEstimate && !compactCopy) {
            Text("水量按统一比例估算，不区分设备", Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun UsageMetric(
    label: String,
    value: String,
    accent: Color,
    content: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = WaterShapeTokens.card,
        color = accent
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, color = content.copy(alpha = 0.78f), fontSize = 12.sp)
            Text(value, color = content, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun DeviceCard(
    state: DashboardSummaryUiState,
    syncing: Boolean,
    onFetchDevices: () -> Unit,
    onAddDevice: () -> Unit,
    onEditDevice: (String, String, String) -> Unit,
    onRemoveDevice: (String) -> Unit,
    onSelectDevice: (String) -> Unit,
    onStartDevice: (String) -> Unit,
    onOpenDeviceDetail: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    stoppingDeviceId: String?,
    waterControl: WaterControlSession? = null,
    stopMessage: String? = null,
    managementOnly: Boolean = false
) {
    val canStart = state.hasAccount && state.hasAppToken
    var editingDevice by remember { mutableStateOf<DeviceUiState?>(null) }
    var editedName by remember { mutableStateOf("") }
    var editedNote by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var removingDevice by remember { mutableStateOf<DeviceUiState?>(null) }
    var movingDownDeviceId by remember { mutableStateOf<String?>(null) }
    fun selectDefault(device: DeviceUiState) {
        if (!device.isControlCenterDevice) {
            movingDownDeviceId = state.devices.firstOrNull(DeviceUiState::isControlCenterDevice)?.id
        }
        onSelectDevice(device.id)
    }
    fun edit(device: DeviceUiState) {
        editedName = device.name
        editingDevice = device
    }
    val deviceBoundsTransform = remember {
        BoundsTransform { _, _ ->
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        }
    }
    Card(
        shape = WaterShapeTokens.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (!managementOnly) Text("设备", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (state.devices.isEmpty()) {
                            "暂无设备"
                        } else {
                            if (managementOnly) "${state.devices.size} 台" else "${state.devices.size} 台 · 点击卡片选择控制中心设备"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
                IconButton(onClick = onFetchDevices, enabled = state.hasAccount && !syncing) {
                    Icon(Icons.Default.Refresh, contentDescription = "同步设备")
                }
                IconButton(onClick = onAddDevice, enabled = state.hasAccount) {
                    Icon(Icons.Default.Add, contentDescription = "添加设备")
                }
            }
            Spacer(Modifier.height(12.dp))
            if (state.devices.size > 3) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("搜索设备") },
                    placeholder = { Text("名称、备注或设备号") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true
                )
            }
            LookaheadScope {
                Column {
                    val query = searchQuery.trim()
                    val visibleDevices = if (query.isEmpty()) state.devices
                    else state.devices.filter {
                        it.id.contains(query, ignoreCase = true) ||
                            it.name.contains(query, ignoreCase = true) ||
                            it.note.contains(query, ignoreCase = true)
                    }
                    if (visibleDevices.isEmpty() && query.isNotEmpty()) {
                        Text(
                            "没有匹配「" + query + "」的设备",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    visibleDevices.forEach { device ->
                        key(device.id) {
                            val layer = when {
                                device.id == movingDownDeviceId -> 2f
                                device.isControlCenterDevice -> 0f
                                else -> 1f
                            }
                            DeviceListItem(
                                device = device,
                                canStart = canStart,
                                modifier = Modifier
                                    .zIndex(layer)
                                    .animateBounds(
                                        lookaheadScope = this@LookaheadScope,
                                        modifier = Modifier.fillMaxWidth(),
                                        boundsTransform = deviceBoundsTransform
                                    ),
                                onSelect = {
                                    if (managementOnly) edit(device) else selectDefault(device)
                                },
                                onManage = { edit(device) },
                                onStart = if (managementOnly) null else { { onStartDevice(device.id) } },
                                defaultLabel = if (managementOnly) "默认设备" else "控制中心默认",
                                stopping = stoppingDeviceId == device.id,
                                starting = waterControl?.deviceId == device.id && waterControl.starting,
                                running = waterControl?.deviceId == device.id && !waterControl.starting,
                                onOpenDetail = { onOpenDeviceDetail(device.id) }
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                }
            }
            stopMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            if (!managementOnly && (!state.hasAccount || !state.hasAppToken || state.devices.isEmpty())) {
                ConfigurationNotice(state = state)
            }
        }
    }
    editingDevice?.let { device ->
        val canRemove = waterControl?.deviceId != device.id && stoppingDeviceId != device.id
        AlertDialog(
            onDismissRequest = { editingDevice = null },
            title = { Text("管理设备", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(device.id, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    OutlinedTextField(
                        value = editedName,
                        onValueChange = { editedName = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("显示名称") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = editedNote,
                        onValueChange = { editedNote = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("备注（可选）") },
                        placeholder = { Text("例如：图书馆 4 层冷水机") },
                        maxLines = 2
                    )
                    if (managementOnly && !device.isControlCenterDevice) {
                        TextButton(onClick = {
                            selectDefault(device)
                            editingDevice = null
                        }) { Text("设为默认设备") }
                    }
                    TextButton(
                        onClick = {
                            onTogglePin(device.id)
                            editingDevice = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            if (device.pinned) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = null
                        )
                        Text(if (device.pinned) "取消置顶" else "置顶该设备")
                    }
                    if (!canRemove) Text("请先停止接水，再移除设备", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onEditDevice(device.id, editedName, editedNote)
                    editingDevice = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = {
                    editingDevice = null
                    removingDevice = device
                }, enabled = canRemove) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null)
                    Text("移除")
                }
            }
        )
    }
    removingDevice?.let { device ->
        AlertDialog(
            onDismissRequest = { removingDevice = null },
            title = { Text("移除 ${device.name}？") },
            text = { Text("将从此手机移除设备，并取消官方账号中的收藏。") },
            confirmButton = {
                Button(onClick = {
                    removingDevice = null
                    onRemoveDevice(device.id)
                }, enabled = waterControl?.deviceId != device.id && stoppingDeviceId != device.id) { Text("移除") }
            },
            dismissButton = { TextButton(onClick = { removingDevice = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun DeviceListItem(
    device: DeviceUiState,
    canStart: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onManage: () -> Unit,
    onStart: (() -> Unit)?,
    defaultLabel: String,
    stopping: Boolean,
    starting: Boolean,
    running: Boolean,
    onOpenDetail: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        targetValue = if (device.isControlCenterDevice) {
            colors.primaryContainer
        } else {
            colors.surfaceVariant
        },
        label = "deviceCardColor"
    )
    Card(
        onClick = onSelect,
        modifier = modifier,
        shape = WaterShapeTokens.card,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (device.pinned) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = "已置顶",
                            tint = colors.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        device.name,
                        color = colors.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(device.id, color = colors.onSurfaceVariant, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (device.note.isNotBlank()) {
                    Text(device.note, color = colors.onSurfaceVariant, fontSize = 11.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (device.isControlCenterDevice) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.primary,
                        contentColor = colors.onPrimary
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(defaultLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            IconButton(onClick = onOpenDetail) {
                Icon(Icons.Default.Info, contentDescription = "设备详情")
            }
            IconButton(onClick = onManage) {
                Icon(Icons.Default.MoreVert, contentDescription = "管理设备")
            }
            if (!running && onStart != null) {
                Button(
                    onClick = onStart,
                    enabled = canStart && !starting && !stopping,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("开始取水")
                }
            }
        }
    }
}

@Composable
private fun ConfigurationNotice(state: DashboardSummaryUiState) {
    val (title, detail) = when {
        !state.hasAccount -> "尚未登录账号" to "登录账号后，完成用水登录即可同步设备并使用出水控制。"
        !state.hasAppToken -> "尚未完成用水登录" to "使用同一手机号再次短信登录并选择“用水登录”，完成后即可使用设备。"
        else -> "暂无设备" to "点击右上角加号添加设备。"
    }
    Surface(shape = WaterShapeTokens.compact, color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(18.dp))
            Column(Modifier.padding(start = 10.dp)) {
                Text(title, color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(detail, color = MaterialTheme.colorScheme.onSecondaryContainer, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun MineTab(
    state: DashboardSummaryUiState,
    onLogin: () -> Unit,
    onAccounts: () -> Unit,
    onScores: () -> Unit,
    onWallet: () -> Unit,
    onOfficialLogin: () -> Unit = {},
    /** 「宿舍门禁」栏目的副标题：已绑定时显示锁名，未绑定时显示引导语。 */
    doorBindingSubtitle: String? = null,
    themeMode: AppThemeMode,
    onOpenAppearanceSettings: () -> Unit
) {
    InfoCard(title = state.accountTitle, subtitle = state.accountSubtitle) {
        StatusRow("账号数量", "${state.accountCount}")
        StatusRow("可用额度", state.scoreTitle)
        StatusRow("用水登录（必需）", state.appLoginStatusText)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onLogin, modifier = Modifier.weight(1f), shape = RoundedCornerShape(16.dp)) { Text("登录") }
            OutlinedButton(onClick = onAccounts, modifier = Modifier.weight(1f), shape = RoundedCornerShape(16.dp)) { Text("管理账号") }
        }
    }
    if (state.hasAccount) PersonalUsageSummary(usage = state.usage)
    SettingsGroup("校园服务") {
        // 合并后的单一条目：点进去就是「手机号 + 短信验证码 → 自动获取门锁」。
        // 原先并列的「校园账号登录 / 蓝牙开门 / 开门磁贴」都已收进这个页面，
        // 避免四个入口指向同一件事却要用户自己判断该点哪个。
        SettingsRow(
            Icons.Default.Lock,
            "宿舍门禁",
            doorBindingSubtitle
                ?: "手机号登录获取门锁，登录后即可开门",
            onOfficialLogin
        )
    }
    SettingsGroup("账户与资金") {
        SettingsRow(Icons.Default.CheckCircle, "积分与消费记录", "查看积分收支和接水花费", onScores)
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        SettingsRow(Icons.Default.AccountBalanceWallet, "钱包与充值",
            if (state.hasAppToken) "查看余额、充值与积分兑换" else "需要用水登录", onWallet)
    }
    SettingsGroup("自动任务") {
        AutoTaskSettings()
    }
    SettingsGroup("应用设置") {
        WaterUsageSettingsRow()
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        SettingsRow(Icons.Default.DarkMode, "外观设置", themeMode.label, onOpenAppearanceSettings)
    }
    Text(
        text = "WaterWidget  v${BuildConfig.VERSION_NAME}",
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp
    )
}

@Composable
private fun PersonalUsageSummary(usage: WaterUsageUiState) {
    val largeText = LocalDensity.current.fontScale >= 1.3f
    InfoCard(title = "消费统计", subtitle = usage.syncNote) {
        if (largeText) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                UsageSummaryItem("今日", usage.todayCostText, usage.todayWaterText.takeIf { usage.showWaterEstimate }, Modifier.fillMaxWidth())
                UsageSummaryItem("本月", usage.monthCostText, usage.monthWaterText.takeIf { usage.showWaterEstimate }, Modifier.fillMaxWidth())
                UsageSummaryItem("本年", usage.yearCostText, usage.yearWaterText.takeIf { usage.showWaterEstimate }, Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                UsageSummaryItem("今日", usage.todayCostText, usage.todayWaterText.takeIf { usage.showWaterEstimate }, Modifier.weight(1f))
                UsageSummaryItem("本月", usage.monthCostText, usage.monthWaterText.takeIf { usage.showWaterEstimate }, Modifier.weight(1f))
                UsageSummaryItem("本年", usage.yearCostText, usage.yearWaterText.takeIf { usage.showWaterEstimate }, Modifier.weight(1f))
            }
        }
        if (usage.showWaterEstimate) {
            Text("水量按统一比例估算，不区分设备", Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun UsageSummaryItem(label: String, cost: String, water: String?, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f)) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 12.sp)
            Text(cost, color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (water != null) Text(water, color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.padding(start = 4.dp), fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(shape = WaterShapeTokens.card, color = MaterialTheme.colorScheme.surface) {
            Column(content = content)
        }
    }
}

@Composable
internal fun SettingsRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = WaterShapeTokens.card, color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Column(Modifier.weight(1f).padding(start = 13.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun AccountSwitcherDialog(accounts: List<DashboardAccountUiState>, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("切换账号", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("选择当前使用的账号", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                Spacer(Modifier.height(2.dp))
                accounts.forEach { account ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (account.isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().selectable(
                            selected = account.isCurrent,
                            role = Role.RadioButton,
                            onClick = { onSelect(account.phone) }
                        )
                    ) {
                        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                                Text(account.title.take(1), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(account.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text(account.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                            }
                            if (account.isCurrent) Icon(Icons.Default.Check, contentDescription = "当前账号", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        shape = WaterShapeTokens.prominent
    )
}

@Composable
private fun AppearanceSettingsDialog(
    mode: AppThemeMode,
    onDismiss: () -> Unit,
    onModeSelect: (AppThemeMode) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("外观设置", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("显示模式", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                AppThemeMode.entries.forEach { item ->
                    Surface(
                        shape = WaterShapeTokens.compact,
                        color = if (item == mode) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().selectable(
                            selected = item == mode,
                            role = Role.RadioButton,
                            onClick = { onModeSelect(item) }
                        )
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(item.label, modifier = Modifier.weight(1f), fontWeight = if (item == mode) FontWeight.SemiBold else FontWeight.Normal)
                            if (item == mode) Icon(Icons.Default.Check, contentDescription = "已选中", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
        shape = WaterShapeTokens.prominent
    )
}


@Composable
private fun BottomTabs(
    selectedTab: DashboardTab,
    pagerState: PagerState,
    onSelect: (DashboardTab) -> Unit,
    backdrop: LayerBackdrop,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .textureBlur(
                backdrop = backdrop,
                shape = RectangleShape,
                blurRadius = 44f,
                colors = BlurColors(
                    blendColors = listOf(BlendColorEntry(colors.surface.copy(alpha = 0.64f)))
                )
            )
            .windowInsetsPadding(WindowInsets.navigationBars),
        shape = RectangleShape,
        color = Color.Transparent,
        contentColor = colors.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(BottomTabsHeight)
        ) {
            val itemWidth = maxWidth / DashboardTab.entries.size
            val indicatorWidth = minOf(itemWidth - 16.dp, 64.dp)
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        val pagerPosition = (
                            pagerState.currentPage + pagerState.currentPageOffsetFraction
                        ).coerceIn(
                            0f,
                            DashboardTab.entries.lastIndex.toFloat()
                        )
                        IntOffset(
                            x = (itemWidth * pagerPosition + (itemWidth - indicatorWidth) / 2).roundToPx(),
                            y = 5.dp.roundToPx()
                        )
                    }
                    .width(indicatorWidth)
                    .height(32.dp)
                    .graphicsLayer {
                        val pagerPosition = (
                            pagerState.currentPage + pagerState.currentPageOffsetFraction
                        ).coerceIn(
                            0f,
                            DashboardTab.entries.lastIndex.toFloat()
                        )
                        val transitionPhase = abs(sin(PI * pagerPosition)).toFloat()
                        scaleX = 1f - 0.18f * transitionPhase
                        scaleY = 1f - 0.10f * transitionPhase
                    },
                shape = RoundedCornerShape(16.dp),
                color = colors.secondaryContainer
            ) {}
            Row(modifier = Modifier.fillMaxSize().selectableGroup()) {
                DashboardTab.entries.forEach { tab ->
                    BottomTab(tab = tab, selected = selectedTab == tab, onClick = onSelect)
                }
            }
        }
    }
}

@Composable
private fun RowScope.BottomTab(
    tab: DashboardTab,
    selected: Boolean,
    onClick: (DashboardTab) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val contentColor by animateColorAsState(
        if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
        label = "bottomTabContent"
    )
    val icon = when (tab) {
        DashboardTab.CONTROL -> Icons.Default.Home
        DashboardTab.TASK -> Icons.Default.CheckCircle
        DashboardTab.PLUGIN -> Icons.Default.Extension
        DashboardTab.MINE -> Icons.Default.Person
    }
    Surface(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = { onClick(tab) }
            ),
        shape = RectangleShape,
        color = Color.Transparent,
        contentColor = contentColor
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(5.dp))
            Box(Modifier.height(32.dp), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = tab.label,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
        }
    }
}

@Composable
private fun InfoCard(title: String, subtitle: String?, content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = WaterShapeTokens.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
            } else {
                Spacer(Modifier.height(12.dp))
            }
            content()
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        Text(value, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Preview(showBackground = true)
@Composable
private fun DashboardPreview() {
    WaterTheme {
        DashboardScreen(
            state = DashboardUiState(summary = DashboardSummaryUiState("测试账户", "设备控制已连接", "2380", "≈2.38元可用", true, true, true, 2, listOf(DeviceUiState("device-001", "一号饮水机"), DeviceUiState("device-002", "二号饮水机")))),
            onLogin = {},
            onAccounts = {},
            themeMode = AppThemeMode.SYSTEM,
            onThemeModeChange = {},
            onRunTasks = {},
            onScores = {},
            onWallet = {},
            onSelectAccount = {},
            onFetchDevices = {},
            onRefreshHome = {},
            onAddDevice = {},
            onEditDevice = { _, _, _ -> },
            onRemoveDevice = {},
            onSelectDevice = {},
            onStartDevice = {}
        )
    }
}
