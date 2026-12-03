package com.water.widget.plugin.weilai

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.water.widget.plugin.weilai.model.DeviceState
import com.water.widget.plugin.weilai.model.DeviceType
import com.water.widget.plugin.weilai.model.LedgerDirection
import com.water.widget.plugin.weilai.model.PayLaunch
import com.water.widget.plugin.weilai.ui.HOST_CARD
import com.water.widget.plugin.weilai.ui.HOST_REDUCED_MOTION
import com.water.widget.plugin.weilai.ui.HOST_THEME
import com.water.widget.plugin.weilai.ui.OrbitView
import com.water.widget.plugin.weilai.ui.StarfieldView
import com.water.widget.plugin.weilai.ui.WeilaiPalette
import com.water.widget.plugin.weilai.ui.WeilaiUi
import com.water.widget.plugin.weilai.ui.applyWeilaiAppearance
import com.water.widget.plugin.weilai.ui.withWeilaiAppearance
import com.water.widget.plugin.weilai.util.PayUrlPolicy
import com.water.widget.wplug.WplugOfficial
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 插件主页面。
 *
 * ## 视觉
 *
 * 严格照 `android/flutter_ui/lib/weilai_ui.dart` 那套设计：
 * 青绿主色 `#428389`、衬线大标题、圆角 20 卡片、星点渐变背景。
 *
 * 宿主原生页面承担登录、校园业务和充值交互。签名插件负责星域入口。
 *
 * ## 设备选择：三级下钻
 *
 * 对齐官方 App 的 `/building` → `/floor` → `/choose-device` 顺序：
 * 先选楼栋，再选楼层，最后才是设备。见 [locationBreadcrumb] /
 * [buildingPicker] / [floorPicker]。
 */
class WeilaiActivity : Activity() {

    private lateinit var controller: WeilaiController
    private lateinit var palette: WeilaiPalette
    private lateinit var ui: WeilaiUi
    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private lateinit var scroll: ScrollView
    private lateinit var dock: LinearLayout
    private lateinit var tabs: Map<WeilaiTab, TextView>
    private lateinit var orbit: OrbitView
    private var tab = WeilaiTab.OVERVIEW
    private var requestedRoute: String? = null
    private var rechargeAnchor: View? = null
    private var visiblePage: String? = null
    private val scrollOffsets = mutableMapOf<String, Int>()
    private var resumed = false
    private var buildingLimit = FILTER_PAGE_SIZE
    private var floorLimit = FILTER_PAGE_SIZE
    private var deviceLimit = DEVICE_PAGE_SIZE
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * 登录表单的两个输入框。
     *
     * **必须复用同一对实例**。渲染逻辑会清空内容区重建，
     * 如果每次 [loginCard] 都新建 `EditText`，点「获取验证码」时
     * 手机号会被清空、验证码到达时又会再清一次，用户根本登不进去。
     */
    private var loginPhone: EditText? = null
    private var loginCode: EditText? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        applyWeilaiAppearance()
        super.onCreate(savedInstanceState)
        if (!WplugOfficial.enabled(this, WplugOfficial.WEILAI)) {
            finish()
            return
        }
        palette = WeilaiPalette(this)
        ui = WeilaiUi(this, palette)
        controller = WeilaiController(this)
        tab = WeilaiTab.entries.firstOrNull { it.name == savedInstanceState?.getString(SAVED_TAB) }
            ?: WeilaiTab.forCard(intent.getStringExtra(HOST_CARD))
        requestedRoute = if (savedInstanceState == null) intent.getStringExtra(HOST_CARD)
            ?.takeIf { it == "weilai.scan" || it == "weilai.recharge" }
        else savedInstanceState.getString(SAVED_PENDING_ROUTE)
        orbit = OrbitView(this).apply {
            applyPalette(palette)
            layoutParams = LinearLayout.LayoutParams(palette.dp(118), palette.dp(118))
        }
        buildShell()
        scope.launch { controller.state.collectLatest { render(it) } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(SAVED_TAB, tab.name)
        outState.putString(SAVED_PENDING_ROUTE, requestedRoute)
        super.onSaveInstanceState(outState)
    }

