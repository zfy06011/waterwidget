package com.water.widget.flutter

import com.water.widget.plugin.xiqueer.model.ApiError
import com.water.widget.plugin.xiqueer.model.ApiResult
import com.water.widget.plugin.xiqueer.model.Grade
import com.water.widget.plugin.xiqueer.model.GradeSummary
import com.water.widget.plugin.xiqueer.model.Semester
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/** Leave room for the grade query inside the host's 38 s read deadline. */
internal suspend fun gradePage(
    selection: String,
    inferred: Semester,
    catalogue: suspend () -> ApiResult<List<Semester>>,
    query: suspend (String) -> ApiResult<List<Grade>>,
): PageData {
    val terms = try {
        withTimeoutOrNull(10_000L) { catalogue().requireData() }.orEmpty().ifEmpty { listOf(inferred) }
    } catch (error: BackendFailure) {
        throw BackendFailure(error.code, "学期列表读取失败：${error.message}")
    }
    val chosen = if (selection.isNotBlank()) {
        terms.find { it.id == selection }
            ?: throw BackendFailure("backend_semester", "学期列表已变化，请刷新后再选")
    } else {
        terms.find { it.isCurrent } ?: terms.find { it.id == inferred.id } ?: terms.first()
    }
    val meta = mapOf("options" to terms.map { row(it.name, id = it.id) },
        "selected" to chosen.id, "caption" to chosen.name)
    val reply = withTimeoutOrNull(26_000L) { query(chosen.id) }
        ?: ApiResult.Error(ApiError.TIMEOUT, "成绩请求超时，请稍后重试")
    if (reply is ApiResult.Error) {
        return meta + mapOf("gradeError" to ("成绩明细读取失败：" + reply.message.ifBlank { "请稍后重试" }),
            "gradeCode" to reply.code.name)
    }
    val grades = reply.requireData()
    val summary = GradeSummary.of(chosen.id, grades)
    fun metric(number: Double?) = number?.takeIf { it.isFinite() }?.let { String.format(Locale.ROOT, "%.2f", it) } ?: "—"
    return page("${grades.size} 门课程", "成绩明细", grades.map { grade ->
        row(grade.courseName, listOfNotNull(grade.credit?.let { "$it 学分" },
            grade.gradePoint?.let { "绩点 $it" }).joinToString(" · "), grade.score)
    }) + meta + ("metrics" to listOf(
        row("累计学分", value=if (grades.isEmpty()) "—" else metric(summary.earnedCredits)),
        row("平均成绩", value=metric(summary.weightedAverage)),
        row("平均绩点", value=metric(summary.weightedGradePoint))))
}
