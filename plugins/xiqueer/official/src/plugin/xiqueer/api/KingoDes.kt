package com.water.widget.plugin.xiqueer.api

/**
 * kingosoft `strEnc` 的 Kotlin 移植。
 *
 * 为什么不能用 javax.crypto
 * -------------------------
 * 这套算法**不是标准 DES**。对照实测：
 *
 *     enc(strToBt("abcd"), strToBt("1234"))
 *       kingosoft = C838AA4ECEC70B02
 *       标准 DES   = 1753EF6FE26A0919
 *
 * 差异来自密钥编排：JS 里
 *
 *     key[i*8+j] = keyByte[8*(7-j)+i]    // i<7, j<8
 *
 * 把标准 PC-1 的 8×7 表换成了 7×8 的读法，得到另一套 56 bit 盘面。
 * 所以这里全部按位实现，表由 extract_tables.js / extract_keysched.js
 * 从服务器原版 JS 机械导出，可逐位重现原函数。
 *
 * 另外两处与常见实现不同：
 *   - key 按 **4 个字符**切块（不是 8 字节），23 位数字 key → 6 块；
 *   - 输出 hex 是**大写**。
 *
 * 已验证：与服务器 JS 的 21 项短用例 + 5 组真实长度明文逐字节一致。
 */
internal object KingoDes {

    /** 初始置换 ip[k] = 输出第 k 位来自输入第 ip[k] 位 */
    private val IP = intArrayOf(
        57, 49, 41, 33, 25, 17, 9, 1, 59, 51, 43, 35, 27, 19, 11, 3,
        61, 53, 45, 37, 29, 21, 13, 5, 63, 55, 47, 39, 31, 23, 15, 7,
        56, 48, 40, 32, 24, 16, 8, 0, 58, 50, 42, 34, 26, 18, 10, 2,
        60, 52, 44, 36, 28, 20, 12, 4, 62, 54, 46, 38, 30, 22, 14, 6,
    )

    /** 末置换 */
    private val FP = intArrayOf(
        39, 7, 47, 15, 55, 23, 63, 31, 38, 6, 46, 14, 54, 22, 62, 30,
        37, 5, 45, 13, 53, 21, 61, 29, 36, 4, 44, 12, 52, 20, 60, 28,
        35, 3, 43, 11, 51, 19, 59, 27, 34, 2, 42, 10, 50, 18, 58, 26,
        33, 1, 41, 9, 49, 17, 57, 25, 32, 0, 40, 8, 48, 16, 56, 24,
    )

    /** P 置换 */
    private val P = intArrayOf(
        15, 6, 19, 20, 28, 11, 27, 16, 0, 14, 22, 25, 4, 17, 30, 9,
        1, 7, 23, 13, 31, 26, 2, 8, 18, 12, 29, 5, 21, 10, 3, 24,
    )

    /** 扩展置换 32 → 48 */
    private val EP = intArrayOf(
        31, 0, 1, 2, 3, 4, 3, 4, 5, 6, 7, 8,
        7, 8, 9, 10, 11, 12, 11, 12, 13, 14, 15, 16,
        15, 16, 17, 18, 19, 20, 19, 20, 21, 22, 23, 24,
        23, 24, 25, 26, 27, 28, 27, 28, 29, 30, 31, 0,
    )

    /** PC-1：56 项，每项是 keyByte 的下标 */
    private val PC1 = IntArray(56) { i ->
        val row = i / 8
        val col = i % 8
        8 * (7 - col) + row
    }

    /** PC-2 */
    private val PC2 = intArrayOf(
        13, 16, 10, 23, 0, 4, 2, 27, 14, 5, 20, 9, 22, 18, 11, 3,
        25, 7, 15, 6, 26, 19, 12, 1, 40, 51, 30, 36, 46, 54, 29, 39,
        50, 44, 32, 47, 43, 48, 38, 55, 33, 52, 45, 41, 49, 35, 28, 31,
    )

    private val LOOP = intArrayOf(1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1)

