package com.water.widget.plugin.weilai.model

/**
 * 调用 `routingPay` 之后的落地动作。
 *
 * 服务端不直接扣钱（余额除外），而是返回「接下来该干什么」：
 * 拉起支付宝、打开 H5 收银台、或调微信 SDK。用密封类把这几条路分开，
 * 调用方必须显式处理，不能糊成一个布尔值。
 */
sealed interface PayLaunch {
    /**
     * 余额支付已完成，服务端返回 `pay == "SUCCESS"`。
     * @param raw 服务端原始响应，便于排查。
     */
    data class PaidByBalance(val raw: String) : PayLaunch

    /**
     * 需要拉起支付宝 App。
     * @param scheme 完整的 `alipays://...` 深链。
     */
    data class NeedAlipay(val scheme: String) : PayLaunch

    /**
     * 需要打开 H5 收银台。
     * @param url 收银台地址。
     */
    data class NeedWeb(val url: String) : PayLaunch

    /**
     * 服务端要求弹一个提示（`isDialog = true`）。
     * @param message 提示内容。
     */
    data class Dialog(val message: String) : PayLaunch

    /** 微信类支付：本插件无微信 SDK，无法完成。 */
    data class NeedWechat(val reason: String) : PayLaunch

    /** 服务端明确拒绝。 */
    data class Rejected(val reason: String) : PayLaunch

    /** 结果未知（超时/断网/5xx），**不得自动重试**，必须回查订单。 */
    data class Unconfirmed(val reason: String) : PayLaunch
}
