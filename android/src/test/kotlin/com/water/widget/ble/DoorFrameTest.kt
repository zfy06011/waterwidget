package com.water.widget.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 门锁帧编解码与协议常量的结构性回归。
 *
 * 这里**不含**真机抓包向量：通用版没有内置锁，也就不保留任何具体设备的密文。
 * 真机链路验证在 `frida/` 的 Python 参考实现与 handoff 里，不随 App 分发。
 */
class DoorFrameTest {

    private fun binding(authKey: String = "k".repeat(32)) = DoorLockBinding(
        identity = "0123456789abcdef",
        label = "test",
        bleMac = "AA:BB:CC:DD:EE:FF",
        authKey = authKey,
        rand16Hex = DoorKeyDerivation.RAND16_HEX
    )

    @Test
    fun `crc16 matches known frames`() {
        val frame = DoorUnlockSession.hexToBytes("00000005000000008001000a02000702000002260100")
        assertEquals(53527, DoorFrame.crc16(frame))

        val frame2 = DoorUnlockSession.hexToBytes("00000005000000008001000428040102")
        assertEquals(42387, DoorFrame.crc16(frame2))
    }

    @Test
    fun `frame build round trips through parse`() {
        val built = DoorFrame.build(5, 0, DoorFrame.CMD_STATUS, DoorUnlockSession.hexToBytes("28040102"))
        assertEquals(18, built.size)
        assertEquals(0x28, built[12].toInt() and 0xFF)

        val parsed = DoorFrame.parse(built)
        assertNotNull(parsed)
        assertEquals(5, parsed!!.sn)
        assertEquals(0, parsed.ack)
        assertEquals(DoorFrame.CMD_STATUS, parsed.cmd)
        assertEquals("28040102", DoorUnlockSession.bytesToHex(parsed.payload))
    }

    @Test
    fun `parse rejects corrupted crc`() {
        val built = DoorFrame.build(5, 0, DoorFrame.CMD_STATUS, DoorUnlockSession.hexToBytes("28040102"))
        built[built.size - 1] = (built[built.size - 1].toInt() xor 0xFF).toByte()
        assertNull(DoorFrame.parse(built))
    }

    @Test
    fun `unlock payload is lockeropen not lockquery`() {
        // 发 LOCKQUERY 时设备也回 status=0，但门不会开 —— 这个常量错了会静默失败
        assertEquals("0600020100", DoorUnlockSession.UNLOCK_PAYLOAD_HEX)
        assertTrue(
            "LOCKQUERY 不能用作开锁载荷",
            DoorUnlockSession.QUERY_PAYLOAD_HEX != DoorUnlockSession.UNLOCK_PAYLOAD_HEX
        )
    }

    @Test
    fun `identity packet fails before handshake completes`() {
        val session = DoorUnlockSession(binding())
        session.handshakePackets()
        assertTrue(!session.isHandshakeComplete)
        assertTrue(runCatching { session.identityPacket() }.isFailure)
    }

    @Test
    fun `unlock packet fails before handshake completes`() {
        val session = DoorUnlockSession(binding())
        session.handshakePackets()
        assertTrue(runCatching { session.unlockPacket() }.isFailure)
    }

    @Test
    fun `business packet returns null before handshake completes`() {
        val session = DoorUnlockSession(binding())
        session.handshakePackets()
        assertNull(session.onBusinessPacket(ByteArray(40)))
    }

    @Test
    fun `binding rejects malformed inputs`() {
        val sample = binding()
        assertTrue(runCatching { sample.copy(authKey = "too-short") }.isFailure)
        assertTrue(runCatching { sample.copy(identity = "") }.isFailure)
        assertTrue(runCatching { sample.copy(rand16Hex = "zz") }.isFailure)
    }

    @Test
    fun `zero pad keeps exact multiple untouched`() {
        assertEquals(32, DoorCrypto.zeroPad(ByteArray(32) { it.toByte() }).size)
        assertEquals(16, DoorCrypto.zeroPad(ByteArray(14)).size)
        assertEquals(48, DoorCrypto.zeroPad(ByteArray(44)).size)
    }

    @Test
    fun `unwrap rejects non aes packet`() {
        val key = DoorKeyDerivation.sessionKey(DoorKeyDerivation.hexToBytes("b7b063fb7073"))
        assertNull(DoorCrypto.unwrap(key, byteArrayOf(0x00) + ByteArray(32)))
        assertNull(DoorCrypto.unwrap(key, ByteArray(8)))
    }

    @Test
    fun `handshake produces exactly one packet`() {
        // 真机只有一次写入；多发会让设备不响应。这里只校验数量，不比对具体字节。
        val session = DoorUnlockSession(binding())
        assertEquals(1, session.handshakePackets().size)
    }
}
