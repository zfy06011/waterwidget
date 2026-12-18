package com.water.widget.flutter

import android.content.Context
import android.os.SystemClock
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.auth.LoginRepository
import com.water.widget.plugin.weilai.auth.SessionStore
import com.water.widget.plugin.weilai.model.*
import com.water.widget.plugin.weilai.repository.*
import com.water.widget.plugin.weilai.util.OrderNo
import com.water.widget.wplug.WplugOfficial
import java.util.UUID
import kotlinx.coroutines.delay

/** No Activity owns a device or a bill. A price confirmation is single-use and scoped to the current account. */
internal class CampusModule(private val context: Context, private val screens: ModuleSystemScreens) : ModuleBackend {
    private val session = SessionStore(context)
    private val client = WeilaiApiClient(enabled={WplugOfficial.enabled(context,WplugOfficial.WEILAI)}, tokenProvider={session.read()?.token})
    private val accounts = AccountRepository(client)
    private val devices = DeviceRepository(client)
    private val usage = UsageRepository(client)
    private val detail = DeviceDetailRepository(devices,usage)
    private val hours = SupportRepository(client)
    private val wallet = WalletRepository(client)
    private val payments = PaymentRepository(client)
    private val orders = OrderRepository(client)
    private val favorites = FavoriteStore(context)
    private val pending = context.getSharedPreferences("observatory.campus.orders",Context.MODE_PRIVATE)
    private data class Recharge(val config: RechargeConfig, val userId: String, val schoolId: String)
    private data class Quote(val key:String,val owner:String,val route:String,val item:String,val mode:String,
        val price:Long,val label:String,val scene:String,val expires:Long, val recharge: Recharge? = null)
    private var quote: Quote? = null

    private fun clearTransient() {
        quote = null
        sms = null
        campusSchools.clear()
        deviceLists.clear()
    }
    private fun slot(owner:String,scene:String) = UUID.nameUUIDFromBytes(("$owner/$scene").toByteArray()).toString()
    private fun checkedOwner(owner:String) {
        check(session.read()?.phone==owner && WplugOfficial.enabled(context,WplugOfficial.WEILAI)) { "账号或插件状态已改变，请重新打开模块" }
    }

    private suspend fun run(a:ModuleInput, owner:String):PageData = when(a.op){
        "device","favorite" -> device(a)
        "quote" -> {
            val q=resolveQuote(a.route,a.need("item"),a.text("mode"),owner)
            quote=q
            val marker = pending.getString("${slot(owner,q.scene)}/creating", null)
            page(q.label,"费用确认",listOf(row("预计支付",value="¥"+DeviceOrder.formatMinor(q.price)),row("项目",value=q.label))) +
                mapOf("ticket" to q.key,"amount" to DeviceOrder.formatMinor(q.price), "unresolved" to marker)
        }
        "commit" -> commit(a,owner)
        "pending" -> {
            a.at("weilai/recharge", "weilai/wallet", "weilai/orders", "weilai/control")
            val scene=if(a.route in setOf("weilai/recharge","weilai/wallet"))PayScene.CHARGE else PayScene.DEVICE
            val id = slot(owner, scene)
            val orders = pendingOrders(id)
            mapOf("order" to orders.lastOrNull(), "orders" to orders, "scene" to scene,
                "unresolved" to pending.getString("$id/creating", null))
        }
        "cashier","pay","payStatus" -> cashier(a,owner)
        "order","pause","finish","cancelOrder" -> order(a,owner)
        else -> error("未知校园操作")
    }

    private suspend fun device(a:ModuleInput):PageData{
        a.at("weilai/scan","weilai/devices","weilai/favorites")
        val code=a.need("item")
        val data=detail.detail(code).requireData()
        val d=data.device
        check(d.deviceCode==code) { "返回的设备编号与所选设备不一致" }
        if(a.op=="favorite"){
            val saved = if (favorites.contains(code)) favorites.remove(code) else favorites.add(code, d.type, d.location)
            if (!saved) throw BackendFailure("storage_failed", "常用设备保存失败，请刷新核对")
        }
        val serviceTime=hours.checkServiceTime(code).valueOrNull()
        return page(d.name,"计费模式",data.workModes.map { row(it.displayName,it.durationText,"¥"+it.priceYuan,it.id) },
            listOfNotNull(d.location,d.state.label, code).joinToString(" · ")) +
            mapOf("favorite" to favorites.contains(code),"canStart" to (detail.canStart(d)&&serviceTime!=false),
                "reason" to (detail.startBlockReason(d) ?: if(serviceTime==false)"当前不在服务时间内" else data.modesError))
    }

