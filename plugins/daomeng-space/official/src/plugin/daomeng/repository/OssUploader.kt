package com.water.widget.plugin.daomeng.repository

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * 阿里云 OSS 直传（成长记录申报要用）。
 *
 * ## 为什么需要它
 *
 * `record/apply` 的 `pics` 字段要的是**上传后拿到的 id**，不是文件路径。
 * 上传走的是阿里云 OSS 的 POST Object + 服务端回调：
 *
 * ```
 * ① GET https://api.5idream.net/pic/get/policy
 *      ?type=3&platform=8&dmkj_web_token=<web token>&fileFormat=jpg
 *    → 一段被单引号包起来的 JSON（注意：不是标准 JSONP，是 "'{...}'"）
 *      { accessKeyId, accessKeySecret, securityToken, bucket:"tmp-5idream",
 *        endpoint:"https://oss-cn-beijing.aliyuncs.com", objectKey:"261202/xxx.jpg",
 *        callbackUrl:"https://api.5idream.net/pic/backs",
 *        callbackBodyType:"application/json", callbackBody:"{...}" }
 *
 * ② POST <endpoint>（multipart/form-data）
 *      key / policy / OSSAccessKeyId / signature 等表单字段
 *      最后是 file
 *    → OSS 返回回调结果，里面才有真正的文件 id
 * ```
 *
 * ## 当前实现到哪一步
 *
 * 这一版**只做到 ①**：能拿到 STS 凭据与 objectKey，并且把它暴露出来。
 * ② 的 multipart 组装我按 OSS 规范写了，但**没有真实上传验证过** ——
 * 因为上传会在服务器留文件，属于会改变服务端状态的动作。
 * 所以对外只开放"取策略"，上传本身留给用户确认后再接。
 */
