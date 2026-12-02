package com.water.widget.plugin.weilai.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 时间戳展示。
 *
 * 服务端多数场景会直接给一个 `xxxDisplay` 字符串，本工具只在服务端
 * 没给展示串时兜底。用设备默认时区换算，格式固定 `yyyy-MM-dd HH:mm`。
 */
object TimeText {

    private val FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /**
     * 毫秒时间戳转展示串。
     *
     * @param epochMillis 毫秒时间戳；非正数返回空串。
     */
    fun format(epochMillis: Long): String {
        if (epochMillis <= 0L) return ""
        return runCatching {
            Instant.ofEpochMilli(epochMillis)
                .atZone(ZoneId.systemDefault())
                .format(FORMATTER)
        }.getOrDefault("")
    }
}
