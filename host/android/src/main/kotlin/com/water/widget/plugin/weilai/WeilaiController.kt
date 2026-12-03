package com.water.widget.plugin.weilai

import com.water.widget.wplug.WplugOfficial

import android.content.Context
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.auth.LoginRepository
import com.water.widget.plugin.weilai.auth.SessionStore
import com.water.widget.plugin.weilai.model.CampusProfile
import com.water.widget.plugin.weilai.model.Device
import com.water.widget.plugin.weilai.model.DeviceOrder
import com.water.widget.plugin.weilai.model.DeviceType
import com.water.widget.plugin.weilai.model.FaqItem
import com.water.widget.plugin.weilai.model.FavoriteDevice
import com.water.widget.plugin.weilai.model.LedgerEntry
import com.water.widget.plugin.weilai.model.MessageItem
import com.water.widget.plugin.weilai.model.OrderPayState
import com.water.widget.plugin.weilai.model.PayLaunch
import com.water.widget.plugin.weilai.model.PayScene
import com.water.widget.plugin.weilai.model.PaymentMethod
import com.water.widget.plugin.weilai.model.RechargeConfig
import com.water.widget.plugin.weilai.model.RechargeOutcome
import com.water.widget.plugin.weilai.model.RechargeSettings
import com.water.widget.plugin.weilai.model.ServiceTimeMenu
import com.water.widget.plugin.weilai.model.StartOutcome
import com.water.widget.plugin.weilai.model.UnreadBucket
import com.water.widget.plugin.weilai.model.WorkMode
import com.water.widget.plugin.weilai.repository.AccountRepository
import com.water.widget.plugin.weilai.repository.DeviceDetailRepository
import com.water.widget.plugin.weilai.repository.DeviceRepository
import com.water.widget.plugin.weilai.repository.FavoriteStore
import com.water.widget.plugin.weilai.repository.MessageRepository
import com.water.widget.plugin.weilai.repository.OrderRepository
import com.water.widget.plugin.weilai.repository.OrderStats
import com.water.widget.plugin.weilai.repository.PaymentRepository
import com.water.widget.plugin.weilai.repository.SupportRepository
import com.water.widget.plugin.weilai.repository.UsageRepository
import com.water.widget.plugin.weilai.repository.WalletRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 插件主页面状态。
 *
 * 只放界面真正需要的东西。数据字段为空且 `xxxLoaded` 为 true 时表示
 * 「已加载但没有数据」，与「尚未加载」区分 —— 文档要求真实数据与
 * 模拟数据必须明确区分，也不拿空列表冒充成功。
 */
data class WeilaiUiState(
    val loggedIn: Boolean = false,
    val phone: String = "",
    val expireTime: String = "",
    val loading: Boolean = false,
    /** 最近一次操作的反馈。 */
    val message: String = "",
    val codeSent: Boolean = false,
    /** 账号档案。null 表示尚未加载，与「已加载但无校园绑定」区分。 */
    val profile: CampusProfile? = null,
    val devices: List<Device> = emptyList(),
    val deviceType: DeviceType = DeviceType.WASHER,
    val devicesLoaded: Boolean = false,
    /** W02 楼栋列表。 */
    val buildings: List<AccountRepository.NamedItem> = emptyList(),
    val buildingsLoaded: Boolean = false,
    val selectedBuildingId: String? = null,
    val selectedBuildingName: String? = null,
    /** W02 楼层列表。 */
    val floors: List<AccountRepository.NamedItem> = emptyList(),
    val floorsLoaded: Boolean = false,
    /** 楼层正在加载。与 [floorsLoaded] 区分：加载中不该显示「没有楼层」。 */
    val floorsLoading: Boolean = false,
    /** 楼层加载失败的独立提示，不覆盖全局 message。 */
    val floorsError: String? = null,
    val selectedFloorId: String? = null,
    val selectedFloorName: String? = null,
    val orders: List<DeviceOrder> = emptyList(),
    val ordersLoaded: Boolean = false,
    val orderTotal: Int = 0,
    /** 当前查看详情的设备；null 表示未进入详情。 */
    val detail: DeviceDetailRepository.Detail? = null,
    val detailLoading: Boolean = false,
    /** 详情页的独立错误，不覆盖全局提示。 */
    val detailError: String? = null,
    val messages: List<MessageItem> = emptyList(),
    val messagesLoaded: Boolean = false,
    /** 未读总数（按类型累加后的和）。 */
    val unreadCount: Int = 0,
    /** 按类型分的未读桶，用于界面分组展示。 */
    val unreadBuckets: List<UnreadBucket> = emptyList(),

    /**
     * 待用户确认的启动请求。
     *
     * 文档要求「启动设备前显示价格和使用规则」「设备启动必须由用户明确发起」，
     * 所以下单拆成两步：先放进这个槽位给用户看，用户点确认后才真正调接口。
     */
    val pendingStart: PendingStart? = null,

    // ---- W07 常用设备（纯本地） ----
    val favorites: List<FavoriteDevice> = emptyList(),
    /** 详情页那台设备是否已收藏，用于按钮文案。 */
    val detailFavorited: Boolean = false,

    // ---- W09 充值 ----
    val rechargeSettings: RechargeSettings? = null,
    val rechargeLoaded: Boolean = false,
    val rechargeLoading: Boolean = false,
    val rechargeError: String? = null,
    /** 待用户确认的充值档位。确认前不调下单接口。 */
    val pendingRecharge: RechargeConfig? = null,

    // ---- W09 收银台 ----
    /** 当前正在支付的订单号；null 表示没有进行中的支付。 */
    val payingOrderNo: String? = null,
    /** 当前支付场景（charge / paydevice）。 */
    val payingScene: String = "",
    /** 该订单可用的支付方式。 */
    val payMethods: List<PaymentMethod> = emptyList(),
    val payMethodsLoaded: Boolean = false,
    /** 最近一次支付动作的落地指示，交给界面去拉起支付宝/WebView。 */
    val payLaunch: PayLaunch? = null,
    /** 支付状态（轮询结果）。 */
    val payState: OrderPayState? = null,
    /** 是否正在轮询支付结果。 */
    val payPolling: Boolean = false,
    /** 已支付成功的订单号，用于界面提示。 */
    val paidOrderNo: String? = null,

    // ---- W10 账单 / 流水 ----
    val ledger: List<LedgerEntry> = emptyList(),
    val ledgerLoaded: Boolean = false,
    val ledgerTotal: Int = 0,
    /** 订单汇总，`ordersLoaded` 为 true 后才有意义。 */
    val bill: OrderStats.BillSummary = OrderStats.BillSummary(),

    // ---- W11 帮助 / W05 服务时间 ----
    val faq: List<FaqItem> = emptyList(),
    val faqLoaded: Boolean = false,
    val serviceTimes: List<ServiceTimeMenu> = emptyList(),
    val serviceTimesLoaded: Boolean = false,
    /** 单台设备是否在服务时间内：null 表示未查或未知。 */
    val detailInServiceTime: Boolean? = null,
)

