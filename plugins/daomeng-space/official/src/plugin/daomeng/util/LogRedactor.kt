package com.water.widget.plugin.daomeng.util

/**
 * 日志脱敏（文档 9.2「日志脱敏存储」、1.4「不在日志中输出 Token 和个人敏感信息」）。
 *
 * 规则要足够"宽"—— 宁可多打码，也不能让一行日志漏出完整手机号。
 */
object LogRedactor {

    private val tokenKeys = Regex(
        "(?i)(token|api_token|dmkj_web_token|authorization|password|pwd|secret|signature|securityId)\\s*[=:]\\s*([^&\\s,;\"'}]+)"
    )
    private val phone = Regex("(?<!\\d)(1[3-9]\\d)(\\d{4})(\\d{4})(?!\\d)")
    private val idCard = Regex("(?<!\\d)(\\d{6})(\\d{8})(\\d{3}[0-9Xx])(?!\\d)")
    private val email = Regex("([A-Za-z0-9._%+-])([A-Za-z0-9._%+-]*)(@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})")
    private val bearer = Regex("(?i)bearer\\s+[A-Za-z0-9._\\-]+")

    fun redact(input: String?): String {
        if (input.isNullOrEmpty()) return input.orEmpty()
        var out = input
        out = bearer.replace(out, "Bearer ***")
        out = tokenKeys.replace(out) { m ->
            val key = m.groupValues[1]
            val value = m.groupValues[2]
            "$key=${mask(value)}"
        }
        out = idCard.replace(out) { m -> "${m.groupValues[1]}********${m.groupValues[3]}" }
        out = phone.replace(out) { m -> "${m.groupValues[1]}****${m.groupValues[3]}" }
        out = email.replace(out) { m -> "${m.groupValues[1]}***${m.groupValues[3]}" }
        return out
    }

    /**
     * 保留首尾各 2 位。长度 ≤6 时只留首字符，避免短 token 被拼出来。
     */
    fun mask(value: String): String {
        if (value.isEmpty()) return ""
        if (value.length <= 4) return "*".repeat(value.length)
        if (value.length <= 6) return value.first() + "*".repeat(value.length - 1)
        return value.take(2) + "*".repeat((value.length - 4).coerceAtLeast(1)) + value.takeLast(2)
    }

    /** 手机号脱敏，供 UI 展示（139****8000）。 */
    fun maskedPhone(phone: String?): String? {
        if (phone.isNullOrBlank()) return null
        val digits = phone.filter { it.isDigit() }
        if (digits.length != 11) return mask(phone)
        return digits.take(3) + "****" + digits.takeLast(4)
    }
}
