package com.water.widget.plugin.weilai.repository

import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.model.OrderPayState
import com.water.widget.plugin.weilai.model.PayLaunch
import com.water.widget.plugin.weilai.model.PaymentMethod
import org.json.JSONArray
import org.json.JSONObject

/**
 * W09 收银台（支付链路）。
 *
 * ## 四步链路（照原 App `payment_center_controller` 的顺序）
 *
 * ```
 * ① getByOrderNo            查订单与应付金额（轮询支付结果也用它）
 * ② listPaymentConfigForClient  查该学校可用的支付方式（拿 payFn）
 * ③ routingPay              下单支付，返回下一步动作
 * ④ getByOrderNo 轮询        确认是否到账
 * ```
 *
 * ## 为什么不能只调 routingPay
 *
 * `routingPay` 只是「发起」，服务端并不保证同步到账。原 App 的做法是
 * 发起后每 2 秒轮询 `getByOrderNo`，最多 10 次（`cmp x4, #0xa`）。
 * 本插件沿用这个节奏，且**超时不等于失败** —— 到点没确认就明确告诉
 * 用户「结果未知，请稍后在订单里核对」，绝不自动重试（会重复扣款）。
 *
 * ## 能完成哪些支付方式
 *
 * | payFn | 落地 | 说明 |
 * |---|---|---|
 * | payByBalance | 服务端直接扣余额 | 返回 `pay == "SUCCESS"` |
 * | payByAliPay | 拉起支付宝 App | 用 `alipays://` 深链 |
 * | payByAbc / lakalaPay-* | 内置 WebView 打开收银台 | 服务端给 URL |
 * | payByWechat / payByAllinpayWechatMa | 做不了 | 需微信 SDK 与 App 签名绑定 |
 * | payByUnionPay | 做不了 | 原 App 自己也提示暂不支持 |
 *
 * 做不了的要**明确说不支持**，不能假装成功。
 */