    private val S: Array<Array<IntArray>> = arrayOf(
        arrayOf(
            intArrayOf(14, 4, 13, 1, 2, 15, 11, 8, 3, 10, 6, 12, 5, 9, 0, 7),
            intArrayOf(0, 15, 7, 4, 14, 2, 13, 1, 10, 6, 12, 11, 9, 5, 3, 8),
            intArrayOf(4, 1, 14, 8, 13, 6, 2, 11, 15, 12, 9, 7, 3, 10, 5, 0),
            intArrayOf(15, 12, 8, 2, 4, 9, 1, 7, 5, 11, 3, 14, 10, 0, 6, 13),
        ),
        arrayOf(
            intArrayOf(15, 1, 8, 14, 6, 11, 3, 4, 9, 7, 2, 13, 12, 0, 5, 10),
            intArrayOf(3, 13, 4, 7, 15, 2, 8, 14, 12, 0, 1, 10, 6, 9, 11, 5),
            intArrayOf(0, 14, 7, 11, 10, 4, 13, 1, 5, 8, 12, 6, 9, 3, 2, 15),
            intArrayOf(13, 8, 10, 1, 3, 15, 4, 2, 11, 6, 7, 12, 0, 5, 14, 9),
        ),
        arrayOf(
            intArrayOf(10, 0, 9, 14, 6, 3, 15, 5, 1, 13, 12, 7, 11, 4, 2, 8),
            intArrayOf(13, 7, 0, 9, 3, 4, 6, 10, 2, 8, 5, 14, 12, 11, 15, 1),
            intArrayOf(13, 6, 4, 9, 8, 15, 3, 0, 11, 1, 2, 12, 5, 10, 14, 7),
            intArrayOf(1, 10, 13, 0, 6, 9, 8, 7, 4, 15, 14, 3, 11, 5, 2, 12),
        ),
        arrayOf(
            intArrayOf(7, 13, 14, 3, 0, 6, 9, 10, 1, 2, 8, 5, 11, 12, 4, 15),
            intArrayOf(13, 8, 11, 5, 6, 15, 0, 3, 4, 7, 2, 12, 1, 10, 14, 9),
            intArrayOf(10, 6, 9, 0, 12, 11, 7, 13, 15, 1, 3, 14, 5, 2, 8, 4),
            intArrayOf(3, 15, 0, 6, 10, 1, 13, 8, 9, 4, 5, 11, 12, 7, 2, 14),
        ),
        arrayOf(
            intArrayOf(2, 12, 4, 1, 7, 10, 11, 6, 8, 5, 3, 15, 13, 0, 14, 9),
            intArrayOf(14, 11, 2, 12, 4, 7, 13, 1, 5, 0, 15, 10, 3, 9, 8, 6),
            intArrayOf(4, 2, 1, 11, 10, 13, 7, 8, 15, 9, 12, 5, 6, 3, 0, 14),
            intArrayOf(11, 8, 12, 7, 1, 14, 2, 13, 6, 15, 0, 9, 10, 4, 5, 3),
        ),
        arrayOf(
            intArrayOf(12, 1, 10, 15, 9, 2, 6, 8, 0, 13, 3, 4, 14, 7, 5, 11),
            intArrayOf(10, 15, 4, 2, 7, 12, 9, 5, 6, 1, 13, 14, 0, 11, 3, 8),
            intArrayOf(9, 14, 15, 5, 2, 8, 12, 3, 7, 0, 4, 10, 1, 13, 11, 6),
            intArrayOf(4, 3, 2, 12, 9, 5, 15, 10, 11, 14, 1, 7, 6, 0, 8, 13),
        ),
        arrayOf(
            intArrayOf(4, 11, 2, 14, 15, 0, 8, 13, 3, 12, 9, 7, 5, 10, 6, 1),
            intArrayOf(13, 0, 11, 7, 4, 9, 1, 10, 14, 3, 5, 12, 2, 15, 8, 6),
            intArrayOf(1, 4, 11, 13, 12, 3, 7, 14, 10, 15, 6, 8, 0, 5, 9, 2),
            intArrayOf(6, 11, 13, 8, 1, 4, 10, 7, 9, 5, 0, 15, 14, 2, 3, 12),
        ),
        arrayOf(
            intArrayOf(13, 2, 8, 4, 6, 15, 11, 1, 10, 9, 3, 14, 5, 0, 12, 7),
            intArrayOf(1, 15, 13, 8, 10, 3, 7, 4, 12, 5, 6, 11, 0, 14, 9, 2),
            intArrayOf(7, 11, 4, 1, 9, 12, 14, 2, 0, 6, 10, 13, 15, 3, 5, 8),
            intArrayOf(2, 1, 14, 7, 4, 10, 8, 13, 15, 12, 9, 0, 3, 5, 6, 11),
        ),
    )

