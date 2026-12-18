package com.water.widget.plugin.daomeng.repository

import com.water.widget.plugin.daomeng.api.ApiClient
import com.water.widget.plugin.daomeng.api.ApiEnvelope
import com.water.widget.plugin.daomeng.api.ApiOutcome
import com.water.widget.plugin.daomeng.api.ApiRequest
import com.water.widget.plugin.daomeng.api.ContractStatus
import com.water.widget.plugin.daomeng.api.Endpoint
import com.water.widget.plugin.daomeng.api.EndpointRegistry
import com.water.widget.plugin.daomeng.util.JsonSafe
import org.json.JSONArray
import org.json.JSONObject

/**
 * 证书与成绩单核验（DM-034 及其相邻能力）。
 *
 * 这一组接口是整个项目里**唯一不需要登录就有真实业务响应**的链路 ——
 * 学校列表只是元数据，证书核验则是真正的业务查询，所以它值得做成第一个可用功能。
 *
 * ## 证据来源
 *
 * 参数名和字段名不是猜的，是从 apph5 自己的前端 bundle 里读出来的：
 *
 * | 接口 | 参数 | 字段 | bundle 出处 |
 * |---|---|---|---|
 * | `/apih5/certificate/publicActivityCertificateCheck` | `certificateNo` | 11 字段 | `assets_publicActivityCheck` |
 * | `/apih5/certificate/certificateScorePracticeCheck` | `certificateNo` | 6 字段 | `assets_scorePracticeCheck` |
 * | `/apih5/certificate/securityCheckH5` | `cercificateid` | `flag,url,webTitle` | `assets_securityCheck` |
 * | `/api/certificate/securityScoreCheck` | `cercificateid`,`img` | `flag,url,page[],webTitle` | `assets_securityScoreCheck` |
 * | `/api/certificate/pdfimg` | `cercificateid`,`page`(0 起) | 图片字节 | 同上（img src 模板） |
 *
 * ## 三条不造假的规矩
 *
 * 1. **"查无此证"是 code=100 而不是错误**。两个核验接口对不存在的编号返回的是
 *    全 null 骨架，判定条件是 `certificateNumber` 是否为空 —— 这与官方页面的逻辑一致。
 *    所以 [Result.NotFound] 是从响应体推出来的，不是从错误码猜的。
 * 2. **成绩单是异步生成的**。`securityScoreCheck` 首次调用多半拿不到 `url`/`page`，
 *    官方页面每 2 秒重试一次、最多 3 次。这里不自己造轮询节奏，只如实返回
 *    [Result.Generating]，由调用方按官方节奏重试。
 * 3. **`cercificateid` 拼写照抄**。官方源码里就是 `cer` 少一个 `t`，改成正确拼写会 404。
 */
class CertificateRepository(private val client: ApiClient = ApiClient()) {

    sealed interface Result {
        /** 查到证书，字段可能部分为 null（服务端没给就是没给）。 */
        data class Certificate(val info: CertificateInfo) : Result

        /** `code=100` 但 `certificateNumber` 为空 —— 服务端认为查无此证。 */
        data object NotFound : Result

        /** 成绩单文档可用（有 PDF 地址或分页图）。 */
        data class Document(val doc: TranscriptDocument) : Result

        /** 成绩单还在生成中（官方语义：稍后重试）。 */
        data object Generating : Result

        /** `-2000`：这里是"访问用户过多"，不是风控封禁。 */
        data class RateLimited(val message: String?) : Result

        /** 其它业务码，原样带出。 */
        data class Biz(val code: String?, val message: String?) : Result

        /** 响应不是合法 JSON 或结构不符。 */
        data class Malformed(val detail: String) : Result

        /** 网络层失败。 */
        data class Network(val cause: Throwable) : Result
    }

    /**
     * 证书信息。
     *
     * 字段名直接对应两个接口的并集，**没有经过任何重命名或语义推断**：
     * `studentName` 就是官方页面模板里"姓名"那一格绑定的字段。
     */
    data class CertificateInfo(
        val certificateNumber: String? = null,
        val studentName: String? = null,
        val schoolName: String? = null,
        /** 仅活动证书有 */
        val activityName: String? = null,
        /** 仅活动证书有 */
        val awards: String? = null,
        /** 仅活动证书有，发证日期 */
        val awardDate: String? = null,
        /** 仅实践成绩单有，证书名称 */
        val type: String? = null,
        /** 仅实践成绩单有，生成时间 */
        val createDate: String? = null,
        val webTitle: String? = null,
        /** 服务端给的证书图片/跳转地址 */
        val url: String? = null,
        /** `flag == "1"`：官方页面会提示"成绩内容有变动，请核实" */
        val changed: Boolean = false
    )