    private suspend fun resolveQuote(route:String,item:String,mode:String,owner:String):Quote {
        checkedOwner(owner)
        val key=UUID.randomUUID().toString()
        val expires=SystemClock.elapsedRealtime()+120_000
        if(route=="weilai/recharge"){
            val profile=accounts.profile().requireData()
            val settings=wallet.rechargeSettings(profile.schoolId).requireData()
            check(settings.rechargeEnabled) { "学校暂未开放充值" }
            val config=settings.configs.firstOrNull { it.id==item } ?: error("充值档位已变更")
            val price=config.payAmountMinor ?: error("服务端未返回支付金额")
            check(price>=0) { "无效的充值金额" }
            return Quote(key,owner,route,item,"",price,config.displayText,PayScene.CHARGE,expires,
                Recharge(config, profile.userId, profile.schoolId))
        }
        check(route in setOf("weilai/scan","weilai/devices","weilai/favorites")) { "未知设备入口" }
        val d=detail.detail(item).requireData()
        check(d.device.deviceCode==item && detail.canStart(d.device)) { detail.startBlockReason(d.device) ?: "设备已变更" }
        check(hours.checkServiceTime(item).valueOrNull()!=false) { "当前不在服务时间内" }
        val m=d.workModes.firstOrNull { it.id==mode } ?: error("计费模式已变更")
        val price=m.priceMinor ?: error("缺少价格，无法确认订单")
        check(price>=0) { "设备价格无效" }
        return Quote(key,owner,route,item,mode,price,"${d.device.name} · ${m.displayName} · ${m.durationText}",PayScene.DEVICE,expires)
    }
    private fun pendingOrders(id: String): List<String> {
        val latest = pending.getString(id, null)
        val orders = pending.getStringSet("$id/orders", emptySet()).orEmpty()
        return (orders.filterNot { it == latest } + listOfNotNull(latest)).filter(OrderNo::isUsable)
    }

    private suspend fun commit(a:ModuleInput,owner:String):PageData{
        val old = quote ?: throw BackendFailure("order_unconfirmed", "本次确认已使用，请核对订单")
        if (old.key != a.need("ticket") || old.owner != owner || old.route != a.route ||
            old.expires <= SystemClock.elapsedRealtime()
        ) {
            throw BackendFailure("quote_expired", "费用确认已失效，请重新获取费用")
        }
        quote=null
        val fresh=resolveQuote(old.route,old.item,old.mode,owner)
        if (fresh.price != old.price || fresh.label != old.label || fresh.recharge != old.recharge ||
            SystemClock.elapsedRealtime() >= old.expires) {
            throw BackendFailure("quote_expired", "费用或设备信息已变更，请重新确认")
        }
        val id = slot(owner, old.scene)
        val marker = "$id/creating"
        val previous = pending.getString(marker, null)
        if (previous != null && a.text("acknowledged") != previous) {
            throw BackendFailure("order_unconfirmed", "上次下单结果待核对，请先查看订单或钱包")
        }
        checkedOwner(owner)
        if (!pending.edit().putString(marker, old.key).commit()) {
            throw BackendFailure("order_rejected", "无法保存待核对记录，本次未提交")
        }
        fun reject(reason: String): Nothing {
            val editor = pending.edit()
            if (previous == null) editor.remove(marker) else editor.putString(marker, previous)
            editor.commit()
            throw BackendFailure("order_rejected", reason)
        }
        val recharge = fresh.recharge
        val orderNo=if(recharge != null){
            when(val r=wallet.createRecharge(recharge.config,recharge.userId,recharge.schoolId)){
                is RechargeOutcome.Created -> r.orderNo
                is RechargeOutcome.Rejected -> reject(r.reason)
                is RechargeOutcome.Unconfirmed -> throw BackendFailure("order_unconfirmed", r.reason)
            }
        } else {
            when(val r=usage.createOrder(old.item,old.mode)){
                is StartOutcome.Started -> r.orderNo
                is StartOutcome.Rejected -> reject(r.reason)
                is StartOutcome.Unconfirmed -> throw BackendFailure("order_unconfirmed", r.reason)
            }
        }
        if (!OrderNo.isUsable(orderNo)) {
            throw BackendFailure("order_unconfirmed", "服务未返回有效订单号，请到订单或钱包核对")
        }
        val saved = pending.edit().remove(marker).putString(id, orderNo)
            .putStringSet("$id/orders", pendingOrders(id).toSet() + orderNo)
            .putString("$id/receipt/$orderNo", DeviceOrder.formatMinor(old.price)).commit()
        if (!saved) throw BackendFailure("order_unconfirmed", "订单 $orderNo 已创建，保存失败，请核对订单")
        return mapOf("order" to orderNo,"scene" to old.scene,"message" to "订单已创建")
    }
    private suspend fun order(a:ModuleInput,owner:String):PageData{
        a.at("weilai/orders","weilai/control")
        val number=a.need("item")
        val o=orders.page(a.number("page",1).coerceAtLeast(1)).requireData().orders.firstOrNull { it.orderNo==number }
            ?: error("当前账号的这页订单中没有该记录，请刷新列表")
        val active = o.status != OrderStatus.UNKNOWN && o.status !in OrderStatus.terminals
        if(a.op!="order"){
            check(active) { "当前订单状态不允许操作，请刷新核对" }
            checkedOwner(owner)
            val result=when(a.op){
                "pause" -> usage.pause(number)
                "finish" -> usage.complete(number)
                "cancelOrder" -> usage.cancel(number)
                else -> error("未知订单操作")
            }
            result.requireData()
            return feedback("请求已受理，请刷新核对订单状态")
        }
        return page(o.deviceName ?: o.deviceCode ?: "设备订单","订单明细",listOf(
            row("订单号",value=number),row("设备编号",value=o.deviceCode),row("计费模式",value=o.workModeName),
            row("金额",value="¥"+o.amountYuan),row("订单状态",value=o.status.label),row("支付状态",value=o.paymentStatus.label)))+
            mapOf("active" to active,"payable" to (active && o.paymentStatus==PaymentStatus.UNPAID))
    }

