package com.water.widget.plugin.daomeng.auth

/**
 * apph5 的会话桥接（DM-007 / DM-008 / DM-027 / DM-030 / DM-032 / DM-039 / DM-040）。
 *
 * ## 机制
 *
 * apph5（`apph5.5idream.net`）是嵌在官方 App WebView 里的 H5 站。它**不自己登录**，
 * 而是从 User-Agent 里读容器注入的凭证（`request.666b8d70.js` 的请求拦截器）：
 *
 * ```js
 * const r = navigator.userAgent.match(/dmToken\/(\S*)\/dmToken/)[?.[1] ?? "";
 * if (r) { headers.api_token = r; headers.type = 1; }
 * ```
 *
 * 并且按 `type` 分通道（`assets_index.58c8c549.js`）：
 *
 * | type | 请求头 | 用途 |
 * |---|---|---|
 * | `1` | `api_token` | 学生端 |
 * | `2` | `ks_token` | 考试端 |
 * | `3` | `publicactivityapi_token` | 公开活动端 |
 * | `5` | `visitor_token` | 游客 |
 * | 空 | 无 | 匿名 |
 *
 * uid 同样走 UA：`dmUid/<uid>/dmUid`（见 `assets_certificateCustom.*.js`）。
 *
 * ## 结论
 *
 * **App 端 `/v2/login/phone` 拿到的 `token` + `uid`，可以直接当作 apph5 的 `api_token` 使用**
 * —— 只要按上面的格式拼进 UA。这样那 110 条 `/api/…` 业务路由就不用扫码也能调。
 *
 * ⚠ **未验证**：机制与字段名来自 bundle 源码，但"App token 能通过 apph5 校验"这一步
 * 需要一个真实账号才能证实。别把它当成已跑通。
 */
object Apph5Auth {

    /** apph5 的通道类型。 */
    enum class Channel(val typeValue: String, val headerName: String) {
        STUDENT("1", "api_token"),
        EXAM("2", "ks_token"),
        PUBLIC_ACTIVITY("3", "publicactivityapi_token"),
        VISITOR("5", "visitor_token"),
        NONE("", "")
    }

    /** UA 前缀，标识请求来自本插件而不是官方 App。 */
    private const val UA_BASE = "WaterWidget-DaoMeng/0.1.0 (Android)"

    /**
     * 拼 apph5 用的 User-Agent。
     *
     * 格式与官方一致：`<base> dmToken/<token>/dmToken dmUid/<uid>/dmUid`。
     * token 为空时返回纯 UA，不附加任何凭证。
     */
    fun buildUserAgent(token: String?, uid: String?): String {
        if (token.isNullOrBlank()) return UA_BASE
        val u = uid.orEmpty()
        return "$UA_BASE dmToken/$token/dmToken dmUid/$u/dmUid"
    }

    /**
     * 从 UA 里反解 token（用于自检与日志排查，**不要把结果写日志**）。
     */
    fun tokenFromUserAgent(ua: String): String? =
        Regex("""dmToken/(\S*)/dmToken""").find(ua)?.groupValues?.getOrNull(1)?.ifBlank { null }

    fun uidFromUserAgent(ua: String): String? =
        Regex("""dmUid/(\S*)/dmUid""").find(ua)?.groupValues?.getOrNull(1)?.ifBlank { null }

    /**
     * 生成该通道需要的请求头。
     *
     * 学生端只需 `api_token` + `type`，其余通道同理但头名不同。
     */
    fun headers(channel: Channel, token: String?, uid: String?): Map<String, String> {
        if (channel == Channel.NONE || token.isNullOrBlank()) {
            return emptyMap()
        }
        return buildMap {
            put(channel.headerName, token)
            put("type", channel.typeValue)
            // apph5 的拦截器同时依赖 UA 里的 dmToken/dmUid，两者都要带
            put("User-Agent", buildUserAgent(token, uid))
        }
    }
}
