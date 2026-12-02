package com.water.widget.plugin.weilai

import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.model.OrderPayState
import com.water.widget.plugin.weilai.model.PayLaunch
import com.water.widget.plugin.weilai.model.PayScene
import com.water.widget.plugin.weilai.model.PaymentMethod
import com.water.widget.plugin.weilai.repository.PaymentRepository
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W09 收银台的解析与判定测试。
 *
 * 重点：
 * - 按 useScene 取对子对象的 `orderStatus`（充值单别读成设备单）；
 * - 轮询判定只认原 App 的实测规则（0/12 继续等，其它非空算成功）；
 * - 支付方式要如实标出「插件做不了」（微信/云闪付），不能假装能；
 * - `routingPay` 的响应按 payFn 分流到正确落地动作。
 */
class PaymentTest {

    private fun repo() = PaymentRepository(WeilaiApiClient(tokenProvider = { "t" }))

    // ---- 订单支付状态 ----

    @Test
    fun `充值单取 rechargeOrderDto 的状态`() {
        val response = JSONObject().put(
            "data",
            JSONObject()
                .put("deviceOrderDto", JSONObject().put("orderStatus", 5))
                .put("rechargeOrderDto", JSONObject().put("orderStatus", 0)),
        )
        val state = repo().parseOrderPayState(response, PayScene.CHARGE)
        assertEquals(0, state.orderStatus)
        assertFalse(state.paid)
        assertTrue(state.pending)
    }

    @Test
    fun `设备单取 deviceOrderDto 的状态`() {
        val response = JSONObject().put(
            "data",
            JSONObject()
                .put("deviceOrderDto", JSONObject().put("orderStatus", 5))
                .put("rechargeOrderDto", JSONObject().put("orderStatus", 0)),
        )
        val state = repo().parseOrderPayState(response, PayScene.DEVICE)
        assertEquals(5, state.orderStatus)
        assertTrue(state.paid)
    }

    @Test
    fun `状态 0 与 12 都算未支付`() {
        assertFalse(OrderPayState.fromServer(0).paid)
        assertFalse(OrderPayState.fromServer(12).paid)
        assertTrue(OrderPayState.fromServer(0).pending)
        assertTrue(OrderPayState.fromServer(12).pending)
    }

    @Test
    fun `其它非空状态判定为已支付`() {
        listOf(1, 5, 9, 99).forEach { raw ->
            assertTrue("$raw 应判定已支付", OrderPayState.fromServer(raw).paid)
        }
    }

    @Test
    fun `状态缺失是未知而不是已支付`() {
        val state = OrderPayState.fromServer(null)
        assertNull(state.orderStatus)
        assertFalse(state.paid)
        assertEquals("状态未知", state.label)
    }

    @Test
    fun `响应缺 data 时不崩且判为未知`() {
        val state = repo().parseOrderPayState(JSONObject(), PayScene.CHARGE)
        assertNull(state.orderStatus)
        assertFalse(state.paid)
    }

    // ---- 支付方式 ----

    @Test
    fun `解析支付方式并按 sortNum 排序`() {
        val response = JSONObject().put(
            "data",
            JSONArray()
                .put(
                    JSONObject()
                        .put("payFn", "payByAliPay")
                        .put("name", "支付宝")
                        .put("sortNum", 2),
                )
                .put(
                    JSONObject()
                        .put("payFn", "payByBalance")
                        .put("name", "余额支付")
                        .put("sortNum", 1),
                ),
        )
        val methods = repo().parseMethods(response)
        assertEquals(2, methods.size)
        assertEquals("payByBalance", methods[0].payFn)
        assertEquals("payByAliPay", methods[1].payFn)
    }

    @Test
    fun `缺 payFn 的条目被丢弃`() {
        val response = JSONObject().put(
            "data",
            JSONArray().put(JSONObject().put("name", "无名支付")),
        )
        assertEquals(0, repo().parseMethods(response).size)
    }

    @Test
    fun `余额与支付宝标记为可用`() {
        assertTrue(method("payByBalance").supported)
        assertTrue(method("payByAliPay").supported)
        assertTrue(method("payByAbc").supported)
        assertTrue(method("lakalaPay-wechat").supported)
        assertTrue(method("lakalaPay-alipay").supported)
    }

    @Test
    fun `微信与云闪付明确标为不可用并给原因`() {
        listOf("payByWechat", "payByAllinpayWechatMa", "payByUnionPay").forEach { fn ->
            val m = method(fn)
            assertFalse("$fn 不应标为可用", m.supported)
            assertTrue("$fn 应给原因", !m.unsupportedReason.isNullOrBlank())
        }
    }

    @Test
    fun `isMask 置灰优先于一切`() {
        val m = method("payByBalance", isMask = true, maskMsg = "余额不足")
        assertFalse(m.supported)
        assertEquals("余额不足", m.unsupportedReason)
    }

    private fun method(
        payFn: String,
        isMask: Boolean = false,
        maskMsg: String? = null,
    ) = PaymentMethod(
        payFn = payFn,
        name = payFn,
        icon = null,
        isMask = isMask,
        maskMsg = maskMsg,
        yktBalance = null,
        sortNum = 0,
    )

    // ---- routingPay 响应分流 ----

    @Test
    fun `余额支付成功识别为 PaidByBalance`() {
        val response = JSONObject().put("data", JSONObject().put("pay", "SUCCESS"))
        val launch = repo().interpret(response, "payByBalance")
        assertTrue(launch is PayLaunch.PaidByBalance)
    }

