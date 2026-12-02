package com.water.widget.wplug

import okhttp3.Dns
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

internal object WplugNetwork {
    private const val RESPONSE_LIMIT = 32 * 1024L
    private val client = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(8, TimeUnit.SECONDS)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                Dns.SYSTEM.lookup(hostname).filter(::publicAddress)
                    .ifEmpty { throw UnknownHostException("此域名未解析到公共网络") }
        }).build()

    internal fun publicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress
        ) return false
        val bytes = address.address
        val first = bytes[0].toInt() and 255
        val second = bytes[1].toInt() and 255
        if (bytes.size == 16) return first and 0xe0 == 0x20
        return first in 1..223 && first != 127 &&
            !(first == 100 && second in 64..127) && !(first == 169 && second == 254) &&
            !(first == 198 && second in 18..19) && !(first == 192 && second == 0)
    }

    fun destination(raw: String, domains: Set<String>): HttpUrl =
        requireNotNull(raw.takeIf { it.length <= 2048 }?.toHttpUrlOrNull()) { "无效的插件网络地址" }
            .also { url ->
                require(url.isHttps && url.port == 443 && url.host in domains &&
                    url.username.isEmpty() && url.password.isEmpty() && url.fragment == null) {
                    "插件只能访问已授权的 HTTPS 域名"
                }
            }

    data class Result(val status: Int, val body: Any)

    fun request(
        url: HttpUrl,
        form: Map<String, String>? = null,
        headers: Map<String, String> = emptyMap(),
        jsonp: String? = null
    ): Result {
        val request = Request.Builder().url(url).header("Accept", "application/json")
        headers.forEach { (name, value) -> request.header(name, value) }
        if (form != null) {
            val body = FormBody.Builder()
            form.forEach { (name, value) -> body.add(name, value) }
            request.post(body.build())
        }
        return client.newCall(request.build()).execute().use { response ->
            val source = response.body?.source()
            require(source == null || !source.request(RESPONSE_LIMIT + 1)) { "服务响应太大" }
            val wire = source?.readUtf8()?.trim().orEmpty()
            val raw = if (jsonp != null && wire.startsWith("$jsonp("))
                wire.removePrefix("$jsonp(").removeSuffix(";").removeSuffix(")").trim()
            else wire
            val data = runCatching {
                when {
                    raw.startsWith("{") -> JSONObject(raw)
                    raw.startsWith("[") -> JSONArray(raw)
                    else -> JSONObject()
                }
            }.getOrElse { JSONObject() }
            Result(response.code, data)
        }
    }
}
