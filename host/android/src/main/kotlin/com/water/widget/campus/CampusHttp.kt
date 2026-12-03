package com.water.widget.campus

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * HTTP 传输接缝。官方链路与测试都通过它发请求。
 *
 * 独立成文件的原因：原先把这些类型和「校方中继网关」放在一起，
 * 中继链路下线后需要保留这部分给 [OfficialCampusClient] 用。
 */

/** 一次 HTTP 请求的完整描述。调用方只做「组请求 / 解响应 / 映射失败原因」。 */
data class CampusHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val connectTimeoutMillis: Int = 10_000,
    val readTimeoutMillis: Int = 10_000,
    val followRedirects: Boolean = true
)

data class CampusHttpResponse(val status: Int, val body: String)

/**
 * HTTP 传输接缝。生产固定用 [HttpUrlTransport]。
 *
 * 单元测试可以注入假实现：JVM 的 `URL.setURLStreamHandlerFactory` 是进程级全局状态，
 * 别的测试一旦安装就再也撤不回来，会连带劫持这里的请求。
 */
interface CampusHttpTransport {
    /** 失败时抛 [SocketTimeoutException]（超时）或其它 [IOException]（网络错误）。 */
    fun execute(request: CampusHttpRequest): CampusHttpResponse
}

class HttpUrlTransport : CampusHttpTransport {
    override fun execute(request: CampusHttpRequest): CampusHttpResponse {
        var connection: HttpURLConnection? = null
        try {
            connection = URL(request.url).openConnection() as HttpURLConnection
            connection.requestMethod = request.method
            connection.instanceFollowRedirects = request.followRedirects
            connection.connectTimeout = request.connectTimeoutMillis
            connection.readTimeout = request.readTimeoutMillis
            request.headers.forEach { (name, value) ->
                connection.setRequestProperty(name, value)
            }
            val payload = request.body
            if (payload != null) {
                connection.doOutput = true
                (connection.outputStream as OutputStream).use { it.write(payload) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.let { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()
            return CampusHttpResponse(status, text)
        } finally {
            connection?.disconnect()
        }
    }
}
