package com.water.widget.ui

/**
 * 登录通道。
 *
 * 两条都用短信登录，区别只在通道头与签名，拿到的任务列表互补：
 *   APP   → ApplicationType 1,1 + 3.1.10，App 侧任务（玩赚 / 看资讯 / 视频 / 广告）
 *   SCORE → ApplicationType 1,5 + 2.0.83，小程序侧任务（外卖红包 / 视频 / 猜一猜）
 *
 * 这里是纯短信登录，与「支付宝授权登录」（需要官方 appId 签发的 openCode）无关，
 * 界面上也不再出现任何支付宝引导。
 */
enum class LoginPlatform(val title: String, val description: String, val actionLabel: String) {
    APP("用水登录", "接水、钱包与 App 侧积分任务", "完成用水登录"),
    SCORE("积分登录", "短信登录，领取小程序侧积分任务（与 App 侧互补）", "完成积分登录")
}

data class LoginUiState(
    val platform: LoginPlatform,
    val platformTitle: String,
    val platformDescription: String,
    val actionLabel: String,
    val nextHint: String,
    val canLoadCaptcha: Boolean,
    val canSendSms: Boolean,
    val canLogin: Boolean
)

object LoginUiStateFactory {
    fun from(
        platform: LoginPlatform,
        captchaLoaded: Boolean,
        smsSent: Boolean,
        phone: String,
        graphCode: String,
        smsCode: String,
        gatewayConfigured: Boolean = true
    ): LoginUiState {
        // 两条通道都能走短信登录，所以表单能力不再按平台收窄
        val smsAvailable = gatewayConfigured
        val nextHint = when {
            !gatewayConfigured -> "此构建缺少服务端配置，无法发送验证码。"
            !captchaLoaded -> "输入手机号并刷新图形验证码"
            !smsSent -> "填写图形验证码并获取短信"
            else -> "填写短信验证码"
        }

        return LoginUiState(
            platform = platform,
            platformTitle = platform.title,
            platformDescription = platform.description,
            actionLabel = platform.actionLabel,
            nextHint = nextHint,
            canLoadCaptcha = smsAvailable && phone.matches(Regex("^1\\d{10}$")),
            canSendSms = smsAvailable && captchaLoaded && graphCode.isNotBlank(),
            canLogin = smsAvailable && smsSent && smsCode.isNotBlank()
        )
    }
}
