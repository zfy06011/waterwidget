package com.water.widget.plugin.daomeng.repository

import com.water.widget.plugin.daomeng.api.ApiClient
import com.water.widget.plugin.daomeng.api.ApiEnvelope
import com.water.widget.plugin.daomeng.api.ApiOutcome
import com.water.widget.plugin.daomeng.api.ApiRequest
import com.water.widget.plugin.daomeng.api.Endpoint
import com.water.widget.plugin.daomeng.api.EndpointRegistry
import org.json.JSONArray
import org.json.JSONObject

/**
 * Web 端活动接口（DM-012 / DM-018 / DM-019 / DM-020 / DM-038）。
 *
 * ## 这是目前唯一能真正拿到「我的活动」的路径
 *
 * 2026-12-01 把三个 GitHub 社区项目全部读完，结论一致：
 *
 * | 项目 | 做法 | 能不能免扫码 |
 * |---|---|---|
 * | `trader-songyuan/daomengKJ`（2020） | App v2 AES 信封打 `/v2/activity/…` | 信封已被服务端退役（实测 `1245`） |
 * | `zreasons/5idream-login-package` | 扫码拿 `dmkj_web_token` → `/activity/activity/…` | 不能，靠人扫 |
 * | `hzxyayaya/5idream-activity-skill`（最新） | Playwright 打开网页 + 人工扫码，然后**读 DOM** | 不能，靠人扫 |
 *
 * 连 2026 年最新的工具都不去调活动接口、而是抓渲染后的页面文字 ——
 * 说明「活动列表」在 Web 端确实只有带 token 的这套接口。
 *
 * 所以本仓库的实现方式就是**把网页 token 交给插件用**：
 * 用户在浏览器里扫码登录一次，把 `dmkj_web_token` 粘进来，之后
 * 列表、详情、报名记录、部落都能像浏览器一样取到。
 *
 * ## 参数契约（来自社区实现，与我们的路由探测一致）
 *
 * ```
 * POST /activity/activity/{myjoin|mycheckin|myfocuse|mymanage|mycreate}
 *      form { token, userid, rows, page }
 * → { code:"100", rows:[…], records:N }
 *
 * POST /activity/activity/activityrepublish   form { activityId, userid, rows }
 * POST /activity/activity/activityattachment  form { activityId, userid, rows, page }
 * POST /tribe/tribe/{myjoinlist|mymanagelist} form { userid, rows, page }
 * ```
 *
 * 注意 `userid` 是**用户 id**（App 登录响应里的 `uid`，或 `checkToken` 返回的 `id`），
 * 不是 token。
 */
class WebActivityRepository(private val client: ApiClient = ApiClient()) {

    sealed interface Result {
        /** 列表：`rows` 按原样保留，字段未逐个验证，不做重命名。 */
        data class Page(
            val rows: List<JSONObject>,
            val total: Int?,
            val endpointId: String
        ) : Result

        /** 单对象（活动详情）。 */
        data class Detail(val data: JSONObject, val endpointId: String) : Result

        /** 本地没有网页 token —— **不会发请求**。 */
        data object NoWebToken : Result

        /** 服务端判定 token 失效（400 / 90000019 / -1004 / 401）。 */
        data object TokenInvalid : Result

        data class Biz(val code: String?, val message: String?) : Result

        data class Malformed(val detail: String) : Result

        data class Network(val cause: Throwable) : Result
    }

    /**
     * 我报名的 / 我签到的 / 我关注的 / 我管理的 / 我发起的。
     *
     * @param token  网页 token（`dmkj_web_token`）
     * @param userId 用户 id（App 的 uid 或 checkToken 的 id 都行，社区实现用的是后者里的 `id`）
     */
    fun myJoin(token: String, userId: String, page: Int = 1, rows: Int = 20): Result =
        list(EndpointRegistry.webMyJoin, token, userId, page, rows)

    fun myCheckin(token: String, userId: String, page: Int = 1, rows: Int = 20): Result =
        list(EndpointRegistry.webMyCheckin, token, userId, page, rows)

    fun myFocuse(token: String, userId: String, page: Int = 1, rows: Int = 20): Result =
        list(EndpointRegistry.webMyFocuse, token, userId, page, rows)

