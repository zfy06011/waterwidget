package com.water.widget.plugin.daomeng.api

import com.water.widget.network.ResponseTooLarge
import com.water.widget.network.PluginHttp
import com.water.widget.network.PluginHttp.boundedText
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import java.io.IOException
import java.net.URLEncoder
import java.net.UnknownHostException

/**
 * 一次请求的描述。
 *
 * 会话载体按后端区分：
 *  - WEB：Cookie `dmkj_web_token`
 *  - APPH5 / SXW：UA 里的 `dmToken/<t>/dmToken` + `dmUid/<uid>/dmUid`，外加 `api_token` 头
 *  - APP：`standardUA` 头（设备信息），令牌走请求体
 *  - OPENAPI：`openId` + `token` + `sign`
 */
data class ApiRequest(
    val endpoint: Endpoint,
    val form: Map<String, String> = emptyMap(),
    val jsonBody: String? = null,
    /** WEB 侧会话：Cookie `dmkj_web_token` */
    val webToken: String? = null,
    /** APPH5 侧会话：`api_token` 头 + UA 里的 dmToken */
    val apiToken: String? = null,
    /** 配合 [apiToken]：UA 里的 `dmUid/<uid>/dmUid` */
    val apiUid: String? = null,
    val extraQuery: Map<String, String> = emptyMap(),
    /** 调用方额外指定的头（最后应用，可覆盖默认值） */
    val extraHeaders: Map<String, String> = emptyMap(),
    /**
     * 是否为幂等请求。**默认 false** —— 报名、取消、申报这类写操作
     * 一旦在校验时重发，可能造成重复提交；宁可报「结果未知，请先查询」。
     */
    val idempotent: Boolean = false
)

/** 传输层抽象，便于单元测试替身。 */
interface HttpTransport {
    fun execute(request: ApiRequest, timeoutMs: Int): RawResponse
}

data class RawResponse(val statusCode: Int, val body: String, val contentType: String?)

/**
 * 到梦空间 API 客户端。
 *
 * 三条硬规矩（对应文档 14 章约束）：
 * 1. 未验证契约的接口不可调用 —— [Endpoint.requireUsable] 在发起请求前拦。
 * 2. 风控（-2000）**不重试**，只退避上报。
 * 3. 传输失败最多重试 1 次，且仅对超时/连接类错误。
 */
