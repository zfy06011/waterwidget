package com.water.widget.plugin.daomeng.repository

import com.water.widget.plugin.daomeng.api.ApiClient
import com.water.widget.plugin.daomeng.api.ApiEnvelope
import com.water.widget.plugin.daomeng.api.ApiOutcome
import com.water.widget.plugin.daomeng.api.ApiRequest
import com.water.widget.plugin.daomeng.api.EndpointRegistry
import com.water.widget.plugin.daomeng.util.JsonSafe
import org.json.JSONObject

/**
 * 手机端网关（`appdmkj.5idream.net`）里**唯一一个能取数据的接口**。
 *
 * ## 为什么只有这一个
 *
 * 2026-12-01 对网关做了 1620 条路径的穷举（根命名空间 + `/v2/` 两个都要扫，
 * 用「兜底 `code:"00"`」作判据，并配正反双向对照自检），结果是网关只暴露：
 *
 * | 路径 | 用途 |
 * |---|---|
 * | `/v2/login/phone` | 手机号+密码登录 |
 * | `/v2/login/loginByToken` | token 恢复会话 |
 * | `/v2/common/smCode` | 短信验证码 |
 * | `/v2/common/sendEmailCode` | 邮箱验证码 |
 * | `/appPic/homepage` | **本仓库负责的这一个：首页配置** |
 *
 * 活动列表、报名、签到在手机端网关上**没有任何可达路径**（详见 PROTOCOL.md）。
 *
 * ## 一个真 bug（顺手修的）
 *
 * 以前 `Base.APP` 的请求从不发 `standardUA` 头，所以即使路径对了也只会拿到
 * `-2000`。实测确认：带上这个头，本接口从 `-2000` 直接变成 `code:100` + 12 个字段。
 */
class AppGatewayRepository(private val client: ApiClient = ApiClient()) {

    sealed interface Result {
        data class Ok(val config: AppHomeConfig) : Result

        /** 网关回 `-2000`：本接口上它表示「缺 standardUA」或参数不合法。 */
        data class Rejected(val message: String?) : Result

        data class Biz(val code: String?, val message: String?) : Result

        data class Malformed(val detail: String) : Result

        data class Network(val cause: Throwable) : Result
    }

    /**
     * 首页配置。
     *
     * 字段名逐个对应实测响应，**没有重命名、没有补默认值**。
     * 服务端把两个 null 转成了字符串 `"null"`（`pageflag` / `schemeSetContent`）——
     * 这是它的行为，这里原样保留，由展示层决定怎么显示。
     */
    data class AppHomeConfig(
        val actionUrl: String? = null,
        val launchPageId: String? = null,
        val actionType: String? = null,
        val actionId: String? = null,
        val userAgreement: String? = null,
        val caption: String? = null,
        val pageFlag: String? = null,
        val schemeSetContent: String? = null,
        val picId: String? = null,
        val url: String? = null,
        val schemeSet: String? = null,
        val skipAppSource: String? = null,
        val raw: Map<String, String?> = emptyMap()
    ) {
        /** 有没有拿到实际可用的一条：要么有跳转地址，要么有图片。 */
        val hasContent: Boolean get() = !actionUrl.isNullOrBlank() || !url.isNullOrBlank()
    }

    fun homepage(): Result {
        val outcome = client.call(
            ApiRequest(endpoint = EndpointRegistry.appHomePic, form = emptyMap())
        )
        return when (outcome) {
            is ApiOutcome.Transport -> Result.Network(outcome.cause)
            is ApiOutcome.SessionExpired ->
                // 本接口匿名可达，正常不该走到这里
                Result.Biz(outcome.code, "服务端要求会话，与实测不符")
            is ApiOutcome.RiskControlled -> Result.Rejected(outcome.message)
            is ApiOutcome.Malformed -> Result.Malformed(outcome.reason)
            is ApiOutcome.Biz -> Result.Biz(outcome.code, outcome.message)
            is ApiOutcome.Ok -> parse(outcome.value)
        }
    }

    private fun parse(env: ApiEnvelope): Result {
        val data = env.resultObject ?: jsonData(env.rawBody)
        if (data == null) return Result.Malformed("响应里没有 data 对象")
        return Result.Ok(
            AppHomeConfig(
                actionUrl = JsonSafe.text(data, "action_url"),
                launchPageId = JsonSafe.text(data, "launchPageId"),
                actionType = JsonSafe.text(data, "action_type"),
                actionId = JsonSafe.text(data, "action_id"),
                userAgreement = JsonSafe.text(data, "userAgreement"),
                caption = JsonSafe.text(data, "caption"),
                pageFlag = JsonSafe.text(data, "pageflag"),
                schemeSetContent = JsonSafe.text(data, "schemeSetContent"),
                picId = JsonSafe.text(data, "picid"),
                url = JsonSafe.text(data, "url"),
                schemeSet = JsonSafe.text(data, "schemeSet"),
                skipAppSource = JsonSafe.text(data, "skipAppSource"),
                raw = JsonSafe.flatten(data)
            )
        )
    }

    private fun jsonData(body: String): JSONObject? = runCatching {
        JSONObject(body).optJSONObject("data")
    }.getOrNull()

    companion object {
        /**
         * 服务端会把 null 序列化成**字符串** `"null"`。
         *
         * 展示层用它判断「这个字段是不是真的没值」，避免把 `null` 这两个字母当内容显示。
         */
        fun displayOrDash(value: String?): String =
            if (value.isNullOrBlank() || value == "null") "—" else value
    }
}
