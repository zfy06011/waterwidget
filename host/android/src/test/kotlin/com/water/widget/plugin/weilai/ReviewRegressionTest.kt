package com.water.widget.plugin.weilai

import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.util.Money
import com.water.widget.plugin.weilai.util.OrderNo
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * codex 审查结论的**复现测试**。
 *
 * 每一条断言都是"如果 bug 在，这条就红"。修完转绿即为修复证据，
 * 而不是靠推理说"应该修好了"。
 */
class ReviewRegressionTest {

    private fun client() = WeilaiApiClient(tokenProvider = { "t" })

    // ---- 结论 1：HTTP 错误码可能被判成成功 ----

    @Test
    fun `HTTP 500 带 SUCCESS 不应算成功`() {
        val classified = client().classifyForTest(
            500,
            JSONObject().put("code", WeilaiApi.SUCCESS_CODE),
        )
        assertTrue("HTTP 500 不应判成功，实际 $classified", classified is WeilaiResult.Err)
    }

    @Test
    fun `HTTP 401 应归为鉴权失败`() {
        val classified = client().classifyForTest(
            401,
            JSONObject().put("code", WeilaiApi.SUCCESS_CODE),
        )
        assertTrue(classified is WeilaiResult.Err)
        assertTrue(
            "401 应归 AuthExpired，实际 ${(classified as WeilaiResult.Err).error}",
            classified.error is WeilaiError.AuthExpired,
        )
    }

    @Test
    fun `2xx 带 SUCCESS 才算成功`() {
        val ok = client().classifyForTest(200, JSONObject().put("code", WeilaiApi.SUCCESS_CODE))
        assertTrue(ok is WeilaiResult.Ok)
    }

    // ---- 结论 2：code 为 JSON null 被当成业务码 ----

    @Test
    fun `code 为 JSON null 不应归为业务失败`() {
        val err = client().classifyForTest(200, JSONObject().put("code", JSONObject.NULL))
        assertTrue(err is WeilaiResult.Err)
        val error = (err as WeilaiResult.Err).error
        // Business("null") 会让上层以为是服务端明确拒绝，实际只是脏响应。
        assertTrue("不应是 Business，实际 $error", error !is WeilaiError.Business)
    }

    // ---- 结论 3：Money 在 Long.MIN_VALUE 上溢出 ----

    @Test
    fun `Long MIN VALUE 不应输出畸形金额`() {
        val text = Money.minorToYuanText(Long.MIN_VALUE)
        assertFalse("不能出现 -- 双负号，实际 $text", text.contains("--"))
        assertFalse("小数点后不应有负号，实际 $text", Regex("\\.-").containsMatchIn(text))
    }

    // ---- 结论 4：OrderNo 接受全角数字 ----

    @Test
    fun `全角数字不算合法单号`() {
        assertFalse("全角数字不应通过", OrderNo.isUsable("１２３４５６７８９０"))
    }

    @Test
    fun `ASCII 单号仍然通过`() {
        assertTrue(OrderNo.isUsable("1000000000000000123"))
        assertTrue(OrderNo.isUsable("000000000000000000000123"))
    }

    // ---- 结论 5：金额精度受 Double 中转影响 ----

    @Test
    fun `字符串路径解析结果可复现`() {
        // Double 字面量本身已经是 1.005，说明"服务端若给 JSON 数字，
        // 精度在进 BigDecimal 之前就丢了"。这条锁定字符串路径的正确结果，
        // 便于后续把网络层改成保留十进制文本时对比。
        assertEquals(100L, Money.yuanToMinor("1.00499999999999999"))
    }

    // ---- 结论 6：收银台 URL 可被字符绕过 ----

    @Test
    fun `反斜杠与畸形端口不能绕过白名单`() {
        val p = com.water.widget.plugin.weilai.util.PayUrlPolicy
        assertFalse("反斜杠应拒绝", p.isSafe("https://evil.com\\@real.com/x"))
        assertFalse("畸形端口应拒绝", p.isSafe("https://real.com:80:80/x"))
        assertFalse("编码分隔符应拒绝", p.isSafe("https://%2F%2Fevil.com/x"))
        assertFalse("首尾空白不能绕过长度检查", p.isSafe(" " + "https://a.com/" + " ".repeat(5000)))
    }

    @Test
    fun `正常收银台地址仍放行`() {
        val p = com.water.widget.plugin.weilai.util.PayUrlPolicy
        assertTrue(p.isSafe("https://pay.example.com/a?b=1"))
        assertFalse(p.isSafe("https://pay.example.com:8443/counter"))
    }

    // ---- 结论 7：完成信号会被子串误判 ----

