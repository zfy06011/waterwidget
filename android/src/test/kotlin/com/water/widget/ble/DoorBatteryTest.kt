package com.water.widget.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 门锁电量的解析与呈现。
 *
 * 数据来源只有一条：BLE `0x8001` 状态帧的 `Dp_data[3]`。
 * 这条取法与官方小程序一致（`pages/doorLock/scanOpen/index.vue` 的
 * `case 8: y = h[0].Dp_data[3]; this.data.quantity = y`），已逐字节比对过。
 */
class DoorBatteryTest {

    /**
     * 构造 `0x8001` 状态帧的 Data 段。
     *
     * 布局：`Dp_id(1) Dp_type(1) Dp_len(1) Dp_data(len)`
     * 电量是 `Dp_data[3]`，即整段第 7 个字节。
     */
    private fun batteryData(percent: Int): ByteArray = byteArrayOf(
        0x08, 0x02, 0x04,
        0x00, 0x00, 0x00,
        percent.toByte()
    )

    private fun session(): DoorUnlockSession = DoorUnlockSession(
        DoorLockBinding(
            identity = "0123456789abcdef",
            label = "test",
            bleMac = "AA:BB:CC:DD:EE:FF",
            authKey = "k".repeat(32),
            rand16Hex = DoorKeyDerivation.RAND16_HEX
        )
    )

    // -----------------------------------------------------------------
    // 帧解析
    // -----------------------------------------------------------------

    @Test
    fun `parses the real device sample of 30 percent`() {
        // 真机样本：Cmd=0x8001, Data = 08 02 04 00 00 00 1e -> 0x1e = 30
        val frame = DoorFrameData(sn = 1, ack = 0, cmd = DoorFrame.CMD_STATUS, payload = batteryData(0x1e))
        assertEquals(30, session().parseBattery(frame))
    }

    @Test
    fun `parses boundary values`() {
        val s = session()
        assertEquals(
            0,
            s.parseBattery(DoorFrameData(1, 0, DoorFrame.CMD_STATUS, batteryData(0)))
        )
        assertEquals(
            100,
            s.parseBattery(DoorFrameData(1, 0, DoorFrame.CMD_STATUS, batteryData(100)))
        )
    }

    @Test
    fun `ignores frames that are not status reports`() {
        // 开锁回执（0x0002）里也可能有类似字节，绝不能拿来当电量
        val frame = DoorFrameData(1, 0, DoorFrame.CMD_DATA, batteryData(0x1e))
        assertNull(session().parseBattery(frame))
    }

    @Test
    fun `ignores status frame whose dp id is not battery`() {
        // Dp_id=36 是「门锁常开」，不是电量；不能把它的数据当百分比
        val payload = byteArrayOf(0x24, 0x02, 0x04, 0x00, 0x00, 0x00, 0x1e)
        val frame = DoorFrameData(1, 0, DoorFrame.CMD_STATUS, payload)
        assertNull("Dp_id 不是 8 时不应报电量", session().parseBattery(frame))
    }

    @Test
    fun `ignores truncated status frame`() {
        val payload = byteArrayOf(0x08, 0x02, 0x04, 0x00, 0x00)
        val frame = DoorFrameData(1, 0, DoorFrame.CMD_STATUS, payload)
        assertNull(session().parseBattery(frame))
    }

    // -----------------------------------------------------------------
    // 文案
    // -----------------------------------------------------------------

    @Test
    fun `describe renders percent and age`() {
        val now = 1_795_000_000_000L
        val fresh = DoorBatteryStore.Reading("id", 80, now - 30_000L)
        assertTrue(DoorBatteryStore.describe(fresh, now).contains("电量 80%"))
        assertTrue(DoorBatteryStore.describe(fresh, now).contains("刚刚"))

        val hours = DoorBatteryStore.Reading("id", 60, now - 3 * 3_600_000L)
        assertTrue(DoorBatteryStore.describe(hours, now).contains("3 小时前"))

        val days = DoorBatteryStore.Reading("id", 50, now - 2 * 86_400_000L)
        assertTrue(DoorBatteryStore.describe(days, now).contains("2 天前"))
    }

    @Test
    fun `describe warns when battery is low`() {
        val now = 1_795_000_000_000L
        val low = DoorBatteryStore.Reading("id", 15, now)
        assertTrue("低电量应给出提醒", DoorBatteryStore.describe(low, now).contains("电量偏低"))

        val ok = DoorBatteryStore.Reading("id", 21, now)
        assertTrue("高于阈值不该提醒", !DoorBatteryStore.describe(ok, now).contains("电量偏低"))
    }

    @Test
    fun `describe is empty without a reading`() {
        assertEquals("", DoorBatteryStore.describe(null))
    }

    @Test
    fun `low threshold is 20 percent`() {
        assertEquals(20, DoorBatteryStore.LOW_THRESHOLD)
        val now = 1_795_000_000_000L
        // 边界：正好 20 视为偏低
        assertTrue(
            DoorBatteryStore.describe(DoorBatteryStore.Reading("id", 20, now), now)
                .contains("电量偏低")
        )
    }

    // -----------------------------------------------------------------
    // 状态默认值
    // -----------------------------------------------------------------

    @Test
    fun `ui state has no battery text before the first unlock`() {
        val state = DormDoorUiState()
        assertEquals("", state.batteryText)
        assertTrue(!state.batteryLow)
    }

    @Test
    fun `opened result carries battery from the same session`() {
        val result = DoorOpenResult.Opened(elapsedMillis = 2_300L, batteryPercent = 30)
        assertEquals(30, result.batteryPercent)
        // 向后兼容：不传电量也能构造（磁贴/服务老调用点）
        assertEquals(null, DoorOpenResult.Opened(elapsedMillis = 1_000L).batteryPercent)
    }

    @Test
    fun `failed result can still carry a battery reading`() {
        val result = DoorOpenResult.Failed(
            reason = DoorFailure.HANDSHAKE_TIMEOUT,
            detail = "门锁没有响应",
            batteryPercent = 55
        )
        assertNotNull(result.batteryPercent)
    }
}
