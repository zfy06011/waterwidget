package com.water.widget.plugin.daomeng.api

import com.water.widget.network.PluginHttp
import com.water.widget.network.PluginHttp.boundedText
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder

/**
 * App 网关客户端（`d=` 信封版）。
 *
 * ## 为什么单独建一个，而不是复用 [ApiClient]
 *
 * 网关要求：
 *
 * ```
 * POST /v2/...
 * standardUA: <设备指纹 JSON>
 * user-agent: okhttp/3.11.0
 * body: d=<加密串>        ← 整个业务参数都在密文里
 * ```
 *
 * 与 apph5 / Web 的明文表单完全不同的一套，混进 [ApiClient] 会让三套语义纠缠。
 *
 * ## 参数是「按接口定制」的
 *
 * 实测矩阵（见表内数字为响应 code）：
 *
 * | 接口 | 基础 | +jPushId | +userId |
 * |---|---|---|---|
 * | `activity/activities` | 100 | 100 | **11002** |
 * | `activity/detail` | **11002** | 100 | 100 |
 * | `activity/label` | 100 | 100 | 100 |
 *
 * 所以这里不在底层统一塞参数，由调用方按接口决定。
 *
 * @param transport 便于单测注入；生产用默认实现。
 */
class AppV2Client(
    private val transport: (url: String, body: String, standardUa: String) -> RawResult = ::httpPost,
    private val standardUa: String = defaultStandardUa()
) {

    /** `(HTTP 状态码, 响应正文)`；网络异常时为 `null` 状态码。 */
    data class RawResult(val status: Int?, val body: String) {
        val isNetworkFailure: Boolean get() = status == null
    }

    /** 构造并发送一次加密请求。 */
    fun call(
        path: String,
        params: Map<String, String>,
        device: Device = Device()
    ): Outcome {
        val envelopeParams = buildParams(params, device)
        val inner = DmEnvelope.makeD(envelopeParams, DmEnvelope.randomSessionKey())
        val body = "d=" + URLEncoder.encode(inner, "UTF-8")
        // 直接拼主机名，path 必须以 "/" 开头，否则会得到
        // "https://appdmkj.5idream.netlogin/scan" 这种畸形地址（真机上就踩过）。
        require(path.startsWith("/") && "//" !in path) {
            "网关路径必须以 / 开头且不能包含 //：$path"
        }
        return interpret(transport(HOST + path, body, standardUa))
    }

    /**
     * 组装信封里的业务参数（加密前的明文形态）。
     *
     * 抽成独立函数是为了**可测**：加密之后没法在单测里解回来断言，
     * 而"某个接口到底该带哪些参数"恰恰是本项目踩坑最多的地方
     * （`activities` 不能带 `userId`、`detail` 必须带，混了就 11002）。
     */
    internal fun buildParams(
        params: Map<String, String>,
        device: Device
    ): Map<String, String> {
        val envelopeParams = LinkedHashMap<String, String>()
        envelopeParams["uid"] = device.uid
        envelopeParams["token"] = device.token
        envelopeParams["version"] = device.version
        envelopeParams["timestamp"] = System.currentTimeMillis().toString()
        envelopeParams.putAll(params)
        // signToken 覆盖的是"不含自身"的全部参数，必须最后算
        envelopeParams["signToken"] = DmEnvelope.signToken(envelopeParams)
        return envelopeParams
    }

    private fun interpret(raw: RawResult): Outcome {
        if (raw.isNetworkFailure) {
            return Outcome.Network(raw.body)
        }
        val text = raw.body.replace(Regex("\\s+"), " ").trim()
        if (raw.status == 404 || (text.contains("404") && text.contains("Not Found"))) {
            return Outcome.NotFound
        }
        val json = runCatching { JSONObject(text) }.getOrNull()
            ?: return Outcome.Malformed(text.take(200))
        val code = json.optString("code", "")
        return when (code) {
            "100" -> {
                val data = json.opt("data") ?: JSONObject()
                Outcome.Ok(JSONObject().apply { put("data", data) }, json)
            }
            // 缺必需参数。它先于路由匹配返回，会盖住 404 —— 所以单独一类
            "11002" -> Outcome.MissingParam(message(json))
            "404" -> Outcome.NotFound
            // 路由存在但被拒（参数/权限），是本项目里判断"路径存在"的关键信号
            "-2000" -> Outcome.Rejected(message(json))
            "4000" -> Outcome.NotFound
            "11111" -> Outcome.NotStarted(message(json))
            "10004", "10005", "10007" -> Outcome.SessionExpired
            else -> Outcome.Biz(code, message(json))
        }
    }

    private fun message(json: JSONObject): String? {
        json.optJSONObject("actionSheet")?.optString("content")?.takeIf { it.isNotBlank() }
            ?.let { return it }
        return json.optString("msg", "").takeIf { it.isNotBlank() }
    }

    /** 请求所需的会话与设备信息。 */
    data class Device(
        val uid: String = "",
        val token: String = "",
        val version: String = "5.0.0",
        val jPushId: String = ""
    )

    sealed interface Outcome {
        /** `code:100`；[envelope] 是完整响应，[data] 是其中的 `data`。 */
        data class Ok(val data: JSONObject, val envelope: JSONObject) : Outcome
        data object NotFound : Outcome
        data class MissingParam(val message: String?) : Outcome
        data class Rejected(val message: String?) : Outcome
        data class NotStarted(val message: String?) : Outcome
        data object SessionExpired : Outcome
        data class Biz(val code: String, val message: String?) : Outcome
        data class Malformed(val detail: String) : Outcome
        data class Network(val detail: String) : Outcome
    }

    companion object {
        const val HOST = "https://appdmkj.5idream.net"

        /** 与 APK 版本一致；网关会校验它。 */
        const val DEVICE_VERSION = "5.0.0"

        /**
         * 设备信息头。
         *
         * 用 [AppProtocol.standardUaForDevice]（读本机真实机型/分辨率），
         * 不再硬编码 `Pixel 7` —— 网关把 `standardUA` 当"真实客户端"的证据，
         * 假设备串和真实抓包对不上，之前正是因为整个头都没发才吃 `-2000`。
         */
        private fun defaultStandardUa(): String = AppProtocol.standardUaForDevice()

        /**
         * 发一次请求。
         *
         * `standardUA` 是必需的：网关对**已映射**的 handler 会先校验这个头，
         * 缺了直接回 `{"code":"-2000","msg":"数据出现异常了，请重新操作。"}`
         * ——界面上就显示成 `Rejected`。这是本项目最容易漏的一处
         * （`ApiClient.buildHeaders` 有发，但这里是独立的传输层，之前漏了）。
         */
        private val http = PluginHttp.client(15_000, 20_000, 35_000, followRedirects = true)
        private val formType = "application/x-www-form-urlencoded".toMediaType()

        private fun httpPost(url: String, body: String, standardUa: String): RawResult = try {
            val request = Request.Builder().url(url)
                .header("User-Agent", "okhttp/3.11.0")
                .header("Accept", "application/json, text/plain, */*")
                .header("standardUA", standardUa)
                .post(body.toByteArray(Charsets.UTF_8).toRequestBody(formType)).build()
            PluginHttp.execute(http.newCall(request)) { response ->
                RawResult(response.code, response.boundedText())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RawResult(null, e.javaClass.simpleName)
        }
    }
}
