package com.water.widget.ble

import java.util.Locale

/** 单次开门的记录。 */
data class DormDoorAttempt(
    /** 是否拿到门锁成功回执。 */
    val opened: Boolean,
    val elapsedMillis: Long,
    /** 失败原因；成功时为 null。 */
    val failure: DoorFailure? = null
)

/**
 * 最近若干次开门的统计。
 *
 * 目的很窄：handoff 里 `GATT 133` 是偶发的，没有实测分布就没法判断该不该调
 * `RECONNECT_DELAY`、要不要再补一次重试。这里只保留最近 [CAPACITY] 次，
 * 常量很小，够看趋势又不撑爆 SharedPreferences。
 *
 * 纯数据 + 纯函数，可在 JVM 单测里直接验证。
 */
data class DormDoorStats(
    /** 最近若干次，按时间升序（末尾是最近一次）。 */
    val attempts: List<DormDoorAttempt> = emptyList()
) {
    val total: Int get() = attempts.size
    val openedCount: Int get() = attempts.count { it.opened }
    val failedCount: Int get() = attempts.count { !it.opened }

    /** 成功率；没有样本时为 null，不编造 0%。 */
    val successRate: Double?
        get() = if (total == 0) null else openedCount.toDouble() / total

    /** 成功样本的平均耗时；没有成功样本时为 null。 */
    val averageSuccessMillis: Long?
        get() {
            val opened = attempts.filter { it.opened }
            if (opened.isEmpty()) return null
            return opened.sumOf { it.elapsedMillis } / opened.size
        }

    /** 追加一次记录，只保留最近 [CAPACITY] 次。 */
    fun record(attempt: DormDoorAttempt): DormDoorStats =
        DormDoorStats((attempts + attempt).takeLast(CAPACITY))

    /** 是否值得提示用户：最近连续失败达到阈值。 */
    val consecutiveFailures: Int
        get() = attempts.asReversed().takeWhile { !it.opened }.size

    /** 一行摘要，给设置页/排查用。没有样本时返回空串。 */
    fun summary(): String {
        val rate = successRate ?: return ""
        val percent = String.format(Locale.ROOT, "%.0f%%", rate * 100)
        val avg = averageSuccessMillis
        val avgText = if (avg == null) "" else "，平均 ${DormDoorText.seconds(avg)}"
        return "最近 $total 次成功 $openedCount 次（$percent$avgText）"
    }

    companion object {
        /** 只留最近 20 次：够看出 GATT 133 的频率，又不至于无限增长。 */
        const val CAPACITY = 20

        /** 连续失败到几次就该提示排查（而不是让用户反复拨）。 */
        const val CONSECUTIVE_FAILURE_HINT = 3
    }
}

/**
 * [DormDoorStats] 的持久化编解码。
 *
 * 格式：`opened,elapsed,failure` 每行一条，`;` 分隔。
 * 失败原因存枚举名；未知名字直接当 UNKNOWN，不让一条脏数据废掉整份统计。
 */
object DormDoorStatsCodec {
    private const val SEP_ROW = ';'
    private const val SEP_FIELD = ','
    private const val FIELD_COUNT = 3

    fun encode(stats: DormDoorStats): String = stats.attempts.joinToString(SEP_ROW.toString()) { a ->
        listOf(
            if (a.opened) "1" else "0",
            a.elapsedMillis.toString(),
            a.failure?.name ?: ""
        ).joinToString(SEP_FIELD.toString())
    }

    fun decode(raw: String): DormDoorStats {
        if (raw.isBlank()) return DormDoorStats()
        val attempts = raw.split(SEP_ROW).mapNotNull { row -> decodeRow(row) }
        return DormDoorStats(attempts.takeLast(DormDoorStats.CAPACITY))
    }

    private fun decodeRow(row: String): DormDoorAttempt? {
        val parts = row.split(SEP_FIELD)
        if (parts.size != FIELD_COUNT) return null
        val opened = parts[0] == "1"
        val elapsed = parts[1].toLongOrNull() ?: return null
        if (elapsed < 0) return null
        val failure = if (opened) {
            null
        } else {
            parts[2].takeIf { it.isNotBlank() }
                ?.let { name -> DoorFailure.entries.firstOrNull { it.name == name } }
                ?: DoorFailure.UNKNOWN
        }
        return DormDoorAttempt(opened = opened, elapsedMillis = elapsed, failure = failure)
    }
}
