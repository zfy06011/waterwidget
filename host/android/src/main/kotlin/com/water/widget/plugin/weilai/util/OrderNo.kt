package com.water.widget.plugin.weilai.util

/**
 * 订单号判定。
 *
 * ## 为什么需要这一层
 *
 * [com.water.widget.plugin.weilai.repository.UsageRepository.createOrder] 在
 * 服务端没给 `orderNo` 时会用占位串「已创建」。拿这个占位串去调收银台，
 * 只会得到「订单不存在」。所以进收银台前必须确认手里是真单号。
 *
 * ## 判定规则
 *
 * 蔚来校园的业务单号可为纯数字（合成示例如 `1000000000000000123`）。
 * 这里要求**全数字且长度不少于 8**，既能挡住占位串，也不会误杀真单号。
 * Mongo ObjectId（24 位十六进制）也算合法标识，一并放行。
 */
object OrderNo {

    /** 最小长度。真单号是 19 位，这里留足余量。 */
    private const val MIN_DIGITS = 8

    /** 最大长度。防止把超长脏串当单号。 */
    private const val MAX_DIGITS = 32

    /** ObjectId 长度。 */
    private const val OBJECT_ID_LENGTH = 24

    /**
     * 是否是可用于接口调用的订单标识。
     *
     * ## 为什么不用 `Char.isDigit()`
     *
     * Kotlin 的 `isDigit()` 接受**全角数字**（`１２３`）和阿拉伯-印度数字等
     * Unicode Nd 类字符，但服务端只认 ASCII。用它校验会让脏串通过。
     * 这里统一用 `'0'..'9'` 范围判断。
     *
     * @param raw 待判定字符串。
     */
    fun isUsable(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return false
        // Mongo ObjectId：24 位 ASCII 十六进制。
        if (text.length == OBJECT_ID_LENGTH && text.all { it.isAsciiHex() }) return true
        // 业务单号：纯 ASCII 数字。
        if (text.length < MIN_DIGITS || text.length > MAX_DIGITS) return false
        return text.all { it in '0'..'9' }
    }

    private fun Char.isAsciiHex(): Boolean =
        this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
}
