package com.water.widget.plugin.xiqueer.model

/**
 * 一门课在课表上的一次排布。
 *
 * 注意：同一门课若一周上多次（如周一 1-2、周三 3-4），会产生**多条** Course，
 * 它们共享 [courseId]，但 [weekday] 与节次不同。
 * UI 绑定课表格子时必须按 (weekday, startSection) 定位，不能按 courseId 去重。
 */
data class Course(
    val id: String,
    val courseId: String?,
    val name: String,
    val teacher: String? = null,
    val classroom: String? = null,
    /** 1=周一 … 7=周日 */
    val weekday: Int,
    val startSection: Int,
    val endSection: Int,
    /** 上课周次集合。空集合表示「未提供」，不能当作「不上课」 */
    val weeks: Set<Int> = emptySet(),
    val semesterId: String,
    val courseType: String? = null,
    /** 节次对应的真实起止时间，来自作息配置；学校未提供时为 null */
    val startTime: String? = null,
    val endTime: String? = null,
    /** 原始周次文本，如 "1-8,10-16" 或 "1-16单周"，用于回显与排错 */
    val rawWeeks: String? = null,
    val note: String? = null,
    /**
     * 教学班代码（`skbj`，如 `119905022-013`）。
     *
     * **签到接口的必需入参之一**，同时用于查考勤记录。
     */
    val classId: String? = null,
    /**
     * 节次原始串（`jcxx`，如 `"3-4"`）。
     *
     * **签到接口的必需入参**，且必须原样传 —— 传单节数字 `"3"`
     * 会一直得到「老师还未发起签到」，表现为功能不可用而非报错。
     */
    val sectionText: String? = null,
) {
    /**
     * 该课是否在 [week] 周上。
     *
     * ⚠️ 这个判断**只用于展示**（例如「本周第几门课」这类文案），
     * **不能用它过滤课表渲染**。
     *
     * 实测结论（2026-12-01，20 周逐周比对）：`skzs` 与实际下发**大面积不符**，
     * 17 条里 11 条不一致。典型案例：
     *
     * ```
     * Python数据分析  skzs="4周"   实际第 5~15 周都上（12 周）
     * 概率论与数理统计  skzs="1,5,7,9,11,13,15周"  实际 16 周都上
     * ```
     *
     * 服务端按实际排课下发（含调课、停课、教师请假），计划串已与执行脱钩。
     * 所以渲染时应当**直接用服务端返回的当周数据**，不做二次过滤。
     */
    fun occursIn(week: Int): Boolean = weeks.isEmpty() || week in weeks
}

/**
 * 作息时间：节次 → 起止时刻。
 *
 * 不同学校作息不同，必须从学校配置（API-016）获取，
 * 不允许在代码里写死一套默认时间。
 */
data class SectionTime(
    val section: Int,
    val start: String,
    val end: String
)

data class TimetableSettings(
    val schoolId: String,
    val sections: List<SectionTime>,
    /** 每周从周几开始算第 1 天，青果系通常是周一 */
    val weekStartsOn: Int = 1
) {
    fun timeOf(section: Int): SectionTime? = sections.firstOrNull { it.section == section }
}

/**
 * 周次解析：把 "1-8,10-16"、"1-16单周"、"2-16双周" 这类文本转成集合。
 *
 * 这是课表最容易出错的地方，单独抽出来并有测试覆盖。
 * 解析规则：
 *   - 逗号（含中文逗号）分隔多段
 *   - "a-b" 表示闭区间
 *   - 段后缀「单周」/「双周」按奇偶过滤
 *   - 单个数表示仅该周
 *   - 无法识别的片段整体丢弃，并返回 null 让调用方标记为「周次未知」
 */
object WeekParser {

    fun parse(raw: String?): Set<Int>? {
        if (raw.isNullOrBlank()) return null
        val text = raw.trim()
        val result = sortedSetOf<Int>()
        var recognized = false

        // 顶层可能整体带「单周/双周」语义，先看结尾
        val segments = text.split(',', '，', '、').map { it.trim() }.filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null

        for (segment in segments) {
            val parsed = parseSegment(segment) ?: continue
            recognized = true
            result.addAll(parsed)
        }
        return if (recognized && result.isNotEmpty()) result else null
    }

    private fun parseSegment(segment: String): Set<Int>? {
        val oddOnly = segment.contains("单")
        val evenOnly = segment.contains("双")

        // 去掉所有非数字与非连字符，保留 "1-8" 形态
        val digits = segment.replace(Regex("[^0-9\\-]"), "")
        if (digits.isEmpty()) return null

        val range = when {
            digits.contains('-') -> {
                val parts = digits.split('-').filter { it.isNotEmpty() }
                if (parts.size != 2) return null
                val a = parts[0].toIntOrNull() ?: return null
                val b = parts[1].toIntOrNull() ?: return null
                if (a > b || a < 1 || b > 60) return null
                a..b
            }
            else -> {
                val single = digits.toIntOrNull() ?: return null
                if (single < 1 || single > 60) return null
                single..single
            }
        }

        return range.filter { week ->
            when {
                oddOnly && evenOnly -> true
                oddOnly -> week % 2 == 1
                evenOnly -> week % 2 == 0
                else -> true
            }
        }.toSet()
    }
}