    @Test
    fun `路径或片段里的 success 不算完成`() {
        val p = com.water.widget.plugin.weilai.util.PayUrlPolicy
        assertFalse(
            "路径含 result=success 不该命中",
            p.isResult("https://a.com/result=success/page"),
        )
        assertFalse(
            "片段含标记不算",
            p.isResult("https://a.com/cb#result=success"),
        )
        assertFalse(
            "URL 编码过的参数名不算",
            p.isResult("https://a.com/?xresult=success"),
        )
    }

    @Test
    fun `精确的 result 参数才算完成`() {
        val p = com.water.widget.plugin.weilai.util.PayUrlPolicy
        assertTrue(p.isResult("https://a.com/cb?result=success"))
        assertTrue(p.isResult("https://a.com/cb?payResult=SUCCESS&orderNo=1"))
        assertTrue(p.isResult("weilai-pay-result://ok"))
    }

    // ---- 结论 8：支付渠道的 pay=SUCCESS 不该被无条件采信 ----

    @Test
    fun `非余额渠道返回 SUCCESS 时不采信`() {
        val repo = com.water.widget.plugin.weilai.repository.PaymentRepository(
            WeilaiApiClient(tokenProvider = { "t" }),
        )
        val response = JSONObject().put("data", JSONObject().put("pay", "SUCCESS"))
        // 余额渠道：可以认。
        assertTrue(
            repo.interpret(response, "payByBalance") is
                com.water.widget.plugin.weilai.model.PayLaunch.PaidByBalance,
        )
        // 支付宝渠道：不能认，必须让调用方回查订单。
        val alipay = repo.interpret(response, "payByAliPay")
        assertTrue(
            "支付宝渠道的 SUCCESS 应归为未确认，实际 $alipay",
            alipay is com.water.widget.plugin.weilai.model.PayLaunch.Unconfirmed,
        )
    }

    @Test
    fun `isDialog 优先级高于 pay SUCCESS`() {
        val repo = com.water.widget.plugin.weilai.repository.PaymentRepository(
            WeilaiApiClient(tokenProvider = { "t" }),
        )
        val response = JSONObject().put(
            "data",
            JSONObject().put("pay", "SUCCESS").put("isDialog", 1).put("dialogMsg", "请先签约"),
        )
        assertTrue(
            repo.interpret(response, "payByBalance") is
                com.water.widget.plugin.weilai.model.PayLaunch.Dialog,
        )
    }

    // ---- 结论 9：场景子对象缺失时不得回退外层状态 ----

    @Test
    fun `充值单子对象缺失时不读外层状态`() {
        val repo = com.water.widget.plugin.weilai.repository.PaymentRepository(
            WeilaiApiClient(tokenProvider = { "t" }),
        )
        // data 本身带 orderStatus=5，但 rechargeOrderDto 缺失 —— 不该回退。
        val response = JSONObject().put(
            "data",
            JSONObject().put("orderStatus", 5),
        )
        val state = repo.parseOrderPayState(
            response,
            com.water.widget.plugin.weilai.model.PayScene.CHARGE,
        )
        assertFalse("子对象缺失应判未知，不能算已支付", state.paid)
    }

    @Test
    fun `小数状态码不被截断成合法码`() {
        val repo = com.water.widget.plugin.weilai.repository.PaymentRepository(
            WeilaiApiClient(tokenProvider = { "t" }),
        )
        // 5.9 若被 toInt() 截断成 5，就会被判成已完成。
        val response = JSONObject().put(
            "data",
            JSONObject().put(
                "deviceOrderDto",
                JSONObject().put("orderStatus", 5.9),
            ),
        )
        val state = repo.parseOrderPayState(
            response,
            com.water.widget.plugin.weilai.model.PayScene.DEVICE,
        )
        assertFalse("小数不该被截断成 5，实际 ${state.orderStatus}", state.paid)
    }

    // ---- 结论 10：应付金额混进"已确认消费合计" ----

    @Test
    fun `只有应付金额时不进消费总额`() {
        val repo = com.water.widget.plugin.weilai.repository.OrderRepository(
            WeilaiApiClient(tokenProvider = { "t" }),
        )
        // 只有 payableAmount（应付），没有 paidAmount（实付）—— 不能算已消费。
        val order = repo.parseOrder(
            JSONObject().put("orderNo", "N1").put("orderStatus", 5)
                .put("payableAmount", 3.0),
        )
        org.junit.Assert.assertNull("实付未知应为 null", order!!.amountMinor)
    }

    @Test
    fun `退款号为 JSON null 时不算已退款`() {
        val repo = com.water.widget.plugin.weilai.repository.OrderRepository(
            WeilaiApiClient(tokenProvider = { "t" }),
        )
        val order = repo.parseOrder(
            JSONObject().put("orderNo", "N2").put("orderStatus", 5)
                .put("refundNo", JSONObject.NULL).put("payTimestamp", 1700000000000L),
        )
        assertEquals(
            com.water.widget.plugin.weilai.model.PaymentStatus.PAID,
            order!!.paymentStatus,
        )
    }
}
