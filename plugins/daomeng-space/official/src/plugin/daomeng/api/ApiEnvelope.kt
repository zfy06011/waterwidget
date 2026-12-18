package com.water.widget.plugin.daomeng.api

import org.json.JSONObject

/**
 * 响应码常量。
 *
 * **全部来自实测**（2026-11-28，对 www.5idream.net 与 sxw.5idream.net 的匿名探测），
 * 不是从文档或臆测得来。每条后面标注了观测到的接口。
 */
object ApiCode {
    /** 成功。观测：`/scan_login/getSecurityId`、`/wx/share/config` */
    const val OK = "100"

    /** 参数错误（业务层）。观测：`/token/checkToken` 无 token → "token不能为空" */
    const val BAD_PARAM = "400"

    /** 服务端错误。观测：`POST /scan_login/rollPoling` → "UUID必须传" */
    const val SERVER_ERROR = "500"

    /** 未登录 / 会话失效。观测：`sxw/api/user/info`、`sxw/api/order/address/list` */
    const val NOT_LOGGED_IN = "-1004"

    /** 登录过期。来源：apph5 `request.666b8d70.js` 响应拦截器 */
    const val SESSION_EXPIRED = "-1005"

    /** 风控拦截。观测：`/yuny/news/newsdetail` 无参 → "您所在服务当前访问用户过多" */
    const val RISK_CONTROL = "-2000"

    /** 参数缺失（非标准码，业务自定义）。观测：`/public/activity/certificate/search` */
    const val PARAM_MISSING = "1245"

    /** 被登出。来源：apph5 拦截器 */
    const val LOGGED_OUT_401 = "401"
    const val LOGGED_OUT_4001 = "4001"

    /** token 失效。来源：apph5 拦截器 */
    const val TOKEN_INVALID_1 = "10005"
    const val TOKEN_INVALID_2 = "10007"

    /** 证书查询：验证码不正确。观测：`/public/activity/certificate/search` */
    const val CAPTCHA_WRONG_CERT = "100000"

    /** 成绩单实践查询：验证码不正确（与证书查询不同模块，码也不同）。 */
    const val CAPTCHA_WRONG_SCORE = "2000000"

    /** 成绩单校验类接口的其它业务码。观测：`/certificate/securityCheckH5`、`/securityScoreCheck` */
    const val CERT_CHECK_1 = "9000000"
    const val CERT_CHECK_2 = "11111"

    /** apph5 后端：登录信息有误。观测：`/apih5/api/lf/user/info`、`/apih5/api/exam/exam_info` */
    const val APPH5_BAD_SESSION = "10010"
    /** 二维码无效/未过期。来源：官网 login.js */
    const val QR_NOT_READY = "90000017"

    /** 需要重新登录的码集合。 */
    val SESSION_CODES = setOf(NOT_LOGGED_IN, SESSION_EXPIRED, LOGGED_OUT_401, LOGGED_OUT_4001,
        TOKEN_INVALID_1, TOKEN_INVALID_2)
}

/**
 * 统一响应信封。
 *
 * 实测到 **6 种**不同形态（这是这个后端最坑的地方，写解析必须全部覆盖）：
 *
 * ```
 * A {"result":{...},"code":"100","success":true}          www/scan_login
 * B {"rows":[...]}                                        www/yuny/news/newslist（无 code！）
 * C {"code":"-2000","result":{"msg":"..."},"success":false}
 * D {"msg":"success","result":{...},"code":100}           sxw（code 是 int！）
 * E {"msg":"...","code":-1004}                            sxw 错误（无 success 字段）
 * F {"code":"1245","result":{"msg":"参数缺失"},"success":false}
 * ```
 *
 * 两个必须处理的坑：
 * 1. `code` 有时是 String、有时是 Int —— 统一归一到 String 再比较。
 * 2. `success` 可缺失 —— 缺失时由 `code == "100"` 推导，不能默认 false。
 */
data class ApiEnvelope(
    /** 归一化后的 code（String）。缺失时为 null。 */
    val code: String?,
    /** 人可读消息。优先顶层 msg，其次 result.msg/message。 */
    val message: String?,
    /** 是否成功。缺失 success 时由 code 推导。 */
    val success: Boolean,
    /** result 为对象时的 JSON。 */
    val resultObject: JSONObject?,
    /** result 为裸字符串时（如 token、提示语）的原值。 */
    val resultString: String?,
    /** 列表型载荷（rows / list / data 数组）。 */
    val rowsJson: String?,
    /** 列表总数。Web 端列表接口在 `rows` 之外还回 `records`（整数总数）。 */
    val totalRecords: Int?,
    /** 原始响应体，便于把未识别字段留档。 */
    val rawBody: String
) {
    val isSuccess: Boolean get() = success && (code == null || code == ApiCode.OK || code == "0")

    val sessionExpired: Boolean get() = code != null && code in ApiCode.SESSION_CODES

    val riskControlled: Boolean get() = code == ApiCode.RISK_CONTROL
}

/**
 * 解析结果。
 *
 * 刻意区分「传输失败」「解析失败」「业务失败」三类 —— 文档 12.2 要求接口层必须分别测试，
 * 而线上排障时这三类的处置方式完全不同（重试 / 上报 / 引导登录）。
 */
