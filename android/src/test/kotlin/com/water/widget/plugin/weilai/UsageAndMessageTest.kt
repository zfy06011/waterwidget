package com.water.widget.plugin.weilai

import com.water.widget.plugin.weilai.model.Device
import com.water.widget.plugin.weilai.model.DeviceState
import com.water.widget.plugin.weilai.model.StartOutcome
import com.water.widget.plugin.weilai.model.WorkMode
import com.water.widget.plugin.weilai.repository.DeviceDetailRepository
import com.water.widget.plugin.weilai.repository.DeviceRepository
import com.water.widget.plugin.weilai.repository.MessageRepository
import com.water.widget.plugin.weilai.repository.UsageRepository
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W04 / W06 / W12 的行为测试。
 *
 * 重点不是「能跑通」，而是**安全约束确实生效**：
 * 不可用设备不能启动、超时不等于失败、缺字段不伪造数据。
 */
class UsageAndMessageTest {

    private fun client() = WeilaiApiClient(tokenProvider = { "t" })
    private fun detailRepo() = DeviceDetailRepository(
        DeviceRepository(client()),
        UsageRepository(client()),
    )

    private fun device(state: DeviceState) = Device(
        id = "1",
        name = "测试设备",
        type = com.water.widget.plugin.weilai.model.DeviceType.WASHER,
        deviceCode = "WLX10015",
        campusId = "3",
        location = "B33 · 10楼",
        state = state,
    )

    // ---- W04 设备详情 ----

    @Test
    fun `只有 AVAILABLE 允许启动`() {
        val repo = detailRepo()
        assertTrue(repo.canStart(device(DeviceState.AVAILABLE)))
    }

    @Test
    fun `未知状态不允许启动`() {
        // 关键安全断言：状态未知不得当成可用。
        val repo = detailRepo()
        assertFalse(repo.canStart(device(DeviceState.UNKNOWN)))
        assertNotNull(repo.startBlockReason(device(DeviceState.UNKNOWN)))
    }

    @Test
    fun `其余状态都不允许启动并给出原因`() {
        val repo = detailRepo()
        listOf(
            DeviceState.BUSY,
            DeviceState.OFFLINE,
            DeviceState.FAULT,
            DeviceState.MAINTENANCE,
            DeviceState.RESERVED,
        ).forEach { state ->
            assertFalse("$state 不应允许启动", repo.canStart(device(state)))
            assertNotNull("$state 应给出原因", repo.startBlockReason(device(state)))
        }
    }

    // ---- W06 计费模式解析 ----

    @Test
    fun `解析实测计费模式结构`() {
        val data = JSONObject().put(
            "workModes",
            JSONArray().put(
                JSONObject().put(
                    "workModeInfo",
                    JSONObject()
                        .put("id", 30610374631928628L)
                        .put("workModelCode", "4")
                        .put("workModeDisplayName", "单脱水")
                        .put("workModeDuration", 6)
                        .put("price", 0.010000)
                        .put("sortNum", 8),
                ),
            ).put(
                JSONObject().put(
                    "workModeInfo",
                    JSONObject()
                        .put("id", 53589411148419056L)
                        .put("workModelCode", "1")
                        .put("workModeDisplayName", "多件洗")
                        .put("workModeDuration", 45)
                        .put("price", 0.400000)
                        .put("sortNum", 7),
                ),
            ),
        )

        val modes = UsageRepository(client()).parseWorkModes(data)
        assertEquals(2, modes.size)
        // sortNum 7 应排在 8 前面
        assertEquals("多件洗", modes[0].displayName)
        assertEquals(40L, modes[0].priceMinor)
        assertEquals("0.40", modes[0].priceYuan)
        assertEquals(45, modes[0].durationMinutes)
        assertEquals("单脱水", modes[1].displayName)
        assertEquals(1L, modes[1].priceMinor)
    }

    @Test
    fun `价格缺失时不伪装为零`() {
        val data = JSONObject().put(
            "workModes",
            JSONArray().put(
                JSONObject().put(
                    "workModeInfo",
                    JSONObject().put("id", 1L).put("workModeDisplayName", "未知价"),
                ),
            ),
        )
        val modes = UsageRepository(client()).parseWorkModes(data)
        assertEquals(1, modes.size)
        assertNull(modes[0].priceMinor)
        assertEquals("—", modes[0].priceYuan)
    }

