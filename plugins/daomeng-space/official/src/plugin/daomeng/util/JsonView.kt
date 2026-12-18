package com.water.widget.plugin.daomeng.util

import org.json.JSONArray
import org.json.JSONObject

/**
 * 把服务端原始 JSON 渲染成给人看的缩进文本。
 *
 * 两个硬要求：
 * 1. **敏感字段必须打码**：`token` / `password` / `signature` / `securityId` 之类的键，
 *    值一律走 [LogRedactor.mask]。当前阶段界面上展示的是"原始响应"，
 *    原始响应里就带着会话凭证，不打码等于把 token 摊在屏幕上。
 * 2. **不解释字段**：只做缩进，不做重命名、不做单位换算、不做"猜这个字段是什么意思"。
 *    字段语义没有验证过，界面上就不能给它安一个中文名。
 */
object JsonView {

    /** 键名命中即打码。比 [LogRedactor] 的日志规则更宽，因为这里没有行内格式限制。 */
    private val sensitiveKey = Regex(
        "(?i)token|password|pwd|secret|signature|securityid|sessionkey|accesstoken"
    )

    fun pretty(json: JSONObject, maxChars: Int = 4000): String =
        finish(render(json, 0), maxChars)

    fun pretty(array: JSONArray, maxChars: Int = 4000): String =
        finish(renderArray(array, 0), maxChars)

    private fun finish(raw: String, maxChars: Int): String {
        // 再走一遍日志脱敏，兜住响应体里的手机号 / 身份证 / 邮箱
        val redacted = LogRedactor.redact(raw)
        return if (redacted.length <= maxChars) {
            redacted
        } else {
            redacted.take(maxChars) + "\n…（已截断，完整 ${redacted.length} 字符）"
        }
    }

    private fun render(obj: JSONObject, depth: Int): String {
        if (obj.length() == 0) return "{}"
        val pad = "  ".repeat(depth)
        val inner = "  ".repeat(depth + 1)
        val lines = ArrayList<String>(obj.length())
        for (key in obj.keys()) {
            lines += "$inner${quote(key)}: ${value(obj.opt(key), depth + 1)}"
        }
        return "{\n" + lines.joinToString(",\n") + "\n$pad}"
    }

    private fun renderArray(array: JSONArray, depth: Int): String {
        if (array.length() == 0) return "[]"
        val pad = "  ".repeat(depth)
        val inner = "  ".repeat(depth + 1)
        val lines = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            lines += inner + value(array.opt(i), depth + 1)
        }
        return "[\n" + lines.joinToString(",\n") + "\n$pad]"
    }

    private fun value(raw: Any?, depth: Int): String = when (raw) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> render(raw, depth)
        is JSONArray -> renderArray(raw, depth)
        is String -> quote(raw)
        is Boolean -> raw.toString()
        is Number -> raw.toString()
        else -> quote(raw.toString())
    }

    private fun quote(text: String): String =
        "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /**
     * 对单个键值对做敏感字段替换。
     *
     * 之所以不直接在文本上做正则替换：JSON 里是 `"token":"abc"`，
     * `token` 与 `:` 之间隔着引号，[LogRedactor] 的行内规则匹配不到。
     */
    fun redactSensitive(obj: JSONObject): JSONObject {
        val out = JSONObject()
        for (key in obj.keys()) {
            val raw = obj.opt(key)
            out.put(key, sanitize(key, raw))
        }
        return out
    }

    private fun sanitize(key: String, raw: Any?): Any? = when {
        raw == null || raw == JSONObject.NULL -> JSONObject.NULL
        sensitiveKey.containsMatchIn(key) -> LogRedactor.mask(raw.toString())
        raw is JSONObject -> redactSensitive(raw)
        raw is JSONArray -> {
            val array = JSONArray()
            for (i in 0 until raw.length()) {
                val item = raw.opt(i)
                if (item is JSONObject) array.put(redactSensitive(item)) else array.put(item)
            }
            array
        }
        else -> raw
    }

    /** 先按敏感键打码，再缩进。UI 里统一走这个。 */
    fun safePretty(json: JSONObject, maxChars: Int = 4000): String =
        pretty(redactSensitive(json), maxChars)
}
