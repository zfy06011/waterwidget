package com.water.widget.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DormDoorActionTest {
    private val bound = DormDoorUiState(
        hasBinding = true,
        bluetoothReady = true,
        permissionGranted = true
    )
    private val startedAt = 1_700_000_000_000L

    @Test fun `idle button says open and accepts clicks for a bound lock`() {
        assertEquals("开门", bound.action.label)
        assertTrue(bound.canUnlock)
        assertFalse(bound.copy(hasBinding = false).canUnlock)
        assertNull(bound.lastOperationAtMillis)
    }

    @Test fun `in flight snapshot disables the button and preserves text feedback`() {
        val state = bound.copy(unlockSnapshot = snapshot(null, DoorStage.IDLE))
        assertEquals("正在处理", state.action.label)
        assertFalse(state.canUnlock)
        assertEquals("正在连接门锁…", DormDoorText.subtitle(state))
    }

    @Test fun `confirmed button accepts clicks again immediately`() {
        val state = bound.copy(unlockSnapshot = snapshot(DoorOpenResult.Opened(267)))
        assertEquals("已确认", state.action.label)
        assertTrue(state.canUnlock)
        assertEquals(startedAt, state.lastOperationAtMillis)
    }

    @Test fun `unconfirmed button accepts clicks with a recovered snapshot`() {
        val state = bound.copy(
            unlockSnapshot = snapshot(DoorOpenResult.Unconfirmed(0)).copy(recoveredFromCrash = true)
        )
        assertEquals("未确认", state.action.label)
        assertTrue(state.canUnlock)
        assertEquals(startedAt, state.lastOperationAtMillis)
    }

    @Test fun `failed button accepts clicks and shows its own label`() {
        val state = bound.copy(
            unlockSnapshot = snapshot(DoorOpenResult.Failed(DoorFailure.TIMEOUT, ""), DoorStage.FAILED)
        )
        assertEquals("失败", state.action.label)
        assertTrue(state.canUnlock)
        assertEquals(startedAt, state.lastOperationAtMillis)
    }

    @Test fun `relative time says just now for less than a minute`() {
        assertEquals("刚刚", DormDoorText.relativeTime(startedAt, startedAt + 59_999))
        assertEquals("刚刚", DormDoorText.relativeTime(startedAt, startedAt - 1))
    }

    @Test fun `relative time shows whole minutes before the first hour`() {
        assertEquals("1 分钟前", DormDoorText.relativeTime(startedAt, startedAt + 60_000))
        assertEquals("3 分钟前", DormDoorText.relativeTime(startedAt, startedAt + 3 * 60_000 + 59_999))
        assertEquals("59 分钟前", DormDoorText.relativeTime(startedAt, startedAt + 3_599_999))
    }

    @Test fun `relative time shows whole hours from the first hour`() {
        assertEquals("1 小时前", DormDoorText.relativeTime(startedAt, startedAt + 3_600_000))
        assertEquals("3 小时前", DormDoorText.relativeTime(startedAt, startedAt + 3 * 3_600_000))
    }

    private fun snapshot(result: DoorOpenResult?, stage: DoorStage = DoorStage.DONE) =
        UnlockSnapshot("operation", stage, result, startedAt)
}
