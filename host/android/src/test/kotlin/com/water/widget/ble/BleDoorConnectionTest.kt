package com.water.widget.ble

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BleDoorConnectionTest {
    @Test
    fun `valid MAC connects directly without scanning`() = runBlocking {
        val ble = FakeBle()

        assertNull(ble.connectToDoor(MAC.lowercase()))

        assertEquals(listOf("remote:$MAC", "connect:direct"), ble.calls)
    }

    @Test
    fun `empty MAC scans by advertised service`() = runBlocking {
        val ble = FakeBle()

        assertNull(ble.connectToDoor(""))

        assertEquals(listOf("scan:", "connect:scanned"), ble.calls)
    }

    @Test
    fun `malformed MAC scans without passing an invalid address to Android`() = runBlocking {
        val ble = FakeBle()

        assertNull(ble.connectToDoor("invalid"))

        assertEquals(listOf("scan:", "connect:scanned"), ble.calls)
    }

    @Test
    fun `rejected remote handle falls back to scanning for the valid MAC`() = runBlocking {
        val ble = FakeBle(rejectRemote = true)

        assertNull(ble.connectToDoor(MAC))

        assertEquals(listOf("remote:$MAC", "scan:$MAC", "connect:scanned"), ble.calls)
    }

    @Test
    fun `direct GATT failure falls back to one successful scanned connection`() = runBlocking {
        val ble = FakeBle(directFailure = "GATT 状态 133")

        assertNull(ble.connectToDoor(MAC))

        assertEquals(listOf("remote:$MAC", "connect:direct", "scan:$MAC", "connect:scanned"), ble.calls)
        assertTrue(ble.retries.single().contains("GATT 状态 133"))
    }

    @Test
    fun `direct and fallback connection failures retain their individual reasons`() = runBlocking {
        val ble = FakeBle(directFailure = "GATT 状态 133", scannedFailures = listOf("CCCD 写入失败（GATT 状态 3）"))

        val failure = requireNotNull(ble.connectToDoor(MAC))

        assertEquals(DoorFailure.CONNECT_FAILED, failure.reason)
        assertTrue(failure.detail.contains("直连失败：GATT 状态 133"))
        assertTrue(failure.detail.contains("回退扫描后连接失败：CCCD 写入失败（GATT 状态 3）"))
        assertEquals(listOf("remote:$MAC", "connect:direct", "scan:$MAC", "connect:scanned"), ble.calls)
    }

    @Test
    fun `missing fallback advertisement retains the direct failure`() = runBlocking {
        val ble = FakeBle(directFailure = "GATT 状态 133", scanFindsDevice = false)

        val failure = requireNotNull(ble.connectToDoor(MAC))

        assertEquals(DoorFailure.CONNECT_FAILED, failure.reason)
        assertTrue(failure.detail.contains("直连失败：GATT 状态 133"))
        assertTrue(failure.detail.contains("回退扫描未找到门锁"))
        assertEquals(listOf("remote:$MAC", "connect:direct", "scan:$MAC"), ble.calls)
    }

    @Test
    fun `scan only path retries its first failed connection`() = runBlocking {
        val ble = FakeBle(scannedFailures = listOf("GATT 状态 133"))

        assertNull(ble.connectToDoor(""))

        assertEquals(listOf("scan:", "connect:scanned", "connect:scanned"), ble.calls)
    }

    /**
     * 连接进行中被取消时，不得继续回退扫描。
     *
     * 注意：GATT 句柄释放等待已移入 `BleDoorTransport.connect()`（不可在此伪造），
     * 所以这里改成让假 connect 本身挂起，验证的是 `connectToDoor` 的取消传播契约 ——
     * 无论等待发生在哪一层，取消后都不该再发起扫描。
     */
    @Test
    fun `cancellation during connect prevents fallback scan`() = runBlocking {
        val ble = FakeBle(directFailure = "GATT 状态 133", suspendConnect = true)
        val job = launch(start = CoroutineStart.UNDISPATCHED) { ble.connectToDoor(MAC) }

        assertFalse(job.isCompleted)
        assertEquals(listOf("remote:$MAC", "connect:direct"), ble.calls)
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        // 关键断言：取消后没有 scan，也没有第二次 connect。
        assertEquals(listOf("remote:$MAC", "connect:direct"), ble.calls)
    }

    private class FakeBle(
        private val directFailure: String? = null,
        private val scannedFailures: List<String> = emptyList(),
        private val rejectRemote: Boolean = false,
        private val scanFindsDevice: Boolean = true,
        /** 直连时挂起，用于验证取消传播。 */
        private val suspendConnect: Boolean = false
    ) {
        val calls = mutableListOf<String>()
        val retries = mutableListOf<String>()
        private var scannedAttempts = 0

        suspend fun connectToDoor(mac: String) = com.water.widget.ble.connectToDoor(
            mac = mac,
            remoteDevice = { address ->
                calls += "remote:$address"
                require(!rejectRemote)
                "direct"
            },
            scan = { address ->
                calls += "scan:$address"
                "scanned".takeIf { scanFindsDevice }
            },
            connect = { device ->
                calls += "connect:$device"
                if (device == "direct" && suspendConnect) awaitCancellation()
                if (device == "direct") directFailure else scannedFailures.getOrNull(scannedAttempts++)
            },
            onRetry = { retries += it }
        )
    }

    private companion object {
        const val MAC = "01:23:45:67:89:AB"
    }
}