    /**
     * 成绩单文档。
     *
     * 两种形态互斥：要么给一份 PDF 的 [pdfUrl]，要么给一组分页图 [pages]。
     */
    data class TranscriptDocument(
        val pdfUrl: String? = null,
        /** 分页图地址，已按页码顺序排好；可能为空（PDF 形态时）。 */
        val imageUrls: List<String> = emptyList(),
        /** 服务端给的页码，**原样保留**（取图时要减 1，那是 URL 模板的事）。 */
        val pages: List<Int> = emptyList(),
        val webTitle: String? = null,
        val changed: Boolean = false
    ) {
        val available: Boolean get() = !pdfUrl.isNullOrBlank() || imageUrls.isNotEmpty()
    }

    // ── 四个查询入口 ──

    /**
     * 公共活动证书核验。
     *
     * @param certificateNo 证书编号，原样提交，不做格式校验 ——
     *        服务端对任何输入都返回 code=100，格式规则无从得知，猜一个只会误伤。
     */
    fun publicActivityCertificate(certificateNo: String): Result =
        certificate(EndpointRegistry.apph5CertPublicCheck, certificateNo.trim())

    /** 实践（第二课堂）成绩单证书核验。参数同 [publicActivityCertificate]。 */
    fun scorePracticeCertificate(certificateNo: String): Result =
        certificate(EndpointRegistry.apph5CertScorePractice, certificateNo.trim())

    /**
     * 成绩单图片版：给 id 换一组图片地址。
     *
     * 这是 [apph5CertSecurityH5] 的能力，与 [transcriptDocument] 的差别是它不做
     * PDF 生成轮询，响应里直接带逗号分隔的图片地址。
     */
    fun transcriptImages(cercificateId: String): Result {
        val id = cercificateId.trim()
        if (id.isEmpty()) return Result.Malformed("成绩单 id 为空")

        val outcome = client.call(
            ApiRequest(
                endpoint = EndpointRegistry.apph5CertSecurityH5,
                form = linkedMapOf("cercificateid" to id)
            )
        )
        return when (val r = mapCommon(outcome)) {
            is Mapped.Bad -> r.result
            is Mapped.Ok -> {
                val data = r.data
                val urls = data.text("url")
                    .orEmpty()
                    .split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                if (urls.isEmpty()) {
                    Result.Generating
                } else {
                    Result.Document(
                        TranscriptDocument(
                            imageUrls = urls,
                            webTitle = data.text("webTitle"),
                            changed = data.text("flag") == "1"
                        )
                    )
                }
            }
        }
    }

    /**
     * 成绩单 PDF / 分页版。
     *
     * 首次调用通常返回 [Result.Generating] —— 官方页面就是这个行为，它会每 2 秒
     * 重试、最多 3 次。本方法只做单次请求，重试节奏交给调用方
     * （见 `TranscriptPoller.RETRY_DELAY_MS` / `MAX_ATTEMPTS`）。
     *
     * @param img 官方在 Android ≤ 11 上会带 `img=1`；高版本不带。默认不带。
     */
    fun transcriptDocument(cercificateId: String, img: Boolean = false): Result {
        val id = cercificateId.trim()
        if (id.isEmpty()) return Result.Malformed("成绩单 id 为空")

        val form = linkedMapOf("cercificateid" to id)
        if (img) form["img"] = "1"

        val outcome = client.call(
            ApiRequest(endpoint = EndpointRegistry.apph5ScoreSecurityCheck, form = form)
        )
        return when (val r = mapCommon(outcome)) {
            is Mapped.Bad -> r.result
            is Mapped.Ok -> {
                val data = r.data
                val pdf = data.text("url")
                val pages = intArray(data.optJSONArray("page"))
                val title = data.text("webTitle")

                if (pdf == null && pages.isEmpty()) {
                    Result.Generating
                } else {
                    Result.Document(
                        TranscriptDocument(
                            pdfUrl = pdf,
                            imageUrls = pages.map { pageImageUrl(id, it) },
                            pages = pages,
                            webTitle = title,
                            changed = data.text("flag") == "1"
                        )
                    )
                }
            }
        }
    }

    // ── 内部 ──

    private fun certificate(ep: Endpoint, certificateNo: String): Result {
        if (certificateNo.isEmpty()) return Result.Malformed("证书编号为空")

        val outcome = client.call(
            ApiRequest(endpoint = ep, form = linkedMapOf("certificateNo" to certificateNo))
        )
        return when (val r = mapCommon(outcome)) {
            is Mapped.Bad -> r.result
            is Mapped.Ok -> {
                val data = r.data
                val number = data.text("certificateNumber")
                if (number == null) {
                    // 官方页面判"证书不存在"的条件就是 certificateNumber 为空
                    Result.NotFound
                } else {
                    Result.Certificate(
                        CertificateInfo(
                            certificateNumber = number,
                            studentName = data.text("studentName"),
                            schoolName = data.text("schoolName"),
                            activityName = data.text("activityName"),
                            awards = data.text("awards"),
                            awardDate = data.text("awardDate"),
                            type = data.text("type"),
                            createDate = data.text("createDate"),
                            webTitle = data.text("webTitle"),
                            url = data.text("url"),
                            changed = data.text("flag") == "1"
                        )
                    )
                }
            }
        }
    }