    /**
     * 搭骨架：背景层（星点）+ 前景滚动区 + 底部分区栏。
     */
    private fun buildShell() {
        val root = FrameLayout(this)

        val starfield = StarfieldView(this).apply {
            applyPalette(palette)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        root.addView(starfield)

        val foreground = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(foreground, FrameLayout.LayoutParams(-1, -1))

        status = ui.label("", palette.muted, 12f).apply {
            setPadding(palette.dp(18), palette.dp(8), palette.dp(18), palette.dp(4))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        foreground.addView(status)

        content = ui.content()
        scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content)
        }
        foreground.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        tabs = WeilaiTab.entries.associateWith { destination ->
            ui.secondaryButton(destination.label) {
                selectTab(destination)
            }.apply { setPadding(palette.dp(2), palette.dp(8), palette.dp(2), palette.dp(8)) }
        }
        dock = ui.row(*tabs.values.toTypedArray()).apply {
            background = palette.panelBackground(radiusDp = 19)
            setPadding(palette.dp(4), palette.dp(4), palette.dp(4), palette.dp(4))
            visibility = View.GONE
        }
        foreground.addView(dock, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(palette.dp(16), palette.dp(4), palette.dp(16), palette.dp(8))
        })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (!::controller.isInitialized || !WplugOfficial.enabled(this, WplugOfficial.WEILAI)) {
            finish()
            return
        }
        resumed = true
        controller.refreshSession()
        updateOrbit()
        consumeEntryAction(controller.state.value)
    }

    override fun onPause() {
        resumed = false
        updateOrbit()
        super.onPause()
    }

    override fun onDestroy() {
        if (::controller.isInitialized) controller.dispose()
        scope.cancel()
        super.onDestroy()
    }

    /** 星环只在总览页且系统允许动画时转，离开就停。 */
    private fun updateOrbit() {
        if (!::orbit.isInitialized) return
        orbit.setAnimating(
            resumed && visiblePage == WeilaiTab.OVERVIEW.name && ValueAnimator.areAnimatorsEnabled() &&
                !intent.getBooleanExtra(HOST_REDUCED_MOTION, false),
        )
    }

    private fun selectTab(destination: WeilaiTab) {
        if (tab == destination) return
        tab = destination
        render(controller.state.value)
    }

    private fun render(state: WeilaiUiState) {
        rechargeAnchor = null
        status.text = when {
            state.loading -> "加载中…"
            state.message.isNotEmpty() -> state.message
            state.loggedIn -> buildString {
                append("已登录 ")
                append(maskPhone(state.phone))
                if (state.expireTime.isNotBlank()) {
                    append(" · 有效期至 ")
                    append(state.expireTime)
                }
            }
            else -> "未登录"
        }
        status.setTextColor(
            if (state.message.isNotEmpty() && !state.loading) palette.ink else palette.muted,
        )
        val deviceDetail = tab == WeilaiTab.DEVICES &&
            (state.detail != null || state.detailLoading || state.detailError != null)
        val page = when {
            !state.loggedIn -> "login"
            state.payingOrderNo != null -> "cashier"
            deviceDetail -> "deviceDetail"
            else -> tab.name
        }
        val previous = visiblePage
        if (previous != page) previous?.let { scrollOffsets[it] = scroll.scrollY }
        visiblePage = page
        dock.visibility = if (state.loggedIn && state.payingOrderNo == null) View.VISIBLE else View.GONE
        tabs.forEach { (destination, button) ->
            val selected = destination == tab
            button.isSelected = selected
            button.background = palette.pillBackground(selected, 11)
            button.setTextColor(if (selected) palette.accent else palette.ink)
        }
        if (page != "login" || previous != page) content.removeAllViews()

        if (!state.loggedIn) {
            if (previous != page) {
                scrollOffsets.clear()
                buildingLimit = FILTER_PAGE_SIZE
                floorLimit = FILTER_PAGE_SIZE
                deviceLimit = DEVICE_PAGE_SIZE
                content.addView(loginCard(state))
                scroll.scrollTo(0, 0)
            }
            updateOrbit()
            return
        }

        when {
            state.payingOrderNo != null -> content.addView(cashierCard(state))
            deviceDetail -> {
                val detail = state.detail
                if (detail != null) {
                    content.addView(detailCard(state, detail))
                } else {
                    content.addView(ui.secondaryButton("返回设备") { controller.closeDevice() })
                    content.addView(ui.notice(state.detailError ?: "正在查询设备…"))
                }
            }
            tab == WeilaiTab.OVERVIEW -> content.addView(profileHero(state))
            tab == WeilaiTab.DEVICES -> {
                content.addView(scanCard(state))
                content.addView(favoriteCard(state))
                content.addView(deviceCard(state))
                content.addView(serviceTimeCard(state))
            }
            tab == WeilaiTab.ORDERS -> {
                content.addView(orderCard(state))
                content.addView(messageCard(state))
            }
            else -> {
                content.addView(ui.titledPanel("校园钱包", ui.label(
                    "¥ ${state.profile?.wallet?.balanceYuan ?: "—"}", palette.ink, 30f, palette.serif,
                ), highlighted = true))
                content.addView(ledgerCard(state))
                content.addView(rechargeCard(state).also { rechargeAnchor = it })
                content.addView(helpCard(state))
                content.addView(logoutCard())
            }
        }
        if (page != previous) {
            scroll.post { if (visiblePage == page) scroll.scrollTo(0, scrollOffsets[page] ?: 0) }
        }
        updateOrbit()
        consumeEntryAction(state)

        state.payLaunch?.let { launch ->
            controller.consumePayLaunch()
            handlePayLaunch(launch)
        }
    }

    private fun consumeEntryAction(state: WeilaiUiState) {
        if (!resumed || !state.loggedIn || isFinishing || visiblePage != tab.name) return
        when (requestedRoute) {
            "weilai.scan" -> {
                requestedRoute = null
                openScanner()
            }
            "weilai.recharge" -> {
                if (rechargeAnchor == null) return
                requestedRoute = null
                val focusRecharge: Runnable = Runnable {
                    val current = rechargeAnchor?.takeIf { it.isAttachedToWindow } ?: return@Runnable
                    scroll.scrollTo(0, current.top)
                }
                scroll.post(focusRecharge)
                if (!state.rechargeLoaded) controller.loadRecharge()
            }
        }
    }

    /**
     * 执行一次支付落地动作。
     *
     * - 支付宝：拉起 `alipays://` 深链；没装支付宝时明确提示，不静默失败。
     * - H5 收银台：内置 [PayWebActivity]，不跳出插件。
     */
    private fun handlePayLaunch(launch: PayLaunch) {
        if (!WplugOfficial.enabled(this, WplugOfficial.WEILAI)) return
        when (launch) {
            is PayLaunch.NeedAlipay -> {
                val opened = runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(launch.scheme))
                        .setPackage("com.eg.android.AlipayGphone"))
                }.isSuccess
                if (!opened) {
                    controller.onPayLaunchFailed("未检测到支付宝 App，请改用余额或其它支付方式")
                }
            }
            is PayLaunch.NeedWeb -> openWebCheckout(launch.url)
            else -> Unit
        }
    }

    private fun openWebCheckout(url: String) {
        val host = PayUrlPolicy.safeHost(url) ?: run {
            controller.onPayLaunchFailed("收银台地址无效，请返回订单重试")
            return
        }
        if (PayUrlPolicy.isEmbedded(url)) {
            startActivityForResult(PayWebActivity.intent(this, url).withWeilaiAppearance(this), REQUEST_PAY_WEB)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("在浏览器打开收银台")
            .setMessage("支付服务提供的域名：$host。请核对域名、金额与订单信息。")
            .setNegativeButton("取消") { _, _ -> controller.onPayReturn() }
            .setOnCancelListener { controller.onPayReturn() }
            .setPositiveButton("打开浏览器") { _, _ ->
                if (!WplugOfficial.enabled(this, WplugOfficial.WEILAI)) return@setPositiveButton
                val opened = runCatching {
                    startActivityForResult(Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        .addCategory(Intent.CATEGORY_BROWSABLE), REQUEST_PAY_WEB)
                }.isSuccess
                if (!opened) controller.onPayLaunchFailed("无法打开浏览器，请选择其他支付方式")
            }.show()
    }

    // ---- 页首 + 星环 Hero ----

    /**
     * 账号页首。
     *
     * 对应预览的总览页：`_PageHeading` + `_OrbitHero` + 余额高亮卡。
     */
    private fun profileHero(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        box.addView(ui.pageHeading(
            kicker = "EVERYDAY LIFE ORBIT",
            title = "蔚来校园",
            subtitle = "洗衣、用水、吹风。让校园日常，自有一条轻快轨道。",
        ))

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(palette.dp(13), palette.dp(13), palette.dp(15), palette.dp(13))
        }
        (orbit.parent as? ViewGroup)?.removeView(orbit)
        hero.addView(orbit)

        val heroText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(palette.dp(8), 0, 0, 0)
        }
        heroText.addView(ui.label("PERSONAL ORBIT", palette.accent, 9f, palette.mono).apply {
            letterSpacing = 0.11f
        })
        heroText.addView(ui.label("生活星环", palette.ink, 25f, palette.serif).apply {
            setPadding(0, palette.dp(7), 0, 0)
        })
        heroText.addView(ui.label("设备 · 消费 · 服务", palette.muted, 11.5f).apply {
            setPadding(0, palette.dp(7), 0, 0)
        })
        hero.addView(heroText, LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f,
        ))
        box.addView(ui.panel(hero, highlighted = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = palette.dp(14) }
        })

        val profile = state.profile
        val walletRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val walletText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        walletText.addView(ui.label("校园钱包 · 余额", palette.muted, 11f))
        walletText.addView(ui.label(
            "¥ ${profile?.wallet?.balanceYuan ?: "—"}",
            palette.ink, 30f, palette.serif,
        ).apply { setPadding(0, palette.dp(4), 0, 0) })
        walletText.addView(ui.label(
            profile?.schoolName?.takeIf { it.isNotBlank() } ?: "未绑定校园",
            palette.muted, 10.5f,
        ))
        walletRow.addView(walletText, LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f,
        ))
        walletRow.addView(ui.secondaryButton("打开钱包") { selectTab(WeilaiTab.MINE) })
        box.addView(ui.panel(walletRow, highlighted = true))

        if (state.devicesLoaded) {
            box.addView(ui.sectionHeader(
                "设备概况",
                meta = "实时",
                onTap = { controller.loadDevices(state.deviceType) },
            ))
            val metrics = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            metrics.addView(ui.metric(
                state.devices.size.toString().padStart(2, '0'),
                "共返回",
            ), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            metrics.addView(ui.metric(
                state.devices.count { it.usable }.toString().padStart(2, '0'),
                "空闲可用",
            ), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            metrics.addView(ui.metric(
                state.favorites.size.toString().padStart(2, '0'),
                "我的常用",
            ), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(ui.panel(metrics))
        } else {
            box.addView(ui.panel(ui.secondaryButton("查看附近设备") { selectTab(WeilaiTab.DEVICES) }))
        }
        return box
    }

    // ---- W03 扫码 ----

    private fun scanCard(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.sectionHeader("扫码使用"))

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, palette.dp(2), 0, 0)
        }
        inner.addView(ui.label("对准设备二维码，或手动输入设备编码", palette.muted, 11f).apply {
            setLineSpacing(palette.sp(2), 1f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        inner.addView(ui.primaryButton("扫码", onTap = ::openScanner))
        box.addView(ui.titledPanel("", inner))
        return box
    }

    private fun openScanner() {
        if (!WplugOfficial.enabled(this, WplugOfficial.WEILAI)) return
        startActivityForResult(Intent(this, ScanActivity::class.java).withWeilaiAppearance(this), REQUEST_SCAN)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (!::controller.isInitialized || !WplugOfficial.enabled(this, WplugOfficial.WEILAI)) return
        if (requestCode == REQUEST_SCAN && resultCode == RESULT_OK) {
            val code = data?.getStringExtra(ScanActivity.EXTRA_DEVICE_CODE).orEmpty()
            if (code.isNotBlank()) controller.openDevice(code)
        }
        if (requestCode == REQUEST_PAY_WEB) {
            // 从收银台回来：无论用户点没点「已完成」，都以服务端轮询为准。
            controller.onPayReturn()
        }
    }

    // ---- W07 常用设备 ----

    private fun favoriteCard(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.sectionHeader(
            "常用设备",
            meta = if (state.favorites.isEmpty()) "随时添加" else "${state.favorites.size} 台",
        ))
        if (state.favorites.isEmpty()) {
            box.addView(ui.panel(ui.label(
                "还没有收藏。进设备详情后点「收藏」即可加入。",
                palette.muted, 11f,
            ).apply { setLineSpacing(palette.sp(2), 1f) }))
            return box
        }
        state.favorites.take(5).forEach { favorite ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, palette.dp(10), 0, palette.dp(10))
            }
            row.addView(ui.label(favorite.deviceCode, palette.ink, 13.5f, bold = true).apply {
                setOnClickListener { controller.openDevice(favorite.deviceCode) }
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                )
            })
            row.addView(ui.label(
                favorite.location.orEmpty(), palette.muted, 10.5f,
            ).apply { setPadding(0, 0, palette.dp(8), 0) })
            row.addView(ui.label("移除", palette.danger, 11f).apply {
                setPadding(palette.dp(8), palette.dp(4), palette.dp(4), palette.dp(4))
                isClickable = true
                setOnClickListener { controller.removeFavorite(favorite.deviceCode) }
            })
            box.addView(ui.panel(row))
        }
        return box
    }

    // ---- W04 设备详情 ----

    private fun detailCard(
        state: WeilaiUiState,
        opened: com.water.widget.plugin.weilai.repository.DeviceDetailRepository.Detail,
    ): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.sectionHeader("设备详情", meta = opened.device.type.label))

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val headText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headText.addView(ui.label(
            opened.device.deviceCode ?: "未知编码", palette.ink, 20f, palette.serif,
        ))
        headText.addView(ui.label(
            opened.device.location ?: "位置未知", palette.muted, 11f,
        ).apply { setPadding(0, palette.dp(4), 0, 0) })
        head.addView(headText, LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f,
        ))

        val device = opened.device
        head.addView(ui.tag(
            device.state.label,
            active = device.state == DeviceState.AVAILABLE,
        ).apply {
            setTextColor(
                when (device.state) {
                    DeviceState.AVAILABLE -> palette.success
                    DeviceState.FAULT -> palette.danger
                    else -> palette.muted
                },
            )
        })
        box.addView(ui.panel(head, highlighted = true))

        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(ui.entry(
            "◷",
            "服务时间",
            subtitle = when (state.detailInServiceTime) {
                true -> "当前在服务时间内"
                false -> "当前不在服务时间内，无法启动"
                null -> "未知（以服务端判定为准）"
            },
            chevron = false,
        ))
        info.addView(ui.divider())
        info.addView(ui.entry(
            if (state.detailFavorited) "★" else "☆",
            if (state.detailFavorited) "取消常用设备" else "收藏为常用设备",
            subtitle = "仅本地记录，不影响设备状态",
            onTap = { controller.toggleFavorite() },
        ))
        box.addView(ui.panel(info))

        box.addView(ui.sectionHeader(
            "计费模式",
            meta = if (opened.modesLoaded) "点选后确认" else "未知",
        ))
        when {
            state.detailLoading -> box.addView(ui.panel(ui.label(
                "正在加载计费模式…", palette.muted, 11f,
            )))
            !opened.modesLoaded -> box.addView(ui.panel(ui.label(
                "计费模式未加载：${opened.modesError ?: "未知原因"}", palette.muted, 11f,
            )))
            opened.workModes.isEmpty() -> box.addView(ui.panel(ui.label(
                "该设备没有可选计费模式", palette.muted, 11f,
            )))
            else -> {
                val modes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                opened.workModes.forEach { mode ->
                    modes.addView(ui.entry(
                        "¥",
                        mode.displayName,
                        subtitle = "${mode.durationText} · ¥${mode.priceYuan}",
                        trailing = "选择",
                        onTap = { controller.prepareStart(device.deviceCode ?: "", mode) },
                    ))
                    modes.addView(ui.divider())
                }
                box.addView(ui.panel(modes))
            }
        }

        state.pendingStart?.let { pending ->
            val confirm = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            confirm.addView(ui.label(
                "即将启动：${pending.workMode.displayName}",
                palette.ink, 15f, palette.serif,
            ))
            confirm.addView(ui.label(
                "预计 ¥${com.water.widget.plugin.weilai.util.Money.minorToYuanText(pending.amountMinor)}" +
                    " · 确认后真实扣费，无法撤销",
                palette.danger, 11.5f,
            ).apply { setPadding(0, palette.dp(6), 0, palette.dp(12)) })
            confirm.addView(ui.row(
                ui.primaryButton("确认启动") { controller.confirmStart() },
                ui.secondaryButton("取消") { controller.cancelStart() },
            ))
            box.addView(ui.panel(confirm, highlighted = true))
        }

        box.addView(ui.panel(ui.secondaryButton("返回设备列表") { controller.closeDevice() }))
        return box
    }

    // ---- W02 设备：楼栋 → 楼层 → 设备 ----

    private fun deviceCard(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.sectionHeader(
            "附近设备",
            meta = if (state.devicesLoaded) "${state.devices.size} 台" else null,
        ))

        // 品类标签。换品类要重走一遍楼栋 → 楼层，因为不同品类的
        // 楼栋/楼层集合可能不同。
        val typeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, palette.dp(10))
        }
        val types = listOf(
            DeviceType.WASHER to "洗衣",
            DeviceType.DRYER to "烘干",
            DeviceType.HAIR_DRYER to "吹风",
            DeviceType.WATER_DISPENSER to "饮水",
        )
        for ((type, tagText) in types) {
            typeRow.addView(ui.tag(tagText, active = state.deviceType == type) {
                buildingLimit = FILTER_PAGE_SIZE
                floorLimit = FILTER_PAGE_SIZE
                deviceLimit = DEVICE_PAGE_SIZE
                controller.clearLocationFilter()
                controller.loadDevices(type)
                controller.loadBuildings(type)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = palette.dp(7) }
            })
        }
        box.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(typeRow)
        })

        // 面包屑常驻，任何一级都能点回去。
        box.addView(locationBreadcrumb(state))

        when {
            // ① 还没选楼栋：只列楼栋。
            state.selectedBuildingId == null -> box.addView(buildingPicker(state))
            // ② 选了楼栋、没选楼层：只列该楼栋的楼层。
            state.selectedFloorId == null -> box.addView(floorPicker(state))
            // ③ 楼栋与楼层都定了：往下显示设备列表。
            else -> Unit
        }

        // 只有走完两级（或用户显式选了「整栋」）才展示设备。
        val showDevices = state.selectedBuildingId != null &&
            (state.selectedFloorId != null || state.floorsLoaded)
        if (!showDevices) {
            box.addView(ui.notice("选择楼栋和楼层后，这里会列出可用设备。"))
            return box
        }

        when {
            !state.devicesLoaded -> box.addView(ui.notice("正在加载设备…"))
            state.devices.isEmpty() -> box.addView(ui.panel(ui.label(
                "该位置下没有设备", palette.muted, 11f,
            )))
            else -> {
                state.devices.take(deviceLimit).forEach { device ->
                    // 主标题放位置、编码放副标题：服务端没有设备名字段，
                    // 只有编码；把位置提上来才知道去哪找。
                    val code = device.deviceCode ?: "未知编码"
                    val place = device.location?.takeIf { it.isNotBlank() }
                    box.addView(ui.entry(
                        when (device.type) {
                            DeviceType.WASHER, DeviceType.SHOE_WASHER -> "◍"
                            DeviceType.DRYER -> "◑"
                            DeviceType.HAIR_DRYER -> "≋"
                            DeviceType.WATER_DISPENSER -> "◒"
                            else -> "◇"
                        },
                        title = place ?: code,
                        subtitle = if (place != null) {
                            "${device.type.label} · $code"
                        } else {
                            device.type.label
                        },
                        trailing = device.state.label,
                        onTap = { device.deviceCode?.let { controller.openDevice(it) } },
                    ).apply {
                        (getChildAt(childCount - 2) as? TextView)?.setTextColor(
                            when (device.state) {
                                DeviceState.AVAILABLE -> palette.success
                                DeviceState.FAULT -> palette.danger
                                else -> palette.muted
                            },
                        )
                    }.let { ui.panel(it) })
                }
                if (state.devices.size > deviceLimit) {
                    box.addView(ui.panel(ui.secondaryButton(
                        "显示更多设备（${state.devices.size - deviceLimit} 台）",
                    ) {
                        deviceLimit += DEVICE_PAGE_SIZE
                        render(controller.state.value)
                    }))
                }
            }
        }
        return box
    }

    /**
     * 面包屑：`全部 › 楼栋 › 楼层`，点任意一级回退到那一级。
     *
     * 这是三级下钻的「后退」入口 —— 没有它用户在二级页面里就出不去。
     */
    private fun locationBreadcrumb(state: WeilaiUiState): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, palette.dp(8))
        }

        /**
         * 加一个可点的面包屑节点。
         * @param text 显示文字。
         * @param active 是否是当前所在级。
         * @param onTap 点击回调；null 表示不可点（当前级）。
         */
        fun crumb(text: String, active: Boolean, onTap: (() -> Unit)?) {
            row.addView(ui.label(
                text,
                if (active) palette.accent else palette.muted,
                if (active) 12f else 11f,
                bold = active,
            ).apply {
                setPadding(palette.dp(6), palette.dp(6), palette.dp(6), palette.dp(6))
                if (onTap != null) {
                    isClickable = true
                    setOnClickListener { onTap() }
                }
            })
        }

        /**
         * 加分隔符。
         */
        fun sep() {
            row.addView(ui.label("›", palette.muted, 11f))
        }

        crumb("全部", active = state.selectedBuildingId == null, onTap = if (state.selectedBuildingId != null) {
            {
                buildingLimit = FILTER_PAGE_SIZE
                floorLimit = FILTER_PAGE_SIZE
                deviceLimit = DEVICE_PAGE_SIZE
                controller.clearLocationFilter()
            }
        } else {
            null
        })

        val buildingName = state.selectedBuildingName ?: return row
        sep()
        crumb(
            buildingName,
            active = state.selectedFloorId == null,
            onTap = if (state.selectedFloorId != null) {
                {
                    floorLimit = FILTER_PAGE_SIZE
                    deviceLimit = DEVICE_PAGE_SIZE
                    controller.selectFloor(null)
                }
            } else {
                null
            },
        )

        val floorName = state.selectedFloorName ?: return row
        sep()
        crumb(floorName, active = true, onTap = null)
        return row
    }

    /** 第 ① 级：楼栋列表。 */
    private fun buildingPicker(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        if (!state.buildingsLoaded) {
            box.addView(ui.panel(ui.secondaryButton(
                if (state.loading) "正在加载楼栋…" else "加载楼栋列表",
                enabled = !state.loading,
            ) { controller.loadBuildings(state.deviceType) }))
            return box
        }
        if (state.buildings.isEmpty()) {
            box.addView(ui.panel(ui.label("该品类下没有楼栋", palette.muted, 11f)))
            return box
        }

        box.addView(ui.sectionHeader("选择楼栋", meta = "共 ${state.buildings.size} 栋"))
        val chips = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        state.buildings.sortedBy { it.name }.take(buildingLimit).forEach { building ->
            chips.addView(ui.tag(building.name, active = false) {
                floorLimit = FILTER_PAGE_SIZE
                deviceLimit = DEVICE_PAGE_SIZE
                controller.selectBuilding(building)
            }.apply {
                setPadding(palette.dp(12), palette.dp(9), palette.dp(12), palette.dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = palette.dp(6) }
            })
        }
        if (state.buildings.size > buildingLimit) {
            chips.addView(ui.secondaryButton("显示更多楼栋") {
                buildingLimit += FILTER_PAGE_SIZE
                render(controller.state.value)
            })
        }
        box.addView(ui.panel(chips))
        return box
    }

    /** 第 ② 级：所选楼栋的楼层列表。 */
    private fun floorPicker(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.sectionHeader(
            "${state.selectedBuildingName ?: "该楼栋"} · 选择楼层",
            meta = if (state.floorsLoaded) "共 ${state.floors.size} 层" else null,
        ))

        when {
            state.floorsLoading -> box.addView(ui.panel(ui.label(
                "正在加载楼层…", palette.muted, 11f,
            )))
            state.floorsError != null -> {
                box.addView(ui.panel(ui.label(state.floorsError, palette.danger, 11f)))
                box.addView(ui.panel(ui.secondaryButton("重新加载楼层") {
                    state.selectedBuildingId?.let { id ->
                        state.buildings.firstOrNull { it.id == id }?.let {
                            controller.selectBuilding(it)
                        }
                    }
                }))
            }
            state.floors.isEmpty() -> box.addView(ui.panel(ui.label(
                "该楼栋没有楼层数据，可直接看整栋设备",
                palette.muted, 11f,
            )))
            else -> {
                val chips = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                state.floors.sortedBy { it.name }.take(floorLimit).forEach { floor ->
                    chips.addView(ui.tag(floor.name, active = false) {
                        deviceLimit = DEVICE_PAGE_SIZE
                        controller.selectFloor(floor)
                    }.apply {
                        setPadding(palette.dp(12), palette.dp(9), palette.dp(12), palette.dp(9))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { bottomMargin = palette.dp(6) }
                    })
                }
                if (state.floors.size > floorLimit) {
                    chips.addView(ui.secondaryButton("显示更多楼层") {
                        floorLimit += FILTER_PAGE_SIZE
                        render(controller.state.value)
                    })
                }
                box.addView(ui.panel(chips))
            }
        }

        // 允许跳过楼层：用户可能只想看整栋。
        box.addView(ui.panel(ui.secondaryButton("查看该楼栋全部设备") {
            deviceLimit = DEVICE_PAGE_SIZE
            controller.showWholeBuilding()
        }))
        return box
    }

    // ---- W08 订单 ----

    private fun orderCard(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.sectionHeader(
            "我的订单",
            meta = if (state.ordersLoaded) "共 ${state.orderTotal} 单" else null,
            onTap = { controller.loadOrders() },
        ))

        if (!state.ordersLoaded) {
            box.addView(ui.panel(ui.secondaryButton("加载最近订单") { controller.loadOrders() }))
            return box
        }
        if (state.orders.isEmpty()) {
            box.addView(ui.panel(ui.label("没有订单", palette.muted, 11f)))
            return box
        }

        state.orders.take(5).forEach { order ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            card.addView(ui.entry(
                "▤",
                order.deviceCode ?: "未知设备",
                subtitle = buildString {
                    order.workModeName?.let { append(it); append(" · ") }
                    append("¥${order.amountYuan}")
                },
                trailing = order.status.label,
                chevron = false,
            ))
            val no = order.orderNo
            val terminal = order.status in com.water.widget.plugin.weilai.model.OrderStatus.terminals
            if (!terminal && !no.isNullOrBlank()) {
                card.addView(ui.divider())
                card.addView(ui.row(
                    ui.secondaryButton("暂停/继续") { controller.pauseOrder(no) },
                    ui.secondaryButton("结束") { controller.completeOrder(no) },
                    ui.dangerButton("取消") { controller.cancelOrder(no) },
                ))
            }
            box.addView(ui.panel(card))
        }
        return box
    }

    // ---- W09 充值 + 收银台 ----

    private fun rechargeCard(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.sectionHeader(
            "钱包充值",
            meta = if (state.rechargeLoaded) "刷新" else null,
            onTap = { controller.loadRecharge() },
        ))

        when {
            state.rechargeLoading -> box.addView(ui.panel(ui.label(
                "正在加载充值档位…", palette.muted, 11f,
            )))
            state.rechargeError != null -> box.addView(ui.panel(ui.label(
                state.rechargeError, palette.danger, 11f,
            )))
            !state.rechargeLoaded ->
                box.addView(ui.panel(ui.secondaryButton("查看充值档位") { controller.loadRecharge() }))
            state.rechargeSettings == null || state.rechargeSettings.configs.isEmpty() ->
                box.addView(ui.panel(ui.label("该校暂无可用的充值档位", palette.muted, 11f)))
            !state.rechargeSettings.rechargeEnabled ->
                box.addView(ui.panel(ui.label("学校未开通在线充值", palette.muted, 11f)))
            else -> {
                val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                state.rechargeSettings.configs.forEach { config ->
                    list.addView(ui.entry(
                        "¥",
                        config.displayText,
                        subtitle = "点击创建充值单",
                        onTap = { controller.prepareRecharge(config) },
                    ))
                    list.addView(ui.divider())
                }
                box.addView(ui.panel(list))
            }
        }

        state.pendingRecharge?.let { pending ->
            val confirm = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            confirm.addView(ui.label("即将创建充值单", palette.ink, 15f, palette.serif))
            confirm.addView(ui.label(
                "${pending.displayText} · 确认后进入收银台",
                palette.muted, 11.5f,
            ).apply { setPadding(0, palette.dp(6), 0, palette.dp(12)) })
            confirm.addView(ui.row(
                ui.primaryButton("确认创建") { controller.confirmRecharge() },
                ui.secondaryButton("取消") { controller.cancelRecharge() },
            ))
            box.addView(ui.panel(confirm, highlighted = true))
        }
        return box
    }

    private fun cashierCard(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val orderNo = state.payingOrderNo ?: return box
        box.addView(ui.sectionHeader("收银台", meta = "订单 $orderNo"))

        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        state.payState?.let { pay ->
            head.addView(ui.label(
                pay.label,
                if (pay.paid) palette.success else palette.danger,
                17f,
                palette.serif,
            ))
        }
        if (state.payPolling) {
            head.addView(ui.label("正在查询支付结果…", palette.muted, 11f).apply {
                setPadding(0, palette.dp(6), 0, 0)
            })
        }
        if (head.childCount > 0) box.addView(ui.panel(head, highlighted = true))

        when {
            !state.payMethodsLoaded -> box.addView(ui.panel(ui.label(
                "正在加载可用支付方式…", palette.muted, 11f,
            )))
            state.payMethods.isEmpty() -> box.addView(ui.panel(ui.label(
                "该学校未返回任何支付方式", palette.muted, 11f,
            )))
            else -> {
                val methods = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                state.payMethods.forEach { method ->
                    val reason = method.unsupportedReason
                    methods.addView(ui.entry(
                        if (method.supported) "▸" else "✕",
                        method.name,
                        subtitle = reason ?: "点击发起支付",
                        trailing = if (method.supported) null else "不可用",
                        chevron = method.supported,
                        onTap = if (method.supported && state.paidOrderNo != orderNo) {
                            { controller.startPay(method) }
                        } else {
                            null
                        },
                    ).apply {
                        alpha = if (method.supported) 1f else 0.42f
                    })
                    methods.addView(ui.divider())
                }
                box.addView(ui.panel(methods))
            }
        }

        if (state.paidOrderNo == orderNo) {
            box.addView(ui.panel(ui.label("支付已完成", palette.success, 14f, bold = true)))
            box.addView(ui.panel(ui.secondaryButton("返回") { controller.closeCashier() }))
        } else {
            box.addView(ui.panel(ui.row(
                ui.primaryButton("我已支付，查询结果") { controller.onPayReturn() },
                ui.secondaryButton("关闭收银台") { controller.closeCashier() },
            )))
        }
        return box
    }

    // ---- W10 账单 ----

    private fun ledgerCard(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.sectionHeader("账单与消费"))

        if (state.ordersLoaded) {
            val bill = state.bill
            val main = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            main.addView(ui.label("已确认消费合计", palette.muted, 11f))
            main.addView(ui.label(
                "¥ ${bill.totalYuan}", palette.ink, 32f, palette.serif,
            ).apply { setPadding(0, palette.dp(4), 0, palette.dp(14)) })

            val metrics = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            metrics.addView(
                ui.metric(bill.orderCount.toString().padStart(2, '0'), "统计单数"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            metrics.addView(
                ui.metric(bill.completedCount.toString().padStart(2, '0'), "已完成"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            metrics.addView(
                ui.metric(bill.unknownAmountCount.toString().padStart(2, '0'), "金额未知"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            main.addView(metrics)
            if (bill.unknownAmountCount > 0 || bill.unknownStatusCount > 0) {
                main.addView(ui.label(
                    "金额未知的单不计入总额，状态未知的不算已完成",
                    palette.muted, 10.5f,
                ).apply { setPadding(0, palette.dp(10), 0, 0) })
            }
            box.addView(ui.panel(main, highlighted = true))
        } else {
            box.addView(ui.panel(ui.secondaryButton("加载订单后查看汇总") { controller.loadOrders() }))
        }

        box.addView(ui.sectionHeader(
            "余额流水",
            meta = if (state.ledgerLoaded) "共 ${state.ledgerTotal} 条" else null,
        ))
        box.addView(ui.panel(ui.row(
            ui.secondaryButton("全部") { controller.loadLedger(0) },
            ui.secondaryButton("收入") { controller.loadLedger(1) },
            ui.secondaryButton("支出") { controller.loadLedger(2) },
        )))

        if (!state.ledgerLoaded) {
            box.addView(ui.notice("点上方按钮加载余额流水。"))
        } else if (state.ledger.isEmpty()) {
            box.addView(ui.panel(ui.label("没有流水记录", palette.muted, 11f)))
        } else {
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            state.ledger.take(8).forEach { entry ->
                list.addView(ui.entry(
                    "⇄",
                    entry.changeItem ?: "余额变动",
                    subtitle = buildString {
                        entry.timestampDisplay?.let { append(it) }
                        if (entry.direction == LedgerDirection.UNKNOWN) {
                            if (isNotEmpty()) append(" · ")
                            append("方向待确认")
                        }
                    }.ifBlank { null },
                    trailing = entry.signedAmountYuan,
                    chevron = false,
                ))
                list.addView(ui.divider())
            }
            box.addView(ui.panel(list))
        }
        return box
    }

    // ---- W05 服务时间 ----

    private fun serviceTimeCard(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.sectionHeader("服务时间", meta = "只读"))
        box.addView(ui.panel(ui.secondaryButton(
            if (state.serviceTimesLoaded) "刷新楼栋服务时间" else "查看楼栋服务时间",
        ) { controller.loadServiceTimes() }))

        if (!state.serviceTimesLoaded) {
            box.addView(ui.notice("服务端没有预约接口，本插件只展示服务时段，不提供预约。"))
        } else if (state.serviceTimes.isEmpty()) {
            box.addView(ui.panel(ui.label("没有返回服务时间", palette.muted, 11f)))
        } else {
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            state.serviceTimes.take(10).forEach { menu ->
                list.addView(ui.entry(
                    "◷",
                    menu.buildingName,
                    subtitle = if (menu.serviceTimes.isEmpty()) {
                        "未配置"
                    } else {
                        menu.serviceTimes.joinToString("、")
                    },
                    chevron = false,
                ))
                list.addView(ui.divider())
            }
            box.addView(ui.panel(list))
        }
        return box
    }

    // ---- W11 帮助 ----

    private fun helpCard(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.sectionHeader("帮助与报修", meta = "官方渠道"))

        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        inner.addView(ui.entry(
            "☎",
            "设备报修",
            subtitle = "服务端无提交接口，请走官方客服",
            chevron = false,
        ))
        inner.addView(ui.divider())
        inner.addView(ui.entry(
            "?",
            if (state.faqLoaded) "刷新常见问题" else "查看常见问题",
            subtitle = if (state.faqLoaded) "共 ${state.faq.size} 条" else "来自服务端 FAQ",
            onTap = { controller.loadFaq() },
        ))
        box.addView(ui.panel(inner))

        if (state.faqLoaded && state.faq.isNotEmpty()) {
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            state.faq.take(6).forEach { item ->
                list.addView(ui.entry(
                    "·",
                    item.problem,
                    subtitle = item.answer.takeIf { it.isNotBlank() }?.take(60),
                    chevron = false,
                ))
                list.addView(ui.divider())
            }
            box.addView(ui.panel(list))
        }
        return box
    }

    // ---- W12 消息 ----

    private fun messageCard(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.sectionHeader(
            "消息",
            meta = if (state.unreadCount > 0) "${state.unreadCount} 条未读" else null,
            onTap = { controller.loadMessages() },
        ))
        box.addView(ui.panel(ui.row(
            ui.secondaryButton(
                if (state.unreadCount > 0) "加载消息（${state.unreadCount} 未读）" else "加载消息",
            ) { controller.loadMessages() },
            ui.secondaryButton("全部已读") { controller.markAllMessagesRead() },
        )))

        if (!state.messagesLoaded) {
            box.addView(ui.notice("查看订单与设备通知。"))
            return box
        }
        if (state.messages.isEmpty()) {
            box.addView(ui.panel(ui.label("暂无消息", palette.muted, 11f)))
            return box
        }

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        state.messages.take(8).forEach { message ->
            val marker = when (message.read) {
                true -> "  "
                false -> "● "
                null -> "○ "
            }
            list.addView(ui.entry(
                marker.trim(),
                message.title,
                subtitle = listOfNotNull(
                    message.typeLabel.takeIf { it.isNotBlank() },
                    message.timeText.takeIf { it.isNotBlank() },
                    message.body.takeIf { it.isNotBlank() }?.take(40),
                ).joinToString(" · ").ifBlank { null },
                trailing = if (message.read == false) "已读" else null,
                chevron = false,
                onTap = if (message.read == false) {
                    { controller.markMessageRead(message.id) }
                } else {
                    null
                },
            ).apply {
                alpha = when (message.read) {
                    true -> 0.55f
                    false -> 1f
                    null -> 0.75f
                }
            })
            list.addView(ui.divider())
        }
        box.addView(ui.panel(list))
        return box
    }

    // ---- 登录 / 退出 ----

    private fun loginCard(state: WeilaiUiState): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.pageHeading(
            kicker = "ORBIT / SIGN IN",
            title = "登录校园账号",
            subtitle = "用手机号与短信验证码登录。token 加密保存在本机。",
        ))

        // 复用已有实例，保住用户已经输入的手机号与验证码。
        val phone = loginPhone ?: EditText(this).apply {
            hint = "手机号"
            inputType = InputType.TYPE_CLASS_PHONE
            setTextColor(palette.ink)
            setHintTextColor(palette.muted)
            textSize = 14f
            setPadding(0, palette.dp(10), 0, palette.dp(10))
        }.also { loginPhone = it }

        val code = loginCode ?: EditText(this).apply {
            hint = "短信验证码"
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(palette.ink)
            setHintTextColor(palette.muted)
            textSize = 14f
            setPadding(0, palette.dp(10), 0, palette.dp(10))
        }.also { loginCode = it }

        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        inner.addView(phone)
        inner.addView(ui.divider())
        inner.addView(code)
        inner.addView(ui.divider())

        // 验证码已发出时给一条卡片内提示。
        // 登录页只在「进入该页」时重建，所以 `codeSent` 变化不会触发重建；
        // 早先它是死状态（只写不读），这里把它用起来。
        if (state.codeSent) {
            inner.addView(ui.notice("验证码已发送，请查收短信后输入下方验证码。"))
        }

        inner.addView(ui.row(
            ui.secondaryButton("获取验证码") {
                controller.sendCode(phone.text.toString().trim())
            },
            ui.primaryButton("登录") {
                controller.login(phone.text.toString().trim(), code.text.toString().trim())
            },
        ))
        box.addView(ui.panel(inner, highlighted = true))
        return box
    }

    private fun logoutCard(): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ui.notice("退出后会清除本机的会话与常用设备记录。"))
        box.addView(ui.panel(ui.dangerButton("退出登录") { controller.logout() }))
        return box
    }

    /** 手机号脱敏：界面不展示完整号码。 */
    private fun maskPhone(phone: String): String =
        if (phone.length == 11) "${phone.take(3)}****${phone.takeLast(4)}" else phone

    companion object {
        private const val SAVED_PENDING_ROUTE = "weilai.pending-route"
        private val routes = setOf("weilai.login", "weilai.scan", "weilai.devices", "weilai.recharge", "weilai.orders", "weilai.wallet")

        internal fun intent(context: Context, route: String, theme: String, reducedMotion: Boolean): Intent {
            require(route in routes) { "未知的蔚来校园入口" }
            return Intent(context, WeilaiActivity::class.java)
                .putExtra(HOST_CARD, route)
                .putExtra(HOST_THEME, theme)
                .putExtra(HOST_REDUCED_MOTION, reducedMotion)
        }
        const val FILTER_PAGE_SIZE = 8
        const val DEVICE_PAGE_SIZE = 12
        const val SAVED_TAB = "weilai.tab"
        const val REQUEST_SCAN = 2001
        const val REQUEST_PAY_WEB = 2002
    }
}
