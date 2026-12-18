package com.water.widget.plugin.daomeng.util

import org.json.JSONObject

/**
 * `org.json` 的安全取值。
 *
 * ## 为什么需要这一层
 *
 * Android 的 `org.json` 在 `optString(key, fallback)` 遇到 JSON `null` 时返回的是
 * **字符串 `"null"`**（内部先做 `String.valueOf(JSONObject.NULL)`），
 * 而 json.org 的实现返回 fallback。同一份代码在两套实现上行为不同 ——
 * 单测跑在 json.org 上永远发现不了，真机上却会把 `null` 变成有值。
 *
 * 已经踩过一次：证书核验接口对"查无此证"返回 `certificateNumber: null` 的骨架，
 * 用 `optString` 判断会在真机上把"查无此证"显示成"查到了编号为 null 的证书"。
 *
 * 所以凡是要判空的地方，一律走这里。
 */
object JsonSafe {

    /** 取字符串；缺失、JSON null、空白一律返回 null。 */
    fun text(obj: JSONObject?, key: String): String? {
        if (obj == null || !obj.has(key)) return null
        val raw = obj.opt(key) ?: return null
        if (raw === JSONObject.NULL) return null
        return raw.toString().ifBlank { null }
    }

    /** 取整数；缺失或非数字返回 null（注意 `0` 是合法值，不能用 0 当"没有"）。 */
    fun intOrNull(obj: JSONObject?, key: String): Int? {
        if (obj == null || !obj.has(key)) return null
        val raw = obj.opt(key) ?: return null
        if (raw === JSONObject.NULL) return null
        return when (raw) {
            is Int -> raw
            is Number -> if (raw.toDouble() == Math.floor(raw.toDouble())) raw.toInt() else null
            is String -> raw.trim().toIntOrNull()
            else -> null
        }
    }

    /** 把对象的所有键原样收成 Map，用于模型里的 `raw` 字段。 */
    fun flatten(obj: JSONObject?): Map<String, String?> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, String?>()
        for (key in obj.keys()) {
            out[key] = text(obj, key)
        }
        return out
    }
}