    private suspend fun cashier(a:ModuleInput,owner:String):PageData{
        val number=a.need("item")
        val scene=a.need("scene")
        when (scene) {
            PayScene.CHARGE -> a.at("weilai/recharge", "weilai/wallet")
            PayScene.DEVICE -> a.at("weilai/scan", "weilai/devices", "weilai/favorites", "weilai/orders", "weilai/control")
            else -> throw BackendFailure("invalid_input", "未知支付场景")
        }
        if (!OrderNo.isUsable(number)) throw BackendFailure("invalid_input", "无效的订单编号")
        val id=slot(owner,scene)
        val tracked=pending.contains("$id/receipt/$number")
        if(!tracked){
            check(scene==PayScene.DEVICE && a.route in setOf("weilai/orders","weilai/control") &&
                orders.page(a.number("page",1).coerceAtLeast(1)).requireData().orders.any { it.orderNo==number }) { "订单与当前账号不匹配" }
        }
        val hold="$id/check/$number"
        val initial=payments.orderPayState(number,scene).requireData()
        fun statusPage(state:OrderPayState):PageData{
            if (state.paid || state.orderStatus == 12) {
                val remaining = pendingOrders(id) - number
                pending.edit().remove(hold).putString(id, remaining.lastOrNull())
                    .putStringSet("$id/orders", remaining.toSet()).commit()
            } else if (a.op == "payStatus" && state.orderStatus == 0) {
                pending.edit().remove(hold).commit()
            }
            return page(state.label,"支付状态",listOf(row("订单号",value=number),row("状态",value=state.label))) +
                mapOf("paid" to state.paid,"closed" to (state.orderStatus==12),"retryable" to (state.orderStatus==0),"order" to number,"scene" to scene)
        }
        if (initial.orderStatus != 0 || initial.paid || a.op == "payStatus") return statusPage(initial)
        if(pending.getBoolean(hold,false))return statusPage(initial) + mapOf("submitted" to true,"caption" to "上次支付结果待核对，请先查询支付状态")
        val methods=payments.methods(accounts.profile().requireData().schoolId,scene,number).requireData()
        if(a.op=="cashier")return page(if(tracked)pending.getString("$id/receipt/$number",null)?.let { "¥$it" } ?: "订单收银台" else "订单收银台",
            "选择支付方式",methods.map { row(it.name,it.unsupportedReason, it.yktBalance,it.payFn) + ("enabled" to it.supported.toString()) },
            "订单 $number · ${initial.label}") + mapOf("paid" to false,"order" to number,"scene" to scene)
        val method=methods.firstOrNull { it.payFn==a.need("method") } ?: error("支付方式已变更")
        check(method.supported) { method.unsupportedReason ?: "该渠道不可用" }
        checkedOwner(owner)
        check(pending.edit().putBoolean(hold,true).commit()) { "无法保存待核对订单" }
        when(val launched=payments.launch(number,method.payFn,scene)){
            is PayLaunch.PaidByBalance -> return statusPage(OrderPayState.fromServer(5))
            is PayLaunch.Rejected -> {pending.edit().remove(hold).apply();error(launched.reason)}
            is PayLaunch.Unconfirmed -> return feedback(launched.reason)+("submitted" to true)
            is PayLaunch.Dialog -> {pending.edit().remove(hold).apply();return feedback(launched.message)}
            is PayLaunch.NeedWechat -> {pending.edit().remove(hold).apply();return feedback(launched.reason)}
            is PayLaunch.NeedAlipay,is PayLaunch.NeedWeb -> {
                try { screens.checkout(launched) } catch (e:android.content.ActivityNotFoundException) {
                    return feedback("未找到可用的支付应用，请核对订单") + ("submitted" to true)
                }
                checkedOwner(owner)
                repeat(3){ i ->
                    val state=payments.orderPayState(number,scene).valueOrNull()
                    if(state != null && (state.paid || state.orderStatus == 12)) return statusPage(state)
                    if(i<2)delay(1500)
                }
                return feedback("已返回收银台，支付结果待核对")+("submitted" to true)
            }
        }
    }

