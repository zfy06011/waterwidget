package com.water.widget.campus

import java.security.MessageDigest

/**
 * 菁彩校园 `x-sign` 请求签名。
 *
 * ## 算法（与已实测的 Python 参考实现逐字节一致）
 *
 * ```
 * merged = URL query 参数 + { saltKey: SALT, timestamp: ts } + body 顶层字段
 * joined = path + "?" + join("&", "k=v" for k in sorted(merged)) + "&"
 * x_sign = md5( sha1(joined).hexdigest() )
 * ```
 *
 * 三个容易写错的细节：
 *
 * 1. **排序键是解码后的参数名**，但拼接用的是 `merged` 里的值（query 值要 URL 解码后再拼）。
 * 2. **末尾有一个 `&`**。`joined` 形如 `path?a=1&b=2&`，少了它签名全错。
 * 3. **两段哈希**：先 SHA-1 取小写 hex，再把这个 32 字符 hex 字符串当字节做 MD5。
 *    不是 `md5(sha1_bytes)`。
 *
 * ## 为什么纯函数
 *
 * 不依赖 Android、不依赖系统时钟（`timestamp` 由调用方传入），
 * 所以能在 JVM 单测里用真机抓包样本做逐字节回归。
 */
object XSign {

    /** 协议固定盐值。来自小程序包内常量，非账号凭据。 */
    const val SALT = "caiwuziyou"

    /** 请求头 `appId` 的取值。 */
    const val APP_ID = "com.toplion.jingcaixiaoyuan"

    const val HEADER_SIGN = "x-sign"
    const val HEADER_TIMESTAMP = "x-timestamp"
    const val HEADER_APP_ID = "appId"

    /**
     * 计算签名。
     *
     * @param path 完整路径，可含 query（如 `/message/list-group?appId=xxx`）
     * @param body POST 请求体的顶层字段；GET 传 null 或空
     * @param timestamp 毫秒时间戳字符串，由调用方决定，便于测试与重放
     * @return 签名结果，含 `x-sign`、`x-timestamp` 与参与签名的明文串
     */
    fun sign(
        path: String,
        body: Map<String, Any?>? = null,
        timestamp: String,
        salt: String = SALT
    ): Result {
        val (base, query) = splitPath(path)

        val merged = LinkedHashMap<String, Any?>()
        query.forEach { (key, value) -> merged[key] = value }
        merged["saltKey"] = salt
        merged["timestamp"] = timestamp
        body?.forEach { (key, value) -> merged[key] = value }

        val joined = buildString {
            append(base)
            append('?')
            merged.keys.sorted().forEach { key ->
                append(key)
                append('=')
                append(stringify(merged[key]))
                append('&')
            }
        }

        val sha1Hex = hex(MessageDigest.getInstance("SHA-1").digest(joined.toByteArray(Charsets.UTF_8)))
        val sign = hex(MessageDigest.getInstance("MD5").digest(sha1Hex.toByteArray(Charsets.UTF_8)))
        return Result(timestamp = timestamp, sign = sign, joined = joined)
    }

    data class Result(
        val timestamp: String,
        val sign: String,
        /** 参与哈希的明文串，排查签名不一致时直接看它。 */
        val joined: String
    )

    /** 拆分 path 与 query，query 值做 URL 解码。 */
    internal fun splitPath(path: String): Pair<String, Map<String, String>> {
        val index = path.indexOf('?')
        if (index < 0) return path to emptyMap()
        val base = path.substring(0, index)
        val query = LinkedHashMap<String, String>()
        path.substring(index + 1)
            .split('&')
            .filter { it.isNotBlank() }
            .forEach { pair ->
                val eq = pair.indexOf('=')
                if (eq < 0) return@forEach
                val rawKey = pair.substring(0, eq)
                val rawValue = pair.substring(eq + 1)
                query[urlDecode(rawKey)] = urlDecode(rawValue)
            }
        return base to query
    }

    /**
     * 与 Python `urllib.parse.unquote` 等价的最小实现。
     *
     * **只解 `%XX`，不把 `+` 转空格** —— `+` 转空格是 `unquote_plus` 的行为。
     * 这一点用 Python 实测确认过：`unquote("a+b") == "a+b"`。
     * 签名拼接用的就是解码后的值，所以 `+` 必须原样保留，否则签名对不上。
     */
    internal fun urlDecode(raw: String): String {
        if (raw.indexOf('%') < 0) return raw
        val bytes = ArrayList<Byte>(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '%' && i + 2 < raw.length) {
                val code = raw.substring(i + 1, i + 3).toIntOrNull(16)
                if (code != null) {
                    bytes.add(code.toByte())
                    i += 3
                    continue
                }
            }
            // 非法转义或普通字符：原样保留其 UTF-8 字节
            ch.toString().toByteArray(Charsets.UTF_8).forEach { bytes.add(it) }
            i++
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    /**
     * 值转字符串，对齐 Python f-string 的 `str()` 行为。
     *
     * 几个容易踩的点（都有交叉向量锁着）：
     *  - `1.0` 输出 **`1.0`** 而不是 `1` —— Python 的 float `repr` 保留小数点。
     *    只有 `int` 才输出 `1`。所以这里不能用「整数就省掉 .0」的简化。
     *  - 布尔输出 `True` / `False`（首字母大写）。
     *  - `None` 输出 `None`。
     */
    internal fun stringify(value: Any?): String = when (value) {
        null -> "None"
        is Boolean -> if (value) "True" else "False"
        is Double -> pythonFloatToString(value)
        is Float -> pythonFloatToString(value.toDouble())
        else -> value.toString()
    }

    /** 把 double 渲染成 Python 的 float repr 形态（整数值也保留 `.0`）。 */
    private fun pythonFloatToString(value: Double): String {
        if (value.isNaN()) return "nan"
        if (value.isInfinite()) return if (value > 0) "inf" else "-inf"
        if (value == value.toLong().toDouble() && kotlin.math.abs(value) < 1e16) {
            return "${value.toLong()}.0"
        }
        return value.toString()
    }

    private fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4])
            sb.append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    private val HEX = "0123456789abcdef".toCharArray()
}
