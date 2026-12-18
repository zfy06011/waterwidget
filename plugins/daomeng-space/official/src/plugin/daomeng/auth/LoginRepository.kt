package com.water.widget.plugin.daomeng.auth

import com.water.widget.plugin.daomeng.api.ApiClient
import com.water.widget.plugin.daomeng.api.ApiCode
import com.water.widget.plugin.daomeng.api.ApiEnvelope
import com.water.widget.plugin.daomeng.api.ApiEnvelopeParser
import com.water.widget.plugin.daomeng.api.ApiOutcome
import com.water.widget.plugin.daomeng.api.ApiRequest
import com.water.widget.plugin.daomeng.api.AppProtocol
import com.water.widget.plugin.daomeng.api.ContractStatus
import com.water.widget.plugin.daomeng.api.EndpointRegistry

/**
 * 手机号登录（DM-005）与会话恢复（DM-006）。
 *
 * 扫码是**网页端**的登录方式；手机端走手机号。这条链路是 2026-11-30 参数级实测出来的：
 *
 * ```
 * POST /v2/login/phone           form {account, pwd}   → 1201 手机号格式不合法
 * POST /v2/login/loginByToken    form {token, uid}     → 10005 登录已失效
 * ```
 *
 * ## 两条必须遵守的边界
 *
 * 1. **明文密码只在内存里存在一次**：传给 [AppProtocol.pwdEncrypt] 后立刻丢弃，
 *    绝不落盘、绝不进日志（见 [com.water.widget.plugin.daomeng.util.LogRedactor]）。
 * 2. **`pwd` 必须是 DES 密文** —— 这条 2026-12-01 用真实账号验证过了：
 *
 *    ```
 *    明文密码         → {"code":"90000022","actionSheet":{"content":"密码错误，剩余 3 次机会…"}}
 *    DES-ECB 密文     → {"code":"100","data":{"uid":<uid>,"token":"…","name":"…",
 *                                              "collegeName":"示例学院","avatar":"…"}}
 *    ```
 *
 *    所以 [PwdMode] 默认就是 DES；`PLAIN` 只留着做对照实验，**不要**在正式流程里用
 *    —— 明文会白白消耗服务端的错误次数（回包明说「剩余 3 次机会，超出之后帐号将被锁定」）。
 *
 * 3. **登录接口也要 `standardUA` 头**：缺了它，账号密码全对也会回
 *    `-2000 数据出现异常了`。这个头由 `ApiClient` 的 `Base.APP` 分支统一负责，
 *    这一层不需要管。
 */
