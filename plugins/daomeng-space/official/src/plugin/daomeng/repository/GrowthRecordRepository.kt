package com.water.widget.plugin.daomeng.repository

import com.water.widget.plugin.daomeng.api.ApiClient
import com.water.widget.plugin.daomeng.api.ApiOutcome
import com.water.widget.plugin.daomeng.api.ApiRequest
import com.water.widget.plugin.daomeng.api.Base
import com.water.widget.plugin.daomeng.api.ContractStatus
import com.water.widget.plugin.daomeng.api.Endpoint
import com.water.widget.plugin.daomeng.api.EndpointRegistry
import com.water.widget.plugin.daomeng.api.HttpMethod
import org.json.JSONArray
import org.json.JSONObject

/**
 * 成长记录申报（DM-023）。
 *
 * ## 流程
 *
 * ```
 * ① 查资格   POST /record/apply/able            → {"code":"100"} = 可申报
 * ② 查重     POST /record/apply/repetition      → {"repetition":"0|1"}
 *              body 只有 {"outname":"…"}，**不能带 token/userid**
 * ③ 传附件   GET  api.5idream.net/pic/get/policy → OSS 凭据
 *              POST <oss endpoint>                → 文件 id
 * ④ 提交     POST /record/apply                 → JSON，见 [ApplyForm]
 * ```
 *
 * ## 这里的边界
 *
 * ②③④ 里 ④ 是**写操作**，所以 [submit] 单独一个方法，
 * **不会**被任何"顺手刷新"逻辑调到；调用方必须先让用户确认。
 *
 * ③ 的上传只做到"取策略"，真正的 POST 到 OSS 需要用户确认附件之后再做。
 */
class GrowthRecordRepository(private val client: ApiClient = ApiClient()) {

    sealed interface Result {
        /** 资格查询：`{code:"100"}` 表示可申报。 */
        data object CanApply : Result
        data object CannotApply : Result

        /** 查重结果。[duplicated] = true 表示同名已申报过。 */
        data class DupCheck(val duplicated: Boolean) : Result

        /** 提交成功。 */
        data class Submitted(val raw: JSONObject) : Result

        data object NoWebToken : Result
        data object TokenInvalid : Result
        data class Biz(val code: String?, val message: String?) : Result
        data class Malformed(val detail: String) : Result
        data class Network(val cause: Throwable) : Result
    }

    /**
     * 申报表单。
     *
     * 字段名逐个来自 `aplyRecord.js` 的 `e` 对象，**不是猜的**：
     *
     * ```js
     * e.platform = "web"
     * e.specialflag = 特殊活动 ? "0" : "1"
     * e.outname / e.outdetail
     * e.level = 级别 id
     * e.catalogid1 / e.catalogname1 / e.catalogid2 / e.catalogname2
     * e.begindate / e.enddate   (yyyy-MM-dd HH:mm)
     * e.awardList = []          (奖项，可空)
     * e.pics = []               (上传后的 id，至少 1 个)
     * ```
     */
    data class ApplyForm(
        val outname: String,
        val outdetail: String,
        val level: String,
        val catalogId1: String,
        val catalogName1: String,
        val catalogId2: String,
        val catalogName2: String,
        val beginDate: String,
        val endDate: String,
        val special: Boolean = false,
        val awards: List<String> = emptyList(),
        val pics: List<String> = emptyList()
    ) {
        /** 本地预检。返回 null 表示通过，否则是给用户看的原因。 */
        fun validate(): String? = when {
            outname.isBlank() -> "活动名称不能为空"
            outdetail.isBlank() -> "活动简介不能为空"
            level.isBlank() -> "请选择级别"
            catalogId1.isBlank() || catalogId2.isBlank() -> "请选择活动分类"
            beginDate.isBlank() || endDate.isBlank() -> "请选择起止时间"
            pics.isEmpty() -> "至少要上传一个附件"
            pics.size > OssUploader.MAX_PICS -> "附件最多 ${OssUploader.MAX_PICS} 个"
            else -> null
        }

        internal fun toJson(): String {
            val o = JSONObject()
            o.put("platform", "web")
            o.put("specialflag", if (special) "0" else "1")
            o.put("outname", outname)
            o.put("outdetail", outdetail)
            o.put("level", level)
            o.put("catalogid1", catalogId1)
            o.put("catalogname1", catalogName1)
            o.put("catalogid2", catalogId2)
            o.put("catalogname2", catalogName2)
            o.put("begindate", beginDate)
            o.put("enddate", endDate)
            o.put("awardList", JSONArray(awards))
            o.put("pics", JSONArray(pics))
            return o.toString()
        }
    }

