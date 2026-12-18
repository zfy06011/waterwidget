package com.water.widget.plugin.xiqueer.model

/**
 * 校历。
 *
 * 来源：`jwApi.jsp` `action=jw_apply&type=xlcx&step=detail&xnxq=<学期>`
 *   {"xqmb":["一","二",…,"日"],
 *    "resultSet":[{"ny":"2026年09月",
 *                  "data":[{"zc":"1","rq":["14","15",…,"20"]}, …]}]}
 */
data class SchoolCalendar(
    /** 星期表头，通常是 一..日 */
    val weekdayLabels: List<String> = emptyList(),
    val months: List<CalendarMonth> = emptyList()
)

data class CalendarMonth(
    /** 形如 "2026年09月" */
    val label: String,
    val weeks: List<CalendarWeek> = emptyList()
)

data class CalendarWeek(
    /** 教学周次 */
    val weekNo: Int,
    /** 该周 7 天的日号；空串表示不属于该月 */
    val days: List<String> = emptyList()
)

/**
 * 作息时间（原始响应形态）。
 *
 * 与 [SectionTime] 的区别：这个保留服务端的原始文本（`label`/`raw`/`note`），
 * 便于 UI 原样展示与排错；[SectionTime] 是归一化后的最小结构。
 *
 * 来源：`jwApi.jsp` `action=jw_apply&type=zxsj&step=detail`
 *   {"zxsj":[{"dm":"01","lx":"第1节","sj":"08:30--09:15","bz":""}, …]}
 */
data class SectionSchedule(
    val code: String,
    val label: String,
    /** 原始 "08:30--09:15" */
    val raw: String,
    val start: String? = null,
    val end: String? = null,
    val note: String? = null
) {
    /** 转换成课表渲染用的归一化结构 */
    fun toSectionTime(): SectionTime? {
        val n = code.toIntOrNull() ?: return null
        val s = start ?: return null
        val e = end ?: return null
        return SectionTime(section = n, start = s, end = e)
    }

    companion object {
        /** "08:30--09:15" → ("08:30","09:15") */
        fun parseRange(raw: String): Pair<String?, String?> {
            val m = Regex("(\\d{1,2}:\\d{2})\\s*-+\\s*(\\d{1,2}:\\d{2})").find(raw)
            return if (m != null) {
                m.groupValues[1] to m.groupValues[2]
            } else null to null
        }
    }
}

/**
 * 空闲教室。
 *
 * 来源：`jwApi.jsp` `action=jw_apply&type=kxjs&step=detail`
 *   {"resultSet":[{"xq":"长清","jxl":"求实楼","js":"求实楼101-形体训练室3",
 *                  "rl":"61","fjbh":"1010101"}]}
 */
data class FreeClassroom(
    val campus: String? = null,
    val building: String? = null,
    val name: String,
    /** 容纳人数 */
    val capacity: Int? = null,
    val roomCode: String? = null
)

/**
 * 等级考试成绩。
 *
 * 来源：`jwApi.jsp` `action=jw_apply&type=djkscj&step=detail`
 *   {"resultSet":[{"lbmc":"大学英语","djmc":"CET-4英语四级","ksny":"2017年12月",
 *                  "llcj":"366.00","czcj":"","zhcj":"366.00"}]}
 */
data class LevelExamScore(
    val category: String? = null,
    val examName: String,
    val examMonth: String? = null,
    /** 笔试成绩 */
    val writtenScore: String? = null,
    /** 操作/口试成绩 */
    val practicalScore: String? = null,
    /** 综合成绩 */
    val totalScore: String? = null
)
