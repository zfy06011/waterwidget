package com.water.widget.plugin.xiqueer.model

/**
 * 统一结果类型。
 *
 * 所有 Repository / Api / Adapter 均返回本类型，禁止抛异常穿透到 UI 层。
 * 错误码见 [ApiError]。
 */
sealed interface ApiResult<out T> {

    data class Success<T>(val data: T) : ApiResult<T>

    data class Error(
        val code: ApiError,
        val message: String,
        /** 仅用于本地诊断，禁止包含账号、密码、Token */
        val detail: String = ""
    ) : ApiResult<Nothing>
}

/**
 * 统一的错误分类。
 *
 * 与需求文档 10.2 的异常表一一对应，便于 UI 层做分支处理。
 */
enum class ApiError {
    /** 网络不可达、DNS 失败 */
    NETWORK_ERROR,

    /** 连接或读取超时 */
    TIMEOUT,

    /** 会话过期，需要重新认证 */
    AUTH_EXPIRED,

    /** 服务端拒绝访问（权限不足或非本人） */
    ACCESS_DENIED,

    /** 触发服务端限流 */
    RATE_LIMITED,

    /** 服务端 5xx */
    SERVER_ERROR,

    /** 响应无法解析（结构变化或非预期格式） */
    PARSE_ERROR,

    /** 该学校暂不支持（无对应 adapter 或缺配置） */
    SCHOOL_UNSUPPORTED,

    /** 该学校未开通此功能 */
    FEATURE_DISABLED,

    /** 尚未实现（接口仍为 TODO 状态） */
    NOT_IMPLEMENTED,

    UNKNOWN
}

/** 便捷构造 */
fun <T> ok(data: T): ApiResult<T> = ApiResult.Success(data)

fun <T> err(
    code: ApiError,
    message: String,
    detail: String = ""
): ApiResult<T> = ApiResult.Error(code, message, detail)

/** 链式转换，保持结果语义 */
inline fun <T, R> ApiResult<T>.map(transform: (T) -> R): ApiResult<R> = when (this) {
    is ApiResult.Success -> ApiResult.Success(transform(data))
    is ApiResult.Error -> this
}

inline fun <T> ApiResult<T>.onSuccess(action: (T) -> Unit): ApiResult<T> {
    if (this is ApiResult.Success) action(data)
    return this
}

inline fun <T> ApiResult<T>.onError(action: (ApiResult.Error) -> Unit): ApiResult<T> {
    if (this is ApiResult.Error) action(this)
    return this
}