class ApiClient(
    private val transport: HttpTransport = HostedHttpTransport(),
    private val timeoutMs: Int = 15_000,
    private val maxRetries: Int = 1
) {

    fun call(request: ApiRequest): ApiOutcome<ApiEnvelope> {
        // 闸门：契约没验证过的接口，直接拒绝，连请求都不发
        try {
            request.endpoint.requireUsable()
        } catch (e: IllegalStateException) {
            return ApiOutcome.Malformed(e.message ?: "endpoint not usable", null)
        }

        var attempt = 0
        var lastError: Throwable? = null
        // 重试策略：GET 天然幂等，保留重试；POST 默认不重试（避免重复报名/重复申报），
        // 只有调用方显式声明 idempotent 才放开。
        val retryable = request.idempotent || request.endpoint.method == HttpMethod.GET
        val retries = if (retryable) maxRetries else 0

        while (attempt <= retries) {
            try {
                val raw = transport.execute(request, timeoutMs)
                if (raw.statusCode == 401 || raw.statusCode == 403) {
                    return ApiOutcome.SessionExpired(null, "HTTP ${raw.statusCode}")
                }
                if (raw.statusCode !in 200..299) {
                    // 4xx 不重试；5xx 仅在幂等请求上允许一次
                    if (raw.statusCode in 500..599 && attempt < retries) {
                        attempt++
                        backoff(attempt)
                        continue
                    }
                    return ApiOutcome.Malformed("HTTP ${raw.statusCode}", raw.body.take(512))
                }
                val envelope = ApiEnvelopeParser.parse(raw.body)
                    ?: return ApiOutcome.Malformed("响应不是合法 JSON 对象", raw.body.take(512))
                return classify(envelope)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (!isRetryable(e) || attempt >= retries) break
                attempt++
                backoff(attempt)
            }
        }
        return ApiOutcome.Transport(lastError ?: IOException("unknown"), retryable = isRetryable(lastError))
    }

    private fun classify(envelope: ApiEnvelope): ApiOutcome<ApiEnvelope> = when {
        envelope.sessionExpired ->
            ApiOutcome.SessionExpired(envelope.code, envelope.message)
        envelope.riskControlled ->
            ApiOutcome.RiskControlled(envelope.message)
        envelope.isSuccess ->
            ApiOutcome.Ok(envelope)
        else ->
            ApiOutcome.Biz(envelope.code, envelope.message)
    }

    private fun isRetryable(e: Throwable?): Boolean = when (e) {
        is ResponseTooLarge -> false
        is InterruptedIOException -> true
        is UnknownHostException -> true
        is IOException -> true
        else -> false
    }

    private fun backoff(attempt: Int) {
        try {
            Thread.sleep((300L * attempt))
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    companion object {
        /** 把 form 字典编码为 `k=v&k2=v2`。 */
        fun encodeForm(form: Map<String, String>): String = form.entries.joinToString("&") { (k, v) ->
            URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
        }
    }
}

/**
 * 基于 HttpURLConnection 的实现。
 *
 * 不用 OkHttp：宿主的插件是独立 APK，少一个依赖就少一份与宿主冲突的风险。
 */
class HostedHttpTransport : HttpTransport {

    override fun execute(request: ApiRequest, timeoutMs: Int): RawResponse {
        val ep = request.endpoint
        // WEB 端两条通道都要占：?token= 查询参数 + Cookie。
        // 2026-12-02 实测：checkToken 只认查询参数，/activity 与 /tribe 两条都认，
        // 所以统一两边都给，省得按接口分别判断。
        val mergedQuery = LinkedHashMap<String, String>()
        if (ep.base == Base.WEB) {
            request.webToken?.trim()?.takeIf { it.isNotBlank() && !it.contains('=') }
                ?.let { mergedQuery["token"] = it }
        }
        mergedQuery.putAll(request.extraQuery)
        val query = if (mergedQuery.isEmpty()) "" else
            "?" + ApiClient.encodeForm(mergedQuery)
        val requestBuilder = Request.Builder().url(ep.url + query)
        buildHeaders(request).forEach { (key, value) -> requestBuilder.header(key, value) }
        if (ep.method == HttpMethod.POST) {
            val payload = request.jsonBody ?: ApiClient.encodeForm(request.form)
            val mediaType = if (request.jsonBody != null) jsonType else formType
            requestBuilder.post(payload.toByteArray(Charsets.UTF_8).toRequestBody(mediaType))
        }
        val client = clients.computeIfAbsent(timeoutMs) {
            PluginHttp.client(it.toLong(), it.toLong(), it * 2L)
        }
        return PluginHttp.execute(client.newCall(requestBuilder.build())) { response ->
            RawResponse(response.code, response.boundedText(), response.header("Content-Type"))
        }
    }

    /**
     * 按后端拼请求头。
     *
     * 关键差异（全部来自实测或 bundle 源码）：
     * - **APP** 网关只认 `standardUA`（设备信息 JSON），令牌走请求体；
     * - **APPH5 / SXW** 认 UA 里的 `dmToken/<t>/dmToken` + `dmUid/<uid>/dmUid`，
     *   外加 `api_token` 头与 `type: 1`；
     * - **WEB** 认 Cookie `dmkj_web_token`，业务接口另外也认 `?token=`；
     *   `checkToken` **只认** `?token=`。所以两条腿都给（见 [HostedHttpTransport.execute]）。
     *
     * 把这三套混用会得到 404 或兜底 JSON —— 之前踩过。
     */
    internal fun buildHeaders(request: ApiRequest): Map<String, String> {
        val headers = linkedMapOf<String, String>()
        headers["Accept-Encoding"] = "identity"

        when (request.endpoint.base) {
            Base.WEB -> {
                headers["User-Agent"] = BROWSER_UA
                headers["Accept"] = "application/json, text/plain, */*"
                headers["Referer"] = "https://www.5idream.net/"
                headers["Origin"] = "https://www.5idream.net"
                request.webToken?.let { headers["Cookie"] = asCookieHeader(it) }
            }

            Base.APPH5, Base.SXW -> {
                headers["User-Agent"] =
                    com.water.widget.plugin.daomeng.auth.Apph5Auth.buildUserAgent(
                        request.apiToken, request.apiUid
                    )
                headers["Accept"] = "application/json, text/plain, */*"
                headers["Referer"] = "https://apph5.5idream.net/"
                headers["Origin"] = "https://apph5.5idream.net"
                request.apiToken?.let {
                    headers["api_token"] = it
                    headers["type"] = "1"
                }
            }

            Base.APP -> {
                headers["User-Agent"] = OKHTTP_UA
                headers["Accept"] = "application/json, text/plain, */*"
                // 2026-12-01 实测：网关对已映射的 handler 会先校验这个头，
                // 缺了直接 -2000（不是兜底、也不是未登录）。详见 AppProtocol.standardUaForDevice。
                headers["standardUA"] = AppProtocol.standardUaForDevice()
            }

            Base.OPENAPI -> {
                headers["User-Agent"] = OKHTTP_UA
                headers["Accept"] = "application/json, text/plain, */*"
            }
        }

        // 调用方补充的头放最后，可覆盖默认值
        headers.putAll(request.extraHeaders)
        return headers
    }

    private companion object {
        val clients = ConcurrentHashMap<Int, okhttp3.OkHttpClient>()
        val jsonType = "application/json;charset=UTF-8".toMediaType()
        val formType = "application/x-www-form-urlencoded".toMediaType()

        const val BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val OKHTTP_UA = "okhttp/3.11.0"
    }

    /**
     * 把用户粘贴的东西变成 `Cookie` 头的值。
     *
     * 允许两种形态：
     *  - **裸 token**（不含 `=` / `;`）→ 包成 `dmkj_web_token=<值>`
     *  - **整条 Cookie 字符串** → 原样送出
     *
     * ## 为什么要支持整条
     *
     * 浏览器实测的活动列表请求带的是**两枚** cookie：`dmkj_web_token` 与 `acw_tc`
     * （后者是阿里云 WAF 的会话标记）。只送 `dmkj_web_token` 能不能过，还没有定论 ——
     * 所以不如让用户把整条粘过来，服务端要什么就给什么。
     *
     * ⚠ 一个自我更正：2026-12-01 早先用**随机假 token** 试了 13 种载体，
     * 全部得到 `400 token不能为空`，当时判断是"载体没被读取"。但更合理的解释是
     * **服务端拿假 token 查不到会话，于是按"空"处理** —— 也就是说载体可能一直是对的，
     * 只是没法用假值分辨。所以这里保留社区实现的做法（cookie 携带），不做别的猜测。
     */
    fun asCookieHeader(pasted: String): String {
        val value = pasted.trim()
        val looksLikeCookie = value.contains('=') || value.contains(';')
        return if (looksLikeCookie) value else "dmkj_web_token=$value"
    }
}
