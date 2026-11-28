package com.water.widget.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首页门锁开关的文案、统计与落盘加密契约。
 *
 * 纯 JVM，不依赖 Android，也不依赖任何「内置锁」概念 ——
 * 通用版的绑定只来自校园账号登录，这里验证的是与绑定来源无关的呈现逻辑。
 */
class DormDoorUiTest {

    private fun sampleBinding(authKey: String = "k".repeat(32)) = DoorLockBinding(
        identity = "a02b4393ffe0391b",
        label = "9号宿舍 536",
        bleMac = "80:30:00:21:41:53",
        authKey = authKey,
        rand16Hex = DoorKeyDerivation.RAND16_HEX
    )

    // -----------------------------------------------------------------
    // 首页开关文案
    // -----------------------------------------------------------------

    @Test
    fun `subtitle reports objective conditions before past results`() {
        val opened = DormDoorUiState(
            hasBinding = true,
            permissionGranted = true,
            bluetoothReady = true,
            message = DormDoorText.opened(4_593)
        )
        assertEquals("门已打开 · 用时 4.6 秒", DormDoorText.subtitle(opened))

        // 蓝牙关掉后不能再显示「门已打开」，否则会让人以为还能再开一次
        assertEquals(
            "蓝牙未开启，打开后即可直接开门",
            DormDoorText.subtitle(opened.copy(bluetoothReady = false))
        )
        assertEquals(
            "需要允许「附近的设备」权限才能开门",
            DormDoorText.subtitle(opened.copy(permissionGranted = false))
        )
    }

    @Test
    fun `subtitle shows the running stage while unlocking`() {
        val busy = DormDoorUiState(
            hasBinding = true,
            permissionGranted = true,
            bluetoothReady = true,
            busy = true,
            stage = DoorStage.UNLOCKING,
            message = "上一次的结果不该继续显示"
        )
        assertEquals("正在开门…", DormDoorText.subtitle(busy))
    }

    @Test
    fun `subtitle reports a missing binding instead of pretending it can open`() {
        val state = DormDoorUiState(hasBinding = false, permissionGranted = true, bluetoothReady = true)
        assertTrue(DormDoorText.subtitle(state).contains("尚未绑定"))
        assertFalse(state.canUnlock)
    }

    @Test
    fun `in flight operation disables the action and reports the running stage`() {
        val busy = DormDoorUiState(
            hasBinding = true,
            busy = true,
            unlockSnapshot = UnlockSnapshot("op", DoorStage.UNLOCKING, null, 0L)
        )
        assertEquals(DormDoorAction.PROCESSING, busy.action)
        assertFalse(busy.canUnlock)
    }

    @Test
    fun `opened text formats elapsed seconds in one decimal`() {
        assertEquals("门已打开 · 用时 4.6 秒", DormDoorText.opened(4_593))
        assertEquals("门已打开 · 用时 0.3 秒", DormDoorText.opened(300))
    }

    @Test
    fun `failure text stays readable for the top real world failures`() {
        assertEquals("门锁没有响应，请靠近后重试", DormDoorText.failure(DoorFailure.HANDSHAKE_TIMEOUT))
        assertEquals("连接门锁失败，请靠近后重试", DormDoorText.failure(DoorFailure.CONNECT_FAILED))
        assertEquals("附近没有找到这把门锁，请靠近后重试", DormDoorText.failure(DoorFailure.DEVICE_NOT_FOUND))
    }

    @Test
    fun `unconfirmed is its own failure kind not a generic failure`() {
        // 「未确认」必须与「失败」区分：写成功只代表指令发出去了，门可能已经开了。
        // 早期把它当 succes（failure=null）传出去，磁贴会显示「已开门」而门没动。
        val text = DormDoorText.failure(DoorFailure.UNCONFIRMED)
        assertTrue("应说明未收到回执：$text", text.contains("未收到回执"))
        assertTrue("不应说成开门失败：$text", !text.contains("失败"))
        assertNotEquals(DormDoorText.failure(DoorFailure.UNKNOWN), text)
    }

    @Test
    fun `binding summary shows the lock name when bound`() {
        val bound = DormDoorUiState(hasBinding = true, label = "9号男生宿舍 5层 536房间")
        assertTrue(bound.bindingSummary.contains("9号男生宿舍 5层 536房间"))

        val unbound = DormDoorUiState(hasBinding = false)
        assertTrue("未绑定时应给操作引导", unbound.bindingSummary.contains("登录"))
    }

    // -----------------------------------------------------------------
    // 开门统计
    // -----------------------------------------------------------------

    @Test
    fun `stats start empty and report no fabricated rate`() {
        val stats = DormDoorStats()
        assertEquals(0, stats.total)
        assertNull("没有样本时不应编造成功率", stats.successRate)
        assertNull(stats.averageSuccessMillis)
        assertEquals("", stats.summary())
    }

