package com.water.widget.plugin.xiqueer.model

/**
 * 培养方案。
 *
 * 来源：`jwApi.jsp` `action=jw_apply&type=pyfa&step=list`
 * 实测返回 19994 字节（山东女子学院，2026-12-01），结构：
 *
 * ```
 * resultSet.llkc[]  理论课程，按学期分组，7 个学期共 110 门
 * resultSet.sjhj[]  实践环节，按学期分组
 * ```
 *
 * 单个学期形如：
 *
 * ```json
 * {"xq":"2025-2026学年第一学期",
 *  "kc":[{"kcmc":"[110907105]政治经济学","xf":"2","kclb":"必修课/专业课",
 *         "khfs":"考查","zxs":"32","zhxs":"2",
 *         "js":"32","sy":"0","sj":"0","qt":"0","fxbj":"0"}]}
 * ```
 *
 * 字段含义：`js` 讲授 / `sy` 实验 / `sj` 上机 / `qt` 其他，四者之和等于 `zxs`（总学时）。
 * `fxbj` 是否辅修标记，本插件不区分主辅修，原样保留。
 */
data class TrainingPlan(
    /** 理论课程，按学期 */
    val semesters: List<PlanSemester> = emptyList(),
    /** 实践环节，按学期 */
    val practices: List<PlanSemester> = emptyList()
) {
    /** 理论课程门数 */
    val courseCount: Int get() = semesters.sumOf { it.courses.size }

    /** 实践环节项数 */
    val practiceCount: Int get() = practices.sumOf { it.courses.size }

    /** 理论课程总学分 */
    val totalCredits: Double
        get() = semesters.sumOf { s -> s.courses.sumOf { it.credits ?: 0.0 } }

    /** 实践环节总学分 */
    val totalPracticeCredits: Double
        get() = practices.sumOf { s -> s.courses.sumOf { it.credits ?: 0.0 } }

    val isEmpty: Boolean get() = semesters.isEmpty() && practices.isEmpty()
}

/** 一个学期在培养方案里的一组课程/环节 */
data class PlanSemester(
    /** 形如「2025-2026学年第一学期」 */
    val name: String,
    val courses: List<PlanCourse> = emptyList()
) {
    /** 本学期学分小计 */
    val credits: Double get() = courses.sumOf { it.credits ?: 0.0 }
}

/**
 * 培养方案里的一门课（或一个实践环节）。
 *
 * 注意 [name] 可能带方括号课程代码前缀，如 `[110907105]政治经济学`，
 * 展示时用 [displayName] 去掉前缀。
 */
data class PlanCourse(
    /** 原始名称，可能含 `[课程代码]` 前缀 */
    val name: String,
    val credits: Double? = null,
    /** 课程类别，如「必修课/专业课」 */
    val category: String? = null,
    /** 考核方式：考试 / 考查 */
    val assessMethod: String? = null,
    /** 总学时 */
    val totalHours: Int? = null,
    /** 周学时 */
    val weeklyHours: Int? = null,
    /** 讲授学时 */
    val lectureHours: Int? = null,
    /** 实验学时 */
    val labHours: Int? = null,
    /** 上机学时 */
    val computerHours: Int? = null,
    /** 其他学时 */
    val otherHours: Int? = null
) {
    /** 去掉 `[课程代码]` 前缀后的课程名 */
    val displayName: String
        get() = name.replace(Regex("^\\[\\d+\\]"), "").trim().ifBlank { name }

    /** 课程代码（没有则为 null） */
    val courseCode: String?
        get() = Regex("^\\[(\\d+)]").find(name)?.groupValues?.get(1)

    /** 是否必修（类别里含「必修」） */
    val isRequired: Boolean get() = category?.contains("必修") == true
}
