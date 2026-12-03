package com.water.widget.campus

/**
 * 校园门禁的失败原因与结果封装。
 *
 * 只保留官方链路（[OfficialCampusClient] / [OfficialCampusLogin]）实际会用到的类型。
 * 校方中继链路已下线，其 DTO 与网关实现一并移除。
 */

enum class CampusFailure {
    /** 用户输入不完整。 */
    BAD_INPUT,

    /** 校园会话过期或被吊销（HTTP 401/403）。 */
    SESSION_EXPIRED,

    /** 无权限：房间已调换、已退宿或授权被撤销。 */
    FORBIDDEN,

    /** 请求过于频繁，服务端要求稍后重试。 */
    RATE_LIMITED,

    /** 连接失败。 */
    NETWORK,

    /** 读超时：请求可能已经到达服务端。 */
    TIMEOUT,

    /** 服务端 5xx。 */
    SERVER,

    /** 响应体不符合约定。 */
    BAD_RESPONSE,

    /** 手机号或短信验证码不对。登录阶段专有，不能和「会话失效」混用。 */
    BAD_CREDENTIALS,

    /** 验证码发送过于频繁、已过期，或服务端未返回 sessionId。 */
    CODE_EXPIRED
}

sealed class CampusResult<out T> {
    data class Ok<T>(val value: T) : CampusResult<T>()
    data class Err(val failure: CampusFailure, val message: String) : CampusResult<Nothing>()

    companion object {
        fun <T> ok(value: T): CampusResult<T> = Ok(value)
        fun err(failure: CampusFailure, message: String): CampusResult<Nothing> = Err(failure, message)
    }
}
