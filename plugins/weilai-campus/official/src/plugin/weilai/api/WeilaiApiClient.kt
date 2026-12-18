package com.water.widget.plugin.weilai.api

import com.water.widget.network.PluginHttp
import com.water.widget.network.PluginHttp.boundedText
import com.water.widget.network.ResponseTooLarge
import com.water.widget.network.limitedTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.buffer
import org.json.JSONException
import org.json.JSONObject
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.io.Reader
import java.util.concurrent.TimeUnit

/** Shared authenticated transport for the host's campus data and operations. */
class WeilaiApiClient(
    private val baseUrl: String = WeilaiApi.BASE_URL,
    connectTimeoutMs: Int = 15_000,
    readTimeoutMs: Int = 20_000,
    private val enabled: () -> Boolean = { true },
    private val tokenProvider: () -> String?,
) {
    private val http = if (connectTimeoutMs == 15_000 && readTimeoutMs == 20_000) {
        defaultHttp
    } else {
        PluginHttp.client(
            connectTimeoutMs.toLong(), readTimeoutMs.toLong(), connectTimeoutMs.toLong() + readTimeoutMs,
        )
    }

    suspend fun post(
        path: String,
        body: JSONObject = JSONObject(),
        anonymous: Boolean = false,
    ): WeilaiResult<JSONObject> = request(path, body, anonymous) { response ->
        parseJson(response)
    }

    /** Decode a large result directly from its body. The decoder validates the data shape. */
    internal suspend fun <T> postStream(
        path: String,
        body: JSONObject,
        maxBytes: Long,
        decode: (Reader) -> Pair<JSONObject, T>,
    ): WeilaiResult<T> = request(path, body, anonymous = false, deadlineSeconds = 70) { response ->
        if (!response.isSuccessful) {
            return@request httpFailure(response)
        }
        val source = response.body?.source() ?: return@request WeilaiResult.Err(WeilaiError.Parse("响应为空"))
        val (envelope, data) = source.limitedTo(maxBytes).buffer().inputStream().reader(Charsets.UTF_8).use(decode)
        classify(response.code, envelope).map { data }
    }

    private suspend fun <T> request(
        path: String,
        body: JSONObject,
        anonymous: Boolean,
        deadlineSeconds: Long? = null,
        consume: (Response) -> WeilaiResult<T>,
    ): WeilaiResult<T> = withContext(Dispatchers.IO) {
        if (!enabled()) return@withContext WeilaiResult.Err(WeilaiError.BadRequest("蔚来校园插件已停用"))
        val token = if (anonymous) null else tokenProvider()
        if (!anonymous && token.isNullOrBlank()) {
            return@withContext WeilaiResult.Err(WeilaiError.AuthExpired("尚未登录"))
        }

        val request = Request.Builder().url(baseUrl + path)
            .post(body.toString().toRequestBody(jsonType))
            .header("Accept", "application/json")
            .apply {
                WeilaiApi.STATIC_HEADERS.forEach { (name, value) -> header(name, value) }
                if (!token.isNullOrBlank()) header("Authorization", token)
            }.build()

        val call = http.newCall(request)
        if (deadlineSeconds != null) call.timeout().timeout(deadlineSeconds, TimeUnit.SECONDS)
        try {
            PluginHttp.await(call, consume)
        } catch (_: JSONException) {
            WeilaiResult.Err(WeilaiError.Parse("响应不是合法 JSON"))
        } catch (_: com.google.gson.stream.MalformedJsonException) {
            WeilaiResult.Err(WeilaiError.Parse("响应不是合法 JSON"))
        } catch (_: EOFException) {
            WeilaiResult.Err(WeilaiError.Parse("响应提前结束"))
        } catch (e: IllegalStateException) {
            WeilaiResult.Err(WeilaiError.Parse(e.message ?: "数据格式不符"))
        } catch (e: IOException) {
            WeilaiResult.Err(transportError(e))
        }
    }

    private fun parseJson(response: Response): WeilaiResult<JSONObject> {
        if (!response.isSuccessful) return httpFailure(response)
        val text = response.boundedText()
        return classify(response.code, JSONObject(text))
    }

    private fun httpFailure(response: Response): WeilaiResult.Err =
        WeilaiResult.Err(
            if (response.code == 401) WeilaiError.AuthExpired("登录已过期，请重新登录")
            else WeilaiError.Server("HTTP ${response.code}"),
        )

    private fun transportError(error: IOException): WeilaiError = when (error) {
        is ResponseTooLarge -> WeilaiError.Parse(error.message.orEmpty())
        is InterruptedIOException -> WeilaiError.Timeout("请求超时")
        else -> WeilaiError.Network("网络连接失败")
    }

    private companion object {
        val jsonType = "application/json; charset=utf-8".toMediaType()
        val defaultHttp = PluginHttp.client(15_000, 20_000, 38_000)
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