/**
 * 等待用户确认的一次启动。
 *
 * @param deviceCode 设备编码。
 * @param workMode 用户选中的计费模式。
 * @param amountMinor 预计金额，单位分；null 表示服务端未给价。
 */
data class PendingStart(
    val deviceCode: String,
    val workMode: WorkMode,
    val amountMinor: Long?,
)

/**
 * 主页面逻辑。
 *
 * 不用 AndroidX ViewModel：插件要独立成 APK，AndroidX 会带来
 * `useAndroidX` 配置与额外依赖。这里用一个持有 [CoroutineScope] 的普通对象，
 * 生命周期由 Activity 显式调用 [dispose] 结束。
 *
 * 每个数据域独立加载、独立失败：设备接口挂了不影响订单页，
 * 这是文档 W12「每种数据独立刷新」的要求。
 */
class WeilaiController(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val sessionStore = SessionStore(context)
    private val client = WeilaiApiClient(
        enabled = { WplugOfficial.enabled(context.applicationContext, WplugOfficial.WEILAI) },
        tokenProvider = { sessionStore.read()?.token },
    )
    private val login = LoginRepository(client, sessionStore)
    private val account = AccountRepository(client)
    private val devices = DeviceRepository(client)
    private val orders = OrderRepository(client)
    private val usage = UsageRepository(client)
    private val messages = MessageRepository(client)
    private val wallet = WalletRepository(client)
    private val payments = PaymentRepository(client)
    private val support = SupportRepository(client)
    private val favorites = FavoriteStore(context)
    private val detail = DeviceDetailRepository(devices, usage)

    private val _state = MutableStateFlow(initial())
    val state: StateFlow<WeilaiUiState> = _state.asStateFlow()

    /** 一次性的登录凭证，只留在内存，不进 UI state。 */
    private var pendingKey: String = ""

    /**
     * 会话版本号。
     *
     * 每次登录 / 退出都 +1。在途请求返回时比对版本，不一致就丢弃 ——
     * 否则「加载订单途中退出登录」之后，旧账号的订单会写进新会话，
     * 用户会看到上一个人的消费记录。
     */
    private var sessionVersion: Int = 0

    private fun initial(): WeilaiUiState {
        val session = login.session()
        return WeilaiUiState(
            loggedIn = session != null,
            phone = session?.phone.orEmpty(),
            expireTime = session?.expireTime.orEmpty(),
            favorites = favorites.list(),
        )
    }

    /** 刷新登录态（页面回到前台时调用）。已登录则顺带加载档案。 */
    fun refreshSession() {
        val session = login.session()
        _state.value = _state.value.copy(
            loggedIn = session != null,
            phone = session?.phone.orEmpty(),
            expireTime = session?.expireTime.orEmpty(),
            favorites = favorites.list(),
        )
        if (session != null && _state.value.profile == null) loadProfile()
    }

    /**
     * 加载账号档案。
     *
     * 校园名与钱包余额都在这里一次取回 —— 实测 `/user/user/getByToken`
     * 直接返回 `bindSchoolName` 与 `walletBalance`，不需要额外的钱包接口。
     */
    fun loadProfile() {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "")
        scope.launch {
            when (val result = account.profile()) {
                is WeilaiResult.Err -> applyError(result.error)
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    loading = false,
                    profile = result.value,
                )
            }
        }
    }

    /**
     * 发验证码。
     * @param phone 手机号。
     */
    fun sendCode(phone: String) {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "")
        scope.launch {
            when (val result = login.sendCode(phone)) {
                is WeilaiResult.Err -> applyError(result.error)
                is WeilaiResult.Ok -> {
                    pendingKey = result.value
                    _state.value = _state.value.copy(
                        loading = false,
                        codeSent = true,
                        message = "验证码已发送，请查收短信",
                    )
                }
            }
        }
    }

    /**
     * 登录。
     * @param phone 手机号。
     * @param code 验证码。
     */
    fun login(phone: String, code: String) {
        if (_state.value.loading) return
        if (pendingKey.isBlank()) {
            _state.value = _state.value.copy(message = "请先获取验证码")
            return
        }
        _state.value = _state.value.copy(loading = true, message = "")
        val key = pendingKey
        scope.launch {
            when (val result = login.login(phone, code, key)) {
                is WeilaiResult.Err -> applyError(result.error)
                is WeilaiResult.Ok -> {
                    pendingKey = ""
                    // 登录成功也换会话版本，让登录前发出的请求作废。
                    sessionVersion++
                    _state.value = _state.value.copy(
                        loading = false,
                        loggedIn = true,
                        phone = result.value.phone,
                        expireTime = result.value.expireTime,
                        codeSent = false,
                        message = "登录成功",
                    )
                    // 登录后立刻取档案，界面才有校园名与余额。
                    loadProfile()
                }
            }
        }
    }

    /**
     * 把一次错误落到界面上，并对「会话失效」做统一处理。
     *
     * 早期各处的错误分支只是把文案写进 `message`，但**本地加密会话还在**：
     * 页面回到前台、宿主 binder 查卡片时都仍显示「已登录」，
     * 用户会以为登录有效，实际每个请求都在报 101001。
     * 收到明确的失效结果就清理会话，切回登录表单。
     *
     * @param error 接口返回的错误。
     */
    private fun applyError(error: com.water.widget.plugin.weilai.api.WeilaiError) {
        if (error is com.water.widget.plugin.weilai.api.WeilaiError.AuthExpired) {
            login.logout()
            favorites.clear()
            pendingKey = ""
            sessionVersion++
            _state.value = initial().copy(
                loading = false,
                message = "登录已过期，请重新登录",
            )
            return
        }
        _state.value = _state.value.copy(loading = false, message = error.describe())
    }

    /** 退出登录，并清空已加载数据，防止账号切换后串数据。 */
    fun logout() {
        login.logout()
        // 收藏是本地数据，换账号必须清掉，否则会看到上一个人的设备。
        favorites.clear()
        pendingKey = ""
        // 会话版本 +1：在途请求返回时据此丢弃，避免旧账号数据写进新会话。
        sessionVersion++
        _state.value = initial()
    }

    /**
     * 判断一个在途请求是否还属于当前会话。
     *
     * 用法：请求发出前记下 `sessionVersion`，返回后比对；不一致就丢弃结果。
     *
     * @param version 请求发起时的版本号。
     */
    private fun isCurrentSession(version: Int): Boolean = version == sessionVersion

    /**
     * 加载设备。
     *
     * 会带上当前账号的 `schoolId`，并应用用户已选的楼栋/楼层过滤。
     *
     * @param type 设备类型。
     */
    fun loadDevices(type: DeviceType) {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, deviceType = type, message = "")
        val schoolId = _state.value.profile?.schoolId
        val buildingId = _state.value.selectedBuildingId
        val floorId = _state.value.selectedFloorId
        scope.launch {
            when (val result = devices.list(type, schoolId, buildingId, floorId)) {
                is WeilaiResult.Err -> _state.value = _state.value.copy(
                    loading = false,
                    devicesLoaded = true,
                    devices = emptyList(),
                    message = result.error.describe(),
                )
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    loading = false,
                    devicesLoaded = true,
                    devices = result.value,
                )
            }
        }
    }

    // ---- W02 楼栋 / 楼层 ----

    /**
     * 加载楼栋列表。
     * @param type 设备类型，决定 `categoryCode`。
     */
    fun loadBuildings(type: DeviceType = _state.value.deviceType) {
        val schoolId = _state.value.profile?.schoolId.orEmpty()
        if (schoolId.isBlank()) {
            _state.value = _state.value.copy(
                buildingsLoaded = true,
                buildings = emptyList(),
                message = "尚未绑定校园",
            )
            return
        }
        if (_state.value.loading) return
        _state.value = _state.value.copy(
            loading = true,
            deviceType = type,
            message = "",
            selectedBuildingId = null,
            selectedBuildingName = null,
            floors = emptyList(),
            floorsLoaded = false,
            selectedFloorId = null,
            selectedFloorName = null,
        )
        scope.launch {
            when (val result = account.buildings(schoolId, type)) {
                is WeilaiResult.Err -> _state.value = _state.value.copy(
                    loading = false,
                    buildingsLoaded = true,
                    buildings = emptyList(),
                    message = result.error.describe(),
                )
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    loading = false,
                    buildingsLoaded = true,
                    buildings = result.value,
                )
            }
        }
    }

    /**
     * 选中楼栋，加载其楼层，并立即按该楼栋过滤设备。
     *
     * ## 与官方 App 的层级对齐
     *
     * 原 App 的路径是 `/building` → `/floor` → `/choose-device` 三级下钻：
     * 选楼栋后进楼层页，选楼层后进设备页。这里用同一套顺序，
     * 但保留「只看楼栋不过滤楼层」这一档 —— 用户可能只想看整栋。
     *
     * 楼栋切换时会清空楼层选择，避免出现「B 栋 + A 栋的 3 层」这种组合。
     *
     * @param building 选中的楼栋；null 表示取消选择（回到全部设备）。
     */
    fun selectBuilding(building: AccountRepository.NamedItem?) {
        if (building == null) {
            _state.value = _state.value.copy(
                selectedBuildingId = null,
                selectedBuildingName = null,
                floors = emptyList(),
                floorsLoaded = false,
                floorsLoading = false,
                selectedFloorId = null,
                selectedFloorName = null,
            )
            loadDevices(_state.value.deviceType)
            return
        }
        val schoolId = _state.value.profile?.schoolId.orEmpty()
        _state.value = _state.value.copy(
            selectedBuildingId = building.id,
            selectedBuildingName = building.name,
            floors = emptyList(),
            floorsLoaded = false,
            floorsLoading = true,
            floorsError = null,
            selectedFloorId = null,
            selectedFloorName = null,
            message = "",
        )
        // 先按楼栋过滤一次设备，楼层还没到也能看到整栋。
        loadDevices(_state.value.deviceType)
        if (schoolId.isBlank()) {
            _state.value = _state.value.copy(floorsLoading = false, floorsLoaded = true)
            return
        }
        val version = sessionVersion
        scope.launch {
            val result = account.floors(schoolId, building.id, _state.value.deviceType)
            if (!isCurrentSession(version)) return@launch
            // 期间用户可能又换了楼栋：结果作废。
            if (_state.value.selectedBuildingId != building.id) return@launch
            when (result) {
                is WeilaiResult.Err -> _state.value = _state.value.copy(
                    floorsLoading = false,
                    floorsLoaded = true,
                    floors = emptyList(),
                    floorsError = result.error.describe(),
                )
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    floorsLoading = false,
                    floorsLoaded = true,
                    floors = result.value,
                    floorsError = null,
                )
            }
        }
    }

    /**
     * 选中楼层并刷新设备列表。
     *
     * 需要先选楼栋 —— 楼层 id 只在所属楼栋下有语义。
     *
     * @param floor 选中的楼层；null 表示「该楼栋全部楼层」。
     */
    fun selectFloor(floor: AccountRepository.NamedItem?) {
        if (floor != null && _state.value.selectedBuildingId == null) return
        _state.value = _state.value.copy(
            selectedFloorId = floor?.id,
            selectedFloorName = floor?.name,
        )
        loadDevices(_state.value.deviceType)
    }

    /** 回到「全部设备」：清空楼栋与楼层选择。 */
    fun clearLocationFilter() {
        _state.value = _state.value.copy(
            selectedBuildingId = null,
            selectedBuildingName = null,
            floors = emptyList(),
            floorsLoaded = false,
            floorsLoading = false,
            floorsError = null,
            selectedFloorId = null,
            selectedFloorName = null,
        )
        loadDevices(_state.value.deviceType)
    }

    /**
     * 看整栋：保留楼栋，跳过楼层。
     *
     * 楼栋页允许「不选楼层直接看整栋」—— 用户可能只想整栋扫一眼。
     * 这时 [selectedFloorId] 保持 null，但要把 [floorsLoaded] 视为
     * 已完成，否则界面会认为还没走完二级、继续显示楼层选择。
     */
    fun showWholeBuilding() {
        if (_state.value.selectedBuildingId == null) return
        _state.value = _state.value.copy(
            selectedFloorId = null,
            selectedFloorName = null,
            floorsLoaded = true,
        )
        loadDevices(_state.value.deviceType)
    }

    /** 加载最近订单，同时刷新账单汇总。 */
    fun loadOrders() {
        if (_state.value.loading) return
        val version = sessionVersion
        _state.value = _state.value.copy(loading = true, message = "")
        scope.launch {
            val page = orders.page(page = 1, pageSize = 20)
            // 会话已切换：这份结果属于上一个账号，直接丢弃。
            if (!isCurrentSession(version)) return@launch
            when (page) {
                is WeilaiResult.Err -> _state.value = _state.value.copy(
                    loading = false,
                    ordersLoaded = true,
                    orders = emptyList(),
                    bill = OrderStats.BillSummary(),
                    message = page.error.describe(),
                )
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    loading = false,
                    ordersLoaded = true,
                    orders = page.value.orders,
                    orderTotal = page.value.total,
                    bill = OrderStats.summarize(page.value.orders),
                )
            }
        }
    }

    // ---- W04 设备详情 ----

    private var detailRequest = 0

    /**
     * 打开设备详情。
     *
     * **必须先清掉上一台的待确认启动**：否则在 A 选好计费模式、没点确认就
     * 切到 B，B 的详情页会显示「即将启动：A 的模式」的确认按钮，
     * 用户一点就给 A 下单了 —— 这是会真扣错钱的路径。
     *
     * @param deviceCode 设备编码。
     */
    fun openDevice(deviceCode: String) {
        val request = ++detailRequest
        val session = sessionVersion
        _state.value = _state.value.copy(
            detailLoading = true,
            detail = null,
            detailError = null,
            detailFavorited = favorites.contains(deviceCode),
            detailInServiceTime = null,
            pendingStart = null,
        )
        scope.launch {
            val result = detail.detail(deviceCode)
            if (request != detailRequest || !isCurrentSession(session)) return@launch
            when (result) {
                is WeilaiResult.Err -> _state.value = _state.value.copy(
                    detailLoading = false,
                    detailError = result.error.describe(),
                )
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    detailLoading = false,
                    detail = result.value,
                    // 模式查询失败时详情里带原因，界面单独提示，不覆盖全局。
                    detailError = result.value.modesError,
                )
            }
            // 服务时间单独查，失败静默（未知即可，不误报）。
            val service = support.checkServiceTime(deviceCode)
            if (request != detailRequest || !isCurrentSession(session)) return@launch
            when (service) {
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    detailInServiceTime = service.value,
                )
                is WeilaiResult.Err -> _state.value = _state.value.copy(
                    detailInServiceTime = null,
                )
            }
        }
    }

    /** 关闭详情。 */
    fun closeDevice() {
        detailRequest++
        _state.value = _state.value.copy(
            detail = null,
            detailLoading = false,
            detailError = null,
            pendingStart = null,
            detailFavorited = false,
            detailInServiceTime = null,
        )
    }

    // ---- W07 常用设备 ----

    /**
     * 收藏 / 取消收藏当前详情里的设备。
     *
     * 只存编码与展示快照，不存状态。重复点即切换。
     */
    fun toggleFavorite() {
        val current = _state.value.detail ?: return
        val code = current.device.deviceCode ?: return
        val nowFavorite = if (favorites.contains(code)) {
            favorites.remove(code)
            false
        } else {
            favorites.add(code, current.device.type, current.device.location)
            true
        }
        _state.value = _state.value.copy(
            favorites = favorites.list(),
            detailFavorited = nowFavorite,
            message = if (nowFavorite) "已加入常用设备" else "已移出常用设备",
        )
    }

    /**
     * 移除一条收藏。
     * @param deviceCode 设备编码。
     */
    fun removeFavorite(deviceCode: String) {
        favorites.remove(deviceCode)
        _state.value = _state.value.copy(favorites = favorites.list())
    }

    // ---- W06 使用控制 ----

    /**
     * 第一步：把一次启动放进待确认槽位。
     *
     * **不调接口**。用户必须在界面上看到设备、模式、金额后点确认，
     * 才会走 [confirmStart]。这是文档「启动必须由用户明确发起」的落地。
     *
     * @param deviceCode 设备编码。
     * @param workMode 选中的计费模式。
     */
    fun prepareStart(deviceCode: String, workMode: WorkMode) {
        val current = _state.value.detail
        if (current != null && !detail.canStart(current.device)) {
            _state.value = _state.value.copy(
                message = detail.startBlockReason(current.device) ?: "设备当前不可用",
            )
            return
        }
        // 服务端明确说「不在服务时间内」时，先拦下来；未知则放行由服务端判定。
        if (_state.value.detailInServiceTime == false) {
            _state.value = _state.value.copy(message = "当前不在设备服务时间内，无法启动")
            return
        }
        _state.value = _state.value.copy(
            pendingStart = PendingStart(deviceCode, workMode, workMode.priceMinor),
        )
    }

    /** 取消待确认的启动。 */
    fun cancelStart() {
        _state.value = _state.value.copy(pendingStart = null)
    }

    /**
     * 第二步：用户确认后真正下单。**会真实扣费。**
     */
    fun confirmStart() {
        val pending = _state.value.pendingStart ?: return
        // 双重核对：待确认的设备和当前详情必须是同一台。
        // 防止「在 A 选模式 → 切到 B → 点确认」时给 A 下单。
        val currentCode = _state.value.detail?.device?.deviceCode
        if (currentCode != pending.deviceCode) {
            _state.value = _state.value.copy(
                pendingStart = null,
                message = "设备已切换，请重新选择计费模式",
            )
            return
        }
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "", pendingStart = null)
        scope.launch {
            when (val outcome = usage.createOrder(pending.deviceCode, pending.workMode.id)) {
                is StartOutcome.Started -> {
                    val usable = com.water.widget.plugin.weilai.util.OrderNo.isUsable(outcome.orderNo)
                    _state.value = _state.value.copy(
                        loading = false,
                        message = if (usable) {
                            "已创建订单 ${outcome.orderNo}，请选择支付方式完成支付"
                        } else {
                            "服务端未返回有效订单号，无法进入收银台。请到订单列表核对"
                        },
                    )
                    // 设备订单同样要先支付才能出水/启动。占位串不算订单号，
                    // 拿它调收银台只会得到「订单不存在」。
                    if (usable) {
                        openCashier(outcome.orderNo, PayScene.DEVICE)
                    }
                }
                is StartOutcome.Rejected -> _state.value = _state.value.copy(
                    loading = false,
                    message = outcome.reason,
                )
                is StartOutcome.Unconfirmed -> _state.value = _state.value.copy(
                    loading = false,
                    // 关键：不自动重试，提示用户去查订单。
                    message = outcome.reason,
                )
            }
        }
    }

    /**
     * 结束使用。
     * @param orderNo 订单号。
     */
    fun completeOrder(orderNo: String) {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "")
        scope.launch {
            when (val result = usage.complete(orderNo)) {
                is WeilaiResult.Err -> applyError(result.error)
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    loading = false,
                    message = "已结束使用",
                )
            }
            loadOrders()
        }
    }

    /**
     * 暂停 / 继续。
     *
     * 服务端是同一个接口（`pauseOrRestartDrinkBathOrder`），切换语义由
     * 当前状态决定，所以这里不区分动作，统一叫「暂停/继续」。
     *
     * @param orderNo 订单号。
     */
    fun pauseOrder(orderNo: String) {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "")
        scope.launch {
            when (val result = usage.pause(orderNo)) {
                is WeilaiResult.Err -> applyError(result.error)
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    loading = false,
                    message = "已切换暂停/继续状态",
                )
            }
            loadOrders()
        }
    }

    /**
     * 取消订单。
     * @param orderNo 订单号。
     */
    fun cancelOrder(orderNo: String) {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "")
        scope.launch {
            when (val result = usage.cancel(orderNo)) {
                is WeilaiResult.Err -> applyError(result.error)
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    loading = false,
                    message = "订单已取消",
                )
            }
            loadOrders()
        }
    }

    // ---- W09 充值 ----

    /** 加载学校充值档位。 */
    fun loadRecharge() {
        val schoolId = _state.value.profile?.schoolId.orEmpty()
        if (schoolId.isBlank()) {
            _state.value = _state.value.copy(
                rechargeLoaded = true,
                rechargeError = "尚未绑定校园，无法查询充值档位",
            )
            return
        }
        if (_state.value.rechargeLoading) return
        _state.value = _state.value.copy(rechargeLoading = true, rechargeError = null)
        scope.launch {
            when (val result = wallet.rechargeSettings(schoolId)) {
                is WeilaiResult.Err -> _state.value = _state.value.copy(
                    rechargeLoading = false,
                    rechargeLoaded = true,
                    rechargeError = result.error.describe(),
                )
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    rechargeLoading = false,
                    rechargeLoaded = true,
                    rechargeSettings = result.value,
                    rechargeError = null,
                )
            }
        }
    }

    /**
     * 第一步：把充值档位放进待确认槽位，**不调下单接口**。
     * @param config 用户选中的档位。
     */
    fun prepareRecharge(config: RechargeConfig) {
        _state.value = _state.value.copy(pendingRecharge = config)
    }

    /** 取消待确认的充值。 */
    fun cancelRecharge() {
        _state.value = _state.value.copy(pendingRecharge = null)
    }

    /**
     * 第二步：用户确认后创建充值单。
     *
     * **只创建订单，不发起支付**；支付必须回官方 App 完成。
     * 结果超时同样不重试。
     */
    fun confirmRecharge() {
        val config = _state.value.pendingRecharge ?: return
        val profile = _state.value.profile
        if (profile == null) {
            _state.value = _state.value.copy(message = "账号信息未加载，请先刷新")
            return
        }
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "", pendingRecharge = null)
        scope.launch {
            when (val outcome = wallet.createRecharge(config, profile.userId, profile.schoolId)) {
                is RechargeOutcome.Created -> {
                    val usable = com.water.widget.plugin.weilai.util.OrderNo.isUsable(outcome.orderNo)
                    _state.value = _state.value.copy(
                        loading = false,
                        message = if (usable) {
                            "充值单已创建（订单 ${outcome.orderNo}），请选择支付方式"
                        } else {
                            "服务端未返回有效订单号，无法进入收银台。请到钱包流水核对"
                        },
                    )
                    // 下单成功后直接进收银台：查支付方式。占位串不算订单号。
                    if (usable) {
                        openCashier(outcome.orderNo, PayScene.CHARGE)
                    }
                }
                is RechargeOutcome.Rejected -> _state.value = _state.value.copy(
                    loading = false,
                    message = outcome.reason,
                )
                is RechargeOutcome.Unconfirmed -> _state.value = _state.value.copy(
                    loading = false,
                    message = outcome.reason,
                )
            }
        }
    }

    // ---- W09 收银台 ----

    /**
     * 打开收银台：查这笔订单可用的支付方式，并顺手查一次当前支付状态。
     *
     * @param orderNo 订单号。
     * @param useScene 支付场景，见 [PayScene]。
     */
    fun openCashier(orderNo: String, useScene: String) {
        if (orderNo.isBlank()) return
        val schoolId = _state.value.profile?.schoolId.orEmpty()
        _state.value = _state.value.copy(
            payingOrderNo = orderNo,
            payingScene = useScene,
            payMethods = emptyList(),
            payMethodsLoaded = false,
            payLaunch = null,
            payState = null,
            paidOrderNo = null,
            message = "",
        )
        scope.launch {
            // 先查当前状态，可能这笔单其实已经付过了。
            when (val state = payments.orderPayState(orderNo, useScene)) {
                is WeilaiResult.Ok -> _state.value = _state.value.copy(payState = state.value)
                is WeilaiResult.Err -> Unit
            }
            when (val result = payments.methods(schoolId, useScene, orderNo)) {
                is WeilaiResult.Err -> _state.value = _state.value.copy(
                    payMethodsLoaded = true,
                    payMethods = emptyList(),
                    message = result.error.describe(),
                )
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    payMethodsLoaded = true,
                    payMethods = result.value,
                )
            }
        }
    }

    /** 关闭收银台。 */
    fun closeCashier() {
        _state.value = _state.value.copy(
            payingOrderNo = null,
            payingScene = "",
            payMethods = emptyList(),
            payMethodsLoaded = false,
            payLaunch = null,
            payState = null,
            payPolling = false,
            paidOrderNo = null,
        )
    }

    /**
     * 发起支付。**会真实扣款或拉起支付渠道。**
     *
     * 调用方必须先让用户明确点选支付方式；本方法不自动选。
     *
     * @param method 用户选中的支付方式。
     */
    fun startPay(method: PaymentMethod) {
        val orderNo = _state.value.payingOrderNo ?: return
        val scene = _state.value.payingScene
        if (!method.supported) {
            _state.value = _state.value.copy(
                message = method.unsupportedReason ?: "该支付方式不可用",
            )
            return
        }
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "", payLaunch = null)
        scope.launch {
            val launch = payments.launch(orderNo, method.payFn, scene)
            _state.value = _state.value.copy(loading = false, payLaunch = launch)
            when (launch) {
                is PayLaunch.PaidByBalance -> {
                    _state.value = _state.value.copy(
                        message = "余额支付成功",
                        paidOrderNo = orderNo,
                        payState = OrderPayState.fromServer(5),
                    )
                    loadLedger()
                    loadRecharge()
                }
                is PayLaunch.Rejected -> _state.value = _state.value.copy(message = launch.reason)
                is PayLaunch.NeedWechat -> _state.value = _state.value.copy(message = launch.reason)
                is PayLaunch.Unconfirmed -> {
                    _state.value = _state.value.copy(message = launch.reason)
                    // 结果未知：只查一次状态，不重试支付。
                    pollPayState(attempts = 1)
                }
                is PayLaunch.Dialog -> _state.value = _state.value.copy(message = launch.message)
                is PayLaunch.NeedAlipay, is PayLaunch.NeedWeb -> {
                    // 界面负责真正拉起；拉起后由界面调用 [onPayReturn] 触发轮询。
                    _state.value = _state.value.copy(message = "已发起支付，完成后请返回本页")
                }
            }
        }
    }

    /**
     * 用户从支付宝/收银台回到插件后调用，开始轮询支付结果。
     */
    fun onPayReturn() {
        val orderNo = _state.value.payingOrderNo ?: return
        if (_state.value.paidOrderNo == orderNo) return
        pollPayState(attempts = POLL_ATTEMPTS)
    }

    /**
     * 轮询支付结果。
     *
     * 节奏与次数照原 App：每 2 秒一次，最多 10 次。**超时不等于失败**，
     * 到点没确认就明确告诉用户「结果未知，请稍后核对」，不重试支付。
     *
     * @param attempts 本次轮询次数上限。
     */
    fun pollPayState(attempts: Int = POLL_ATTEMPTS) {
        val orderNo = _state.value.payingOrderNo ?: return
        val scene = _state.value.payingScene
        if (_state.value.payPolling) return
        _state.value = _state.value.copy(payPolling = true)
        scope.launch {
            var paid = false
            var last: OrderPayState? = null
            for (index in 0 until attempts) {
                when (val result = payments.orderPayState(orderNo, scene)) {
                    is WeilaiResult.Ok -> {
                        last = result.value
                        _state.value = _state.value.copy(payState = result.value)
                        if (result.value.paid) {
                            paid = true
                            break
                        }
                    }
                    is WeilaiResult.Err -> Unit
                }
                if (index < attempts - 1) {
                    kotlinx.coroutines.delay(POLL_INTERVAL_MS)
                }
            }
            _state.value = if (paid) {
                _state.value.copy(
                    payPolling = false,
                    paidOrderNo = orderNo,
                    message = "支付成功",
                )
            } else {
                _state.value.copy(
                    payPolling = false,
                    message = "暂未查到支付结果（${last?.label ?: "状态未知"}）。" +
                        "请稍后在订单里核对，不要重复支付",
                )
            }
            if (paid) {
                loadLedger()
                loadRecharge()
            }
        }
    }

    /** 界面已消费掉一次支付落地指示（拉起完支付宝/WebView 后调用）。 */
    fun consumePayLaunch() {
        _state.value = _state.value.copy(payLaunch = null)
    }

    /**
     * 支付渠道拉起失败（如未装支付宝）。
     *
     * @param reason 失败原因。
     */
    fun onPayLaunchFailed(reason: String) {
        _state.value = _state.value.copy(message = reason)
    }

    // ---- W10 账单 / 流水 ----

    /**
     * 加载余额流水。
     * @param direction 0 全部、1 收入、2 支出。
     */
    fun loadLedger(direction: Int = 0) {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "")
        scope.launch {
            when (val result = wallet.ledger(page = 1, pageSize = 20, direction = direction)) {
                is WeilaiResult.Err -> _state.value = _state.value.copy(
                    loading = false,
                    ledgerLoaded = true,
                    ledger = emptyList(),
                    message = result.error.describe(),
                )
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    loading = false,
                    ledgerLoaded = true,
                    ledger = result.value.entries,
                    ledgerTotal = result.value.total,
                )
            }
        }
    }

    // ---- W11 帮助 / W05 服务时间 ----

    /** 加载常见问题。 */
    fun loadFaq() {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "")
        scope.launch {
            when (val result = support.faq()) {
                is WeilaiResult.Err -> _state.value = _state.value.copy(
                    loading = false,
                    faqLoaded = true,
                    faq = emptyList(),
                    message = result.error.describe(),
                )
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    loading = false,
                    faqLoaded = true,
                    faq = result.value,
                )
            }
        }
    }

    /** 官方客服说明文本。 */
    fun supportHint(): String = support.officialSupportHint()

    /**
     * 加载服务时间（W05 只读展示）。
     * @param type 设备类型。
     */
    fun loadServiceTimes(type: DeviceType = _state.value.deviceType) {
        val schoolId = _state.value.profile?.schoolId.orEmpty()
        if (schoolId.isBlank()) {
            _state.value = _state.value.copy(
                serviceTimesLoaded = true,
                serviceTimes = emptyList(),
                message = "尚未绑定校园",
            )
            return
        }
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "")
        scope.launch {
            when (val result = support.serviceTimes(schoolId, type)) {
                is WeilaiResult.Err -> _state.value = _state.value.copy(
                    loading = false,
                    serviceTimesLoaded = true,
                    serviceTimes = emptyList(),
                    message = result.error.describe(),
                )
                is WeilaiResult.Ok -> _state.value = _state.value.copy(
                    loading = false,
                    serviceTimesLoaded = true,
                    serviceTimes = result.value,
                )
            }
        }
    }

    // ---- W12 消息 ----

    /** 加载消息与未读数。 */
    fun loadMessages() {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "")
        scope.launch {
            val page = messages.page(page = 1, pageSize = 20)
            val unread = messages.unread()
            val unreadValue = unread.valueOrNull()
            _state.value = when (page) {
                is WeilaiResult.Err -> _state.value.copy(
                    loading = false,
                    messagesLoaded = true,
                    message = page.error.describe(),
                )
                is WeilaiResult.Ok -> _state.value.copy(
                    loading = false,
                    messagesLoaded = true,
                    messages = page.value.messages,
                    unreadCount = unreadValue?.total ?: 0,
                    unreadBuckets = unreadValue?.buckets ?: emptyList(),
                )
            }
        }
    }

    /**
     * 标记单条消息已读。
     *
     * 成功后**只更新本地那一条的 readStatus**，不重拉整页 ——
     * 一次点击不该触发一次全量请求。
     *
     * @param id 消息主键。
     */
    fun markMessageRead(id: String) {
        if (id.isBlank()) return
        scope.launch {
            when (val result = messages.markRead(id)) {
                is WeilaiResult.Err -> _state.value = _state.value.copy(
                    message = result.error.describe(),
                )
                is WeilaiResult.Ok -> {
                    val updated = _state.value.messages.map { item ->
                        if (item.id == id) item.copy(readStatus = 1) else item
                    }
                    // 未读总数减一（不低于 0），并同步刷新未读桶。
                    val unread = messages.unread().valueOrNull()
                    _state.value = _state.value.copy(
                        messages = updated,
                        unreadCount = unread?.total
                            ?: (_state.value.unreadCount - 1).coerceAtLeast(0),
                        unreadBuckets = unread?.buckets ?: _state.value.unreadBuckets,
                    )
                }
            }
        }
    }

    /** 全部标记已读。 */
    fun markAllMessagesRead() {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, message = "")
        scope.launch {
            when (val result = messages.markAllRead()) {
                is WeilaiResult.Err -> applyError(result.error)
                is WeilaiResult.Ok -> {
                    val updated = _state.value.messages.map { it.copy(readStatus = 1) }
                    _state.value = _state.value.copy(
                        loading = false,
                        messages = updated,
                        unreadCount = 0,
                        unreadBuckets = emptyList(),
                        message = "已全部标记为已读",
                    )
                }
            }
        }
    }

    /** 页面销毁时释放。 */
    fun dispose() {
        scope.cancel()
    }

    private companion object {
        /** 轮询次数，与反编译 `cmp x4, #0xa` 对齐。 */
        const val POLL_ATTEMPTS = 10

        /** 轮询间隔，原 App 每 2 秒一次。 */
        const val POLL_INTERVAL_MS = 2_000L
    }
}