    /**
     * 把 `ApiOutcome` 收敛成"要么拿到 data 对象、要么一个失败 Result"。
     *
     * 抽出来是因为四个接口共用同一套错误码语义：`-2000` 在这里是**限流**不是风控，
     * 而 `9000000` / `100000` / `11111` 都是业务码。
     */
    private sealed interface Mapped {
        data class Ok(val data: JSONObject) : Mapped
        data class Bad(val result: Result) : Mapped
    }

    private fun mapCommon(outcome: ApiOutcome<ApiEnvelope>): Mapped = when (outcome) {
        is ApiOutcome.Transport -> Mapped.Bad(Result.Network(outcome.cause))
        is ApiOutcome.SessionExpired ->
            // 这几个接口匿名可达，正常不该走到这里；真走到了说明服务端改了口径
            Mapped.Bad(Result.Biz(outcome.code, "服务端要求会话，与实测不符"))
        is ApiOutcome.RiskControlled -> Mapped.Bad(Result.RateLimited(outcome.message))
        is ApiOutcome.Malformed -> Mapped.Bad(Result.Malformed(outcome.reason))
        is ApiOutcome.Biz -> Mapped.Bad(Result.Biz(outcome.code, outcome.message))
        is ApiOutcome.Ok -> {
            val data = outcome.value.resultObject ?: jsonData(outcome.value.rawBody)
            if (data == null) {
                Mapped.Bad(Result.Malformed("响应里既没有 result 也没有 data"))
            } else {
                Mapped.Ok(data)
            }
        }
    }

    private fun jsonData(body: String): JSONObject? = runCatching {
        JSONObject(body).optJSONObject("data")
    }.getOrNull()

    /**
     * 安全取字符串（实现见 [JsonSafe.text]）。
     *
     * 这里必须显式比较 [JSONObject.NULL]，不能用 `optString(key, fallback)`：
     * Android 的 `org.json` 在遇到 JSON `null` 时返回字符串 `"null"`，
     * 而 json.org 返回 fallback —— 同一份代码两套行为。
     *
     * 在本仓库里这会直接出事故：两个核验接口对"查无此证"返回的是
     * `certificateNumber: null` 的骨架，用 `optString` 判断会在真机上拿到
     * 非空的 `"null"`，于是"查无此证"被显示成"查到了编号为 null 的证书"。
     */
    private fun JSONObject.text(key: String): String? = JsonSafe.text(this, key)

    private fun intArray(array: JSONArray?): List<Int> {
        if (array == null) return emptyList()
        val out = ArrayList<Int>(array.length())
        for (i in 0 until array.length()) {
            val v = array.opt(i)
            when (v) {
                is Int -> out += v
                is Number -> out += v.toInt()
                is String -> v.toIntOrNull()?.let { out += it }
            }
        }
        return out
    }

    companion object {
        /**
         * 分页图地址。`page` 是**从 0 开始**的索引，而服务端 `page` 数组里存的是
         * 从 1 开始的页码 —— 官方模板 `page-1` 就是这个差。
         */
        fun pageImageUrl(cercificateId: String, pageFromServer: Int): String {
            val zeroBased = (pageFromServer - 1).coerceAtLeast(0)
            return "${EndpointRegistry.apph5CertPdfImg.url}" +
                "?cercificateid=${encode(cercificateId)}&page=$zeroBased"
        }

        /**
         * 官方成绩单页的重试节奏：每 2 秒一次、最多 3 次。
         * 抄它是因为这是服务端生成完成的时间常数，不是随便定的。
         */
        const val RETRY_DELAY_MS = 2_000L
        const val MAX_ATTEMPTS = 3

        /** 供 UI 判断这个仓库能否工作（全部为匿名接口，恒为 true，留着做回归哨兵）。 */
        fun available(): Boolean = listOf(
            EndpointRegistry.apph5CertPublicCheck,
            EndpointRegistry.apph5CertScorePractice,
            EndpointRegistry.apph5CertSecurityH5,
            EndpointRegistry.apph5ScoreSecurityCheck,
            EndpointRegistry.apph5CertPdfImg
        ).all { it.status == ContractStatus.OBSERVED }

        private fun encode(value: String): String =
            java.net.URLEncoder.encode(value, "UTF-8")
    }
}