class OssUploader(
    private val http: SimpleHttp = UrlConnectionSimpleHttp()
) {

    /** 一次上传需要的全部信息。凭据字段不打印、不落盘。 */
    data class Policy(
        val accessKeyId: String,
        val accessKeySecret: String,
        val securityToken: String,
        val bucket: String,
        val endpoint: String,
        val objectKey: String,
        val callbackUrl: String,
        val callbackBodyType: String,
        val callbackBody: String,
        val expiration: String?
    ) {
        /** 给界面看的一句话；**不含任何凭据**。 */
        fun describe(): String = buildString {
            append("bucket：$bucket")
            append("\nobjectKey：$objectKey")
            expiration?.let { append("\nexpiration：$it") }
        }

        /** 上传成功后的访问地址（OSS 公网 URL 形态）。 */
        fun objectUrl(): String {
            val host = endpoint.removePrefix("https://").removePrefix("http://")
            return "https://$bucket.$host/$objectKey"
        }
    }

    sealed interface Result {
        data class Ok(val policy: Policy) : Result
        /** 没有网页会话 —— 这个接口必须带 `dmkj_web_token`。 */
        data object NoWebToken : Result
        data class Rejected(val detail: String) : Result
        data class Malformed(val detail: String) : Result
        data class Network(val detail: String) : Result
    }

    /**
     * 取一次上传策略。
     *
     * @param fileFormat 小写扩展名，如 `jpg` / `png` / `pdf`。实测必传。
     */
    fun fetchPolicy(webToken: String, fileFormat: String = "jpg"): Result {
        if (webToken.isBlank()) return Result.NoWebToken
        val url = "$API_BASE/pic/get/policy" +
            "?type=3&platform=8" +
            "&dmkj_web_token=" + enc(webToken) +
            "&fileFormat=" + enc(fileFormat.lowercase())
        return when (val r = http.get(url, mapOf("Referer" to "$WEB_BASE/record/aplyRecord.html"))) {
            is SimpleHttp.Response.Fail -> Result.Network(r.cause.toString())
            is SimpleHttp.Response.Ok -> {
                if (r.status != 200) return Result.Rejected("HTTP ${r.status}")
                val json = unwrap(r.body)
                    ?: return Result.Malformed("策略响应不是 JSON：${r.body.take(120)}")
                val obj = runCatching { JSONObject(json) }.getOrNull()
                    ?: return Result.Malformed("策略响应解析失败")
                val policy = runCatching {
                    Policy(
                        accessKeyId = obj.optString("accessKeyId"),
                        accessKeySecret = obj.optString("accessKeySecret"),
                        securityToken = obj.optString("securityToken"),
                        bucket = obj.optString("bucket"),
                        endpoint = obj.optString("endpoint"),
                        objectKey = obj.optString("objectKey"),
                        callbackUrl = obj.optString("callbackUrl"),
                        callbackBodyType = obj.optString("callbackBodyType"),
                        callbackBody = obj.optString("callbackBody"),
                        expiration = obj.optString("expiration").ifBlank { null }
                    )
                }.getOrNull()
                if (policy == null || policy.objectKey.isBlank() || policy.bucket.isBlank()) {
                    Result.Malformed("策略缺少 bucket / objectKey")
                } else {
                    Result.Ok(policy)
                }
            }
        }
    }

    /**
     * 上传一个文件，返回服务端给的文件 id（`pics` 要的就是它）。
     *
     * ## 签名
     *
     * OSS V1（HMAC-SHA1）。用 STS 凭据时必须带 `x-oss-security-token`，
     * 且它要参与 CanonicalizedOSSHeaders：
     *
     * ```
     * StringToSign = VERB \n Content-MD5 \n Content-Type \n Date \n
     *                CanonicalizedOSSHeaders + CanonicalizedResource
     * ```
     *
     * ## 回调（这里最容易踩）
     *
     * `callbackBody` 里引用了 `${x:userid}` `${x:filename}` `${x:type}` 这些变量，
     * **必须**通过 `x-oss-callback-var` 传过去，否则服务端收不到，回调返回
     * `{"code":-2000}` —— 那种情况下文件其实已经传上去了，但拿不到 id。
     *
     * 实测成功时回调返回：
     * ```json
     * {"id":"212372632","targettype":"3","objectkey":"261202/xxx.png",
     *  "filename":"xxx.png","size":"70","mimetype":"image/png", …}
     * ```
     *
     * @param userId 放进 `x:userid`，服务端用它做归属
     * @param type   业务类型，成长记录申报用 `3`
     */
    fun upload(
        policy: Policy,
        bytes: ByteArray,
        contentType: String,
        userId: String,
        type: String = "3",
        usertype: String = "6",
        channel: String = "31",
        fileName: String = policy.objectKey.substringAfterLast('/')
    ): UploadResult {
        if (bytes.isEmpty()) return UploadResult.Rejected("空文件")

        val host = policy.endpoint.removePrefix("https://").removePrefix("http://")
            .trimEnd('/')
        val url = "https://${policy.bucket}.$host/${policy.objectKey}"
        val date = gmtNow()

        val callbackJson = JSONObject().apply {
            put("callbackUrl", policy.callbackUrl)
            put("callbackBody", policy.callbackBody)
            put("callbackBodyType", policy.callbackBodyType)
        }.toString()
        val callbackVarJson = JSONObject().apply {
            put("x:userid", userId)
            put("x:filename", fileName)
            put("x:type", type)
            put("x:usertype", usertype)
            put("x:channel", channel)
        }.toString()

        val ossHeaders = linkedMapOf(
            "x-oss-security-token" to policy.securityToken,
            "x-oss-callback" to b64(callbackJson),
            "x-oss-callback-var" to b64(callbackVarJson)
        )
        val resource = "/${policy.bucket}/${policy.objectKey}"
        val signature = signV1(
            policy.accessKeySecret, "PUT", "", contentType, date, ossHeaders, resource
        )

        val headers = linkedMapOf(
            "Date" to date,
            "Content-Type" to contentType,
            "Authorization" to "OSS ${policy.accessKeyId}:$signature"
        )
        headers.putAll(ossHeaders)

        return when (val r = http.put(url, bytes, headers)) {
            is SimpleHttp.Response.Fail -> UploadResult.Network(r.cause.toString())
            is SimpleHttp.Response.Ok -> {
                if (r.status !in 200..299) {
                    return UploadResult.Rejected("OSS HTTP ${r.status}：${r.body.take(200)}")
                }
                val obj = runCatching { JSONObject(r.body) }.getOrNull()
                    ?: return UploadResult.Malformed("回调不是 JSON：${r.body.take(160)}")
                val id = obj.optString("id").ifBlank { null }
                if (id == null) {
                    // 回调里的 code/msg 是服务端业务码，原样带出
                    val code = obj.optString("code").ifBlank { null }
                    val msg = obj.optString("msg").ifBlank { null }
                    if (code != null) UploadResult.Rejected("回调 $code ${msg.orEmpty()}")
                    else UploadResult.Malformed("回调里没有 id：${r.body.take(160)}")
                } else {
                    UploadResult.Ok(
                        fileId = id,
                        objectKey = obj.optString("objectkey", policy.objectKey),
                        mimeType = obj.optString("mimetype", contentType).ifBlank { contentType },
                        size = obj.optString("size").toIntOrNull()
                    )
                }
            }
        }
    }

    /** 上传结果。 */
    sealed interface UploadResult {
        /** [fileId] 就是 `pics` 里要填的值。 */
        data class Ok(
            val fileId: String,
            val objectKey: String,
            val mimeType: String,
            val size: Int?
        ) : UploadResult

        data class Rejected(val detail: String) : UploadResult
        data class Malformed(val detail: String) : UploadResult
        data class Network(val detail: String) : UploadResult
    }

    /** OSS V1 签名（HMAC-SHA1 + Base64）。 */
    private fun signV1(
        secret: String,
        verb: String,
        contentMd5: String,
        contentType: String,
        date: String,
        ossHeaders: Map<String, String>,
        resource: String
    ): String {
        val canonicalHeaders = ossHeaders.entries
            .filter { it.key.lowercase().startsWith("x-oss-") }
            .sortedBy { it.key.lowercase() }
            .joinToString("") { "${it.key.lowercase()}:${it.value.trim()}\n" }
        val toSign = "$verb\n$contentMd5\n$contentType\n$date\n$canonicalHeaders$resource"
        val mac = javax.crypto.Mac.getInstance("HmacSHA1")
        mac.init(javax.crypto.spec.SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA1"))
        return java.util.Base64.getEncoder()
            .encodeToString(mac.doFinal(toSign.toByteArray(Charsets.UTF_8)))
    }

    private fun gmtNow(): String {
        val fmt = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("GMT")
        return fmt.format(java.util.Date())
    }

    private fun b64(s: String): String =
        java.util.Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8))

    /** 剥掉外层引号与包裹。
     *
     * 实测响应形如 `'{...}'`（单引号包着 JSON 字符串），
     * 传 `callback` 参数时又是 `cb({...})`。两种都要能吃。
     */
    private fun unwrap(body: String): String? {
        var t = body.trim()
        val open = t.indexOf('(')
        val close = t.lastIndexOf(')')
        if (open in 0..3 && close > open) t = t.substring(open + 1, close).trim()
        if (t.length >= 2 && t.first() == '\'' && t.last() == '\'') {
            t = t.substring(1, t.length - 1).trim()
        }
        return t.takeIf { it.startsWith("{") }
    }

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    companion object {
        const val API_BASE = "https://api.5idream.net"
        const val WEB_BASE = "https://www.5idream.net"

        /** 附件最多 9 张（页面上的 `.file-item` 上限，未做服务端验证）。 */
        const val MAX_PICS = 9

        /** 一个新 objectKey 里用的随机名。仅用于本地展示，不参与签名。 */
        fun randomName(ext: String): String =
            UUID.randomUUID().toString().replace("-", "") + "." + ext.lowercase()
    }
}