sealed interface ApiOutcome<out T> {
    data class Ok<T>(val value: T) : ApiOutcome<T>

    /** 业务码非成功，但不是会话问题。 */
    data class Biz(val code: String?, val message: String?) : ApiOutcome<Nothing>

    /** 会话失效，需要重新登录。 */
    data class SessionExpired(val code: String?, val message: String?) : ApiOutcome<Nothing>

    /** 风控拦截，应退避，不能重试轰炸。 */
    data class RiskControlled(val message: String?) : ApiOutcome<Nothing>

    /** 传输层失败（超时、DNS、TLS、断连）。 */
    data class Transport(val cause: Throwable, val retryable: Boolean) : ApiOutcome<Nothing>

    /** 响应无法按契约解析。 */
    data class Malformed(val reason: String, val rawBody: String?) : ApiOutcome<Nothing>
}

object ApiEnvelopeParser {

    private val LIST_KEYS = listOf("rows", "list", "records", "data")

    /** JSONP 包裹：`cb123({...})` 或 `cb123({...});` */
    private val JSONP_WRAP = Regex("""^[\w$.]+\s*\(\s*(\{.*\})\s*\)\s*;?\s*$""", RegexOption.DOT_MATCHES_ALL)

    /**
     * 响应体预处理。
     *
     * 社区实测到站点有三种非常规编码，都必须先还原：
     * 1. **空格分隔的 ASCII 数字** —— 如 `123 34 99 ...`，每个数字是一个字符码，
     *    拼回去才是真实响应。这是站点的反爬手段之一。
     * 2. **JSONP 包裹** —— 扫码轮询接口用 callback 名包住 JSON。
     * 3. **BOM 前缀** —— 部分接口带 \uFEFF。
     */
    fun normalizeBody(body: String): String {
        var text = body.trimStart('\uFEFF').trim()
        if (text.isEmpty()) return text

        // 1. 空格分隔的数字流
        val parts = text.split(Regex("\\s+"))
        if (parts.size > 1 && parts.all { it.isNotEmpty() && it.all(Char::isDigit) }) {
            val rebuilt = runCatching {
                parts.joinToString("") { p -> p.toInt().toChar().toString() }
            }.getOrNull()
            if (rebuilt != null) text = rebuilt.trim()
        }

        // 2. JSONP 包裹
        JSONP_WRAP.find(text)?.groupValues?.get(1)?.let { text = it.trim() }
        return text
    }

    /**
     * 解析任意已知形态的信封。**永不抛异常** —— 解析失败返回 null，由调用方转成 Malformed。
     */
    fun parse(body: String): ApiEnvelope? {
        if (body.isBlank()) return null
        val normalized = normalizeBody(body)
        if (normalized.isBlank()) return null
        val root = try {
            JSONObject(normalized)
        } catch (_: Exception) {
            return null
        }

        val code = normalizeCode(root.opt("code"))
        val successField = when {
            root.has("success") -> root.optBoolean("success", false)
            else -> code == null || code == ApiCode.OK || code == "0"
        }

        val resultNode = root.opt("result")
        val resultObject = resultNode as? JSONObject
        val resultString = when (resultNode) {
            is String -> resultNode
            else -> null
        }

        // 消息：顶层 msg → 顶层 message → result.msg → result.message
        val message = sequenceOf(
            root.optString("msg", "").ifBlank { null },
            root.optString("message", "").ifBlank { null },
            resultObject?.optString("msg", "")?.ifBlank { null },
            resultObject?.optString("message", "")?.ifBlank { null },
            resultString?.ifBlank { null }
        ).firstOrNull { it != null }

        // 列表载荷：顶层 rows/list/records/data 中第一个 JSONArray
        var rowsJson: String? = null
        for (key in LIST_KEYS) {
            val node = root.opt(key)
            if (node is org.json.JSONArray) {
                rowsJson = node.toString()
                break
            }
        }

        // 总数：records 为整数时即总条数（Web 列表接口 {rows:[...], records:N}）
        val total = root.opt("records")
        val totalRecords = when (total) {
            is Int -> total
            is Number -> if (total.toDouble() == Math.floor(total.toDouble())) total.toInt() else null
            is String -> total.trim().toIntOrNull()
            else -> null
        }

        return ApiEnvelope(
            code = code,
            message = message,
            success = successField,
            resultObject = resultObject,
            resultString = resultString,
            rowsJson = rowsJson,
            totalRecords = totalRecords,
            rawBody = normalized
        )
    }

    /** code 可能是 Int / String / Long，统一成 String。null 保持 null。 */
    fun normalizeCode(node: Any?): String? = when (node) {
        null, JSONObject.NULL -> null
        is Number -> {
            val d = node.toDouble()
            // 避免 100.0 这类浮点污染（org.json 在部分实现里会把整型读成 Double）
            if (d == Math.floor(d) && !d.isInfinite()) d.toLong().toString() else d.toString()
        }
        is String -> node.trim().ifBlank { null }
        else -> node.toString()
    }
}
