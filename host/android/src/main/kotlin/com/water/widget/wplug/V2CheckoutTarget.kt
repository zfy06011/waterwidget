package com.water.widget.wplug

import java.net.URI
import java.net.URLDecoder

internal object V2CheckoutTarget {
    fun https(value: String, hosts: Set<String>): String? = runCatching {
        if (value.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
        WplugNetwork.destination(value, hosts).toString()
    }.getOrNull()

    /** Extract only the provider's order parameter. Launch constructs a fresh fixed intent. */
    fun alipayOrder(value: String): String? {
        if (value.length !in 1..8192 || value.any { it.isISOControl() }) return null
        val raw = value.trim()
        val order = if (raw.startsWith("alipays:", true) || raw.startsWith("alipay:", true)) {
            val uri = runCatching { URI(raw) }.getOrNull() ?: return null
            if (uri.rawAuthority != "platformapi" || uri.path != "/startapp" || uri.rawFragment != null) return null
            val parts = uri.rawQuery.orEmpty().split('&')
            if (parts.count { it == "appId=60000157" } != 1) return null
            val candidate = parts.singleOrNull { it.startsWith("sign_params=") } ?: return null
            runCatching {
                URLDecoder.decode(candidate.substringAfter('=').replace("+", "%2B"), Charsets.UTF_8.name())
            }.getOrNull() ?: return null
        } else raw
        val fields = order.split('&').map { it.substringBefore('=') }
        return order.takeIf {
            it.length in 1..8192 && it.none { c -> c.isISOControl() } &&
                fields.count { name -> name == "sign" } == 1 && fields.count { name -> name == "app_id" } == 1 &&
                fields.count { name -> name == "biz_content" } == 1 &&
                it.split('&').count { item -> item == "method=alipay.trade.app.pay" } == 1
        }
    }
}
