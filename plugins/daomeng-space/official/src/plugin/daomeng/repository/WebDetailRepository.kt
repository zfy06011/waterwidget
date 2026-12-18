package com.water.widget.plugin.daomeng.repository

import com.water.widget.plugin.daomeng.api.ApiClient
import com.water.widget.plugin.daomeng.api.ApiOutcome
import com.water.widget.plugin.daomeng.api.ApiRequest
import com.water.widget.plugin.daomeng.api.Endpoint
import com.water.widget.plugin.daomeng.api.EndpointRegistry
import org.json.JSONArray
import org.json.JSONObject

/**
 * 网页端签到的「读」侧（2026-12-02 新增）。
 *
 * ## 边界说明（重要）
 *
 * 这一层**只读**，不做签到。原因不是技术，是签到本身的性质：
 * 签到码由主办方在活动详情页点「生成签到码」得到
 * （`activity/activity/signCode`），学生端拿到的是二维码里的
 * `{"qrCode":"…","qrType":"3"}`，扫一下就完成签到。
 * 换句话说，**签到的执行动作在 App 里**，Web 侧只暴露「签发」和「查询」。
 *
 * 实测 `signCode` 对非主办方返回 200 空 body —— 路由在，但没有权限。
 *
 * ## 已验证的契约（真实账号实测）
 *
 * ```
 * POST /activity/activity/activityrepublish   { activityId }        → 46 字段详情
 * POST /activity/activity/activitylead        { activityId }        → {name,id} 负责人
 * POST /activity/activity/activitymanager     { activityId }        → rows 管理员列表
 * POST /tribe/tribe/joinuserlist              { tribeId }           → 48 名成员
 * POST /activity/activityLabel                {}                    → 4291B 标签表
 * POST /activity/all/catalog                  {}                    → 2576B 两级分类树
 * POST /activity/collegelist                  {}                    → 学院列表
 * ```
 *
 * 所有请求都要带 `token` + `userid`。
 */
class WebDetailRepository(private val client: ApiClient = ApiClient()) {

    sealed interface Result {
        data class Detail(val data: JSONObject) : Result
        data class Rows(val rows: List<JSONObject>, val total: Int?) : Result
        /** 响应体为空 —— 路由存在但当前身份没有权限（`signCode` 就是这样）。 */
        data object Empty : Result
        data object NoWebToken : Result
        data object TokenInvalid : Result
        data class Biz(val code: String?, val message: String?) : Result
        data class Malformed(val detail: String) : Result
        data class Network(val cause: Throwable) : Result
    }

    /** 活动详情（46 字段，含 `jointip` / `listScore` / 经纬度 / 主办方）。 */
    fun activityDetail(token: String, userId: String, activityId: String): Result =
        objectResult(
            EndpointRegistry.webActivityRepublish, token,
            linkedMapOf("activityId" to activityId, "userid" to userId, "rows" to "10")
        )

    /** 活动负责人。 */
    fun activityLeader(token: String, userId: String, activityId: String): Result =
        objectResult(
            EndpointRegistry.webActivityLead, token,
            linkedMapOf("activityId" to activityId, "userid" to userId)
        )

    /** 活动管理员列表。 */
    fun activityManagers(token: String, userId: String, activityId: String): Result =
        rowsResult(
            EndpointRegistry.webActivityManager, token,
            linkedMapOf("activityId" to activityId, "userid" to userId, "rows" to "50")
        )

    /**
     * 部落成员。
     *
     * 返回 `username` / `userid` / `studentno` 一类字段 —— **属于他人个人信息**，
     * UI 只应展示人数和本人在列表中的位置，不应该整表铺开。
     */
    fun tribeMembers(token: String, userId: String, tribeId: String, page: Int = 1): Result =
        rowsResult(
            EndpointRegistry.webTribeJoinUserList, token,
            linkedMapOf(
                "tribeId" to tribeId,
                "userid" to userId,
                "rows" to "50",
                "page" to page.coerceAtLeast(1).toString()
            )
        )

