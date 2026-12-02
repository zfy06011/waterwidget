package com.water.widget.plugin.weilai

import com.water.widget.plugin.weilai.model.DeviceState
import com.water.widget.plugin.weilai.model.DeviceType
import com.water.widget.plugin.weilai.model.OrderStatus
import com.water.widget.plugin.weilai.model.PaymentStatus
import com.water.widget.plugin.weilai.repository.DeviceRepository
import com.water.widget.plugin.weilai.repository.OrderRepository
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设备与订单解析测试。
 *
 * 用实测到的真实响应片段做输入，覆盖状态判定与状态码映射。
 * **未观测过的取值必须落到 UNKNOWN，不能猜**。
 */
class ParsingTest {

    private fun deviceRepo() = DeviceRepository(
        com.water.widget.plugin.weilai.api.WeilaiApiClient(tokenProvider = { "t" }),
    )

    private fun orderRepo() = OrderRepository(
        com.water.widget.plugin.weilai.api.WeilaiApiClient(tokenProvider = { "t" }),
    )

    // ---- 设备状态 ----

    @Test
    fun `在线且空闲是可用`() {
        val raw = JSONObject().put("isOnline", 1).put("isWorking", 0)
        assertEquals(DeviceState.AVAILABLE, deviceRepo().resolveState(raw))
    }

    @Test
    fun `在线且运行中是使用中`() {
        val raw = JSONObject().put("isOnline", 1).put("isWorking", 1)
        assertEquals(DeviceState.BUSY, deviceRepo().resolveState(raw))
    }

    @Test
    fun `离线优先于运行状态`() {
        val raw = JSONObject().put("isOnline", 0).put("isWorking", 1)
        assertEquals(DeviceState.OFFLINE, deviceRepo().resolveState(raw))
    }

    @Test
    fun `告警判定为故障`() {
        val raw = JSONObject().put("isOnline", 1).put("isWorking", 0).put("isAlarm", 1)
        assertEquals(DeviceState.FAULT, deviceRepo().resolveState(raw))
    }

    @Test
    fun `停用判定为维护`() {
        val raw = JSONObject().put("isOnline", 1).put("isWorking", 0).put("deactivated", 1)
        assertEquals(DeviceState.MAINTENANCE, deviceRepo().resolveState(raw))
    }

    @Test
    fun `字段缺失时不得判为可用`() {
        // 关键断言：未知状态不能默认显示可用。
        assertEquals(DeviceState.UNKNOWN, deviceRepo().resolveState(JSONObject()))
        val onlyOnline = JSONObject().put("isOnline", 1)
        assertEquals(DeviceState.UNKNOWN, deviceRepo().resolveState(onlyOnline))
    }

    // ---- 设备解析 ----

    @Test
    fun `解析实测设备字段`() {
        val raw = JSONObject()
            .put("id", 6616153973523456L)
            .put("deviceCode", "WLX10015")
            .put("machineCode", "WLX10015")
            .put("catCode", "C0001")
            .put("schoolId", "0")
            .put("buildingName", "B33")
            .put("floorName", "10楼")
            .put("isOnline", 1)
            .put("isWorking", 0)
            .put("imei", "867459040378507")

        val device = deviceRepo().parseDevice(raw, roomName = "1号洗衣房")
        assertNotNull(device)
        assertEquals("WLX10015", device!!.deviceCode)
        assertEquals(DeviceType.WASHER, device.type)
        assertEquals(DeviceState.AVAILABLE, device.state)
        assertTrue(device.location!!.contains("B33"))
        assertTrue(device.location!!.contains("1号洗衣房"))
    }

    @Test
    fun `缺少设备编码则不产出设备`() {
        assertNull(deviceRepo().parseDevice(JSONObject().put("isOnline", 1)))
    }

    @Test
    fun `machineCode 可作为 deviceCode 兜底`() {
        val raw = JSONObject().put("machineCode", "WLY0004").put("isOnline", 1).put("isWorking", 0)
        assertEquals("WLY0004", deviceRepo().parseDevice(raw)?.deviceCode)
    }

