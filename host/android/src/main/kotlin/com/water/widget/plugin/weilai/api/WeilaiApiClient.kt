package com.water.widget.plugin.weilai.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * 唯一的网络出口。
 *
 * 所有请求都从这里走：不允许多处重复拼请求、不允许多处各管 token、
 * 不允许在主线程发请求（本类内部统一切到 [Dispatchers.IO]）。
 *
 * 用 [HttpURLConnection] 而不是引入 OkHttp：插件只有十几个接口，
 * 少一个依赖就少一个签名与体积负担。
 */
class WeilaiApiClient(
    private val baseUrl: String = WeilaiApi.BASE_URL,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 20_000,
    private val enabled: () -> Boolean = { true },
    /** 每次请求前取当前 token；返回 null 表示未登录。 */
    private val tokenProvider: () -> String?,
) {

    /**
     * 发一次 POST。
     *
     * @param path 接口路径，必须以 `/` 开头。
     * @param body 请求体；空表示 `{}`。
     * @param anonymous 为 true 时不带 Authorization（发码与登录用）。
     * @return 成功时返回整个响应 JSON；失败返回分类后的错误。
     */
    suspend fun post(
        path: String,
        body: JSONObject = JSONObject(),
        anonymous: Boolean = false,
    ): WeilaiResult<JSONObject> = withContext(Dispatchers.IO) {
        if (!enabled()) {
            return@withContext WeilaiResult.Err(WeilaiError.BadRequest("蔚来校园插件已停用"))
        }
        val token = if (anonymous) null else tokenProvider()
        if (!anonymous && token.isNullOrBlank()) {
            return@withContext WeilaiResult.Err(
                WeilaiError.AuthExpired("尚未登录"),
            )
        }

        val connection = runCatching {
            (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                instanceFollowRedirects = false
                doOutput = true
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Accept", "application/json")
                WeilaiApi.STATIC_HEADERS.forEach { (key, value) ->
                    setRequestProperty(key, value)
                }
                if (!token.isNullOrBlank()) setRequestProperty("Authorization", token)
            }
        }.getOrElse {
            return@withContext WeilaiResult.Err(
                WeilaiError.Network("无法连接到蔚来校园"),
            )
        }

        try {
            connection.outputStream.use { stream ->
                stream.write(body.toString().toByteArray(Charsets.UTF_8))
            }

            val status = connection.responseCode
            val text = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()

            if (text.isBlank()) {
                return@withContext WeilaiResult.Err(
                    WeilaiError.Server("HTTP $status 空响应"),
                )
            }

            val json = runCatching { JSONObject(text) }.getOrElse {
                return@withContext WeilaiResult.Err(
                    WeilaiError.Parse("响应不是合法 JSON（HTTP $status）"),
                )
            }

            classify(status, json)
        } catch (_: SocketTimeoutException) {
            WeilaiResult.Err(WeilaiError.Timeout("请求超时"))
        } catch (_: IOException) {
            WeilaiResult.Err(WeilaiError.Network("网络连接失败"))
        } finally {
            connection.disconnect()
        }
    }

    /**
     * 把响应归类成成功或具体错误。
     *
     * ## 判定顺序：先 HTTP，再业务码
     *
     * 早期实现先看 `code`，只要等于 `SUCCESS` 就返回成功 —— **这是错的**。
     * 网关兜底页、WAF 拦截页、鉴权中间件都可能在 HTTP 500/401 的响应体里
     * 塞一个 `code: "SUCCESS"`，此时 `data` 缺失，上层会把空对象当正常数据。
     * 对支付尤其致命：`routingPay` 收到 5xx 会被当成「明确拒绝」，
     * 从而**跳过订单回查**。
     *
     * 现在的顺序：
     * 1. 非 2xx 一律先归错（401 → 鉴权失效，其余 4xx/5xx → 服务端错误）；
     * 2. 2xx 内再看业务码。
     *
     * @param status HTTP 状态。
     * @param json 解析后的响应体。
     */
    private fun classify(status: Int, json: JSONObject): WeilaiResult<JSONObject> {
        val rawCode = json.opt("code")
        val message = json.optString("message").orEmpty()

        // ① 非 2xx 优先按 HTTP 归类，不给业务码翻盘的机会。
        if (status !in 200..299) {
            // 401 明确是会话问题；101001 也可能出现在 200 里，两处都认。
            if (status == 401 || rawCode?.toString() == WeilaiApi.TOKEN_EXPIRED_CODE) {
                return WeilaiResult.Err(
                    WeilaiError.AuthExpired(message.ifBlank { "登录已过期，请重新登录" }),
                )
            }
            return WeilaiResult.Err(WeilaiError.Server("HTTP $status"))
        }

        // ② 业务码必须是字符串。JSON null 经 opt() 会变成 null，
        //    经 toString() 会变成 "null"，那会被误判成业务失败。
        if (rawCode == null || rawCode == JSONObject.NULL) {
            return WeilaiResult.Err(WeilaiError.Parse("响应缺少 code 字段"))
        }
        val code = rawCode.toString()

        if (code == WeilaiApi.SUCCESS_CODE) return WeilaiResult.Ok(json)

        if (code == WeilaiApi.TOKEN_EXPIRED_CODE || message.contains("token已过期")) {
            return WeilaiResult.Err(WeilaiError.AuthExpired(message))
        }
        if (code == "FAIL") {
            return WeilaiResult.Err(WeilaiError.BadRequest(message))
        }
        return WeilaiResult.Err(WeilaiError.Business(code, message))
    }

    /**
     * 仅供单元测试调用：把 HTTP 状态与响应体走一遍归类逻辑。
     *
     * @param status HTTP 状态。
     * @param json 响应体。
     */
    internal fun classifyForTest(status: Int, json: JSONObject): WeilaiResult<JSONObject> =
        classify(status, json)
}
