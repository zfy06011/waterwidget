package com.water.widget.plugin.weilai

import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.model.DeviceOrder
import com.water.widget.plugin.weilai.model.LedgerDirection
import com.water.widget.plugin.weilai.model.OrderStatus
import com.water.widget.plugin.weilai.repository.OrderStats
import com.water.widget.plugin.weilai.repository.SupportRepository
import com.water.widget.plugin.weilai.repository.WalletRepository
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W05 / W09 / W10 / W11 的解析与汇总测试。
 *
 * 重点：
 * - 金额一律换算成分的 Long，不出现浮点误差；
 * - 缺失字段返回 null，不伪装成 0；
 * - 账单汇总把「金额未知」「状态未知」单独计数，不混进总额或已完成。
 */
class WalletAndSupportTest {

    private fun client() = WeilaiApiClient(tokenProvider = { "t" })
    private fun wallet() = WalletRepository(client())
    private fun support() = SupportRepository(client())

    // ---- W09 充值档位 ----

    @Test
    fun `解析充值档位并按 sortNum 排序`() {
        val data = JSONObject()
            .put("schoolId", 3)
            .put("isEnableRecharge", 1)
            .put("hasActivity", 0)
            .put(
                "rechargeConfigs",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("id", 22L)
                            .put("schoolId", 3)
                            .put("rechargeAmount", 20.0)
                            .put("payAmount", 20.0)
                            .put("giveCoinAmount", 0.0)
                            .put("sortNum", 2)
                            .put("configType", 1),
                    )
                    .put(
                        JSONObject()
                            .put("id", 11L)
                            .put("schoolId", 3)
                            .put("rechargeAmount", 10.0)
                            .put("payAmount", 10.0)
                            .put("giveCoinAmount", 2.0)
                            .put("sortNum", 1)
                            .put("configType", 1),
                    ),
            )

