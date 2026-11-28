package com.water.widget.ble

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 门锁蓝牙协议（厂商 LJ）的纯算法层。
 *
 * 这一层不依赖 Android，可以直接在 JVM 单元测试里跑，用真机抓到的密文做回归。
 *
 * 帧结构（大端）：
 * ```
 * SN 4B | ACK_SN 4B | Cmd 2B | Len 2B | Data Len B | CRC16 2B | 零填充到 16B 倍数
 * ```
 * CRC16 为 Modbus 变体（多项式 0xA001，初值 0xFFFF），覆盖 CRC 之前的全部字节。
 *
 * 线上格式：`0x05 || IV(16B) || AES-128-CBC 密文`，填充为**零填充**而非 PKCS7。
 */
object DoorFrame {

    const val CMD_DEVICE_INFO = 0x0000
    const val CMD_IDENTITY = 0x0001
    /** 命令字 2：下发侧是开锁指令，回执侧是「指令执行结果」。 */
    const val CMD_DATA = 0x0002
    const val CMD_STATUS = 0x8001
    const val CMD_UNLOCK_RECORD = 0x8003

    /** 线上密文前缀，表示「后面是 16 字节 IV + AES-CBC 密文」。 */
    const val WIRE_FLAG_AES = 0x05

    /** 帧头固定长度：SN(4) + ACK(4) + Cmd(2) + Len(2)。 */
    const val HEADER_LENGTH = 12

    /** Modbus CRC16。 */
    fun crc16(data: ByteArray): Int {
        var crc = 0xFFFF
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
            }
        }
        return crc and 0xFFFF
    }

    /** 组一帧明文（未加密）。 */
    fun build(sn: Int, ack: Int, cmd: Int, payload: ByteArray): ByteArray {
        val head = ByteArray(HEADER_LENGTH)
        putInt(head, 0, sn)
        putInt(head, 4, ack)
        putShort(head, 8, cmd)
        putShort(head, 10, payload.size)
        val body = head + payload
        val crc = crc16(body)
        val frame = ByteArray(body.size + 2)
        body.copyInto(frame)
        putShort(frame, body.size, crc)
        return frame
    }

    /** 解析明文帧。CRC 不符时返回 null（协议文档自述厂家 CRC 可信、长度可能不可信）。 */
    fun parse(frame: ByteArray): DoorFrameData? {
        if (frame.size < HEADER_LENGTH + 2) return null
        val sn = readInt(frame, 0)
        val ack = readInt(frame, 4)
        val cmd = readShort(frame, 8)
        val len = readShort(frame, 10)
        if (len < 0 || HEADER_LENGTH + len + 2 > frame.size) return null
        val bodyEnd = HEADER_LENGTH + len
        val expected = readShort(frame, bodyEnd)
        val actual = crc16(frame.copyOfRange(0, bodyEnd))
        if (expected != actual) return null
        return DoorFrameData(
            sn = sn,
            ack = ack,
            cmd = cmd,
            payload = frame.copyOfRange(HEADER_LENGTH, bodyEnd)
        )
    }

    fun putInt(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value ushr 24).toByte()
        target[offset + 1] = (value ushr 16).toByte()
        target[offset + 2] = (value ushr 8).toByte()
        target[offset + 3] = value.toByte()
    }

    fun putShort(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value ushr 8).toByte()
        target[offset + 1] = value.toByte()
    }

    fun readInt(source: ByteArray, offset: Int): Int =
        ((source[offset].toInt() and 0xFF) shl 24) or
            ((source[offset + 1].toInt() and 0xFF) shl 16) or
            ((source[offset + 2].toInt() and 0xFF) shl 8) or
            (source[offset + 3].toInt() and 0xFF)

    fun readShort(source: ByteArray, offset: Int): Int =
        ((source[offset].toInt() and 0xFF) shl 8) or (source[offset + 1].toInt() and 0xFF)

    /**
     * 解析设备信息帧（Cmd=0）的数据段。
     *
     * 数据段布局：`00 0b 03 00 00 01 | srand(6B) | 01 02 | authKey(32B) | ...`
     * 其中 `03` 是「后接 3 字节」的标记，`01` 是 authKey 的长度标记。
     * 这里按偏移直接取，避免依赖标记位的细微差异。
     */
    fun parseDeviceInfo(payload: ByteArray): DoorDeviceInfo? {
        // 头部固定 6 字节，随后 srand 6 字节，再 2 字节标记，随后 authKey 32 字节。
        val srandOffset = 6
        val authKeyOffset = 14
        if (payload.size < authKeyOffset + 32) return null
        val srand = payload.copyOfRange(srandOffset, srandOffset + 6)
        val authKey = payload.copyOfRange(authKeyOffset, authKeyOffset + 32)
        return DoorDeviceInfo(srand = srand, authKeyAscii = authKey)
    }
}

