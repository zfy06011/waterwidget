package com.water.widget.plugin.weilai.api

/**
 * 网络错误分类。
 *
 * 与文档第九章的错误表一一对应，但只保留**服务端真实会给出**的那些：
 * 实测错误码里出现过 `SUCCESS`、`-1`、`FAIL`、`101001`、`U00035`，
 * 其余按 HTTP 状态与异常类型归类。
 */
sealed interface WeilaiError {
    /** 网络不可达、DNS 失败、连接被拒。 */
    data class Network(val detail: String) : WeilaiError

    /** 超过超时阈值。**超时不能直接判定操作失败**，需回查状态。 */
    data class Timeout(val detail: String) : WeilaiError

    /** 会话失效，需要重新登录。实测码 `101001`。 */
    data class AuthExpired(val detail: String) : WeilaiError

    /** 参数校验不通过。实测码 `FAIL`，消息形如「参数校验不通过，错误是：xxx」。 */
    data class BadRequest(val detail: String) : WeilaiError

    /** 业务失败。实测码 `-1`、`U00035` 等。 */
    data class Business(val code: String, val message: String) : WeilaiError

    /** 服务端 5xx 或响应无法解析。 */
    data class Server(val detail: String) : WeilaiError

    /** 响应能解析但结构不符合预期。 */
    data class Parse(val detail: String) : WeilaiError

    /** 转为可直接显示的中文短句。 */
    fun describe(): String = when (this) {
        is Network -> "网络连接失败"
        is Timeout -> "请求超时，请稍后查询确认结果"
        is AuthExpired -> "登录已过期，请重新登录"
        is BadRequest -> "请求参数有误：$detail"
        is Business -> message.ifBlank { "业务失败（$code）" }
        is Server -> "服务端错误"
        is Parse -> detail.ifBlank { "数据解析失败" }
    }
}

/**
 * 一次接口调用的结果。
 *
 * 失败时**绝不**伪造成功数据 —— 这是无数据与有数据的分界。
 */
sealed interface WeilaiResult<out T> {
    data class Ok<T>(val value: T) : WeilaiResult<T>
    data class Err(val error: WeilaiError) : WeilaiResult<Nothing>

    /** 取成功值，失败时返回 null。 */
    fun valueOrNull(): T? = (this as? Ok)?.value

    /** 链式转换成功值。 */
    fun <R> map(transform: (T) -> R): WeilaiResult<R> = when (this) {
        is Ok -> Ok(transform(value))
        is Err -> this
    }
}
