package com.water.widget.plugin.xiqueer.api

import com.water.widget.plugin.xiqueer.model.ApiError
import com.water.widget.plugin.xiqueer.model.ApiResult
import com.water.widget.plugin.xiqueer.model.Course
import com.water.widget.plugin.xiqueer.model.Exam
import com.water.widget.plugin.xiqueer.model.Grade
import com.water.widget.plugin.xiqueer.model.School
import com.water.widget.plugin.xiqueer.model.Semester
import com.water.widget.plugin.xiqueer.model.StudentProfile

/**
 * 学校适配层。
 *
 * 为什么需要它：不同学校的服务地址、登录方式、返回结构都可能不同。
 * 但绝大多数学校共用青果系同一套协议，因此默认实现名为 [KingosoftAdapter]，
 * 用于「协议相同」的学校；只有确证差异的学校才新建实现。
 *
 * 禁止为每所学校复制整套业务 UI —— UI 只依赖本接口。
 */
interface SchoolAdapter {

    val schoolId: String

    /** 该适配器当前各接口的完成度，供 UI 如实展示 */
    val status: Map<String, ApiStatus>

    suspend fun login(request: LoginRequest): ApiResult<LoginOutcome>

    suspend fun checkSession(): ApiResult<Boolean>

    suspend fun getProfile(): ApiResult<StudentProfile>

    suspend fun getSemesters(): ApiResult<List<Semester>>

    suspend fun getTimetable(semesterId: String, week: Int): ApiResult<List<Course>>

    suspend fun getExams(semesterId: String): ApiResult<List<Exam>>

    suspend fun getGrades(semesterId: String): ApiResult<List<Grade>>
}

/**
 * 青果系通用适配器。
 *
 * 已实现：请求信封编码（param/param2）—— 已双向验证。
 * 未实现：除 envelope 外的所有业务端点，因为路径与参数尚未经授权账号验证。
 *
 * 一旦拿到验证过的抓包样本，只需在此补全 [getTimetable] 等方法，
 * 不必改动 UI 与 Repository。
 */
class KingosoftAdapter(
    override val schoolId: String,
    private val gateway: GatewayClient,
    /** 当前会话的网关地址，登录后由 SessionManager 注入 */
    private val serviceUrlProvider: () -> String?,
    /** 当前会话 token */
    private val tokenProvider: () -> String?
) : SchoolAdapter {

    /** 控制器路径。来自客户端常量，属已确认项。 */
    companion object {
        const val CONTROLLER_PATH = "manager/wap/wapController.jsp"
        const val WEBVIEW_PATH = "manager/wap/jwApi.jsp"
    }

    override val status: Map<String, ApiStatus> = mapOf(
        // 学校列表已实测成功：明文参数、无需账号
        "getSchools" to ApiStatus.VERIFIED,
        // 信封编码能复现静态样本，但服务端当前拒绝，故不标 VERIFIED
        "envelope" to ApiStatus.IMPLEMENTED,
        "login" to ApiStatus.TODO,
        "checkSession" to ApiStatus.TODO,
        "getProfile" to ApiStatus.TODO,
        "getSemesters" to ApiStatus.TODO,
        "getTimetable" to ApiStatus.TODO,
        "getExams" to ApiStatus.TODO,
        "getGrades" to ApiStatus.TODO
    )

    override suspend fun login(request: LoginRequest): ApiResult<LoginOutcome> =
        notImplemented("登录")

    override suspend fun checkSession(): ApiResult<Boolean> =
        notImplemented("会话检测")

    override suspend fun getProfile(): ApiResult<StudentProfile> =
        notImplemented("个人信息")

    override suspend fun getSemesters(): ApiResult<List<Semester>> =
        notImplemented("学期列表")

    override suspend fun getTimetable(semesterId: String, week: Int): ApiResult<List<Course>> =
        notImplemented("课表")

    override suspend fun getExams(semesterId: String): ApiResult<List<Exam>> =
        notImplemented("考试安排")

    override suspend fun getGrades(semesterId: String): ApiResult<List<Grade>> =
        notImplemented("成绩")

    /**
     * 统一返回未实现。
     *
     * 这是刻意的：宁可让 UI 显示「该校接口尚未验证」，
     * 也不能返回编造的数据把它伪装成真实结果。
     */
    private fun <T> notImplemented(what: String): ApiResult<T> = ApiResult.Error(
        ApiError.NOT_IMPLEMENTED,
        "$what 接口尚未通过真实账号验证",
        "见 docs/api/ 下的接口档案，状态需达到 VERIFIED 才可实现"
    )
}
