package com.water.widget.plugin.daomeng.api

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.RSAPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * App 网关的 `d=` 请求信封（DM-010 / DM-012 / DM-015 / DM-016）。
 *
 * ## 为什么这是整条链路的关键
 *
 * 之前打 `/v2/activity/activities` 一律得到兜底 `{"code":"00","actionSheet":"请升级至最新版本使用"}`，
 * 于是判断"路由不存在"。**真实原因是网关只接受 `d=<加密串>` 这种信封**，
 * 明文表单进不到处理逻辑 —— 又一次典型的"假阴性"。
 *
 * 换上正确信封后：
 *
 * ```
 * POST /v2/activity/activities  {page:"1"}
 * → {"code":"100","data":{"haveMore":true,"list":[
 *      {"aid":"17325937","name":"劳育-官微周年新媒体中心第四次排练节目",
 *       "statusText":"规划中","activitytime":"2026.12.02 至 2026.12.02",
 *       "catalog2name":"劳育","maxScore":"2小时"} …]}}
 * ```
 *
 * ## 链路（据开源实现 `mooucui/dream-hook` 复原并实测通过）
 *
 * ```
 * 明文JSON(键排序) → AES-CBC(key=随机16位字母数字, iv=1628092121312213) → base64(每60字符插空格) = seg0
 * session_key     → RSA-1024/PKCS#1 v1.5 公钥加密 → base64                                    = seg1
 * d  = base64(seg0 + "==" + seg1)，每 60 字符插空格
 * signToken = MD5( (SHA512(紧凑JSON)的奇数位) 再取偶数位 ).upper()
 * ```
 *
 * ⚠ 与 2020 年的老实现（`dataKey` + `data`）不同：那套已被服务端退役（实测 `1245`）。
 */
object DmEnvelope {

    /** 服务端公钥模数（1024 位）。 */
    private const val RSA_N_HEX =
        "9eed813259ad13f963176bcab53d04a8d8dd79e85cfa73588dd162cc9b9747d4" +
            "a05d1a8fd11ce7cb38186729bfdd82f6b24141df2b3b021f0d0f9bca4d1120e1" +
            "1554e5fd79dd8373b8025f8bf17a03e463dea876bc4862e8ad19cb38f864ea74" +
            "e4aa53ef15735801dc8fcd3e98e75ef5133d50d8515c5b88d40d3a39b055f6ab"

    private const val IV_RE = "1628092121312213"
    private const val ALNUM =
        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

    /** 紧凑 JSON：键按字典序、值全部当字符串、无空格。 */
    fun compactJson(params: Map<String, String>): String {
        val sorted = params.toSortedMap()
        val body = sorted.entries.joinToString(",") { (key, value) ->
            "\"" + escape(key) + "\":\"" + escape(value) + "\""
        }
        return "{$body}"
    }

    /** `signToken`：SHA-512 → 取奇数位 → 再取偶数位 → MD5 → 大写。 */
    fun signToken(params: Map<String, String>): String {
        val digest = MessageDigest.getInstance("SHA-512")
            .digest(compactJson(params).toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        val odd = buildString { for (i in 1 until hex.length step 2) append(hex[i]) }
        val even = buildString { for (i in 0 until odd.length step 2) append(odd[i]) }
        return MessageDigest.getInstance("MD5").digest(even.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) }
    }

    /** 拼出 `d` 的值（尚未 URL 编码）。 */
    fun makeD(params: Map<String, String>, sessionKey: String): String {
        val key = sessionKey.toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec(IV_RE.toByteArray(Charsets.UTF_8))
        )
        val seg0 = b64WithSpaces(
            cipher.doFinal(compactJson(params).toByteArray(Charsets.UTF_8))
        )
        val seg1 = b64(rsaEncrypt(key))
        return b64WithSpaces((seg0 + "==" + seg1).toByteArray(Charsets.UTF_8))
    }

    /** 随机 16 位会话密钥（字母数字）。 */
    fun randomSessionKey(random: java.util.Random = java.util.Random()): String =
        buildString { repeat(16) { append(ALNUM[random.nextInt(ALNUM.length)]) } }

    internal fun rsaEncrypt(data: ByteArray): ByteArray {
        fun hexToBytes(hex: String): ByteArray {
            val out = ByteArray(hex.length / 2)
            for (i in out.indices) {
                out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            return out
        }
        val modulus = java.math.BigInteger(1, hexToBytes(RSA_N_HEX))
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(
            RSAPublicKeySpec(modulus, java.math.BigInteger.valueOf(65537L))
        )
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        return cipher.doFinal(data)
    }

    // 用 java.util.Base64 而不是 android.util.Base64：
    // 后者在纯 JVM 单测里是桩实现（Stub!），会让测试拿到空字符串。
    // minSdk 33 之上 java.util.Base64 完全可用，行为也一致。
    private fun b64(raw: ByteArray): String =
        java.util.Base64.getEncoder().encodeToString(raw)

    /** base64 之后每 60 字符插一个空格 —— 服务端就是这么要求的。 */
    private fun b64WithSpaces(raw: ByteArray): String {
        val text = b64(raw)
        return buildString {
            var index = 0
            while (index < text.length) {
                if (index > 0) append(' ')
                append(text, index, minOf(text.length, index + 60))
                index += 60
            }
        }
    }

    private fun escape(text: String): String = buildString {
        for (char in text) {
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else ->
                    if (char.code < 0x20) append(String.format("\\u%04x", char.code))
                    else append(char)
            }
        }
    }
}
