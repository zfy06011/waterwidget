package com.water.widget.plugin.weilai.auth

import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import org.json.JSONObject

/**
 * 登录与账号。
 *
 * ## 实测确认的登录流程
 *
 * ```
 * ① POST /user/auth/sendVerificationCode   body: {"phone": "..."}
 *    → {"code":"SUCCESS","data":"<32位 verificationKey>"}
 *
 * ② POST /user/auth/loginByPhoneAndVerificationCode
 *    body: phone + verificationCode + verificationKey + appId
 *    → {"code":"SUCCESS","data":{"token":"...","refreshToken":"...",
 *                                "tokenExpireTime":"2026-12-08 20:37:25", ...}}
 * ```
 *
 * 三个易错点，都有实测证据：
 *
 * 1. **发码只要 `phone`**，多传 `appId`/`schoolId`/`scene` 都不影响，但没必要。
 * 2. **登录必须带 `appId`**，缺了返回「appId不能为空」——这是服务端校验，
 *    不是请求头问题。
 * 3. **响应字段是 `token`**，不是 `access_token`。
 *
 * ## 短信收不到时的判据
 *
 * 发码接口对**任何输入**都返回 `SUCCESS` 加一个随机 32 位串，包括不存在的号码。
 * 所以 `SUCCESS` 本身不代表短信已发出。唯一可观测的差异是 `message` 字段：
 * 请求头缺 `version` / `Server-Version` 时是 `null`，带全后变成 `"操作成功"`。
 */
class LoginRepository(
    private val client: WeilaiApiClient,
    private val sessionStore: SessionStore,
) {

    /**
     * 第一步：发短信验证码。
     * @param phone 11 位大陆手机号。
     * @return 服务端返回的 `verificationKey`；失败返回错误。
     */
    suspend fun sendCode(phone: String): WeilaiResult<String> {
        if (!PHONE.matches(phone)) {
            return WeilaiResult.Err(WeilaiError.BadRequest("手机号格式不正确"))
        }
        val result = client.post(
            WeilaiApi.SEND_CODE,
            JSONObject().put("phone", phone),
            anonymous = true,
        )
        return when (result) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> {
                val key = result.value.opt("data")?.toString().orEmpty()
                if (key.isBlank() || key == "null") {
                    WeilaiResult.Err(WeilaiError.Parse("发码响应里没有 verificationKey"))
                } else {
                    WeilaiResult.Ok(key)
                }
            }
        }
    }

    /**
     * 第二步：用验证码换 token 并落盘。
     * @param phone 手机号，与发码时一致。
     * @param code 短信验证码。
     * @param verificationKey [sendCode] 返回的串。
     * @return 成功时返回会话；失败返回分类错误。
     */
    suspend fun login(
        phone: String,
        code: String,
        verificationKey: String,
    ): WeilaiResult<Session> {
        if (code.isBlank()) return WeilaiResult.Err(WeilaiError.BadRequest("验证码不能为空"))
        if (verificationKey.isBlank()) {
            return WeilaiResult.Err(WeilaiError.BadRequest("缺少 verificationKey，请先获取验证码"))
        }

        val body = JSONObject()
            .put("phone", phone)
            .put("verificationCode", code)
            .put("verificationKey", verificationKey)
            .put("appId", WeilaiApi.APP_ID)

        return when (val result = client.post(WeilaiApi.LOGIN, body, anonymous = true)) {
            is WeilaiResult.Err -> when {
                // 验证码相关的两类失败要给出可操作的提示，而不是把服务端原文
                // 直接扔给用户。实测：过期是 U00034，错误是 U00035。
                result.error is WeilaiError.Business &&
                    result.error.code == WeilaiApi.CODE_EXPIRED ->
                    WeilaiResult.Err(
                        WeilaiError.Business(
                            WeilaiApi.CODE_EXPIRED,
                            "验证码已过期，请重新获取",
                        ),
                    )
                result.error is WeilaiError.Business &&
                    result.error.code == WeilaiApi.CODE_WRONG ->
                    WeilaiResult.Err(
                        WeilaiError.Business(WeilaiApi.CODE_WRONG, "验证码不正确"),
                    )
                else -> result
            }
            is WeilaiResult.Ok -> {
                val data = result.value.opt("data") as? JSONObject
                    ?: return WeilaiResult.Err(WeilaiError.Parse("登录响应里没有 data"))
                val token = data.opt("token")?.toString().orEmpty()
                if (token.isBlank() || token == "null") {
                    return WeilaiResult.Err(WeilaiError.Parse("登录响应里没有 token"))
                }
                val session = Session(
                    token = token,
                    phone = phone,
                    schoolId = "",
                    expireTime = data.opt("tokenExpireTime")?.toString().orEmpty(),
                    savedAt = System.currentTimeMillis(),
                )
                if (sessionStore.write(session)) {
                    WeilaiResult.Ok(session)
                } else {
                    WeilaiResult.Err(WeilaiError.Server("token 写入失败，请重试"))
                }
            }
        }
    }

    /** 当前会话；未登录为 null。 */
    fun session(): Session? = sessionStore.read()

    /** 是否已登录。 */
    fun isLoggedIn(): Boolean = sessionStore.hasSession()

    /** 退出登录。 */
    fun logout() = sessionStore.clear()

    private companion object {
        val PHONE = Regex("^1[3-9]\\d{9}$")
    }
}