    /** 活动标签表（页面用 `activityLabel`，注意没有 `activity/` 前缀）。 */
    fun labels(token: String, userId: String): Result =
        rowsResult(
            EndpointRegistry.webActivityLabelList, token,
            linkedMapOf("userid" to userId, "rows" to "200")
        )

    /** 分类树（两级：`mid` / `name` / `childList`）。 */
    fun catalogTree(token: String, userId: String): Result =
        rowsResult(
            EndpointRegistry.webAllCatalog, token,
            linkedMapOf("userid" to userId)
        )

    /** 学院列表。 */
    fun colleges(token: String, userId: String): Result =
        rowsResult(
            EndpointRegistry.webCollegeList, token,
            linkedMapOf("userid" to userId, "rows" to "200")
        )

    /** 话题列表（发布活动时选话题用）。 */
    fun topics(token: String, userId: String, rows: Int = 50): Result =
        rowsResult(
            EndpointRegistry.webTopicList, token,
            linkedMapOf("userid" to userId, "rows" to rows.coerceIn(1, 200).toString(),
                "page" to "1")
        )

    /** 活动标签（`/activity/label`，与 `activityLabel` 不是同一个接口）。 */
    fun activityLabels(token: String, userId: String, rows: Int = 200): Result =
        rowsResult(
            EndpointRegistry.webActivityLabel, token,
            linkedMapOf("userid" to userId, "rows" to rows.coerceIn(1, 300).toString())
        )

    /** 活动学分规则状态（`{"flag":"0"}` 表示未配置）。 */
    fun creditRuleFlag(token: String, userId: String, activityId: String): Result =
        objectResult(
            EndpointRegistry.webActivityReids, token,
            linkedMapOf("activityId" to activityId, "userid" to userId)
        )

    /** 复用旧活动（返回与详情相同的 46 字段）。 */
    fun reuseActivity(token: String, userId: String, activityId: String): Result =
        objectResult(
            EndpointRegistry.webActivityReuse, token,
            linkedMapOf("activityId" to activityId, "userid" to userId, "rows" to "10")
        )

    /** 教师列表。**必须带 `rows`**，只带 token+userid 会 -2000。 */
    fun teachers(token: String, userId: String, rows: Int = 50): Result =
        rowsResult(
            EndpointRegistry.webTeacherList, token,
            linkedMapOf("userid" to userId, "rows" to rows.coerceIn(1, 200).toString(),
                "page" to "1")
        )

    /** 场地列表。同样必须带 `rows`。 */
    fun addresses(token: String, userId: String, rows: Int = 50): Result =
        rowsResult(
            EndpointRegistry.webAddressList, token,
            linkedMapOf("userid" to userId, "rows" to rows.coerceIn(1, 200).toString(),
                "page" to "1")
        )

    /** 成长记录申报资格。`{"code":"100"}` 表示可以申报。 */
    fun recordApplyAble(token: String, userId: String): Result =
        objectResult(
            EndpointRegistry.webRecordApplyAble, token,
            linkedMapOf("userid" to userId)
        )

    /**
     * 成长记录查重（只读）。
     *
     * ## 这个接口是唯一的例外：**body 里只能有 `outname`**
     *
     * 实测：`{"outname":"x"}` → `{"code":"100","result":{"repetition":"0"}}`；
     * 塞进 `token` 或 `userid` 立刻变 `-2000`。
     * 所以这里**故意不传** [userId]，只在 Cookie 里带会话。
     *
     * @return `repetition` 字段，`"1"` 表示同名已申报过
     */
    fun recordRepetition(token: String, outname: String): Result =
        objectResult(
            EndpointRegistry.webRecordApplyRepetition, token,
            linkedMapOf("outname" to outname)
        )

    // ── 内部 ──

    private fun objectResult(
        endpoint: Endpoint,
        token: String,
        form: Map<String, String>
    ): Result {
        return when (val m = send(endpoint, token, form)) {
            is Mapped.Bad -> m.result
            is Mapped.Ok -> {
                val body = m.envelope.rawBody.trim()
                if (body.isEmpty() || body == "{}") {
                    Result.Empty
                } else {
                    val obj = m.envelope.resultObject
                        ?: runCatching { JSONObject(body) }.getOrNull()
                    if (obj == null) Result.Malformed("响应里没有对象") else Result.Detail(obj)
                }
            }
        }
    }

