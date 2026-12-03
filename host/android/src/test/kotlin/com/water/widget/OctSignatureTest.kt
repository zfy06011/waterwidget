package com.water.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 官方 3.1.10 协议签名向量。
 *
 * 向量来源：上游独立实现 Smartlife798 的 LoginSignTest / DeviceCommandSignTest，
 * 由真实 blake3 库生成。本仓库通过 KeyedBlake3 自实现 BLAKE3（Android 没有内置），
 * 因此这组向量同时锁住三件事：BLAKE3 实现正确、key 拼装顺序正确、载荷拼接正确。
 */
class OctSignatureTest {

    @Test
    fun keyedBlake3MatchesOfficialTestVector() {
        // BLAKE3 官方 keyed-hash 空输入向量（32 字节 key）
        val key = "whats the Elvish word for friend".toByteArray()
        val digest = KeyedBlake3.keyedHash(key, ByteArray(0))
        assertEquals("92b2b75604ed3c761f9d6f62392c8a9227ad0ea3f09573e783f1498a4ed60d26", hex(digest))
    }

    @Test
    fun loginSignatureReproducesOriginalAcrossBucketBoundary() {
        assertEquals(
            "ffd2ec0bdb0b09d19c65989bf9ab6608",
            Signer.signLogin31("10000000000", "123456", 1_794_395_790_000L)
        )
        assertEquals(
            "a9a58907570ff8101e74c9ba38a511f1",
            Signer.signLogin31("10012345678", "001234", 1_794_395_819_999L)
        )
        assertEquals(
            "daa007d403aee4542961d9c93b03be3a",
            Signer.signLogin31("10012345678", "001234", 1_794_395_820_000L)
        )
    }

    @Test
    fun loginSignatureKeepsLeadingZerosInSmsCode() {
        // 前导零必须原样进载荷，不能被解析成整数
        val withZero = Signer.signLogin31("10012345678", "001234", 1_794_395_790_000L)
        val withoutZero = Signer.signLogin31("10012345678", "1234", 1_794_395_790_000L)
        assertNotNull(withZero)
        assertNotNull(withoutZero)
        assert(withZero != withoutZero)
    }

    @Test
    fun endpointFragmentKeepsTrailingEightAlphanumerics() {
        assertEquals("acclogin", OctSignature.endpointFragment("/api/v1/acc/login"))
        assertEquals("devstart", OctSignature.endpointFragment("/api/v1/dev/start"))
        // 去掉 / 与 . 后是 apiv1devend，取末 8 位得到 v1devend
        assertEquals("v1devend", OctSignature.endpointFragment("/api/v1/dev/end"))
    }

    @Test
    fun deviceStartDigestEncodesArgsAndSortsKeys() {
        val query = linkedMapOf(
            "did" to "fixture-1",
            "upgrade" to "true",
            "ptype" to "91",
            "args" to "模式 A+B & = >",
            "rcp" to "false",
            "cnt" to "1"
        )
        assertEquals(
            "07f5cc946073de9db69f558388cd93a6",
            Signer.signDeviceCommand(query, "abcdefghijklmnop", "owner-0123456789",
                "/api/v1/dev/start", 1_792_944_010_000L)
        )
    }

    @Test
    fun deviceEndDigestChangesAtNextServerTimeWindow() {
        val query = linkedMapOf("did" to "fixture-1", "rcp" to "false")
        assertEquals(
            "5652e6e06130bded2b187ea47f16bae7",
            Signer.signDeviceCommand(query, "abcdefghijklmnop", "owner-0123456789",
                "/api/v1/dev/end", 1_792_944_029_999L)
        )
        assertEquals(
            "8a75b673e4b108b12390d71256cf911a",
            Signer.signDeviceCommand(query, "abcdefghijklmnop", "owner-0123456789",
                "/api/v1/dev/end", 1_792_944_030_000L)
        )
    }

    @Test
    fun missingServerTimeOrSessionIdentityCannotProduceDigest() {
        val query = linkedMapOf("did" to "fixture-1", "rcp" to "false")
        assertNull(Signer.signDeviceCommand(query, "abcdefghijklmnop", "owner-0123456789",
            "/api/v1/dev/end", 0L))
        assertNull(Signer.signDeviceCommand(query, "short", "owner-0123456789",
            "/api/v1/dev/end", 1_792_944_010_000L))
        assertNull(Signer.signDeviceCommand(query, "abcdefghijklmnop", "short",
            "/api/v1/dev/end", 1_792_944_010_000L))
    }

    @Test
    fun blankArgsAreExcludedFromDigest() {
        val withBlank = linkedMapOf(
            "did" to "fixture-1", "upgrade" to "true", "ptype" to "91",
            "args" to "", "rcp" to "false", "cnt" to "1"
        )
        val withoutArgs = linkedMapOf(
            "did" to "fixture-1", "upgrade" to "true", "ptype" to "91",
            "rcp" to "false", "cnt" to "1"
        )
        assertEquals(
            Signer.signDeviceCommand(withoutArgs, "abcdefghijklmnop", "owner-0123456789",
                "/api/v1/dev/start", 1_792_944_010_000L),
            Signer.signDeviceCommand(withBlank, "abcdefghijklmnop", "owner-0123456789",
                "/api/v1/dev/start", 1_792_944_010_000L)
        )
    }

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
