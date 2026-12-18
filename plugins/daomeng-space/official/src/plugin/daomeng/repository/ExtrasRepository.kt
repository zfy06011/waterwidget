package com.water.widget.plugin.daomeng.repository

import com.water.widget.plugin.daomeng.api.ApiClient
import com.water.widget.plugin.daomeng.api.ApiOutcome
import com.water.widget.plugin.daomeng.api.ApiRequest
import com.water.widget.plugin.daomeng.api.Endpoint
import com.water.widget.plugin.daomeng.api.EndpointRegistry
import org.json.JSONArray
import org.json.JSONObject

/**
 * 需求文档之外的五块功能（2026-12-02 从 `apih5_calls.json` 的 159 组调用里挖出）。
 *
 * 44 条需求只覆盖了活动 / 报名 / 学分 / 部落，而 apph5 后端还有：
 *
 * | 模块 | 接口 | 实测 |
 * |---|---|---|
 * | 积分商城 | `/api/points/gift/list` | ✅ 真实礼品（书签 1300 分）|
 * | 自助打印 | `/api/printer/info` | ✅ 打印机信息 |
 * | 请假 | `/api/leave/list` | ✅ 记录列表 |
 * | 全国活动 | `/api/nationwide/…` | ✅ 用户信息 / 横幅 / 每日打卡 |
 * | 意见反馈 | `/api/feedback/suggest/type` | ✅ 四个分类 |
 *
 * 会话与其它 apph5 接口一致：form `{token, uid}` + `api_token` 头 + UA `dmToken`。
 *
 * ## 两个名字里带「签到」但要分清的东西
 *
 * - `everyday/detail` 是**全国活动自己的每日打卡**，跟学校活动现场签到无关
 * - `everyday/signin` 是执行打卡（写操作，未接入）
 *
 * 现场签到（DM-021）在 App 内扫码完成，不走任何 HTTP 接口 —— 这条结论没变。
 */
class ExtrasRepository(private val client: ApiClient = ApiClient()) {

    sealed interface Result {
        /** 列表：`rows` 原样保留。 */
        data class Rows(val rows: List<JSONObject>, val total: Int?) : Result

        /** 单个对象。 */
        data class Obj(val data: JSONObject) : Result

        /** 服务端直接返回裸数组。 */
        data class Items(val items: List<JSONObject>) : Result

        data class Biz(val code: String?, val message: String?) : Result
        data class Malformed(val detail: String) : Result
        data class Network(val cause: Throwable) : Result
    }

    /** 积分商城礼品。[rows] 每项含 `name` / `score` / `number` / `exchange`。 */
    fun pointGifts(token: String, uid: String, page: Int = 1, pageSize: Int = 20): Result =
        listResult(EndpointRegistry.apph5PointsGiftList, token, uid, page, pageSize)

    /** 积分兑换订单。 */
    fun pointOrders(token: String, uid: String, page: Int = 1, pageSize: Int = 20): Result =
        listResult(EndpointRegistry.apph5PointsOrders, token, uid, page, pageSize)

    /** 自助打印机信息（`printerAddressDto` / `useCount` / `state`）。 */
    fun printerInfo(token: String, uid: String): Result =
        objectResult(EndpointRegistry.apph5PrinterInfo, token, uid)

    /** 打印记录。 */
    fun printerJobs(token: String, uid: String, page: Int = 1, pageSize: Int = 20): Result =
        listResult(EndpointRegistry.apph5PrinterJobs, token, uid, page, pageSize)

    /** 请假记录。 */
    fun leaves(token: String, uid: String, page: Int = 1, pageSize: Int = 20): Result =
        listResult(EndpointRegistry.apph5Leave, token, uid, page, pageSize)

    /** 全国活动用户信息（含 `nationalRank` / `practiceNumber`）。 */
    fun nationwideUser(token: String, uid: String): Result =
        objectResult(EndpointRegistry.apph5NationwideUser, token, uid)

    /** 全国活动横幅（裸数组）。 */
    fun nationwideBanners(token: String, uid: String): Result =
        itemsResult(EndpointRegistry.apph5NationwideBanner, token, uid)

    /**
     * 全国活动每日打卡状态（**只读**）。
     *
     * 字段：`signInFlag` / `continuousDays` / `totalDays` / `monthDays` / `termDays`。
     * 注意这是全国活动的打卡，不是学校活动现场签到。
     */
    fun everydayStatus(token: String, uid: String): Result =
        objectResult(EndpointRegistry.apph5EverydayDetail, token, uid)

    /** 意见反馈分类（裸数组，四项）。 */
    fun feedbackTypes(token: String, uid: String): Result =
        itemsResult(EndpointRegistry.apph5FeedbackTypes, token, uid)