    @Test
    fun `stats keep only the most recent capacity`() {
        var stats = DormDoorStats()
        repeat(DormDoorStats.CAPACITY + 5) {
            stats = stats.record(DormDoorAttempt(opened = true, elapsedMillis = 1000))
        }
        assertEquals(DormDoorStats.CAPACITY, stats.total)
    }

    @Test
    fun `stats compute rate and average from opened attempts only`() {
        val stats = DormDoorStats()
            .record(DormDoorAttempt(opened = true, elapsedMillis = 4_000))
            .record(DormDoorAttempt(opened = false, elapsedMillis = 0, failure = DoorFailure.CONNECT_FAILED))
            .record(DormDoorAttempt(opened = true, elapsedMillis = 6_000))

        assertEquals(3, stats.total)
        assertEquals(2, stats.openedCount)
        assertEquals(1, stats.failedCount)
        assertEquals(2.0 / 3.0, requireNotNull(stats.successRate), 1e-9)
        assertEquals(5_000L, stats.averageSuccessMillis)
        assertTrue(stats.summary().contains("最近 3 次成功 2 次"))
    }

    @Test
    fun `stats count trailing failures for the hint threshold`() {
        val stats = DormDoorStats()
            .record(DormDoorAttempt(opened = true, elapsedMillis = 1_000))
            .record(DormDoorAttempt(opened = false, elapsedMillis = 0, failure = DoorFailure.CONNECT_FAILED))
            .record(DormDoorAttempt(opened = false, elapsedMillis = 0, failure = DoorFailure.CONNECT_FAILED))
            .record(DormDoorAttempt(opened = false, elapsedMillis = 0, failure = DoorFailure.TIMEOUT))

        assertEquals(3, stats.consecutiveFailures)
        assertTrue(stats.consecutiveFailures >= DormDoorStats.CONSECUTIVE_FAILURE_HINT)
    }

    @Test
    fun `stats codec round trips`() {
        val stats = DormDoorStats()
            .record(DormDoorAttempt(opened = true, elapsedMillis = 4_593))
            .record(DormDoorAttempt(opened = false, elapsedMillis = 0, failure = DoorFailure.UNLOCK_REJECTED))

        val restored = DormDoorStatsCodec.decode(DormDoorStatsCodec.encode(stats))
        assertEquals(stats.attempts.size, restored.attempts.size)
        assertEquals(true, restored.attempts[0].opened)
        assertEquals(4_593L, restored.attempts[0].elapsedMillis)
        assertEquals(DoorFailure.UNLOCK_REJECTED, restored.attempts[1].failure)
    }

    @Test
    fun `stats codec tolerates garbage instead of throwing`() {
        assertEquals(0, DormDoorStatsCodec.decode("").total)
        assertEquals(0, DormDoorStatsCodec.decode("garbage;;1").total)

        // 未知失败原因退化成 UNKNOWN，不丢整行
        val restored = DormDoorStatsCodec.decode("0,120,NOT_A_REAL_REASON")
        assertEquals(1, restored.total)
        assertEquals(DoorFailure.UNKNOWN, restored.attempts[0].failure)

        // 成功行不应带失败原因
        assertEquals(null, DormDoorStatsCodec.decode("1,900,").attempts[0].failure)
    }

    // -----------------------------------------------------------------
    // 落盘加密契约
    // -----------------------------------------------------------------

    @Test
    fun `binding survives the storage cipher round trip`() {
        // 存储层用 cipher 包一层，「写进去能读回来」的语义必须不变。
        // 真正的机密性由 KeystoreSecretCipher 提供（需要 Android Keystore，
        // 在 JVM 单测里不可用），这里验证的是 cipher 契约与编解码的配合。
        val cipher: SecretCipher = PlainTextCipher()
        val binding = sampleBinding()
        val plain = DoorBindingCodec.encode(binding)
        val sealed = cipher.encrypt(plain)

        assertNotEquals("落盘文本不应与明文完全相同", plain, sealed)
        assertEquals(plain, cipher.decrypt(sealed))
        assertEquals(binding, DoorBindingCodec.decode(requireNotNull(cipher.decrypt(sealed))))
    }

    @Test
    fun `cipher refuses to pretend it decrypted unknown data`() {
        val cipher: SecretCipher = PlainTextCipher()
        assertNull("没有前缀的数据不是密文", cipher.decrypt("enc1:not-ours"))
    }

    @Test
    fun `undecryptable payload is reported as unreadable not as empty`() {
        // 关键区分：解不开 ≠ 没有绑定。
        // 若把解不开当成空表，下一次写入会以空表为基准，把原密文整个覆盖掉。
        val cipher: SecretCipher = PlainTextCipher()
        val stored = "enc1:corrupted"          // 有密文前缀但解不出来
        assertNull(cipher.decrypt(stored))
        assertTrue(
            "带密文前缀却解不开，必须能被识别成「读不出来」",
            cipher.decrypt(stored) == null && stored.startsWith("enc1:")
        )
    }
}
