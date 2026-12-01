package com.water.widget.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginUiStateFactoryTest {
    @Test
    fun `积分登录同样是短信表单`() {
        // 两条通道都用短信登录，只是通道头与签名不同，因此表单能力一致
        val state = LoginUiStateFactory.from(LoginPlatform.SCORE, true, true, "13800000000", "1234", "5678")

        assertEquals("积分登录", state.platformTitle)
        assertEquals("完成积分登录", state.actionLabel)
        assertTrue(state.canLoadCaptcha)
        assertTrue(state.canSendSms)
        assertTrue(state.canLogin)
    }

    @Test
    fun `两条通道的文案各自说明用途`() {
        val app = LoginUiStateFactory.from(LoginPlatform.APP, true, true, "13800000000", "1234", "1234")
        val mini = LoginUiStateFactory.from(LoginPlatform.SCORE, true, true, "13800000000", "1234", "1234")

        assertEquals("用水登录", app.platformTitle)
        assertEquals("接水、钱包与 App 侧积分任务", app.platformDescription)
        assertEquals("完成用水登录", app.actionLabel)

        assertTrue(mini.platformDescription.contains("小程序侧积分任务"))
        assertTrue(mini.platformDescription.contains("互补"))
        assertTrue(app.platformDescription != mini.platformDescription)
    }

    @Test
    fun `手机号无效时不能刷新图形验证码`() {
        for (platform in LoginPlatform.entries) {
            val state = LoginUiStateFactory.from(
                platform = platform,
                captchaLoaded = false,
                smsSent = false,
                phone = "123",
                graphCode = "",
                smsCode = ""
            )
            assertFalse("$platform 应禁用刷新", state.canLoadCaptcha)
            assertFalse("$platform 应禁用发短信", state.canSendSms)
            assertFalse("$platform 应禁用登录", state.canLogin)
        }
    }

    @Test
    fun `验证码为空时不能发送短信或登录`() {
        for (platform in LoginPlatform.entries) {
            val noGraph = LoginUiStateFactory.from(platform, true, false, "13800000000", "", "")
            val noSms = LoginUiStateFactory.from(platform, true, true, "13800000000", "1234", "")
            val ready = LoginUiStateFactory.from(platform, true, true, "13800000000", "1234", "5678")

            assertFalse("$platform", noGraph.canSendSms)
            assertFalse("$platform", noSms.canLogin)
            assertTrue("$platform", ready.canLogin)
        }
    }

    @Test
    fun `样例域名和格式错误的地址不能发起登录`() {
        listOf("", "https://example.com/api/v1", "https://api.example.net/",
            "https://service.invalid/", "http://water.example.edu/api", "https://[",
            "https://user@water.example.edu/api", "https://water.example.edu/api?token=value"
        ).forEach { assertFalse(LoginUiStateFactory.gatewayConfigured(it)) }
        assertTrue(LoginUiStateFactory.gatewayConfigured("https://water.example.edu/api/v1"))
    }

    @Test
    fun `手机号失效时缓存验证码不会使操作重新可用`() {
        val state = LoginUiStateFactory.from(LoginPlatform.APP, true, true, "123", "1111", "2222")
        assertFalse(state.canSendSms)
        assertFalse(state.canLogin)
    }

    @Test
    fun `缺少服务配置时两条通道都停用`() {
        for (platform in LoginPlatform.entries) {
            val state = LoginUiStateFactory.from(
                platform, true, true, "13800000000", "1234", "5678", gatewayConfigured = false
            )
            assertTrue(state.nextHint.contains("缺少服务端配置"))
            assertFalse(state.canLoadCaptcha)
            assertFalse(state.canSendSms)
            assertFalse(state.canLogin)
        }
    }
}