class LoginRepository(
    private val session: SessionManager,
    private val client: ApiClient = ApiClient()
) {

    /**
     * 密码提交格式。
     *
     * [DES_ENCRYPTED] 是**唯一可用**的（2026-12-01 真实账号验证）；
     * [PLAIN] 会被服务端当成"密码错误"，并且消耗错误次数，仅留作对照实验。
     */
    enum class PwdMode {
        /** DES-ECB/PKCS5 → 大写 hex（8 字节分组，每块 16 个 hex；服务端要的就是这个） */
        DES_ENCRYPTED,

        /** 原样提交 —— 实测会报「密码错误，剩余 N 次机会」，别用 */
        PLAIN
    }

    sealed interface LoginOutcome {
        /**
         * 登录成功。
         *
         * 2026-12-01 用**真实账号**跑通，`data` 里的字段就是实测到的这些：
         * `uid` `token` `name` `nickname` `collegeId` `collegeName` `avatar`。
         * 这里只取有展示价值的几个，其余不解析（不猜语义）。
         */
        data class Success(
            val token: String,
            val uid: String,
            val name: String?,
            /** 学院名称，实测字段 `collegeName`（如「示例学院」） */
            val collegeName: String? = null,
            /** 头像地址，实测字段 `avatar` */
            val avatar: String? = null
        ) : LoginOutcome

        /** `1201` 手机号格式不合法 */
        data object InvalidPhone : LoginOutcome

        /** `8000` 版本过低 */
        data object VersionTooLow : LoginOutcome

        /** `1245` 请求数据不合法（参数名或必填项不对） */
        data object BadRequest : LoginOutcome

        /** `10005` 登录已失效（loginByToken 专用） */
        data object SessionExpired : LoginOutcome

        /** 其它业务码，原样带出，不猜语义 */
        data class Biz(val code: String?, val message: String?) : LoginOutcome

        /** 响应不是合法 JSON，或缺少 token/uid */
        data class Malformed(val detail: String) : LoginOutcome

        /** 网络层失败 */
        data class Network(val cause: Throwable) : LoginOutcome
    }

    /**
     * 手机号 + 密码登录。
     *
     * 客户端先做一次格式校验，避免为必然失败的请求打服务端 —— 规则与 `1201` 一致：
     * `1[3-9]` 开头共 11 位。
     */
    fun loginWithPassword(
        account: String,
        password: String,
        pwdMode: PwdMode = PwdMode.DES_ENCRYPTED
    ): LoginOutcome {
        val phone = account.trim()
        if (!isValidPhone(phone)) return LoginOutcome.InvalidPhone
        if (password.isEmpty()) return LoginOutcome.BadRequest

        val ep = EndpointRegistry.appLogin
        if (ep.status != ContractStatus.OBSERVED) {
            return LoginOutcome.Malformed("登录接口未实测确认，禁止调用")
        }

        val pwd = when (pwdMode) {
            PwdMode.DES_ENCRYPTED -> AppProtocol.pwdEncrypt(password)
            PwdMode.PLAIN -> password
        }

        val outcome = client.call(
            ApiRequest(
                endpoint = ep,
                form = linkedMapOf(
                    "account" to phone,
                    "pwd" to pwd,
                    "version" to AppProtocol.CLIENT_VERSION
                )
            )
        )
        return finish(outcome)
    }

    /**
     * 用本地保存的 `token` + `uid` 恢复会话。
     *
     * 参数契约已完全确定（缺 `uid` 或只传 `token` 会得到 `1245`）。
     */
    fun restoreSession(
        token: String = session.currentToken().orEmpty(),
        uid: String = session.userId().orEmpty()
    ): LoginOutcome {
        if (token.isBlank() || uid.isBlank()) {
            return LoginOutcome.Malformed("token 或 uid 为空，无法恢复会话")
        }

        val ep = EndpointRegistry.appLoginByToken
        if (ep.status != ContractStatus.OBSERVED) {
            return LoginOutcome.Malformed("会话恢复接口未实测确认，禁止调用")
        }

        val outcome = client.call(
            ApiRequest(
                endpoint = ep,
                form = linkedMapOf(
                    "token" to token,
                    "uid" to uid,
                    "version" to AppProtocol.CLIENT_VERSION
                )
            )
        )
        return finish(outcome)
    }

    /** 手机号格式：`1[3-9]` 开头共 11 位（与 `1201` 的拦截规则一致）。 */
    fun isValidPhone(phone: String): Boolean =
        phone.length == 11 && phone[0] == '1' && phone[1] in '3'..'9' && phone.all { it.isDigit() }

    /**
     * 成功一律落盘 —— 登录与会话恢复都走这里。
     *
     * 早期版本让会话恢复"不持久化"，结果新装设备上用显式 token 恢复后
     * `state()` 仍是 `ABSENT`（因为 `markActive()` 要求本地已有 token），
     * 单测把这个 bug 抓出来了，现在统一采纳。
     */
    private fun finish(outcome: ApiOutcome<ApiEnvelope>): LoginOutcome =
        when (outcome) {
            is ApiOutcome.Transport -> LoginOutcome.Network(outcome.cause)

            is ApiOutcome.RiskControlled ->
                LoginOutcome.Biz(ApiCode.RISK_CONTROL, outcome.message)

            is ApiOutcome.SessionExpired -> LoginOutcome.SessionExpired

            is ApiOutcome.Malformed -> LoginOutcome.Malformed(outcome.reason)

            is ApiOutcome.Biz -> mapBiz(outcome.code, outcome.message)

            is ApiOutcome.Ok -> {
                val env = outcome.value
                val data = env.resultObject?.optJSONObject("data") ?: parseDataAgain(env)
                val token = data?.optString("token", "")?.ifBlank { null }
                val uid = data?.optString("uid", "")?.ifBlank { null }
                if (token == null || uid == null || token == "null" || uid == "null") {
                    LoginOutcome.Malformed("响应缺少 token 或 uid")
                } else {
                    session.acceptLogin(token, uid)
                    LoginOutcome.Success(
                        token = token,
                        uid = uid,
                        name = data.optString("name", "").ifBlank { null },
                        collegeName = data.optString("collegeName", "").ifBlank { null },
                        avatar = data.optString("avatar", "").ifBlank { null }
                    )
                }
            }
        }

    /** 有些实现把 data 直接放在 result 里，兼容一下。 */
    private fun parseDataAgain(env: ApiEnvelope): org.json.JSONObject? {
        val raw = env.rawBody
        return runCatching {
            org.json.JSONObject(raw).optJSONObject("data")
        }.getOrNull()
    }

    private fun mapBiz(code: String?, message: String?): LoginOutcome = when (code) {
        "1201" -> LoginOutcome.InvalidPhone
        "8000" -> LoginOutcome.VersionTooLow
        "1245" -> LoginOutcome.BadRequest
        "10005" -> LoginOutcome.SessionExpired
        else -> LoginOutcome.Biz(code, message)
    }

    companion object {
        /** 供外部解析响应体（测试与日志诊断用）。 */
        fun parseEnvelope(body: String): ApiEnvelope? = ApiEnvelopeParser.parse(body)
    }
}
