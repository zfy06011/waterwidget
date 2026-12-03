package com.water.widget

import org.json.JSONObject

enum class TokenValidity(val label: String) {
    UNCHECKED("未检测"),
    CHECKING("检测中…"),
    VALID("有效"),

    /** 服务端明确拒绝（-99），需要重新登录。 */
    EXPIRED("需重新验证"),

    /** 服务端频限（-98），稍后自动重试即可。 */
    RATE_LIMITED("检测受限，请稍后重试"),

    /**
     * 无法确认：网络失败、响应无法解析，或服务端返回了与本项无关的业务码。
     *
     * 关键点：这**不等于**登录失效。以前这种情况一律显示「检测失败，请重试」，
     * 用户看到的就是「明明能用却显示失败」。现在明确写成「未确认」。
     */
    UNVERIFIED("未确认");

    companion object {
        /**
         * 只有 -99 才算失效。-98 是频限。
         *
         * 其余所有情况（包括 null、解析失败、以及 -1/-2 这类业务码）都归为「未确认」：
         * 检测接口返回的业务码往往与登录态无关（例如签名参数不对、参数错误），
         * 把它当成「失败」会让有效账号被误判。
         */
        fun from(json: JSONObject?): TokenValidity = when (json?.optInt("code", Int.MIN_VALUE)) {
            0 -> VALID
            -99 -> EXPIRED
            -98 -> RATE_LIMITED
            else -> UNVERIFIED
        }

        fun expiredMessage(json: JSONObject?, useApp: Boolean): String? =
            if (from(json) == EXPIRED) {
                (if (useApp) "用水登录（App）" else "积分登录（小程序）") +
                    "未通过验证，请先检查登录状态，仍无法使用时再重新登录"
            } else null
    }
}
