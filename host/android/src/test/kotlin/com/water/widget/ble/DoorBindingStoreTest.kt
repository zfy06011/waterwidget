package com.water.widget.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DoorBindingStoreTest {

    /**
     * 存储层测试只需等长的替身 authKey，不涉及任何真实设备凭据。
     */
    private val sampleAuthKey: String =
        "0".repeat(32)

    private val sample = DoorLockBinding(
        serviceDeviceId = "1000000000000000001",
        identity = "001122aabbccddee",
        label = "9号男生宿舍 5层 536房间",
        bleMac = "02:11:22:33:44:55",
        authKey = sampleAuthKey,
        rand16Hex = "b4e5ee57b1891da80026e0764477ad86"
    )

    @Test
    fun `write then read round trips`() {
        val store = InMemoryDoorBindingStorage()
        store.write(sample)
        val loaded = store.read("001122aabbccddee")
        assertNotNull(loaded)
        assertEquals(sample, loaded)
    }

    @Test
    fun `write replaces same identity instead of duplicating`() {
        val store = InMemoryDoorBindingStorage()
        store.write(sample)
        store.write(sample.copy(label = "换宿舍后的新房间"))
        assertEquals(1, store.readAll().size)
        assertEquals("换宿舍后的新房间", store.readAll().first().label)
    }

    @Test
    fun `remove clears current selection`() {
        val store = InMemoryDoorBindingStorage()
        store.write(sample)
        store.setCurrent(sample.identity)
        store.remove(sample.identity)
        assertEquals(0, store.readAll().size)
        assertEquals("", store.currentIdentity())
    }

    @Test
    fun `identity lookup is case insensitive`() {
        val store = InMemoryDoorBindingStorage()
        store.write(sample)
        assertNotNull(store.read(sample.identity.uppercase()))
    }

    @Test
    fun `display label falls back to identity tail`() {
        val unnamed = sample.copy(label = "")
        assertTrue(unnamed.displayLabel.contains("ddee"))
    }

    @Test
    fun `binding rejects wrong length secrets`() {
        assertTrue(runCatching { sample.copy(rand16Hex = "0".repeat(31)) }.isFailure)
        assertTrue(runCatching { sample.copy(authKey = "x".repeat(31)) }.isFailure)
        assertTrue(runCatching { sample.copy(identity = "") }.isFailure)
    }

    @Test
    fun `codec round trips a binding`() {
        val encoded = DoorBindingCodec.encode(sample)
        val decoded = DoorBindingCodec.decode(encoded)
        assertEquals(sample, decoded)
    }

    @Test
    fun `codec rejects legacy nine field records`() {
        // 旧格式带三个预置密钥字段，语义已变。必须被拒绝，而不是错位解析。
        val legacy = listOf(
            "1000000000000000001",
            "001122aabbccddee",
            "9号男生宿舍 5层 536房间",
            "02:11:22:33:44:55",
            sampleAuthKey,
            "b4e5ee57b1891da80026e0764477ad86",
            "7319468847d7b1aee40dbf5dd963c999",
            "79df6d09da8a84d0be9c29c2a2827863",
            "a3b835327358959ad312a738af12695c"
        ).joinToString("\u0001")
        assertNull("旧格式记录应被拒绝", DoorBindingCodec.decode(legacy))
    }

    @Test
    fun `codec rejects truncated records`() {
        val short = listOf("a", "001122aabbccddee", "房间").joinToString("\u0001")
        assertNull(DoorBindingCodec.decode(short))
    }

    @Test
    fun `codec rejects record with invalid auth key`() {
        val bad = listOf(
            "", "001122aabbccddee", "房间", "02:11:22:33:44:55", "too-short",
            "b4e5ee57b1891da80026e0764477ad86"
        ).joinToString("\u0001")
        assertNull(DoorBindingCodec.decode(bad))
    }

    @Test
    fun `codec sanitizes separator inside label`() {
        val withSep = sample.copy(label = "房间\u0001名")
        val decoded = DoorBindingCodec.decode(DoorBindingCodec.encode(withSep))
        assertNotNull(decoded)
        assertTrue("房间名里的分隔符应被替换", !decoded!!.label.contains('\u0001'))
    }

    @Test
    fun `unlock payload is lockeropen command`() {
        // 真机 `17:04:58.521`：Cmd=2 Len=5 Data=0600020100
        val payload = DoorUnlockSession.hexToBytes(DoorUnlockSession.UNLOCK_PAYLOAD_HEX)
        assertEquals(5, payload.size)
        assertEquals("0600020100", DoorUnlockSession.bytesToHex(payload))
        // LOCKQUERY 不能用：它同样让设备回 status=0，但门不会开
        assertNotEquals(DoorUnlockSession.UNLOCK_PAYLOAD_HEX, DoorUnlockSession.QUERY_PAYLOAD_HEX)
    }
}