    fun myManage(token: String, userId: String, page: Int = 1, rows: Int = 20): Result =
        list(EndpointRegistry.webMyManage, token, userId, page, rows)

    fun myCreate(token: String, userId: String, page: Int = 1, rows: Int = 20): Result =
        list(EndpointRegistry.webMyCreate, token, userId, page, rows)

    fun tribeJoin(token: String, userId: String, page: Int = 1, rows: Int = 20): Result =
        list(EndpointRegistry.webTribeJoin, token, userId, page, rows)

    fun tribeManage(token: String, userId: String, page: Int = 1, rows: Int = 20): Result =
        list(EndpointRegistry.webTribeManage, token, userId, page, rows)

    /** 活动详情。 */
    fun detail(token: String, userId: String, activityId: String): Result =
        single(
            EndpointRegistry.webActivityRepublish, token,
            linkedMapOf(
                "activityId" to activityId,
                "userid" to userId,
                "rows" to "10"
            )
        )

    /** 活动附件。参数是 `activityId` + `userId`（注意大写 I，与列表的 `userid` 不同）。 */
    fun attachments(token: String, userId: String, activityId: String): Result =
        listForm(
            EndpointRegistry.webActivityUserAttachment, token,
            linkedMapOf(
                "activityId" to activityId,
                "userId" to userId
            )
        )

    /**
     * 我的部落（页面脚本版本）。
     *
     * 页面用 `{userId}` 调 `/tribe/tribe/mytribelist`，并以 `rows.length > 0`
     * 判断有没有发布权限。这里按同样的形态发。
     */
    fun tribeMine(token: String, userId: String): Result =
        listForm(
            EndpointRegistry.webTribeMine, token,
            linkedMapOf("userId" to userId)
        )

    // ── 内部 ──

    private fun list(
        endpoint: Endpoint,
        token: String,
        userId: String,
        page: Int,
        rows: Int
    ): Result = listForm(
        endpoint, token,
        linkedMapOf(
            "token" to token,
            "userid" to userId,
            "rows" to rows.coerceIn(1, 100).toString(),
            "page" to page.coerceAtLeast(1).toString()
        )
    )

    private fun listForm(endpoint: Endpoint, token: String, form: Map<String, String>): Result {
        if (token.isBlank()) return Result.NoWebToken
        return when (val outcome = send(endpoint, token, form)) {
            is Mapped.Bad -> outcome.result
            is Mapped.Ok -> {
                val rows = outcome.envelope.rowsJson
                if (rows == null) {
                    // 有的接口把 rows 放在 result 里
                    val fromResult = outcome.envelope.resultObject?.optJSONArray("rows")
                    if (fromResult == null) {
                        Result.Malformed("响应里没有 rows 数组")
                    } else {
                        Result.Page(
                            toList(fromResult),
                            outcome.envelope.totalRecords,
                            endpoint.id
                        )
                    }
                } else {
                    Result.Page(
                        toList(JSONArray(rows)),
                        outcome.envelope.totalRecords,
                        endpoint.id
                    )
                }
            }
        }
    }

    private fun single(endpoint: Endpoint, token: String, form: Map<String, String>): Result {
        if (token.isBlank()) return Result.NoWebToken
        return when (val outcome = send(endpoint, token, form)) {
            is Mapped.Bad -> outcome.result
            is Mapped.Ok -> {
                val data = outcome.envelope.resultObject ?: jsonObject(outcome.envelope.rawBody)
                if (data == null) Result.Malformed("响应里没有 result 对象")
                else Result.Detail(data, endpoint.id)
            }
        }
    }

    private sealed interface Mapped {
        data class Ok(val envelope: ApiEnvelope) : Mapped
        data class Bad(val result: Result) : Mapped
    }

