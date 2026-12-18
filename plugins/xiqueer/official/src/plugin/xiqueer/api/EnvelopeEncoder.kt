package com.water.widget.plugin.xiqueer.api

import com.water.widget.BuildConfig

/** 对喜鹊儿请求体中的业务参数进行编码。 */
object EnvelopeEncoder {
    private val envelopeKey = BuildConfig.XQ_ENVELOPE_KEY

    /** 上报的客户端版本串 */
    const val APP_VER = "android2.6.455"

    private const val ALPH = "0123456789abcdefghijklmnopqrstuvwxyz"

    /**
     * param 编码。
     *
     * 逐字符取 (payload 码值 + key 码值 + ceil2)，取末 3 位；
     * 再每 9 位十进制转 base36 取末 6 位。
     *
     * ceil2 = ((ceil(len*3*6/9/6)) * 6) % keyLen
     * 这个 *6 不可省 —— 漏掉后 keyLen != 6 时会算错。
     */
    fun encodeParam(payload: String, key: String = envelopeKey): String {
        if (payload.isEmpty() || key.isEmpty()) return payload

        val keyLen = key.length
        val len = payload.length
        val n2 = ceilDiv(len * 3 * 6, 9 * 6)
        val ceil2 = (n2 * 6) % keyLen

        val mid = StringBuilder()
        val loops = ceilDiv(len, keyLen)
        var done = false
        outer@ for (i in 0 until loops) {
            for (n3 in 1..keyLen) {
                val n4 = i * keyLen + n3
                if (n4 > len) {
                    done = true
                    break@outer
                }
                val v = (payload[n4 - 1].code + key[n3 - 1].code + ceil2) % 1000
                mid.append(v.toString().padStart(3, '0'))
                if (n4 == len) {
                    done = true
                    break@outer
                }
            }
        }
        if (!done && mid.isEmpty()) return payload

        val out = StringBuilder()
        val mids = mid.toString()
        var p = 0
        while (p < mids.length) {
            val end = minOf(p + 9, mids.length)
            val chunk = mids.substring(p, end)
            val b36 = toBase36(chunk.toLong())
            out.append(b36.padStart(6, '0').takeLast(6))
            p = end
        }
        return out.toString()
    }

    /**
     * param2 = md5( md5(payload) 去掉第 3/10/17/25 个字符 )
     * 注意这里的下标是 0 基。
     */
    fun encodeParam2(payload: String): String {
        val first = md5Hex(payload)
        val stripped = buildString {
            for (i in first.indices) {
                if (i == 3 || i == 10 || i == 17 || i == 25) continue
                append(first[i])
            }
        }
        return md5Hex(stripped)
    }

    /**
     * 组装最终请求体。
     *
     * 字段名来自客户端 .rodata 与公开协议整理的双重印证。
     */
    fun buildBody(
        payload: String,
        token: String?,
        timestamp: Long,
        echo: String
    ): Map<String, String> {
        val effectiveToken: String =
            if (token.isNullOrBlank()) "00000" else token
        return mapOf(
            "param" to encodeParam(payload),
            "param2" to encodeParam2(payload),
            "timestamp" to timestamp.toString(),
            "echo" to echo,
            "token" to effectiveToken,
            "appinfo" to APP_VER
        )
    }

    /** 为当前账号构造 H5 请求的签名参数。 */
    fun buildJwSign(userId: String, userType: String, xxdm: String): String {
        if (userId.isBlank() || xxdm.isBlank()) return ""
        val plain = "user=$userId&usertype=$userType"
        return "param=${encodeParam(plain, xxdm)}" +
            "&param2=${encodeParam2(plain)}" +
            "&xxdm=$xxdm"
    }

    // ---------- 内部工具 ----------

    /**
     * App 自制的 URL 转义（`t9.y.a`）。
     *
     * ```
     * [0-9A-Za-z-_.!~*'()] 原样
     * 其余 ASCII → %XX（十六进制大写）
     * 非 ASCII   → %uXXXX
     * ```
     *
     * **必须按 UTF-16 码元遍历**（等价 Java 的 charAt）。
     * 改成按码点遍历会让 emoji 输出 `%u1F600`，而 App 输出 `%uD83D%uDE00`。
     *
     * 明文不过这一层的话，码元超过 999 会在 param 编码里被截断。
     */
    fun urlEscape(s: String): String {
        val sb = StringBuilder(s.length * 2)
        for (ch in s) {
            val c = ch.code
            when {
                c in 48..57 || c in 65..90 || c in 97..122 -> sb.append(ch)
                ch in SAFE_EXTRA -> sb.append(ch)
                c <= 127 -> sb.append('%').append(hex(c, 2))
                else -> sb.append("%u").append(hex(c, 4))
            }
        }
        return sb.toString()
    }

    /** `[0-9A-Za-z-_.!~*'()]` 里除字母数字外允许原样的字符 */
    private val SAFE_EXTRA = "-_.!~*'()".toSet()

    private fun hex(v: Int, width: Int): String =
        v.toString(16).uppercase().padStart(width, '0')

    private fun ceilDiv(a: Int, b: Int): Int = (a + b - 1) / b

    private fun toBase36(value: Long): String {
        if (value == 0L) return "0"
        var v = value
        val sb = StringBuilder()
        while (v > 0) {
            sb.append(ALPH[(v % 36).toInt()])
            v /= 36
        }
        return sb.reverse().toString()
    }

    private fun md5Hex(text: String): String {
        val digest = java.security.MessageDigest.getInstance("MD5")
        val bytes = digest.digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