    private fun rowsResult(
        endpoint: Endpoint,
        token: String,
        form: Map<String, String>
    ): Result {
        return when (val m = send(endpoint, token, form)) {
            is Mapped.Bad -> m.result
            is Mapped.Ok -> {
                val body = m.envelope.rawBody.trim()
                if (body.isEmpty() || body == "{}") {
                    Result.Empty
                } else {
                    // 有的接口直接返回 JSON 数组（all/catalog），有的包在 rows 里
                    val direct = runCatching { JSONArray(body) }.getOrNull()
                    if (direct != null) {
                        Result.Rows(toList(direct), direct.length())
                    } else {
                        // `rowsJson` 是序列化后的字符串，不是 JSONArray
                        val arr = m.envelope.rowsJson?.let { s ->
                            runCatching { JSONArray(s) }.getOrNull()
                        } ?: m.envelope.resultObject?.optJSONArray("rows")
                        if (arr == null) Result.Malformed("响应里没有 rows")
                        else Result.Rows(toList(arr), m.envelope.totalRecords)
                    }
                }
            }
        }
    }

    private sealed interface Mapped {
        data class Ok(val envelope: com.water.widget.plugin.daomeng.api.ApiEnvelope) : Mapped
        data class Bad(val result: Result) : Mapped
    }

    private fun send(endpoint: Endpoint, token: String, form: Map<String, String>): Mapped {
        if (token.isBlank()) return Mapped.Bad(Result.NoWebToken)
        val outcome = client.call(
            ApiRequest(endpoint = endpoint, form = form, webToken = token)
        )
        return when (outcome) {
            is ApiOutcome.Ok -> Mapped.Ok(outcome.value)
            is ApiOutcome.Transport -> Mapped.Bad(Result.Network(outcome.cause))
            is ApiOutcome.SessionExpired -> Mapped.Bad(Result.TokenInvalid)
            is ApiOutcome.RiskControlled -> Mapped.Bad(Result.Biz("-2000", outcome.message))
            is ApiOutcome.Malformed -> Mapped.Bad(Result.Malformed(outcome.reason))
            is ApiOutcome.Biz -> {
                val code = outcome.code
                if (code == "90000019" || (code == "400" &&
                        outcome.message.orEmpty().contains("token"))
                ) {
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

    companion object {
        /**
         * 从详情里读「报名方式说明」。
         *
         * 实测这条最能解释「为什么报完名又不见了」：评审制活动会写
         * 「已有固定名单」之类，和 `joinway=3` 一起看就不会误报成功。
         */
        fun joinTipOf(detail: JSONObject): String? =
            detail.optString("jointip", "").ifBlank { null }

        /** 已报名人数 / 上限（`-1` 表示不限）。 */
        fun joinProgressOf(detail: JSONObject): Pair<Int?, Int?> {
            val joined = detail.optString("joinnum", "").toIntOrNull()
            val max = detail.optString("joinmaxnum", "").toIntOrNull()
            return joined to max
        }

        /** 学分配置（`listScore` 数组，每个含 `name` / `account_name` / 数值字段）。 */
        fun scoreNamesOf(detail: JSONObject): List<String> {
            val arr = detail.optJSONArray("listScore") ?: return emptyList()
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val n = o.optString("name", "").ifBlank { null } ?: continue
                val acc = o.optString("account_name", "")
                out += if (acc.isBlank()) n else "$n（$acc）"
            }
            return out
        }

        /** 签到坐标。有值说明是线下活动，配合 `address` 做展示。 */
        fun locationOf(detail: JSONObject): Pair<Double, Double>? {
            val lat = detail.optString("latitude", "").toDoubleOrNull() ?: return null
            val lng = detail.optString("longitude", "").toDoubleOrNull() ?: return null
            if (lat == 0.0 && lng == 0.0) return null
            return lat to lng
        }
    }
}