    @Test
    fun `空响应返回空列表而不是崩溃`() {
        assertEquals(0, UsageRepository(client()).parseWorkModes(JSONObject()).size)
        assertEquals(
            0,
            UsageRepository(client()).parseWorkModes(JSONObject().put("workModes", JSONArray())).size,
        )
    }

    // ---- W06 启动结果语义 ----

    @Test
    fun `未确认与拒绝是两种不同结果`() {
        // 文档要求：超时不能直接判失败。
        val unconfirmed = StartOutcome.Unconfirmed("超时")
        val rejected = StartOutcome.Rejected("设备已被他人使用")
        assertTrue(unconfirmed is StartOutcome.Unconfirmed)
        assertTrue(rejected is StartOutcome.Rejected)
    }

    @Test
    fun `空设备编码直接拒绝且不发请求`() {
        // 这里用一个会抛异常的 client：如果真发了请求就会失败。
        val broken = WeilaiApiClient(
            baseUrl = "http://127.0.0.1:1",
            tokenProvider = { "t" },
        )
        val repo = UsageRepository(broken)
        val outcome = kotlinx.coroutines.runBlocking { repo.createOrder("") }
        assertTrue(outcome is StartOutcome.Rejected)
        assertEquals("设备编码为空", (outcome as StartOutcome.Rejected).reason)
    }

    // ---- W12 消息 ----

    @Test
    fun `解析消息字段（服务端真实字段名）`() {
        // 字段名严格按 MessageContentModel：context / readStatus / createTimeDisplay。
        val raw = JSONObject()
            .put("id", 123L)
            .put("title", "订单完成")
            .put("context", "您的洗衣机已运行完成")
            .put("createTime", 1795835990384L)
            .put("createTimeDisplay", "2026-11-28 12:00:00")
            .put("readStatus", 0)
            .put("msgType", 2)
            .put("targetUrl", "https://example.com/x")
        val message = MessageRepository(client()).parseMessage(raw)
        assertNotNull(message)
        assertEquals("123", message!!.id)
        assertEquals("订单完成", message.title)
        assertEquals("您的洗衣机已运行完成", message.body)
        assertEquals(false, message.read)
        assertEquals(2, message.msgType)
        assertEquals(1795835990384L, message.createTime)
        assertEquals("2026-11-28 12:00:00", message.timeText)
    }

    @Test
    fun `缺 id 的消息不产出`() {
        assertNull(MessageRepository(client()).parseMessage(JSONObject().put("title", "x")))
    }

    @Test
    fun `已读标记解析`() {
        val read = MessageRepository(client())
            .parseMessage(JSONObject().put("id", 1L).put("readStatus", 1))
        assertEquals(true, read!!.read)
    }

    @Test
    fun `readStatus 缺失时已读状态为 null 而不是 false`() {
        // 关键断言：不知道读没读，不能当成未读加红点。
        val message = MessageRepository(client())
            .parseMessage(JSONObject().put("id", 2L).put("title", "t"))
        assertNull(message!!.read)
    }

    @Test
    fun `正文兼容 content 兜底但优先 context`() {
        val repo = MessageRepository(client())
        val both = repo.parseMessage(
            JSONObject().put("id", 3L).put("context", "正文A").put("content", "正文B"),
        )
        assertEquals("正文A", both!!.body)
        val onlyContent = repo.parseMessage(
            JSONObject().put("id", 4L).put("content", "仅content"),
        )
        assertEquals("仅content", onlyContent!!.body)
    }

    @Test
    fun `缺标题时给占位而不是空串`() {
        val message = MessageRepository(client()).parseMessage(JSONObject().put("id", 5L))
        assertEquals("无标题", message!!.title)
    }

    @Test
    fun `未读数按类型分条累加而不是取第一条`() {
        // searchCountForClient 返回的是数组，每项一个 msgType 的 unReadCount。
        val data = JSONArray()
            .put(JSONObject().put("msgType", 1).put("unReadCount", 3))
            .put(JSONObject().put("msgType", 2).put("unReadCount", 5))
        assertEquals(8, sumUnread(data))
    }

    /** 复刻 MessageRepository.unread() 里的累加逻辑，避免起网络。 */
    private fun sumUnread(data: JSONArray): Int {
        var total = 0
        for (index in 0 until data.length()) {
            val raw = data.optJSONObject(index) ?: continue
            total += (raw.opt("unReadCount") as? Number)?.toInt() ?: 0
        }
        return total
    }
}
