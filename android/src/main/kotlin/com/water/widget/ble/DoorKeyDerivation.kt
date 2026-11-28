package com.water.widget.ble

import java.security.MessageDigest

/**
 * 门锁协议的密钥派生（厂商 LJ / 型号 TOP-LK202）。
 *
 * 五段密钥全部由 `authKey` 与设备握手返回的 `srand` 计算得出，不再需要预置值。
 * 纯计算，不依赖 Android，可在 JVM 单测里用真机向量回归。
 *
 * ## 派生链
 *
 * | 环节 | 公式 |
 * |---|---|
 * | ① 首包 | `authKey[0..16]` 的 ASCII 字节 |
 * | ② 次包 | 上一包密文的末 16 字节 |
 * | ③ 解握手 | `MD5(hex(loginKey))` |
 * | ④ 身份认证 | `MD5( MD5(authKey_ascii) ‖ srand )` |
 * | ⑤ 会话 | `MD5( loginKey_bytes ‖ srand )` |
 *
 * 注意 ③④⑤ 的输入拼接方式不同：
 * - ③ 把 loginKey 当**十六进制字符串**解析后再哈希（6 字节）
 * - ④ 先对 authKey 的 ASCII 求 MD5 得到 32 字符十六进制，再解析成 16 字节，后接 srand（6 字节）
 * - ⑤ 把 loginKey 当**十六进制**解析（6 字节）后直接拼 srand（6 字节）
 *
 * ## 已确认边界
 *
 * [LOGIN_KEY_HEX] 与 [RAND16_HEX] 是协议约定的固定输入，不是推导产物。
 * 二者目前只在单一设备上验证过，跨设备普适性未知 —— 换新设备时若握手解不开，
 * 优先怀疑这两个值。
 */
object DoorKeyDerivation {

    /** loginKey 默认值。普通用户路径不参与设备绑定，恒为此值。 */
    const val LOGIN_KEY_HEX = "000000000000"

    /** 协议固定的 16 字节 IV / 盐。 */
    const val RAND16_HEX = "b4e5ee57b1891da80026e0764477ad86"

    /** 握手响应里 `srand` 在 PDU Data 段的字节偏移。 */
    const val SRAND_OFFSET_IN_DATA = 6
    const val SRAND_LENGTH = 6

    // ---------------------------------------------------------------
    // 派生
    // ---------------------------------------------------------------

    /**
     * ③ 解设备握手用的密钥 = `MD5( loginKey 的字节 )`。
     *
     * 返回 16 字节，直接可用作 AES-128 密钥。
     */
    fun handshakeKey(): ByteArray = md5(hexToBytes(LOGIN_KEY_HEX))

    /**
     * ④ 身份认证用的密钥 = `MD5( MD5(authKey_ascii) ‖ srand )`。
     *
     * @param authKey 32 字符的 authKey
     * @param srand 握手响应里取出的 6 字节
     */
    fun authKey(authKey: String, srand: ByteArray): ByteArray {
        require(authKey.length == 32) { "authKey 必须是 32 字符，实际 ${authKey.length}" }
        require(srand.size == SRAND_LENGTH) { "srand 必须是 $SRAND_LENGTH 字节，实际 ${srand.size}" }
        val inner = md5(authKey.toByteArray(Charsets.US_ASCII))
        return md5(inner + srand)
    }

    /**
     * ⑤ 会话密钥 = `MD5( loginKey 的字节 ‖ srand )`。
     *
     * 所有业务帧（开锁、状态查询、用户管理等）都用它。
     */
    fun sessionKey(srand: ByteArray): ByteArray {
        require(srand.size == SRAND_LENGTH) { "srand 必须是 $SRAND_LENGTH 字节，实际 ${srand.size}" }
        return md5(hexToBytes(LOGIN_KEY_HEX) + srand)
    }

    /**
     * ① 首包密钥 = `authKey[0..16]` 的 ASCII 字节。
     */
    fun firstPacketKey(authKey: String): ByteArray {
        require(authKey.length == 32) { "authKey 必须是 32 字符，实际 ${authKey.length}" }
        return authKey.substring(0, 16).toByteArray(Charsets.US_ASCII)
    }

    /**
     * ② 次包密钥 = 首包密文的末 16 字节。
     */
    fun secondPacketKey(firstCipher: ByteArray): ByteArray {
        require(firstCipher.size >= 16) { "首包密文至少 16 字节，实际 ${firstCipher.size}" }
        return firstCipher.copyOfRange(firstCipher.size - 16, firstCipher.size)
    }

    /**
     * 从握手响应的 PDU Data 段取出 srand。
     *
     * Data 布局：`00 0b 03 00 00 01 | srand(6B) | 01 02 | authKey_ascii(32B) | ...`
     *
     * @return 6 字节 srand；Data 长度不足时返回 null
     */
    fun extractSrand(pduData: ByteArray): ByteArray? {
        val end = SRAND_OFFSET_IN_DATA + SRAND_LENGTH
        if (pduData.size < end) return null
        return pduData.copyOfRange(SRAND_OFFSET_IN_DATA, end)
    }

    // ---------------------------------------------------------------
    // 工具
    // ---------------------------------------------------------------

    fun md5(data: ByteArray): ByteArray =
        MessageDigest.getInstance("MD5").digest(data)

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "十六进制长度必须是偶数，实际 ${clean.length}" }
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    fun bytesToHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append("%02x".format(b.toInt() and 0xFF))
        return sb.toString()
    }
}
