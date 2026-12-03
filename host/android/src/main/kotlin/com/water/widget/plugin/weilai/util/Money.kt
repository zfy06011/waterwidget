package com.water.widget.plugin.weilai.util

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 金额换算。
 *
 * ## 为什么不用 Double
 *
 * 服务端返回的是 `0.57`、`4.9`、`1` 这样的十进制元。用 Double 解析会引入
 * 二进制浮点误差（`0.57` 实际是 `0.56999999999999995`），累加多笔后账单会差钱。
 * 文档第八章明确要求：金额统一使用最小货币单位或精确十进制类型。
 *
 * 这里用 [BigDecimal] 解析字符串，转成**分**的 Long 存储。
 */
object Money {

    /** 分与元的比例。 */
    private const val SCALE = 2

    /**
     * 把服务端返回的元金额解析成**分**。
     *
     * 服务端字段可能是 number 也可能是 string，两种都接。
     * 解析失败返回 null —— 调用方必须区分「金额为 0」与「金额未知」。
     *
     * @param raw 服务端原始值。
     * @return 分；无法解析时返回 null。
     */
    fun yuanToMinor(raw: Any?): Long? {
        if (raw == null) return null
        val text = when (raw) {
            is Number -> raw.toString()
            is String -> raw.trim().ifEmpty { return null }
            else -> return null
        }
        if (text == "null") return null
        return runCatching {
            BigDecimal(text)
                .setScale(SCALE, RoundingMode.HALF_UP)
                .movePointRight(SCALE)
                .longValueExact()
        }.getOrNull()
    }

    /**
     * 把分格式化回两位小数的元，用于显示。
     *
     * ## 为什么不用 `-minor` 取绝对值
     *
     * `Long.MIN_VALUE` 取负在二进制补码里仍是它自己（正数上限少 1），
     * 于是 `-minor` 得到负数，`abs / 100` 也是负数，最后拼出
     * `--92233720368547758.-8` 这种畸形串。用 [BigDecimal] 直接按
     * 两位小数输出，全 [Long] 范围都正确。
     *
     * @param minor 分；null 返回占位符。
     */
    fun minorToYuanText(minor: Long?): String {
        if (minor == null) return "—"
        return java.math.BigDecimal.valueOf(minor, 2).toPlainString()
    }
}
