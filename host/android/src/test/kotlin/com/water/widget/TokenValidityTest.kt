package com.water.widget

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TokenValidityTest {
    @Test
    fun onlyLoginRejectionIsSeparatedFromOtherFailures() {
        assertEquals(TokenValidity.VALID, TokenValidity.from(JSONObject("""{"code":0}""")))
        assertEquals(TokenValidity.EXPIRED, TokenValidity.from(JSONObject("""{"code":-99}""")))
        assertEquals(TokenValidity.RATE_LIMITED, TokenValidity.from(JSONObject("""{"code":-98}""")))
        // 无法解析或网络失败时是「未确认」，绝不能说成检测失败
        assertEquals(TokenValidity.UNVERIFIED, TokenValidity.from(null))
        assertEquals(TokenValidity.UNVERIFIED, TokenValidity.from(JSONObject()))
    }

    @Test
    fun unrelatedBusinessCodesAreNotTreatedAsLoginFailure() {
        // 关键修复：以前 -1 / -2 这类与本项无关的业务码会被判成 FAILED，
        // 于是「用水登录明明有效，检查后却显示检测失败，请重试」。
        for (code in listOf(-1, -2, -21, -52, 1, 500)) {
            assertEquals("code=$code 不应被当成失效",
                TokenValidity.UNVERIFIED, TokenValidity.from(JSONObject().put("code", code)))
        }
        // 只有 -99 才是真的失效
        assertEquals(TokenValidity.EXPIRED, TokenValidity.from(JSONObject().put("code", -99)))
    }

    @Test
    fun unverifiedLabelDoesNotClaimFailure() {
        assertEquals("未确认", TokenValidity.UNVERIFIED.label)
        assertFalse(TokenValidity.UNVERIFIED.label.contains("失败"))
    }

    @Test
    fun rejectedLoginDoesNotClaimConfirmedExpiry() {
        val expired = JSONObject("""{"code":-99}""")
        assertEquals("需重新验证", TokenValidity.EXPIRED.label)
        assertEquals("用水登录（App）未通过验证，请先检查登录状态，仍无法使用时再重新登录",
            TokenValidity.expiredMessage(expired, true))
        assertTrue(TokenValidity.expiredMessage(expired, false)!!.contains("积分登录（小程序）"))
        assertNull(TokenValidity.expiredMessage(JSONObject("""{"code":-98}"""), true))
        assertNull(TokenValidity.expiredMessage(null, true))
    }
}
