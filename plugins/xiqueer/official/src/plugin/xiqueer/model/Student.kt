package com.water.widget.plugin.xiqueer.model

/**
 * 学生在校信息。
 *
 * 字段全部来自服务端，缺失时必须用 null 而不是空串或占位符，
 * 以避免 UI 误把「未知」显示成真实值。
 */
data class StudentProfile(
    val userId: String,
    val studentNo: String? = null,
    val name: String? = null,
    val schoolId: String,
    val schoolName: String? = null,
    val college: String? = null,
    val major: String? = null,
    val className: String? = null,
    val grade: String? = null,
    val userType: String? = null,
    val raw: Map<String, String> = emptyMap()
)

/**
 * 会话状态。
 *
 * 由 SessionManager 维护，UI 只读。
 */
enum class LoginState {
    /** 未登录，或已主动退出 */
    LOGGED_OUT,

    /** 有凭据，但尚未校验 */
    UNVERIFIED,

    /** 校验通过，可正常请求 */
    ACTIVE,

    /** 服务端判定失效，需要重新认证 */
    EXPIRED
}

/**
 * 一个已保存的校园账号。
 *
 * 不保存明文密码。会话凭据单独存入安全存储（见 SessionStore）。
 */
data class CampusAccount(
    val accountId: String,
    val schoolId: String,
    val username: String,
    val displayName: String? = null,
    val loginState: LoginState = LoginState.LOGGED_OUT,
    val lastLoginTime: Long? = null,
    /** 服务端返回的 usertype，如 STU / TEA */
    val userType: String? = null
)

/**
 * 一次登录成功后的会话快照（敏感，仅存安全存储）。
 */
data class SessionSnapshot(
    val accountId: String,
    val schoolId: String,
    val token: String,
    /** userId，形如 "学校代码_账号" */
    val userId: String,
    val uuid: String,
    val userType: String?,
    /** 登录响应下发的网关地址 */
    val serviceUrl: String?,
    val createdAt: Long,
    val lastVerifiedAt: Long
)

/**
 * 学期。
 *
 * xnxq 是青果系的学年学期编码，例如 20240 表示 2024-2025 学年第 1 学期。
 */
data class Semester(
    val id: String,
    val name: String,
    val academicYear: String? = null,
    /** 1 或 2 */
    val termIndex: Int? = null,
    val isCurrent: Boolean = false
)
