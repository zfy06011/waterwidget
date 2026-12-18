package com.water.widget.plugin.daomeng.repository

import com.water.widget.plugin.daomeng.api.ApiClient
import com.water.widget.plugin.daomeng.api.ApiEnvelope
import com.water.widget.plugin.daomeng.api.ApiOutcome
import com.water.widget.plugin.daomeng.api.ApiRequest
import com.water.widget.plugin.daomeng.api.Endpoint
import com.water.widget.plugin.daomeng.api.EndpointRegistry
import com.water.widget.plugin.daomeng.model.PublicActivity
import com.water.widget.plugin.daomeng.model.PublicActivityPage
import com.water.widget.plugin.daomeng.util.DateUtils
import com.water.widget.plugin.daomeng.util.JsonSafe
import org.json.JSONObject

/**
 * 公开活动（DM-010 / DM-012 的匿名可用子集）。
 *
 * ## 覆盖范围，先说清楚
 *
 * 这条路能拿到的是**公开活动**（全国性、专题性，实测 41 条），
 * **不是校内活动**。校内活动列表在 `/activity/activity/` 下，
 * 2026-12-01 枚举出的 9 条路由全部返回 `token不能为空`，而 `dmkj_web_token`
 * 只能靠网页扫码拿到 —— 手机端用不了。详见 PROTOCOL.md 6.13。
 *
 * 所以这里从不假装"这是你学校的活动"：模型里没有学校字段，
 * 界面上的标题也写「公开活动」而不是「活动」。
 *
 * ## 两个后端细节
 *
 * 1. **列表响应没有 `code` 和 `success`**，只有 `rows` / `records` / `total` / `page`。
 *    信封解析靠 `rows` 数组本身。
 * 2. **`-2000` 在详情接口上是"参数错误"**，不是风控。参数名必须是 `id` ——
 *    传 `activityId` / `activityid` / `key` 都会拿到 `-2000`。
 */
class PublicActivityRepository(private val client: ApiClient = ApiClient()) {

    sealed interface Result {
        data class Page(val page: PublicActivityPage) : Result

        data class Detail(val activity: PublicActivity) : Result

        /**
         * 服务端拒绝了这次请求。
         *
         * 详情接口对"参数不对"和"活动不存在"都回 `-2000`，两者无法区分，
         * 所以这里不猜，统一叫 [Rejected] 并把原始消息带上。
         */
        data class Rejected(val message: String?) : Result

        data class Biz(val code: String?, val message: String?) : Result

        data class Malformed(val detail: String) : Result

        data class Network(val cause: Throwable) : Result
    }

    /**
     * 拉一页公开活动。
     *
     * @param page 从 1 开始。小于 1 会被夹到 1 —— 服务端对 `page=0` 的行为没测过，
     *        与其赌，不如不发。
     * @param rows 每页条数。实测 `rows` 生效（`rows=5` 返回 5 条）。
     */
    fun list(page: Int = 1, rows: Int = DEFAULT_PAGE_SIZE): Result {
        val safePage = page.coerceAtLeast(1)
        val safeRows = rows.coerceIn(1, MAX_PAGE_SIZE)

        val outcome = client.call(
            ApiRequest(
                endpoint = EndpointRegistry.publicActivityList,
                extraQuery = linkedMapOf(
                    "page" to safePage.toString(),
                    "rows" to safeRows.toString()
                )
            )
        )
        return when (outcome) {
            is ApiOutcome.Ok -> parsePage(outcome.value, safePage, safeRows)
            is ApiOutcome.Transport -> Result.Network(outcome.cause)
            is ApiOutcome.SessionExpired ->
                Result.Biz(outcome.code, "该接口匿名可用，出现会话错误说明服务端改了口径")
            is ApiOutcome.RiskControlled -> Result.Rejected(outcome.message)
            is ApiOutcome.Malformed -> Result.Malformed(outcome.reason)
            is ApiOutcome.Biz -> Result.Biz(outcome.code, outcome.message)
        }
    }

