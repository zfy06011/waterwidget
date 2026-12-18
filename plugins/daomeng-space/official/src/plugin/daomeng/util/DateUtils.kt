package com.water.widget.plugin.daomeng.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 时间处理。
 *
 * 实测依据：`/yuny/news/newslist` 的 `createdate` 是 **毫秒时间戳字符串**
 * （例如 `"createdate":"1780046817000"`），不是 ISO 字符串，也不是秒。
 * 官网前端用 `new Date(parseInt(createdate))` 消费它 —— 这里是同一套语义。
 */
object DateUtils {

    private const val SECOND = 1000L
    private const val MINUTE = 60 * SECOND
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
    private val dateTimeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.CHINA)

    /**
     * 解析服务端时间字段。同时容忍毫秒串、秒串和 ISO 字符串。
     *
     * 判定秒/毫秒的阈值：小于 1e11 视为秒（1e11 毫秒 ≈ 1973 年，1e11 秒 ≈ 5138 年，
     * 所以用 1e11 分隔是安全的）。
     */
    fun parseEpoch(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val asLong = trimmed.toLongOrNull()
        if (asLong != null) {
            return when {
                asLong <= 0 -> null
                asLong < 100_000_000_000L -> asLong * 1000 // 秒 → 毫秒
                else -> asLong
            }
        }
        return try {
            dateTimeFmt.parse(trimmed)?.time ?: dateFmt.parse(trimmed)?.time
        } catch (_: Exception) {
            null
        }
    }

    fun formatDate(epochMillis: Long?): String? =
        epochMillis?.let { dateFmt.format(Date(it)) }

    fun formatDateTime(epochMillis: Long?): String? =
        epochMillis?.let { dateTimeFmt.format(Date(it)) }

    /** 报名窗口剩余时间的紧凑中文表述。 */
    fun formatRemaining(deadline: Long?, now: Long = System.currentTimeMillis()): String? {
        if (deadline == null) return null
        val delta = deadline - now
        if (delta <= 0) return "已截止"
        return when {
            delta >= DAY -> "${delta / DAY}天${(delta % DAY) / HOUR}小时后截止"
            delta >= HOUR -> "${delta / HOUR}小时${(delta % HOUR) / MINUTE}分钟后截止"
            delta >= MINUTE -> "${delta / MINUTE}分钟后截止"
            else -> "即将截止"
        }
    }

    /** 是否落在 [start, end] 闭区间内；任一端为 null 视为该端不限制。 */
    fun inWindow(now: Long, start: Long?, end: Long?): Boolean {
        if (start != null && now < start) return false
        if (end != null && now > end) return false
        return true
    }

    /** 当天 0 点，用于按日分组统计。 */
    fun startOfDay(epochMillis: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun formatTime(epochMillis: Long?): String? =
        epochMillis?.let { timeFmt.format(Date(it)) }
}