/** 一帧解析后的明文。 */
data class DoorFrameData(
    val sn: Int,
    val ack: Int,
    val cmd: Int,
    val payload: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DoorFrameData) return false
        return sn == other.sn && ack == other.ack && cmd == other.cmd &&
            payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = sn
        result = 31 * result + ack
        result = 31 * result + cmd
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

/** 握手时从锁读到的设备信息。 */
data class DoorDeviceInfo(
    val srand: ByteArray,
    /** authKey 的原始 32 字节 ASCII。 */
    val authKeyAscii: ByteArray
) {
    val authKey: String get() = String(authKeyAscii, Charsets.US_ASCII)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DoorDeviceInfo) return false
        return srand.contentEquals(other.srand) && authKeyAscii.contentEquals(other.authKeyAscii)
    }

    override fun hashCode(): Int = 31 * srand.contentHashCode() + authKeyAscii.contentHashCode()
}

/**
 * AES-128-CBC 加解密。
 *
 * 填充使用**零填充**：明文补 0x00 到 16 的倍数。若明文刚好是 16 的倍数，
 * 不再追加整块（与抓包一致：44 字节明文补到 48，32 字节明文保持 32）。
 */
object DoorCrypto {

    private const val TRANSFORMATION = "AES/CBC/NoPadding"
    private const val BLOCK = 16

    fun zeroPad(data: ByteArray): ByteArray {
        val remainder = data.size % BLOCK
        if (remainder == 0) return data
        return data + ByteArray(BLOCK - remainder)
    }

    fun encrypt(key: ByteArray, iv: ByteArray, plain: ByteArray): ByteArray =
        run(key, iv, zeroPad(plain), Cipher.ENCRYPT_MODE)

    /** 解密。返回的是去掉尾随零填充前的原始块，调用方按帧头长度自取。 */
    fun decrypt(key: ByteArray, iv: ByteArray, cipherText: ByteArray): ByteArray =
        run(key, iv, cipherText, Cipher.DECRYPT_MODE)

    private fun run(key: ByteArray, iv: ByteArray, data: ByteArray, mode: Int): ByteArray {
        require(key.size == 16) { "AES-128 需要 16 字节密钥，实际 ${key.size}" }
        require(iv.size == 16) { "CBC 需要 16 字节 IV，实际 ${iv.size}" }
        require(data.isNotEmpty() && data.size % BLOCK == 0) { "数据长度必须是 16 的正整数倍" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    /** 组装线上包：`0x05 || IV || 密文`。 */
    fun wrap(key: ByteArray, iv: ByteArray, plain: ByteArray): ByteArray =
        byteArrayOf(DoorFrame.WIRE_FLAG_AES.toByte()) + iv + encrypt(key, iv, plain)

    /**
     * 拆线上包并解密。返回 null 表示不是 AES 包或长度不合法。
     * 解密结果可能带尾随 0x00，由调用方按帧头 Len 截断。
     */
    fun unwrap(key: ByteArray, packet: ByteArray): ByteArray? {
        if (packet.size < 1 + BLOCK + BLOCK) return null
        if (packet[0].toInt() and 0xFF != DoorFrame.WIRE_FLAG_AES) return null
        val iv = packet.copyOfRange(1, 1 + BLOCK)
        val body = packet.copyOfRange(1 + BLOCK, packet.size)
        if (body.size % BLOCK != 0) return null
        return decrypt(key, iv, body)
    }
}