    /** ① 资格。 */
    fun canApply(token: String, userId: String): Result =
        when (val m = send(EndpointRegistry.webRecordApplyAble, token,
            linkedMapOf("token" to token, "userid" to userId))) {
            is Mapped.Bad -> m.result
            is Mapped.Ok -> if (m.code == "100") Result.CanApply else
                Result.Biz(m.code, m.message)
        }

    /**
     * ② 查重。
     *
     * ⚠ `repetition` 是唯一**不能带 `token` / `userid`** 的网页接口：
     * 带上就 -2000。会话只靠 Cookie。
     */
    fun checkDuplicate(token: String, outname: String): Result =
        when (val m = send(EndpointRegistry.webRecordApplyRepetition, token,
            linkedMapOf("outname" to outname))) {
            is Mapped.Bad -> m.result
            is Mapped.Ok -> {
                val obj = m.resultObject
                val dup = obj?.optString("repetition", "0")
                Result.DupCheck(dup == "1")
            }
        }

    /**
     * ④ 提交申报（**写操作**）。
     *
     * 调用前请确认：[ApplyForm.validate] 通过、用户明确同意、`pics` 已有真实 id。
     * 这个接口走 JSON body，不是表单。
     */
    fun submit(token: String, userId: String, form: ApplyForm): Result {
        form.validate()?.let { return Result.Malformed(it) }
        if (token.isBlank()) return Result.NoWebToken

        val endpoint = ENDPOINT_APPLY
        val outcome = client.call(
            ApiRequest(
                endpoint = endpoint,
                jsonBody = form.toJson(),
                webToken = token,
                extraHeaders = mapOf("Content-Type" to "application/json; charset=utf-8"),
                extraQuery = mapOf("token" to token, "userid" to userId)
            )
        )
        return when (outcome) {
            is ApiOutcome.Ok -> {
                val body = outcome.value.rawBody.trim()
                val obj = runCatching { JSONObject(body) }.getOrNull()
                if (obj == null) Result.Submitted(JSONObject()) else Result.Submitted(obj)
            }
            is ApiOutcome.Transport -> Result.Network(outcome.cause)
            is ApiOutcome.SessionExpired -> Result.TokenInvalid
            is ApiOutcome.RiskControlled -> Result.Biz("-2000", outcome.message)
            is ApiOutcome.Malformed -> Result.Malformed(outcome.reason)
            is ApiOutcome.Biz -> Result.Biz(outcome.code, outcome.message)
        }
    }

    // ── 内部 ──

    private sealed interface Mapped {
        class Ok(
            val code: String?,
            val message: String?,
            val resultObject: JSONObject?
        ) : Mapped

        data class Bad(val result: Result) : Mapped
    }

    private fun send(endpoint: Endpoint, token: String, form: Map<String, String>): Mapped {
        if (token.isBlank()) return Mapped.Bad(Result.NoWebToken)
        val outcome = client.call(ApiRequest(endpoint = endpoint, form = form, webToken = token))
        return when (outcome) {
            is ApiOutcome.Ok -> Mapped.Ok(
                outcome.value.code,
                outcome.value.message,
                outcome.value.resultObject
            )
            is ApiOutcome.Transport -> Mapped.Bad(Result.Network(outcome.cause))
            is ApiOutcome.SessionExpired -> Mapped.Bad(Result.TokenInvalid)
            is ApiOutcome.RiskControlled -> Mapped.Bad(Result.Biz("-2000", outcome.message))
            is ApiOutcome.Malformed -> Mapped.Bad(Result.Malformed(outcome.reason))
            is ApiOutcome.Biz -> {
                val c = outcome.code
                if (c == "90000019" || (c == "400" &&
                        outcome.message.orEmpty().contains("token"))
                ) {
                    Mapped.Bad(Result.TokenInvalid)
                } else {
                    Mapped.Bad(Result.Biz(c, outcome.message))
                }
            }
        }
    }

    private companion object {
        /**
         * 申报本身这条端点不由 [EndpointRegistry] 提供可调用实例
         * （它是写操作，登记表里刻意不给 `usableForStudent`），
         * 这里就地声明一个仅供本类提交时使用的描述。
         */
        val ENDPOINT_APPLY = Endpoint(
            id = "WEB-RECORD-APPLY-SUBMIT",
            title = "成长记录申报提交",
            base = Base.WEB,
            path = "/record/apply",
            method = HttpMethod.POST,
            auth = com.water.widget.plugin.daomeng.api.AuthKind.WEB_COOKIE,
            status = ContractStatus.OBSERVED,
            evidence = "aplyRecord.js 已读全参数；写操作，仅在用户确认后调用",
            requirementId = "DM-023"
        )
    }
}