    private fun send(endpoint: Endpoint, token: String, form: Map<String, String>): Mapped {
        val outcome = client.call(
            ApiRequest(
                endpoint = endpoint,
                form = form,
                // 社区实现用的是 cookie；我们同时把 token 放进表单，两条腿都占上
                webToken = token
            )
        )
        return when (outcome) {
            is ApiOutcome.Ok -> Mapped.Ok(outcome.value)
            is ApiOutcome.Transport -> Mapped.Bad(Result.Network(outcome.cause))
            is ApiOutcome.SessionExpired -> Mapped.Bad(Result.TokenInvalid)
            is ApiOutcome.RiskControlled -> Mapped.Bad(Result.Biz("-2000", outcome.message))
            is ApiOutcome.Malformed -> Mapped.Bad(Result.Malformed(outcome.reason))
            is ApiOutcome.Biz -> {
                val code = outcome.code
                if (code == "400" && outcome.message.orEmpty().contains("token")) {
                    Mapped.Bad(Result.TokenInvalid)
                } else if (code == "90000019") {
                    // 社区与实测都见过的「登录失效，请重新刷新扫码」
                    Mapped.Bad(Result.TokenInvalid)
                } else {
                    Mapped.Bad(Result.Biz(code, outcome.message))
                }
            }
        }
    }

    private fun toList(array: JSONArray): List<JSONObject> {
        val out = ArrayList<JSONObject>(array.length())
        for (i in 0 until array.length()) {
            array.optJSONObject(i)?.let { out += it }
        }
        return out
    }

    private fun jsonObject(body: String): JSONObject? = runCatching {
        JSONObject(body).optJSONObject("result")
    }.getOrNull()

    companion object {
        /**
         * 从一行活动记录里取一个能显示的标题。
         *
         * 社区实现里列表用的是 `name`，详情里用的是 `activityName`，两处都见过，
         * 所以这里按顺序试，**取不到就返回 null**，不编造。
         */
        fun titleOf(row: JSONObject): String? = sequenceOf(
            "activityName", "name", "title", "activityTitle"
        ).mapNotNull { key -> row.optString(key, "").ifBlank { null } }.firstOrNull()

        /** 状态文案：社区实现按 `statusText` 判断是否「报名中」。 */
        fun statusOf(row: JSONObject): String? = sequenceOf(
            "statusText", "status", "stateText"
        ).mapNotNull { key -> row.optString(key, "").ifBlank { null } }.firstOrNull()

        /** 活动 id：社区实现里列表用 `aid`，详情接口参数叫 `activityId`。 */
        fun activityIdOf(row: JSONObject): String? = sequenceOf(
            "aid", "activityId", "id"
        ).mapNotNull { key -> row.optString(key, "").ifBlank { null } }.firstOrNull()

        /**
         * 时间区间的原始字段。
         *
         * **这四个字段是页面脚本实证的**，不是猜的 ——
         * `https://www.5idream.net/static/js/pages/activity/myactivity.js` 的
         * `formaTime()` 里对每行取：
         *
         * ```js
         * new Date(parseInt(e.startdate))     new Date(parseInt(e.enddate))
         * new Date(parseInt(e.joinstartdate)) new Date(parseInt(e.joinenddate))
         * ```
         *
         * 也就是说：**毫秒时间戳字符串**，`startdate`/`enddate` 是活动起止，
         * `joinstartdate`/`joinenddate` 是报名起止。
         */
        fun timeFieldsOf(row: JSONObject): TimeRange {
            fun raw(key: String): Long? = row.optString(key, "").trim().toLongOrNull()
            return TimeRange(
                activityStart = raw("startdate"),
                activityEnd = raw("enddate"),
                joinStart = raw("joinstartdate"),
                joinEnd = raw("joinenddate")
            )
        }
    }

    /** 一行的四个时间点（毫秒）。取不到的为 null，不做估算。 */
    data class TimeRange(
        val activityStart: Long? = null,
        val activityEnd: Long? = null,
        val joinStart: Long? = null,
        val joinEnd: Long? = null
    ) {
        val hasAny: Boolean
            get() = activityStart != null || activityEnd != null ||
                joinStart != null || joinEnd != null

        /** 展示文案：活动时间一行、报名时间一行，缺哪段就省哪段。 */
        fun describe(formatter: (Long?) -> String?): String {
            val parts = ArrayList<String>(2)
            if (activityStart != null || activityEnd != null) {
                parts += "活动 " + listOfNotNull(
                    formatter(activityStart), formatter(activityEnd)
                ).joinToString(" ~ ")
            }
            if (joinStart != null || joinEnd != null) {
                parts += "报名 " + listOfNotNull(
                    formatter(joinStart), formatter(joinEnd)
                ).joinToString(" ~ ")
            }
            return parts.joinToString("\n")
        }
    }
}
