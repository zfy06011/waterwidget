package com.water.widget

import org.json.JSONArray
import org.json.JSONObject

enum class TaskPlatform { MAIN, APP }

data class PlannedMission(
    val refId: String,
    val name: String,
    val score: Int,
    val limit: Int,
    val platform: TaskPlatform
)

data class MissionWorkItem(
    val refId: String,
    val name: String,
    val score: Int,
    val round: Int,
    val total: Int,
    val platform: TaskPlatform
)

data class TaskScoreProgress(
    val completed: Map<String, Int>,
    val totalScore: Int?,
    /** 已按归属周归一后的签到位图：跨周即为 0。 */
    val weekMask: Int = 0
)

class TaskPointsTracker(private val before: Int?) {
    var total: Int = 0
        private set

    fun record(after: Int?): Int? {
        val increase = TaskMissionPlanner.verifiedIncrease(before, after) ?: return null
        if (increase < total) return null
        val added = increase - total
        total = increase
        return added
    }
}

object TaskMissionPlanner {
    /** 一周的毫秒数。 */
    private const val DAY_MILLIS = 86_400_000L

    /**
     * 签到状态位图只对「签到时间所在的那一周」有效。
     *
     * `accScoreRsp.daily.week` 是本周已签位图（第 n 位置位 = 本周第 n 天已签），
     * 但它不会在跨周瞬间清零：实测服务端在周一仍会返回上一周 `week=127`（七位全置）。
     * 若直接按「今天位是否置位」判断，周一必然读成「今日已签到」，整轮任务被跳过，
     * 表现就是 issue #33「必须先去官方小程序手动签到，再重新登录才能刷积分」。
     *
     * 因此用 `daily.ltime`（签到时间）判断位图归属周；跨周即视为本周尚无签到记录。
     */
    fun signWeekMask(week: Int?, signTimeMillis: Long?, nowMillis: Long): Int {
        val mask = week ?: return 0
        if (mask == 0) return 0
        // 缺时间戳时无法判断归属周，保持旧行为，不额外收紧
        if (signTimeMillis == null || signTimeMillis <= 0L) return mask
        return if (signTimeMillis < weekStartMillis(nowMillis)) 0 else mask
    }

    /** 本周起始（周一 00:00）的毫秒时间戳。 */
    fun weekStartMillis(nowMillis: Long): Long {
        val calendar = java.util.Calendar.getInstance()
        calendar.timeInMillis = nowMillis
        calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
        calendar.set(java.util.Calendar.MINUTE, 0)
        calendar.set(java.util.Calendar.SECOND, 0)
        calendar.set(java.util.Calendar.MILLISECOND, 0)
        // Calendar 的 DAY_OF_WEEK 以周日为 1，需要换算成「周一为 0」的偏移
        val dayOfWeek = calendar.get(java.util.Calendar.DAY_OF_WEEK)
        val offset = if (dayOfWeek == java.util.Calendar.SUNDAY) 6 else dayOfWeek - 2
        val todayStart = calendar.timeInMillis
        return todayStart - offset * DAY_MILLIS
    }

    fun progress(data: JSONObject): TaskScoreProgress {
        val score = requireNotNull(data.optJSONObject("accScoreRsp")) { "缺少账户积分进度" }
        val limits = if (!score.has("limits") || score.isNull("limits")) JSONArray()
            else requireNotNull(score.optJSONArray("limits")) { "任务次数格式错误" }
        val completed = buildMap {
            for (index in 0 until limits.length()) {
                val limit = requireNotNull(limits.optJSONObject(index)) { "任务次数条目格式错误" }
                val refId = limit.optString("refId")
                require(refId.isNotBlank()) { "任务次数缺少 refId" }
                val count = requireNotNull(limit.opt("limit")?.toString()?.toIntOrNull()) { "任务次数缺失" }
                require(count >= -1) { "任务次数无效" }
                put(refId, if (count == -1) Int.MAX_VALUE else count)
            }
        }
        val daily = score.optJSONObject("daily")
        val weekMask = signWeekMask(
            week = daily?.opt("week")?.toString()?.toIntOrNull(),
            signTimeMillis = normalizeMillis(daily?.opt("ltime")?.toString()?.toLongOrNull()),
            nowMillis = System.currentTimeMillis()
        )
        return TaskScoreProgress(
            completed,
            score.opt("totalScore")?.toString()?.toIntOrNull()?.takeIf { it >= 0 },
            weekMask
        )
    }

    /** 服务端部分时间戳是秒级，统一归一为毫秒。 */
    private fun normalizeMillis(value: Long?): Long? = when {
        value == null || value <= 0L -> null
        value < 100_000_000_000L -> value * 1000
        else -> value
    }

    fun verifiedIncrease(before: Int?, after: Int?): Int? =
        if (before == null || after == null || after < before) null else after - before

    fun merge(mainMissions: JSONArray?, appMissions: JSONArray?): List<PlannedMission> {
        val out = mutableListOf<PlannedMission>()
        val seen = mutableSetOf<String>()

        fun addAll(arr: JSONArray?, platform: TaskPlatform) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val refId = obj.optString("refId", "")
                if (refId.isBlank() || !seen.add(refId)) continue
                out += PlannedMission(
                    refId = refId,
                    name = obj.optString("name", obj.optString("title", "任务")),
                    score = obj.optInt("score", 0),
                    limit = obj.optInt("limit", 0),
                    platform = platform
                )
            }
        }

        addAll(mainMissions, TaskPlatform.MAIN)
        addAll(appMissions, TaskPlatform.APP)
        return out
    }

    fun buildWork(missions: List<PlannedMission>, doneCount: Map<String, Int>, maxItems: Int = 30): List<MissionWorkItem> {
        val out = mutableListOf<MissionWorkItem>()
        for (mission in missions) {
            if (shouldSkip(mission.name)) continue
            if (mission.refId.isBlank() || mission.score <= 0 || mission.limit <= 0) continue
            val remaining = (mission.limit - (doneCount[mission.refId] ?: 0)).coerceAtLeast(0)
            if (remaining <= 0) continue
            for (round in 1..remaining) {
                out += MissionWorkItem(
                    refId = mission.refId,
                    name = mission.name,
                    score = mission.score,
                    round = round,
                    total = remaining,
                    platform = mission.platform
                )
                if (out.size >= maxItems) return out
            }
        }
        return out
    }

    private fun shouldSkip(name: String): Boolean = listOf("免费权益", "借贷", "贷款").any { name.contains(it) }
}