    @Test
    fun `支付宝返回 body 时给出深链`() {
        val response = JSONObject().put(
            "data",
            JSONObject().put("body", "app_id=2021&biz_content=%7B%7D&sign=abc"),
        )
        val launch = repo().interpret(response, "payByAliPay")
        assertTrue(launch is PayLaunch.NeedAlipay)
        val scheme = (launch as PayLaunch.NeedAlipay).scheme
        assertTrue(scheme.startsWith("alipays://platformapi/startapp?appId=60000157"))
        assertTrue(scheme.contains("sign_params="))
    }

    @Test
    fun `支付宝完整深链原样返回`() {
        val raw = "alipays://platformapi/startapp?appId=60000157&sign_params=x"
        assertEquals(raw, repo().buildAlipayScheme(raw))
    }

    @Test
    fun `支付宝缺 body 时明确拒绝`() {
        val launch = repo().interpret(JSONObject().put("data", JSONObject()), "payByAliPay")
        assertTrue(launch is PayLaunch.Rejected)
    }

    @Test
    fun `H5 收银台三个字段名都能取到`() {
        listOf("paymentURL", "counter_url", "payInfo").forEach { key ->
            val response = JSONObject().put("data", JSONObject().put(key, "https://pay.example.com/x"))
            val launch = repo().interpret(response, "payByAbc")
            assertTrue("$key 应给出 NeedWeb", launch is PayLaunch.NeedWeb)
            assertEquals("https://pay.example.com/x", (launch as PayLaunch.NeedWeb).url)
        }
    }

    @Test
    fun `lakalaPay 也走 H5`() {
        val response = JSONObject().put(
            "data",
            JSONObject().put("counter_url", "https://pay.lakala.com/y"),
        )
        assertTrue(repo().interpret(response, "lakalaPay-wechat") is PayLaunch.NeedWeb)
    }

    @Test
    fun `微信支付明确告知做不了`() {
        val launch = repo().interpret(JSONObject().put("data", JSONObject()), "payByWechat")
        assertTrue(launch is PayLaunch.NeedWechat)
    }

    @Test
    fun `服务端要求弹窗时优先弹窗`() {
        val response = JSONObject().put(
            "data",
            JSONObject().put("isDialog", 1).put("dialogMsg", "请先开通免密支付"),
        )
        val launch = repo().interpret(response, "payByBalance")
        assertTrue(launch is PayLaunch.Dialog)
        assertEquals("请先开通免密支付", (launch as PayLaunch.Dialog).message)
    }

    @Test
    fun `没有任何落地参数时拒绝而不是假装成功`() {
        val launch = repo().interpret(JSONObject().put("data", JSONObject()), "payByAbc")
        assertTrue(launch is PayLaunch.Rejected)
    }

    // ---- 支付宝串编码 ----

    @Test
    fun `编码只转义会破坏 query 的字符`() {
        val repo = repo()
        assertEquals("a%20b", repo.encodeComponent("a b"))
        assertEquals("a&b=c", repo.encodeComponent("a&b=c"))
        assertEquals("%22x%22", repo.encodeComponent("\"x\""))
    }

    // ---- 收银台 URL 白名单 ----

    @Test
    fun `只放行 https 且带 host 的地址`() {
        assertTrue(com.water.widget.plugin.weilai.util.PayUrlPolicy.isSafe("https://pay.example.com/a?b=1"))
        assertFalse(com.water.widget.plugin.weilai.util.PayUrlPolicy.isSafe("https://localhost/x"))
    }

    @Test
    fun `http 与本地协议一律拒绝`() {
        listOf(
            "http://pay.example.com",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "content://x/y",
            "alipays://platformapi/startapp",
            "weixin://dl/business",
        ).forEach {
            assertFalse("$it 不应放行", com.water.widget.plugin.weilai.util.PayUrlPolicy.isSafe(it))
        }
    }

    @Test
    fun `伪装 host 被拒绝`() {
        assertFalse(
            com.water.widget.plugin.weilai.util.PayUrlPolicy.isSafe("https://evil.com@real.com/pay"),
        )
    }

    @Test
    fun `带空白或控制字符的地址被拒绝`() {
        assertFalse(com.water.widget.plugin.weilai.util.PayUrlPolicy.isSafe("https://a.com/ x"))
        assertFalse(com.water.widget.plugin.weilai.util.PayUrlPolicy.isSafe("https://a.com/\u0000x"))
    }

    @Test
    fun `完成信号只认明确标记`() {
        val policy = com.water.widget.plugin.weilai.util.PayUrlPolicy
        assertTrue(policy.isResult("https://a.com/return?result=success"))
        assertTrue(policy.isResult("weilai-pay-result://ok"))
        // 仅仅出现 success 这个词不算，避免 CSS 类名误判。
        assertFalse(policy.isResult("https://a.com/page?css=success-btn"))
        assertFalse(policy.isResult("https://a.com/success"))
    }

    // ---- 订单号判定 ----

    @Test
    fun `真单号与 ObjectId 可用`() {
        assertTrue(com.water.widget.plugin.weilai.util.OrderNo.isUsable("2126516388267520001"))
        assertTrue(com.water.widget.plugin.weilai.util.OrderNo.isUsable("6b0a4856f954ba62ba6bd1aa"))
    }

    @Test
    fun `占位串不能进收银台`() {
        listOf(null, "", "已创建", "已创建订单", "null", "123", "abc").forEach {
            assertFalse("$it 不应被当成订单号", com.water.widget.plugin.weilai.util.OrderNo.isUsable(it))
        }
    }
}