    override val plugin = ModulePlugin.CAMPUS
    private val messages = MessageRepository(client)
    private val login = LoginRepository(client, session)
    private var sms: Pair<String, String>? = null

    override fun session(): ModuleSession? {
        return session.read()?.let { ModuleSession(it.phone, it.savedAt) }
    }

    override fun ensureEnabled() {
        if (!WplugOfficial.enabled(context, WplugOfficial.WEILAI)) {
            throw BackendFailure("plugin_disabled", "请先启用蔚来校园")
        }
    }

    override suspend fun execute(input: ModuleInput, session: ModuleSession?): PageData = when (input.op) {
        "sendCode" -> {
            val phone = input.need("account").trim()
            sms = null
            sms = phone to login.sendCode(phone).requireData()
            feedback("验证码已发送")
        }
        "login" -> {
            val phone = input.need("account").trim()
            val key = sms?.takeIf { it.first == phone }?.second ?: error("请为当前手机号获取验证码")
            val previousPhone = this.session.read()?.phone
            login.login(phone, input.need("code").trim(), key).requireData()
            if (previousPhone != null && previousPhone != phone) favorites.clear()
            clearTransient()
            feedback("校园账号已登录")
        }
        "logout" -> {
            login.logout()
            favorites.clear()
            clearTransient()
            feedback("已退出校园账号")
        }
        "scan" -> {
            input.at("weilai/scan")
            mapOf("device" to screens.scan())
        }
        else -> run(input, checkNotNull(session).id)
    }

    private data class CampusAccount(val phone: String, val savedAt: Long)
    private data class DeviceListKey(
        val account: CampusAccount,
        val school: String,
        val type: DeviceType,
        val building: String,
    )
    // A successful manual refresh supersedes the school stored at sign-in for this session.
    private val campusSchools = CampusReadCache<CampusAccount, String>(1, null, SystemClock::elapsedRealtime)
    private val deviceLists = CampusReadCache<DeviceListKey, CampusDeviceFloors>(4, 45_000, SystemClock::elapsedRealtime)

    private suspend fun campusSchool(refresh: Boolean = false): Pair<CampusAccount, String> {
        val current = session.read() ?: error("请先登录蔚来校园")
        val key = CampusAccount(current.phone, current.savedAt)
        val boundSchool = campusSchools.get(key, refresh) {
            val stored = current.schoolId.takeIf { !refresh && it.isNotBlank() && it != "null" }
            stored ?: accounts.profile().requireData().schoolId.takeIf { it.isNotBlank() && it != "null" }
                ?: error("这个账号尚未绑定校园，请完成校园绑定后重试")
        }
        check(session.read()?.let { CampusAccount(it.phone, it.savedAt) } == key) { "账号已切换，请重新加载" }
        return key to boundSchool
    }

