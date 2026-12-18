package com.water.widget.plugin.xiqueer.model

/**
 * 一场考试。
 *
 * 关键约束：考场/座位「暂未公布」与「考试不存在」是两回事。
 * 因此 [classroom]、[seatNumber] 允许为 null，UI 必须显示「暂未公布」，
 * 禁止把 null 渲染成「无」或隐藏该行。
 */
data class Exam(
    val id: String,
    val courseName: String,
    val examName: String? = null,
    /** 考试日期，ISO-8601 (yyyy-MM-dd)；解析失败时为 null */
    val examDate: String? = null,
    /** 起止时刻 HH:mm；未知为 null */
    val startTime: String? = null,
    val endTime: String? = null,
    val classroom: String? = null,
    val building: String? = null,
    val seatNumber: String? = null,
    val examType: String? = null,
    val semesterId: String? = null,
    val status: ExamStatus = ExamStatus.UNKNOWN,
    /** 用于排序与倒计时的绝对时间戳；无法解析时为 null */
    val startAtMillis: Long? = null
)

enum class ExamStatus {
    /** 未开始 */
    UPCOMING,
    /** 进行中 */
    ONGOING,
    /** 已结束 */
    FINISHED,
    /** 考场或时间尚未公布 */
    PENDING_INFO,
    /** 状态未知（服务端未给出） */
    UNKNOWN
}

/**
 * 成绩。
 *
 * 分数用 String 保存原始值：青果系存在百分制、五级制（优秀/良好/…）、
 * 两级制（通过/不通过）等多种评分方式，统一转 Double 会丢信息。
 * 需要数值计算时由 [numericScore] 尽力解析，解析不了就返回 null。
 */
data class Grade(
    val id: String,
    val courseName: String,
    val courseType: String? = null,
    /** 学分 */
    val credit: Double? = null,
    /** 原始成绩文本 */
    val score: String? = null,
    /** 服务端直接给出的绩点；未提供为 null，禁止自行套用别的学校规则 */
    val gradePoint: Double? = null,
    val semesterId: String? = null,
    val examType: String? = null,
    val passStatus: PassStatus = PassStatus.UNKNOWN,
    /** 是否为补考记录 */
    val isRetake: Boolean = false,
    /** 是否为重修记录 */
    val isMakeup: Boolean = false
) {
    /**
     * 尽力把 [score] 解析成数值。
     * 百分制返回分数；等级制返回 null（不做等级→分数的换算）。
     */
    val numericScore: Double?
        get() = score?.trim()?.toDoubleOrNull()
}

enum class PassStatus {
    PASSED,
    FAILED,
    /** 服务端未给出，或成绩尚未发布 */
    UNKNOWN
}

/**
 * 成绩统计。
 *
 * 计算口径必须可追溯：
 *   - 只统计 [Grade.passStatus] 明确的记录时，需要 UI 提示「部分记录状态未知」
 *   - 补考/重修不重复计入学分，按 [Grade.isRetake] / [Grade.isMakeup] 剔除
 *   - 缺失分数不计 0 分，直接跳过并在 [skippedCount] 中报告
 */
data class GradeSummary(
    val semesterId: String?,
    /** 有效课程数（参与统计的） */
    val courseCount: Int,
    /** 已获得学分（仅通过且非补考/重修） */
    val earnedCredits: Double,
    /** 已修学分（含未通过的，用于进度展示） */
    val attemptedCredits: Double,
    /** 加权平均分；无有效数值成绩时为 null */
    val weightedAverage: Double?,
    /** 加权平均绩点；服务端未提供绩点时为 null */
    val weightedGradePoint: Double?,
    val failedCount: Int,
    /** 因分数无法解析而跳过的课程数 */
    val skippedCount: Int
) {
    companion object {
        /**
         * 按学分加权计算。
         * 任何依赖「客户端自算绩点」的分支都必须由调用方显式判断
         * [weightedGradePoint] 是否为 null，不得回退到别的学校规则。
         */
        fun of(semesterId: String?, grades: List<Grade>): GradeSummary {
            var earned = 0.0
            var attempted = 0.0
            var scoreWeighted = 0.0
            var scoreCredit = 0.0
            var gpWeighted = 0.0
            var gpCredit = 0.0
            var failed = 0
            var skipped = 0
            var counted = 0

            for (g in grades) {
                // 补考/重修记录不重复计入学分
                val credit = g.credit ?: 0.0
                val countsForCredit = !g.isRetake && !g.isMakeup
                if (countsForCredit) attempted += credit
                if (g.passStatus == PassStatus.FAILED) failed++

                val score = g.numericScore
                if (score == null) {
                    skipped++
                    continue
                }
                counted++
                if (credit > 0) {
                    scoreWeighted += score * credit
                    scoreCredit += credit
                }
                if (countsForCredit && g.passStatus == PassStatus.PASSED) {
                    earned += credit
                }
                val gp = g.gradePoint
                if (gp != null && credit > 0) {
                    gpWeighted += gp * credit
                    gpCredit += credit
                }
            }

            return GradeSummary(
                semesterId = semesterId,
                courseCount = counted,
                earnedCredits = earned,
                attemptedCredits = attempted,
                weightedAverage = if (scoreCredit > 0) scoreWeighted / scoreCredit else null,
                weightedGradePoint = if (gpCredit > 0) gpWeighted / gpCredit else null,
                failedCount = failed,
                skippedCount = skipped
            )
        }
    }
}