    private const val HEX = "0123456789ABCDEF"

    /** strToBt：≤4 个字符 → 64 bit（每字符 UTF-16 的 16 位） */
    fun strToBt(s: String): IntArray {
        val bits = IntArray(64)
        val n = minOf(s.length, 4)
        for (i in 0 until n) {
            val code = s[i].code and 0xFFFF
            for (j in 0 until 16) {
                bits[16 * i + j] = (code shr (15 - j)) and 1
            }
        }
        return bits
    }

    /** getKeyBytes：**按 4 个字符**切块（不是 8 字节） */
    fun keyBlocks(key: String): List<IntArray> {
        if (key.isEmpty()) return emptyList()
        val out = ArrayList<IntArray>(key.length / 4 + 1)
        var i = 0
        while (i < key.length) {
            out.add(strToBt(key.substring(i, minOf(i + 4, key.length))))
            i += 4
        }
        return out
    }

    private fun generateKeys(keyBits: IntArray): Array<IntArray> {
        val key = IntArray(56) { keyBits[PC1[it]] }
        val keys = Array(16) { IntArray(48) }
        for (round in 0 until 16) {
            repeat(LOOP[round]) {
                val tl = key[0]
                val tr = key[28]
                for (k in 0 until 27) {
                    key[k] = key[k + 1]
                    key[28 + k] = key[29 + k]
                }
                key[27] = tl
                key[55] = tr
            }
            for (i in 0 until 48) keys[round][i] = key[PC2[i]]
        }
        return keys
    }

    private fun sBoxPermute(expand: IntArray): IntArray {
        val out = IntArray(32)
        for (m in 0 until 8) {
            val row = expand[m * 6] * 2 + expand[m * 6 + 5]
            val col = expand[m * 6 + 1] * 8 + expand[m * 6 + 2] * 4 +
                expand[m * 6 + 3] * 2 + expand[m * 6 + 4]
            val v = S[m][row][col]
            out[m * 4] = (v shr 3) and 1
            out[m * 4 + 1] = (v shr 2) and 1
            out[m * 4 + 2] = (v shr 1) and 1
            out[m * 4 + 3] = v and 1
        }
        return out
    }

    /** enc：单块加密，64 bit → 64 bit */
    fun enc(dataBits: IntArray, keyBits: IntArray): IntArray {
        val keys = generateKeys(keyBits)
        val ip = IntArray(64) { dataBits[IP[it]] }
        var left = ip.copyOfRange(0, 32)
        var right = ip.copyOfRange(32, 64)
        for (round in 0 until 16) {
            val prevLeft = left
            left = right
            val expanded = IntArray(48) { right[EP[it]] }
            val xored = IntArray(48) { expanded[it] xor keys[round][it] }
            val f = sBoxPermute(xored)
            right = IntArray(32) { f[P[it]] xor prevLeft[it] }
        }
        val joined = right + left
        return IntArray(64) { joined[FP[it]] }
    }

    private fun bt64ToHex(bits: IntArray): String {
        val sb = StringBuilder(16)
        for (i in 0 until 16) {
            var n = 0
            for (j in 0 until 4) n = n * 2 + bits[i * 4 + j]
            sb.append(HEX[n])
        }
        return sb.toString()
    }

    /**
     * strEnc：返回 hex 字符串（大写）。
     * data 按 4 字符分组，每组独立做多轮 enc，结果 hex 拼接。
     */
    fun strEnc(data: String, key: String): String {
        if (data.isEmpty() || key.isEmpty()) return ""
        val blocks = keyBlocks(key)
        if (blocks.isEmpty()) return ""
        val sb = StringBuilder(data.length / 4 * 16 + 16)
        var i = 0
        while (i < data.length) {
            var bt = strToBt(data.substring(i, minOf(i + 4, data.length)))
            for (kb in blocks) bt = enc(bt, kb)
            sb.append(bt64ToHex(bt))
            i += 4
        }
        return sb.toString()
    }
}