    @Test
    fun `房间设备与未分房设备都要解析出来`() {
        // ListDeviceInfoModal 有两个顶层数组：roomDevices 与 noRoomDevices。
        // 只读前者会把未分配房间的设备整批丢掉。
        val response = JSONObject().put(
            "data",
            JSONObject()
                .put(
                    "roomDevices",
                    org.json.JSONArray().put(
                        JSONObject()
                            .put("roomName", "1号洗衣房")
                            .put(
                                "deviceList",
                                org.json.JSONArray().put(
                                    JSONObject()
                                        .put("deviceCode", "INROOM1")
                                        .put("isOnline", 1)
                                        .put("isWorking", 0),
                                ),
                            ),
                    ),
                )
                .put(
                    "noRoomDevices",
                    org.json.JSONArray().put(
                        JSONObject()
                            .put("deviceCode", "NOROOM1")
                            .put("buildingName", "B33")
                            .put("isOnline", 1)
                            .put("isWorking", 0),
                    ),
                ),
        )
        val devices = deviceRepo().parseRoomDevices(response, DeviceType.WASHER)
        assertEquals(2, devices.size)
        assertEquals(setOf("INROOM1", "NOROOM1"), devices.mapNotNull { it.deviceCode }.toSet())
    }

    @Test
    fun `只有 roomDevices 时不报错`() {
        val response = JSONObject().put(
            "data",
            JSONObject().put("roomDevices", org.json.JSONArray()),
        )
        assertEquals(0, deviceRepo().parseRoomDevices(response, DeviceType.WASHER).size)
    }

    // ---- 订单状态 ----

    @Test
    fun `实测 orderStatus 5 是已完成`() {
        assertEquals(OrderStatus.COMPLETED, OrderStatus.fromServer(5))
    }

    @Test
    fun `未观测的状态码落到 UNKNOWN`() {
        // 关键断言：不猜。
        assertEquals(OrderStatus.UNKNOWN, OrderStatus.fromServer(1))
        assertEquals(OrderStatus.UNKNOWN, OrderStatus.fromServer(99))
        assertEquals(OrderStatus.UNKNOWN, OrderStatus.fromServer(null))
    }

    @Test
    fun `支付状态由支付时间与结算标志推导`() {
        assertEquals(PaymentStatus.PAID, PaymentStatus.fromServer(1795835995703L, 1, null))
        assertEquals(PaymentStatus.UNPAID, PaymentStatus.fromServer(null, null, null))
        assertEquals(PaymentStatus.REFUNDED, PaymentStatus.fromServer(1795835995703L, 1, "R123"))
    }

    // ---- 订单解析 ----

    @Test
    fun `解析实测订单字段`() {
        val raw = JSONObject()
            .put("id", "6b0a4856f954ba62ba6bd1aa")
            .put("orderNo", "2126516388267520001")
            .put("deviceCode", "CF003649")
            .put("productCategoryCode", "C0002")
            .put("paidAmount", 0.57)
            .put("orderStatus", 5)
            .put("payTimestamp", 1795835995703L)
            .put("isSettlement", 1)
            .put("createTimestamp", 1795835990384L)
            .put("deviceWorkModeName", "快速")
            .put("deviceInfo", JSONObject().put("id", 0))

        val order = orderRepo().parseOrder(raw)
        assertNotNull(order)
        assertEquals("6b0a4856f954ba62ba6bd1aa", order!!.orderId)
        assertEquals("2126516388267520001", order.orderNo)
        assertEquals("CF003649", order.deviceCode)
        assertEquals(57L, order.amountMinor)
        assertEquals("0.57", order.amountYuan)
        assertEquals(OrderStatus.COMPLETED, order.status)
        assertEquals(PaymentStatus.PAID, order.paymentStatus)
        assertEquals("快速", order.workModeName)
    }

    @Test
    fun `缺少订单号则不产出订单`() {
        assertNull(orderRepo().parseOrder(JSONObject().put("paidAmount", 1.0)))
    }

    @Test
    fun `只有 orderNo 也能解析`() {
        // 服务端两种标识都可能单独出现，任一个存在就该展示。
        val order = orderRepo().parseOrder(JSONObject().put("orderNo", "N1").put("orderStatus", 5))
        assertNotNull(order)
        assertEquals("N1", order!!.orderId)
        assertEquals("N1", order.orderNo)
    }

    @Test
    fun `金额缺失时保留 null 而非零`() {
        val raw = JSONObject().put("orderNo", "X1").put("orderStatus", 5)
        val order = orderRepo().parseOrder(raw)
        assertNull(order!!.amountMinor)
        assertEquals("—", order.amountYuan)
    }
}