    override suspend fun read(request: FeatureQuery): PageData {
        val feature = request.address.feature
        val index = request.page
        val filter = request.filter
        val item = request.item
        val selection = request.selection
        val fresh = request.fresh
        return when (feature) {
            "buildings" -> {
                val (_, school) = campusSchool()
                val type = DeviceType.entries.find { it.name == filter } ?: DeviceType.WASHER
                page("选择楼栋","校园楼栋",accounts.buildings(school,type).requireData().map { row(it.name,id=it.id) })
            }
            "scan", "favorites" -> favorites.list().let { devices ->
                page(if (feature == "scan") "识别设备" else "${devices.size} 台设备", "常用设备", devices.map {
                    row(it.deviceCode, it.location, it.deviceType, it.deviceCode) }) }
            "devices" -> {
                val repo = devices
                if (item.isNotBlank()) {
                    val d = repo.byDeviceCode(item).requireData()
                    page(d.name, "设备信息", listOf(row("设备编号", value = d.deviceCode), row("位置", value = d.location),
                        row("状态", value = d.state.label), row("计费标准", value = d.priceDescription)))
                } else {
                    val type = DeviceType.entries.find { it.name == filter } ?: DeviceType.WASHER
                    val (identity, school) = campusSchool(fresh)
                    val key = DeviceListKey(identity, school, type, selection)
                    val list = deviceLists.get(key, fresh) {
                        val result = repo.list(type, school, selection.ifBlank { null }).requireData()
                        check(session.read()?.let { CampusAccount(it.phone, it.savedAt) } == identity) { "账号已切换，请重新加载" }
                        CampusDeviceFloors(result, DEVICE_PAGE_SIZE)
                    }
                    val actualPage = index.coerceIn(1, list.pages.size)
                    val rows = list.pages[actualPage - 1].map { (floor, device) ->
                        row(device.name, device.location, device.state.label, device.deviceCode) +
                            mapOf("buildingName" to floor.building, "floorName" to floor.label)
                    }
                    page("${list.count} 台设备", "附近设备", rows, type.label, list.pages.size) + ("page" to actualPage)
                }
            }
            "orders", "stats", "control" -> {
                val orders = this.orders.page(index).requireData()
                val selected = if (feature == "control") orders.orders.filter {
                    it.status !in com.water.widget.plugin.weilai.model.OrderStatus.terminals &&
                        it.status != com.water.widget.plugin.weilai.model.OrderStatus.UNKNOWN } else orders.orders
                if (feature == "stats") {
                    val stats = OrderStats.summarize(orders.orders)
                    page(stats.totalYuan, "按设备统计", stats.byDevice.map {
                        row(it.key, value = DeviceOrder.formatMinor(it.value))
                    }, "本页订单合计", orders.pages)
                } else page(if (feature == "control") "${selected.size} 项进行中" else "${orders.total} 笔订单",
                    "订单", selected.map { row(it.deviceName ?: it.deviceCode ?: "设备订单",
                        listOfNotNull(it.workModeName, it.status.label, it.orderNo).joinToString(" · "), it.amountYuan, it.orderNo) + mapOf("orderStatus" to it.status.name, "payStatus" to it.paymentStatus.name, "page" to index.toString()) }, pages = orders.pages)
            }
            "wallet" -> {
                val profile = accounts.profile().requireData()
                val ledger = wallet.ledger(index).requireData()
                page(profile.wallet.balanceYuan, "钱包流水", ledger.entries.map {
                    row(it.changeItem ?: it.direction.label, it.timestampDisplay, it.signedAmountYuan) }, "可用余额", ledger.pages)
            }
            "recharge" -> wallet.rechargeSettings(campusSchool().second).requireData().let { s ->
                page(if (s.rechargeEnabled) "选择充值金额" else "暂未开放充值", "充值档位", s.configs.map { row(it.displayText, id=it.id) }) + ("rechargeEnabled" to s.rechargeEnabled) }
            "messages" -> messages.page(index).requireData().let { p ->
                page("${p.total} 条消息", "校园消息", p.messages.map { row(it.title, it.body, it.timeText) }, pages = p.pages) }
            "account" -> accounts.profile().requireData().let { p ->
                page(p.nickname.ifBlank { "校园账号" }, "账号信息", listOf(row("学校", value = p.schoolName),
                    row("校园绑定", value = if (p.isBound) "已绑定" else "未绑定"))) }
            "support" -> page("客服帮助", "常见问题", hours.faq().requireData().map { row(it.problem, it.answer) })
            else -> error("未知校园页面")
        }
    }

}