class PaymentRepository(
    private val client: WeilaiApiClient,
) {

    /** 轮询配置，与反编译里 `cmp x4, #0xa`（10 次）对齐。 */
    data class PollPolicy(
        val maxAttempts: Int = 10,
        val intervalMs: Long = 2_000L,
    )

    // ---- ① 订单支付信息 ----

    /**
     * 查订单支付信息并判定支付状态。
     *
     * @param orderNo 订单号。
     * @param useScene 支付场景，见 `PayScene`。
     */
    suspend fun orderPayState(orderNo: String, useScene: String): WeilaiResult<OrderPayState> {
        if (orderNo.isBlank()) {
            return WeilaiResult.Err(WeilaiError.BadRequest("订单号为空"))
        }
        val body = JSONObject()
            .put("orderNo", orderNo)
            .put("useScene", useScene)
        return when (val result = client.post(WeilaiApi.PAY_ORDER_INFO, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> WeilaiResult.Ok(parseOrderPayState(result.value, useScene))
        }
    }

    /**
     * 从 `DeviceOrderModel` 里挑出对应场景的子对象并取 `orderStatus`。
     *
     * 三个子对象：`deviceOrderDto`（设备单）、`rechargeOrderDto`（充值单）、
     * `discountPackageOrderDto`（优惠包单）。**必须按场景取对应那个**，
     * 否则充值单会读到设备单的 null 状态。
     *
     * ## 不再回退到外层 orderStatus
     *
     * 早期实现在子对象缺失时回退去读 `data.orderStatus`。但 `data` 是
     * `DeviceOrderModel`，它本身**没有**可直接读取的 `orderStatus` ——
     * 真按外层读到的往往是别的语义字段，会把一笔未支付订单判成已支付。
     * 现在子对象缺失就返回「状态未知」，宁可让用户多点一次查询。
     *
     * @param response 完整响应。
     * @param useScene 支付场景。
     */
    internal fun parseOrderPayState(response: JSONObject, useScene: String): OrderPayState {
        val data = response.opt("data") as? JSONObject ?: return OrderPayState.fromServer(null)
        val holderName = when (useScene) {
            com.water.widget.plugin.weilai.model.PayScene.CHARGE -> "rechargeOrderDto"
            com.water.widget.plugin.weilai.model.PayScene.DISCOUNT_PACKAGE ->
                "discountPackageOrderDto"
            else -> "deviceOrderDto"
        }
        val holder = data.opt(holderName) as? JSONObject
        // 只认精确整数；小数、字符串、null 一律当未知。
        val rawStatus = holder?.opt("orderStatus")
        val status = if (rawStatus is Int) rawStatus else null
        return OrderPayState.fromServer(status)
    }

    // ---- ② 可用支付方式 ----

    /**
     * 查可用支付方式。
     *
     * @param schoolId 学校 id。
     * @param useScene 支付场景。
     * @param orderNo 订单号（服务端可能据此算优惠）。
     */
    suspend fun methods(
        schoolId: String,
        useScene: String,
        orderNo: String,
    ): WeilaiResult<List<PaymentMethod>> {
        if (schoolId.isBlank()) {
            return WeilaiResult.Err(WeilaiError.BadRequest("尚未绑定校园"))
        }
        val body = JSONObject()
            .put("schoolId", schoolId)
            .put("useScene", useScene)
            .put("orderNo", orderNo)
        return when (val result = client.post(WeilaiApi.PAY_CONFIGS, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> WeilaiResult.Ok(parseMethods(result.value))
        }
    }

    /**
     * 解析支付方式列表。响应 `data` 是数组。
     * @param response 完整响应。
     */
    internal fun parseMethods(response: JSONObject): List<PaymentMethod> {
        val array: JSONArray = response.opt("data") as? JSONArray ?: return emptyList()
        val out = ArrayList<PaymentMethod>(array.length())
        for (index in 0 until array.length()) {
            val raw = array.optJSONObject(index) ?: continue
            val payFn = raw.optString("payFn").ifBlank { continue }
            out.add(
                PaymentMethod(
                    payFn = payFn,
                    name = raw.optString("name").ifBlank { payFn },
                    icon = raw.optString("icon").ifBlank { null },
                    isMask = (raw.opt("isMask") as? Number)?.toInt() == 1,
                    maskMsg = raw.optString("maskMsg").ifBlank { null },
                    yktBalance = raw.optString("yktBalance").ifBlank { null },
                    sortNum = (raw.opt("sortNum") as? Number)?.toInt() ?: 0,
                ),
            )
        }
        return out.sortedBy { it.sortNum }
    }

    // ---- ③ 发起支付 ----

    /**
     * 发起支付。**会真实扣款或拉起支付渠道。**
     *
     * @param orderNo 订单号。
     * @param payFn 支付方式标识（来自 [PaymentMethod.payFn]）。
     * @param useScene 支付场景。
     */
    suspend fun launch(
        orderNo: String,
        payFn: String,
        useScene: String,
    ): PayLaunch {
        if (orderNo.isBlank()) return PayLaunch.Rejected("订单号为空")
        if (payFn.isBlank()) return PayLaunch.Rejected("未选择支付方式")

        val body = JSONObject()
            .put("orderNo", orderNo)
            .put("payMode", payFn)
            .put("payScene", useScene)

        return when (val result = client.post(WeilaiApi.ROUTING_PAY, body)) {
            is WeilaiResult.Ok -> interpret(result.value, payFn)
            is WeilaiResult.Err -> when (val error = result.error) {
                // 超时/断网/5xx：钱可能已经扣了，必须回查订单，绝不重试。
                is WeilaiError.Timeout -> PayLaunch.Unconfirmed(
                    "支付请求超时，结果未知。请勿重复支付，稍后在订单里核对",
                )
                is WeilaiError.Network -> PayLaunch.Unconfirmed(
                    "网络中断，结果未知。请勿重复支付，稍后在订单里核对",
                )
                is WeilaiError.Server -> PayLaunch.Unconfirmed(
                    "服务端异常（${error.detail}），结果未知。请勿重复支付",
                )
                is WeilaiError.Parse -> PayLaunch.Unconfirmed(
                    "响应无法解析，结果未知。请勿重复支付，稍后核对订单",
                )
                is WeilaiError.AuthExpired -> PayLaunch.Rejected("登录已过期，请重新登录")
                is WeilaiError.BadRequest -> PayLaunch.Rejected(error.describe())
                is WeilaiError.Business -> PayLaunch.Rejected(error.describe())
            }
        }
    }

    /**
     * 把 `routingPay` 的响应翻成落地动作。
     *
     * ## 判定顺序（顺序错了会误报到账）
     *
     * 1. `isDialog == 1` → 服务端要先弹提示，**优先于一切**；
     * 2. `pay == "SUCCESS"` → **仅余额类渠道**才算已付；
     * 3. 按 payFn 取对应的落地字段。
     *
     * ## 为什么 `pay=SUCCESS` 不能无条件采信
     *
     * 早期实现看到 `pay` 是 `SUCCESS` 就返回 `PaidByBalance`，不看渠道。
     * 但支付宝/H5 渠道的响应里如果也带了这个字段（网关复用、脏数据、
     * 或旧缓存），客户端会**直接显示「余额支付成功」并跳过订单回查** ——
     * 用户以为付了，服务端其实没收到钱。现在只有余额渠道才敢这么判。
     *
     * @param response 完整响应。
     * @param payFn 本次使用的支付方式。
     */
    internal fun interpret(response: JSONObject, payFn: String): PayLaunch {
        val data = response.opt("data") as? JSONObject ?: response

        // ① 服务端要求弹窗，优先。
        val isDialog = (data.opt("isDialog") as? Number)?.toInt() == 1
        val dialogMsg = data.optString("dialogMsg").ifBlank { null }
        if (isDialog) {
            return PayLaunch.Dialog(dialogMsg ?: "支付未完成，请稍后重试")
        }

        // ② 余额类渠道才认 pay=SUCCESS。
        val payFlag = data.optString("pay")
        if (payFlag.equals("SUCCESS", ignoreCase = true)) {
            if (payFn == PaymentMethod.PAY_BALANCE) {
                return PayLaunch.PaidByBalance(data.toString())
            }
            // 非余额渠道给 SUCCESS 是不该出现的情况：不采信，交给回查。
            return PayLaunch.Unconfirmed(
                "支付渠道返回了异常状态，请勿重复支付，稍后在订单里核对",
            )
        }

        // ③ 按支付方式取落地参数。
        return when {
            payFn == PaymentMethod.PAY_ALIPAY -> {
                val body = data.optString("body").ifBlank { null }
                if (body == null) {
                    PayLaunch.Rejected("服务端未返回支付宝订单串")
                } else {
                    PayLaunch.NeedAlipay(buildAlipayScheme(body))
                }
            }
            payFn == PaymentMethod.PAY_WECHAT || payFn == PaymentMethod.PAY_ALLINPAY_WECHAT ->
                PayLaunch.NeedWechat("微信支付需微信 SDK，插件内无法完成")
            payFn == PaymentMethod.PAY_UNIONPAY -> PayLaunch.Rejected("云闪付暂不支持")
            else -> {
                // H5 收银台：三个可能的字段名，按优先级取。
                val url = sequenceOf("paymentURL", "counter_url", "payInfo")
                    .map { data.optString(it) }
                    .firstOrNull { it.isNotBlank() }
                if (url != null) {
                    PayLaunch.NeedWeb(url)
                } else {
                    PayLaunch.Rejected("服务端未返回可用的支付落地参数")
                }
            }
        }
    }

    /**
     * 构造支付宝深链。
     *
     * 原 App 的规则（`alipay_controller`）：如果服务端给的是完整
     * `orderInfo` 串，就直接塞进 `sign_params`；否则原样返回。
     * 前缀与参数名照抄反编译，`appId=60000157` 是支付宝开放平台的
     * 固定值，不能改。
     *
     * @param body 服务端返回的支付宝订单串。
     */
    internal fun buildAlipayScheme(body: String): String {
        val trimmed = body.trim()
        if (trimmed.startsWith("alipays://") || trimmed.startsWith("alipay://")) {
            return trimmed
        }
        return "alipays://platformapi/startapp?appId=60000157&appClearTop=false" +
            "&startMultApp=YES&sign_params=" +
            encodeComponent(trimmed)
    }

    /**
     * 宽松 URL 编码：只转义会破坏 query 的字符，保留支付宝串里的
     * `&`、`=`、`+` 等原样（它们是 orderInfo 自身的结构）。
     *
     * @param text 原始串。
     */
    internal fun encodeComponent(text: String): String = buildString(text.length) {
        for (ch in text) {
            when (ch) {
                ' ' -> append("%20")
                '"' -> append("%22")
                '#' -> append("%23")
                '%' -> append("%25")
                '<' -> append("%3C")
                '>' -> append("%3E")
                else -> append(ch)
            }
        }
    }
}
