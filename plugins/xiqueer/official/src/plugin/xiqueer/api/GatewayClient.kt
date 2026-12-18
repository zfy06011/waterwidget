package com.water.widget.plugin.xiqueer.api

import com.water.widget.network.PluginHttp
import com.water.widget.network.PluginHttp.boundedText
import com.water.widget.network.ResponseTooLarge
import com.water.widget.plugin.xiqueer.model.ApiError
import com.water.widget.plugin.xiqueer.model.ApiResult
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URLEncoder
import java.net.UnknownHostException

/** School gateway with the original form encoding and the host's transport lifecycle. */
class GatewayClient(
    connectTimeoutMs: Int = 10_000,
    readTimeoutMs: Int = 15_000,
    private val userAgent: String = "okhttp/3.10.0",
) {
    private val http = PluginHttp.client(
        connectTimeoutMs.toLong(),
        readTimeoutMs.toLong(),
        connectTimeoutMs.toLong() + readTimeoutMs,
        followRedirects = true,
    )
    private val formType = "application/x-www-form-urlencoded".toMediaType()

    suspend fun postForm(serviceUrl: String, path: String, form: Map<String, String>): ApiResult<String> {
        val address = "${serviceUrl.trimEnd('/')}/${path.trimStart('/')}".toHttpUrlOrNull()
            ?: return ApiResult.Error(ApiError.SCHOOL_UNSUPPORTED, "服务地址格式不正确")
        val body = form.entries.joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" }
        val request = Request.Builder().url(address)
            .header("User-Agent", userAgent)
            .header("Accept", "*/*")
            .post(body.toByteArray(Charsets.UTF_8).toRequestBody(formType))
            .build()
        return try {
            PluginHttp.await(http.newCall(request)) { response ->
                when (val code = response.code) {
                    in 200..299 -> {
                        val text = response.boundedText()
                        if (text.isBlank()) ApiResult.Error(ApiError.PARSE_ERROR, "学校网关未返回内容")
                        else ApiResult.Success(text)
                    }
                    401, 403 -> ApiResult.Error(ApiError.ACCESS_DENIED, "服务端拒绝访问（$code）")
                    429 -> ApiResult.Error(ApiError.RATE_LIMITED, "请求过于频繁，请稍后再试")
                    in 500..599 -> ApiResult.Error(ApiError.SERVER_ERROR, "服务异常（$code）")
                    else -> ApiResult.Error(ApiError.UNKNOWN, "请求失败（$code）")
                }
            }
        } catch (_: InterruptedIOException) {
            ApiResult.Error(ApiError.TIMEOUT, "请求超时")
        } catch (_: UnknownHostException) {
            ApiResult.Error(ApiError.NETWORK_ERROR, "无法解析服务地址")
        } catch (e: ResponseTooLarge) {
            ApiResult.Error(ApiError.PARSE_ERROR, e.message.orEmpty())
        } catch (_: IOException) {
            ApiResult.Error(ApiError.NETWORK_ERROR, "网络连接失败")
        }
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
}