        val settings = wallet().parseRechargeSettings(data)
        assertTrue(settings.rechargeEnabled)
        assertFalse(settings.hasActivity)
        assertEquals(2, settings.configs.size)
        // sortNum 1 在前
        assertEquals("11", settings.configs[0].id)
        assertEquals(1000L, settings.configs[0].rechargeAmountMinor)
        assertEquals(200L, settings.configs[0].giveCoinMinor)
        assertEquals(1000L, settings.configs[0].payAmountMinor)
        assertEquals(1, settings.configs[0].configType)
        assertEquals("充 10.00 赠 2.00 · 实付 10.00", settings.configs[0].displayText)
    }

    @Test
    fun `充值金额缺失不伪装为零`() {
        val data = JSONObject().put(
            "rechargeConfigs",
            JSONArray().put(JSONObject().put("id", 5L).put("sortNum", 0)),
        )
        val config = wallet().parseRechargeSettings(data).configs.single()
        assertNull(config.rechargeAmountMinor)
        assertNull(config.payAmountMinor)
        // 缺 configType 时无法下单，这一点由 createRecharge 拒绝，这里只确认解析为 null。
        assertNull(config.configType)
    }

    @Test
    fun `没有档位时返回空列表`() {
        val settings = wallet().parseRechargeSettings(JSONObject().put("schoolId", 3))
        assertEquals(0, settings.configs.size)
        assertFalse(settings.rechargeEnabled)
    }

    // ---- W10 余额流水 ----

    @Test
    fun `解析流水并区分收支方向`() {
        val income = wallet().parseLedger(
            JSONObject()
                .put("id", 1L)
                .put("direction", 1)
                .put("amount", 5.5)
                .put("changeItem", "充值")
                .put("timestampDisplay", "2026-11-01 10:00:00"),
        )
        assertNotNull(income)
        assertEquals(LedgerDirection.INCOME, income!!.direction)
        assertEquals(550L, income.amountMinor)
        assertEquals("+5.50", income.signedAmountYuan)

        val expense = wallet().parseLedger(
            JSONObject().put("id", 2L).put("direction", 2).put("amount", 0.57),
        )
        assertEquals(LedgerDirection.EXPENSE, expense!!.direction)
        assertEquals("-0.57", expense.signedAmountYuan)
    }

    @Test
    fun `未知方向不猜且不计符号`() {
        val entry = wallet().parseLedger(
            JSONObject().put("id", 3L).put("direction", 9).put("amount", 1.0),
        )
        assertEquals(LedgerDirection.UNKNOWN, entry!!.direction)
        assertEquals("1.00", entry.signedAmountYuan)
    }

    @Test
    fun `流水金额为负时取绝对值避免双重负号`() {
        val entry = wallet().parseLedger(
            JSONObject().put("id", 4L).put("direction", 2).put("amount", -3.0),
        )
        assertEquals(300L, entry!!.amountMinor)
        assertEquals("-3.00", entry.signedAmountYuan)
    }

    @Test
    fun `缺主键的流水被丢弃`() {
        assertNull(wallet().parseLedger(JSONObject().put("amount", 1.0)))
    }

    // ---- W11 FAQ ----

    @Test
    fun `解析 FAQ 并丢弃无问题文本的条目`() {
        val response = JSONObject().put(
            "data",
            JSONArray()
                .put(
                    JSONObject()
                        .put("id", 1L)
                        .put("problem", "如何退款？")
                        .put("answer", "联系客服")
                        .put("faqCategory", "订单")
                        .put("sortNum", 2),
                )
                .put(JSONObject().put("id", 2L).put("answer", "无问题文本"))
                .put(
                    JSONObject()
                        .put("id", 3L)
                        .put("problem", "设备坏了怎么办？")
                        .put("answer", "报修")
                        .put("sortNum", 1),
                ),
        )
        val faq = support().parseFaq(response)
        assertEquals(2, faq.size)
        // sortNum 1 在前
        assertEquals("设备坏了怎么办？", faq[0].problem)
        assertEquals("如何退款？", faq[1].problem)
        assertEquals("订单", faq[1].category)
    }

    @Test
    fun `FAQ 响应不是数组时返回空列表`() {
        assertEquals(0, support().parseFaq(JSONObject().put("data", "oops")).size)
    }

    // ---- W05 服务时间 ----

    @Test
    fun `解析楼栋服务时间`() {
        val response = JSONObject().put(
            "data",
            JSONArray().put(
                JSONObject()
                    .put("buildingId", 7L)
                    .put("buildingName", "3号楼")
                    .put("serviceTimes", JSONArray().put("06:00-23:00").put("12:00-13:00")),
            ),
        )
        val menus = support().parseServiceTimes(response)
        assertEquals(1, menus.size)
        assertEquals("3号楼", menus[0].buildingName)
        assertEquals(listOf("06:00-23:00", "12:00-13:00"), menus[0].serviceTimes)
    }

    @Test
    fun `服务时间为空时不编造时段`() {
        val response = JSONObject().put(
            "data",
            JSONArray().put(JSONObject().put("buildingId", 8L).put("buildingName", "4号楼")),
        )
        val menus = support().parseServiceTimes(response)
        assertEquals(1, menus.size)
        assertEquals(0, menus[0].serviceTimes.size)
    }

    // ---- W10 账单汇总 ----

    private fun order(
        amount: Long?,
        status: OrderStatus = OrderStatus.COMPLETED,
        code: String? = "WLX10015",
        created: Long? = null,
    ) = DeviceOrder(
        orderId = "o",
        deviceCode = code,
        amountMinor = amount,
        status = status,
        createdAt = created,
    )

    @Test
    fun `账单汇总按分累加不丢精度`() {
        val summary = OrderStats.summarize(
            listOf(
                order(57L),
                order(40L),
                order(490L),
            ),
        )
        assertEquals(3, summary.orderCount)
        assertEquals(587L, summary.totalMinor)
        assertEquals("5.87", summary.totalYuan)
        assertEquals(3, summary.completedCount)
    }

    @Test
    fun `金额未知的订单不计入总额但单独计数`() {
        val summary = OrderStats.summarize(
            listOf(order(100L), order(null), order(null)),
        )
        assertEquals(3, summary.orderCount)
        assertEquals(100L, summary.totalMinor)
        assertEquals(2, summary.unknownAmountCount)
    }

    @Test
    fun `状态未知不计入已完成`() {
        val summary = OrderStats.summarize(
            listOf(
                order(100L, OrderStatus.COMPLETED),
                order(200L, OrderStatus.UNKNOWN),
            ),
        )
        assertEquals(1, summary.completedCount)
        assertEquals(1, summary.unknownStatusCount)
        // 未知状态但金额已知，仍计入总额（钱确实花了）
        assertEquals(300L, summary.totalMinor)
    }

    @Test
    fun `按设备聚合金额`() {
        val summary = OrderStats.summarize(
            listOf(
                order(100L, code = "A"),
                order(200L, code = "A"),
                order(50L, code = "B"),
            ),
        )
        assertEquals(300L, summary.byDevice["A"])
        assertEquals(50L, summary.byDevice["B"])
    }

    @Test
    fun `按天聚合使用注入的 dayKey`() {
        val summary = OrderStats.summarize(
            listOf(
                order(100L, created = 1L),
                order(200L, created = 1L),
                order(50L, created = 2L),
            ),
            dayKey = { if (it == 1L) "2026-11-01" else "2026-11-02" },
        )
        assertEquals(300L, summary.byDay["2026-11-01"])
        assertEquals(50L, summary.byDay["2026-11-02"])
    }

    @Test
    fun `空订单列表得到零汇总`() {
        val summary = OrderStats.summarize(emptyList())
        assertEquals(0, summary.orderCount)
        assertEquals(0L, summary.totalMinor)
        assertEquals("0.00", summary.totalYuan)
    }

    @Test
    fun `设备编码为空时不进入按设备聚合`() {
        val summary = OrderStats.summarize(listOf(order(100L, code = null)))
        assertTrue(summary.byDevice.isEmpty())
        assertEquals(100L, summary.totalMinor)
    }
}
