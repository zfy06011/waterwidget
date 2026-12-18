package com.water.widget.plugin.xiqueer.api

import com.water.widget.plugin.xiqueer.model.ApiError
import com.water.widget.plugin.xiqueer.model.ApiResult
import com.water.widget.plugin.xiqueer.model.AttendanceRecord
import com.water.widget.plugin.xiqueer.model.CheckinState
import com.water.widget.plugin.xiqueer.model.Course
import com.water.widget.plugin.xiqueer.model.Exam
import com.water.widget.plugin.xiqueer.model.Grade
import com.water.widget.plugin.xiqueer.model.School
import com.water.widget.plugin.xiqueer.model.Semester
import com.water.widget.plugin.xiqueer.model.StudentProfile
import com.water.widget.plugin.xiqueer.model.CheckinSubmitResult

/**
 * 喜鹊儿业务接口的统一抽象。
 *
 * ⚠️ 重要说明（务必保留）
 * -------------------------
 * 这是**客户端内部接口**，不等于服务端存在同名 HTTP 端点。
 * 每个方法背后的真实 URL、HTTP 方法、参数名、响应结构，
 * 必须以「授权账号实际抓包」的结果为准，见 docs/api/ 下的接口档案。
 *
 * 当前实现状态见 [ApiStatus]。任何未达到 VERIFIED 的方法，
 * 实现方必须返回 [ApiError.NOT_IMPLEMENTED]，禁止返回猜测数据。
 */
interface XiqueerApi {

    /** 学校列表 / 搜索（API-001） */
    suspend fun getSchools(keyword: String = ""): ApiResult<List<School>>

    /** 学校配置：服务地址、功能开关、登录方式（API-002） */
    suspend fun getSchoolConfig(schoolId: String): ApiResult<SchoolConfigSnapshot>

    /** 登录（API-003） */
    suspend fun login(request: LoginRequest): ApiResult<LoginOutcome>

    /** 会话检测（API-004） */
    suspend fun checkSession(): ApiResult<Boolean>

    /** 个人信息（API-005） */
    suspend fun getProfile(): ApiResult<StudentProfile>

    /** 学期列表（API-007） */
    suspend fun getSemesters(): ApiResult<List<Semester>>

    /** 课表（API-008） */
    suspend fun getTimetable(semesterId: String, week: Int): ApiResult<List<Course>>

    /** 考试安排（API-009） */
    suspend fun getExams(semesterId: String): ApiResult<List<Exam>>

    /** 成绩（API-010） */
    suspend fun getGrades(semesterId: String): ApiResult<List<Grade>>

    /**
     * 查签到状态（API-011）。
     *
     * `action=oriSkqd` + `step=stu_jwd`。
     *
     * ⚠️ `section` 必须是**区间串**（课表的 `jcxx`，如 "3-4"）。
     * 传单节数字会一直返回「老师还未发起签到」，看起来像功能不可用。
     *
     * 已用真实账号验证：11 门课全部返回结构正确的响应
     * （`state` / `qdfs` / `jsjwd` / `qdssm` / `qdewm` / `qdsc`）。
     */
    suspend fun getCheckinState(
        semesterId: String,
        courseId: String,
        classId: String,
        section: String,
    ): ApiResult<CheckinState>

    /**
     * 提交签到（API-012）。
     *
     * `action=oriSkqd` + `step=stu_yjqd`。
     *
     * ⚠️ 返回成功**不代表已落库**，必须用 [getAttendance] 回查，
     * 以 `attendanceCode == "00"` 为准。落库有延迟。
     */
    suspend fun submitCheckin(
        semesterId: String,
        courseId: String,
        classId: String,
        section: String,
        date: String,
        method: String,
        gesture: String = "",
        point: String = "",
        meters: String = "",
    ): ApiResult<CheckinSubmitResult>

    /**
     * 查考勤记录（API-013）。
     *
     * `action=oriSkqd` + `step=stu_home`。用于回查是否真的签上。
     */
    suspend fun getAttendance(
        semesterId: String,
        classId: String,
    ): ApiResult<List<AttendanceRecord>>
}

/**
 * 接口实现进度。用于在 UI 与文档中如实标注，避免把 TODO 当已实现。
 *
 * TODO      —— 尚未研究
 * OBSERVED  —— 已观察到请求
 * PARSED    —— 已完成解析
 * VERIFIED  —— 已通过真实账号验证
 * IMPLEMENTED —— 已完成实现（仍未经真实账号验证）
 * TESTED    —— 已通过测试
 */
enum class ApiStatus {
    TODO, OBSERVED, PARSED, VERIFIED, IMPLEMENTED, TESTED
}

data class SchoolConfigSnapshot(
    val schoolId: String,
    val serviceUrl: String?,
    val features: Set<String>,
    val authMethods: Set<com.water.widget.plugin.xiqueer.model.AuthMethod>
)

/**
 * 登录请求。
 *
 * 密码以 CharArray 传递，用后由调用方清零，减少驻留时间。
 * 禁止把该对象整体序列化进日志。
 */
data class LoginRequest(
    val schoolId: String,
    val loginId: String,
    val password: CharArray,
    val method: com.water.widget.plugin.xiqueer.model.AuthMethod =
        com.water.widget.plugin.xiqueer.model.AuthMethod.PASSWORD,
    /** 设备型号，学校侧用于风控展示 */
    val deviceModel: String = "unknown",
    val osVersion: String = "unknown"
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LoginRequest) return false
        return schoolId == other.schoolId &&
            loginId == other.loginId &&
            method == other.method
    }

    override fun hashCode(): Int =
        listOf(schoolId, loginId, method).hashCode()

    override fun toString(): String =
        "LoginRequest(school=$schoolId, id=$loginId, method=$method)"
}

/**
 * 登录成功后的服务端返回。
 *
 * 字段来自客户端对登录响应的解析逻辑（已从代码中确认字段名存在），
 * 但**各字段的实际取值语义尚未用真实账号验证**。
 */
data class LoginOutcome(
    val token: String,
    val userId: String,
    val uuid: String,
    val userType: String?,
    val schoolId: String,
    /** 登录响应下发的网关地址；为空表示该校未下发，后续请求无法构造 */
    val serviceUrl: String?,
    val raw: Map<String, String> = emptyMap()
)