    /** 拉一个公开活动的详情。`id` 来自 [list] 的结果。 */
    fun detail(id: String): Result {
        val trimmed = id.trim()
        if (trimmed.isEmpty()) return Result.Malformed("活动 id 为空")

        val outcome = client.call(
            ApiRequest(
                endpoint = EndpointRegistry.publicActivityDetail,
                form = linkedMapOf("id" to trimmed)
            )
        )
        return when (outcome) {
            is ApiOutcome.Ok -> parseDetail(outcome.value)
            is ApiOutcome.Transport -> Result.Network(outcome.cause)
            is ApiOutcome.SessionExpired ->
                Result.Biz(outcome.code, "该接口匿名可用，出现会话错误说明服务端改了口径")
            is ApiOutcome.RiskControlled -> Result.Rejected(outcome.message)
            is ApiOutcome.Malformed -> Result.Malformed(outcome.reason)
            is ApiOutcome.Biz -> Result.Biz(outcome.code, outcome.message)
        }
    }

    // ── 解析 ──

    private fun parsePage(env: ApiEnvelope, requestedPage: Int, requestedRows: Int): Result {
        val root = runCatching { JSONObject(env.rawBody) }.getOrNull()
            ?: return Result.Malformed("响应不是 JSON 对象")
        val rows = root.optJSONArray("rows")
            ?: return Result.Malformed("响应里没有 rows 数组")

        val items = ArrayList<PublicActivity>(rows.length())
        for (i in 0 until rows.length()) {
            val item = rows.optJSONObject(i) ?: continue
            val activity = toActivity(item) ?: continue
            items += activity
        }

        // records 是总条数，total 是总页数。两者都可能缺失，缺失时按已拿到的推算 ——
        // 但推算结果只用于"有没有下一页"，不对外宣称是服务端的数字。
        val totalRecords = JsonSafe.intOrNull(root, "records") ?: items.size
        val totalPages = JsonSafe.intOrNull(root, "total")
            ?: if (items.isEmpty()) 0 else ((totalRecords + requestedRows - 1) / requestedRows)
        val serverPage = JsonSafe.intOrNull(root, "page") ?: requestedPage

        return Result.Page(
            PublicActivityPage(
                items = items,
                page = serverPage,
                totalPages = totalPages,
                totalRecords = totalRecords,
                pageSize = requestedRows
            )
        )
    }

    private fun parseDetail(env: ApiEnvelope): Result {
        val data = env.resultObject ?: jsonObject(env.rawBody)
        if (data == null) return Result.Malformed("响应里没有 result 对象")
        val activity = toActivity(data) ?: return Result.Malformed("result 缺少 id 或活动名")
        return Result.Detail(activity)
    }

    /**
     * 列表行与详情共用一套字段名（实测两边一致，详情多几个）。
     * `id` 或 `activityName` 缺失就认为这条数据不可用，不补空串。
     */
    private fun toActivity(obj: JSONObject): PublicActivity? {
        val id = JsonSafe.text(obj, "id") ?: return null
        val title = JsonSafe.text(obj, "activityName") ?: return null
        val startText = JsonSafe.text(obj, "startDateStr")
        val endText = JsonSafe.text(obj, "endDateStr")
        return PublicActivity(
            id = id,
            title = title,
            cover = JsonSafe.text(obj, "activityCover"),
            summary = JsonSafe.text(obj, "activityAbstract"),
            descriptionHtml = JsonSafe.text(obj, "description"),
            startText = startText,
            endText = endText,
            startAt = DateUtils.parseEpoch(startText),
            endAt = DateUtils.parseEpoch(endText),
            type = JsonSafe.text(obj, "activityType"),
            raw = JsonSafe.flatten(obj)
        )
    }

    private fun jsonObject(body: String): JSONObject? = runCatching {
        JSONObject(body).optJSONObject("result")
    }.getOrNull()

    companion object {
        const val DEFAULT_PAGE_SIZE = 20

        /** 服务端没声明上限，客户端自己夹一个，避免一次要几千条。 */
        const val MAX_PAGE_SIZE = 50

        /** 页面是否可用（全部匿名，恒为 true，留作回归哨兵）。 */
        fun available(): Boolean =
            EndpointRegistry.publicActivityList.status ==
                com.water.widget.plugin.daomeng.api.ContractStatus.OBSERVED &&
                EndpointRegistry.publicActivityDetail.status ==
                com.water.widget.plugin.daomeng.api.ContractStatus.OBSERVED

        /** 供测试与文档引用。 */
        fun endpoints(): List<Endpoint> = listOf(
            EndpointRegistry.publicActivityList,
            EndpointRegistry.publicActivityDetail
        )
    }
}