    /**
     * 全国行政区划三级树。
     *
     * ⚠ 实测 **214 KB**。调用方务必缓存，不要每次进页面都拉。
     */
    fun areas(token: String, uid: String): Result =
        itemsResult(EndpointRegistry.apph5Area, token, uid)

    // ── 内部 ──

    private fun baseForm(token: String, uid: String): LinkedHashMap<String, String> =
        linkedMapOf("token" to token, "uid" to uid)

    private fun listResult(
        ep: Endpoint, token: String, uid: String, page: Int, pageSize: Int
    ): Result {
        val form = baseForm(token, uid)
        form["page"] = page.coerceAtLeast(1).toString()
        form["pagesize"] = pageSize.coerceIn(1, 100).toString()
        return when (val r = send(ep, token, form)) {
            is Mapped.Bad -> r.result
            is Mapped.Ok -> {
                val data = r.data
                val arr = data?.optJSONArray("list")
                    ?: data?.optJSONArray("rows")
                    ?: r.envelopeRows
                if (arr == null) Result.Malformed("响应里没有 list / rows")
                else Result.Rows(
                    toList(arr),
                    data?.optString("total")?.toIntOrNull()
                )
            }
        }
    }

    private fun objectResult(ep: Endpoint, token: String, uid: String): Result =
        when (val r = send(ep, token, baseForm(token, uid))) {
            is Mapped.Bad -> r.result
            is Mapped.Ok -> {
                val d = r.data
                if (d == null) Result.Malformed("响应里没有 data 对象")
                else Result.Obj(d)
            }
        }

    private fun itemsResult(ep: Endpoint, token: String, uid: String): Result =
        when (val r = send(ep, token, baseForm(token, uid))) {
            is Mapped.Bad -> r.result
            is Mapped.Ok -> {
                // data 可能是裸数组，也可能包一层
                val arr = r.dataArray ?: r.data?.optJSONArray("list") ?: r.envelopeRows
                if (arr == null) Result.Malformed("响应里没有数组")
                else Result.Items(toList(arr))
            }
        }

    private sealed interface Mapped {
        class Ok(
            val data: JSONObject?,
            val dataArray: JSONArray?,
            val envelopeRows: JSONArray?
        ) : Mapped

        data class Bad(val result: Result) : Mapped
    }

    private fun send(ep: Endpoint, token: String, form: Map<String, String>): Mapped {
        if (token.isBlank()) return Mapped.Bad(Result.Malformed("缺会话 token"))
        return when (val o = client.call(
            ApiRequest(endpoint = ep, form = form, apiToken = token, apiUid = form["uid"])
        )) {
            is ApiOutcome.Ok -> {
                val raw = o.value.rawBody.trim()
                val root = runCatching { JSONObject(raw) }.getOrNull()
                val dataNode = root?.opt("data")
                Mapped.Ok(
                    data = dataNode as? JSONObject,
                    dataArray = dataNode as? JSONArray,
                    envelopeRows = o.value.rowsJson?.let {
                        runCatching { JSONArray(it) }.getOrNull()
                    }
                )
            }
            is ApiOutcome.Transport -> Mapped.Bad(Result.Network(o.cause))
            is ApiOutcome.SessionExpired -> Mapped.Bad(Result.Biz("expired", "会话失效"))
            is ApiOutcome.RiskControlled -> Mapped.Bad(Result.Biz("-2000", o.message))
            is ApiOutcome.Malformed -> Mapped.Bad(Result.Malformed(o.reason))
            is ApiOutcome.Biz -> Mapped.Bad(Result.Biz(o.code, o.message))
        }
    }

    private fun toList(a: JSONArray): List<JSONObject> {
        val out = ArrayList<JSONObject>(a.length())
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { out += it }
        return out
    }

    companion object {
        /** 礼品一行：名称 + 所需积分 + 是否可兑换。 */
        fun giftLine(row: JSONObject): String {
            val name = row.optString("name", "").ifBlank { "（未命名）" }
            val title = row.optString("title", "")
            val score = row.optString("score", "")
            val stock = row.optString("number", "")
            val parts = ArrayList<String>(3)
            if (title.isNotBlank()) parts += title
            if (score.isNotBlank()) parts += "$score 分"
            if (stock.isNotBlank()) parts += "库存 $stock"
            return name + if (parts.isEmpty()) "" else " · " + parts.joinToString(" · ")
        }

        /** 打印机状态：实测 `state=0` 表示未知/未绑定，只按原值说明。 */
        fun printerStateText(state: Int): String = when (state) {
            100 -> "可用"
            0 -> "未绑定"
            else -> "状态 $state"
        }
    }
}