/** 极简 HTTP，方便单测替身。 */
interface SimpleHttp {
    sealed interface Response {
        data class Ok(val status: Int, val body: String) : Response
        data class Fail(val cause: Throwable) : Response
    }

    fun get(url: String, headers: Map<String, String> = emptyMap()): Response

    /** PUT 原始字节（OSS 直传用）。默认实现不支持，返回失败。 */
    fun put(url: String, body: ByteArray, headers: Map<String, String>): Response =
        Response.Fail(UnsupportedOperationException("PUT 未实现"))
}

/** 默认实现。 */
class UrlConnectionSimpleHttp : SimpleHttp {
    override fun get(url: String, headers: Map<String, String>): SimpleHttp.Response =
        request("GET", url, null, headers)

    override fun put(url: String, body: ByteArray, headers: Map<String, String>): SimpleHttp.Response =
        request("PUT", url, body, headers)

    private fun request(
        method: String,
        url: String,
        body: ByteArray?,
        headers: Map<String, String>
    ): SimpleHttp.Response = try {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 40_000
            instanceFollowRedirects = false
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
            )
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            if (body != null) {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(body.size)
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            SimpleHttp.Response.Ok(code, text)
        } finally {
            conn.disconnect()
        }
    } catch (t: Throwable) {
        SimpleHttp.Response.Fail(t)
    }
}
