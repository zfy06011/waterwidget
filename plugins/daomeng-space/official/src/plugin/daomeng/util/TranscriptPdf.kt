package com.water.widget.plugin.daomeng.util

import java.net.URLEncoder

/**
 * 成绩单 PDF 地址拼装（DM-034）。
 *
 * ## 契约来源
 *
 * apph5 的 `assets_certificateCustom.*.js` 里直接把这个 URL 写进 `<img src>`：
 *
 * ```js
 * o.showImgPdf = `/api/make/certificate/pdfimg?certificateNumber=${e}`
 *              + `&certificateUrl=${encodeURIComponent(t)}`
 *              + `&api_token=${d}&uid=${_}`
 * ```
 *
 * 注意三点：
 * 1. 参数在 **query** 上，不是表单；
 * 2. `certificateUrl` 必须 **URL 编码**（它本身是个完整 URL）；
 * 3. 凭证走 **`api_token` + `uid`** 两个 query 参数 —— 这是除表单/头之外
 *    第三种被服务端接受的凭证位置。
 *
 * ## 为什么只做拼装，不在这里发请求
 *
 * 要拿到 `certificateNumber` / `certificateUrl`，得先调生成接口
 * `/api/make/certificate/score/create`。那是**写操作**，会消耗成绩单生成次数、
 * 产生一条正式记录。所以本类只负责「有号之后怎么取图」，
 * 生成动作留给用户明确同意之后再做。
 */
object TranscriptPdf {

    const val PATH = "/api/make/certificate/pdfimg"

    /**
     * 拼出取某一页的地址。
     *
     * @param certificateNumber 证书编号（来自生成结果或核验接口）
     * @param certificateUrl    证书地址，会被 URL 编码
     * @param apiToken          会话 token（放 query，H5 就是这么做的）
     * @param uid               用户 id
     */
    fun pageUrl(
        certificateNumber: String,
        certificateUrl: String,
        apiToken: String,
        uid: String
    ): String {
        val encodedUrl = URLEncoder.encode(certificateUrl, "UTF-8")
        return buildString {
            append(PATH)
            append("?certificateNumber=").append(certificateNumber)
            append("&certificateUrl=").append(encodedUrl)
            append("&api_token=").append(apiToken)
            append("&uid=").append(uid)
        }
    }

    /**
     * 打码后的展示串，用于日志与界面。
     *
     * token 与 uid 属于凭据，**不原样进日志**；证书号只留首尾。
     */
    fun describe(certificateNumber: String, certificateUrl: String): String {
        val head = certificateNumber.take(4)
        val tail = certificateNumber.takeLast(2)
        val host = runCatching { java.net.URI(certificateUrl).host }.getOrNull() ?: "?"
        return "证书 ${head}…${tail} @ $host"
    }
}
