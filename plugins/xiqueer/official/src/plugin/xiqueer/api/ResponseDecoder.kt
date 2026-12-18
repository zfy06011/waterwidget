package com.water.widget.plugin.xiqueer.api

import com.water.widget.BuildConfig
import java.net.URLDecoder
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 解码 JSON 或通过本地配置解密服务响应。 */
internal object ResponseDecoder {
    internal val configured: Boolean
        get() = KEY.size == 16 && IV.size == 16

    private val KEY = BuildConfig.XQ_RESPONSE_KEY.toByteArray(Charsets.UTF_8)
    private val IV = BuildConfig.XQ_RESPONSE_IV.toByteArray(Charsets.UTF_8)

    fun decode(body: String): String {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return ""
        // 已经是 JSON 就原样返回
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) return trimmed

        val text = percentDecode(trimmed)
        if (text.startsWith("{") || text.startsWith("[")) return text

        val b64 = text.replace('-', '+').replace('_', '/')
        val padded = when (b64.length % 4) {
            2 -> "$b64=="
            3 -> "$b64="
            else -> b64
        }

        val ct = runCatching { Base64.getMimeDecoder().decode(padded) }.getOrNull()
            ?: return text
        if (ct.isEmpty() || ct.size % 16 != 0) return text

        val pt = runCatching {
            val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(KEY, "AES"), IvParameterSpec(IV))
            c.doFinal(ct)
        }.getOrNull() ?: return text

        // 解码 + 清理尾部控制字符
        val s = String(pt, Charsets.UTF_8)
        return buildString(s.length) {
            for (ch in s) {
                if (ch >= ' ' || ch == '\r' || ch == '\n' || ch == '\t') append(ch)
            }
        }
    }

    /** 百分号解码，但不把 + 当空格（与 App 的 decodeURIComponent 对齐） */
    private fun percentDecode(s: String): String {
        if ('%' !in s) return s
        return runCatching {
            URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(s)
    }
}
