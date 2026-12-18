package com.water.widget.plugin.daomeng.repository

import com.water.widget.plugin.daomeng.api.AppV2Client
import com.water.widget.plugin.daomeng.auth.SessionManager
import org.json.JSONObject

/**
 * 校内活动（DM-009 分类 / DM-010 列表 / DM-012 详情）—— `d=` 信封版。
 *
 * ## 这三条是 2026-12-01 才打通的
 *
 * 之前所有请求都走明文表单，网关一律回 `{"code":"00"}`，于是被误判成"路由不存在"。
 * 换成加密信封后立刻拿到真实数据。
 *
 * ## 参数不能混用
 *
 * | 接口 | 必需 | **不能带** |
 * |---|---|---|
 * | `activity/activities` | `page` | `userId`（带了就 11002） |
 * | `activity/detail` | `activityId` + `userId` 或 `jPushId` | — |
 * | `activity/label` | 无 | — |
 *
 * 这个差异是实测出来的，所以这里每个方法各自组装参数，不做统一注入。
 */
class CampusActivityRepository(
    private val session: SessionManager,
    private val client: AppV2Client = AppV2Client()
) {

    sealed interface Result {
        /** 一页活动。字段按服务端原名保留，不做重命名。 */
        data class Page(val rows: List<JSONObject>, val hasMore: Boolean) : Result

        /** 活动详情。 */
        data class Detail(val data: JSONObject) : Result

        /** 分类列表（`mid` + `name`）。 */
        data class Labels(val items: List<Label>) : Result

        /** 报名前置信息（名额 / 验证码 / 规则提示）。 */
        data class SignupInfo(val info: JoinInfo) : Result

        /**
         * 报名已提交。
         *
         * ⚠ **提交成功不等于被录取** —— 评审制活动还要管理员审核。
         * [getResult] 字段名像"是否录取"，但实际语义未确认，只作参考。
         */
        data class Submitted(val signUpId: String?, val getResult: Boolean) : Result

        /** 取消报名成功。 */
        data object Cancelled : Result

        /** 报名结果（DM-016）。 */
        data class ResultRow(val value: SignupResult) : Result

        data object NoSession : Result
        data object SessionExpired : Result
        data object NotFound : Result
        data class MissingParam(val message: String?) : Result
        data class Rejected(val message: String?) : Result
        data class Biz(val code: String, val message: String?) : Result
        data class Malformed(val detail: String) : Result
        data class Network(val detail: String) : Result
    }

    data class Label(val mid: String, val name: String)

    /** 报名前置条件，全部来自 `/v2/signup/info`。 */
    data class JoinInfo(
        val needCaptcha: Boolean,
        val openCaptcha: Boolean,
        /** 名额上限；`-1` 表示不限。 */
        val joinMaxNum: Int,
        /** 服务端给的规则提示，例如"已有固定名单"。 */
        val joinTip: String?,
        val schoolId: String?
    ) {
        fun describe(): String {
            val parts = ArrayList<String>(3)
            parts += if (joinMaxNum < 0) "名额不限" else "名额 $joinMaxNum"
            if (needCaptcha || openCaptcha) parts += "需要验证码"
            joinTip?.let { parts += it }
            return parts.joinToString(" · ")
        }
    }

    private fun device(requirePushId: Boolean = false): AppV2Client.Device? {
        val (uid, token) = session.appSession() ?: return null
        return AppV2Client.Device(
            uid = uid, token = token, version = AppV2Client.DEVICE_VERSION,
            jPushId = if (requirePushId) session.ensureJPushId() else session.jPushId().orEmpty(),
        )
    }

    /** 活动分类。参数：无（多带反而可能出错，实测 `label` 三种组合都 100，但仍按最小集发）。 */
    fun labels(): Result {
        val device = device() ?: return Result.NoSession
        return when (val outcome = client.call(ENDPOINT_LABEL, emptyMap(), device)) {
            is AppV2Client.Outcome.Ok -> {
                val array = outcome.data.optJSONArray("data") ?: outcome.envelope.optJSONArray("data")
                if (array == null) {
                    Result.Malformed("响应里没有 data 数组")
                } else {
                    val items = ArrayList<Label>(array.length())
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index) ?: continue
                        val mid = item.optString("mid", "")
                        val name = item.optString("name", "")
                        if (mid.isNotBlank() && name.isNotBlank()) items += Label(mid, name)
                    }
                    Result.Labels(items)
                }
            }
            else -> map(outcome)
        }
    }

    /**
     * 活动列表（可带筛选）。
     *
     * ⚠ **不要在这里加 `userId`** —— 实测带了就返回 11002 参数错误。
     *
     * 筛选参数是 2026-12-01 从社区实现里补全的，实测全部生效：
     *
     * | 参数 | 作用 | 实测 |
     * |---|---|---|
     * | `joinFlag` | `"1"` = 只要可报名的 | 41 条 → 只剩可报名 |
     * | `collegeFlag` | `"1"` = 本校 | 与 joinFlag 组合命中最准 |
     * | `status` / `level` / `sort` | 状态/等级/排序 | 均生效 |
     * | `keyword` | 关键词 | 生效 |
     * | `catalogId` / `catalogId2` | 分类（取 [labels] 返回的 mid） | 生效 |
     *
     * **`joinFlag="1"` + `collegeFlag="1"` 就是"本校可报名活动"** —— 实测返回 8 条，
     * 正是用户在 App 里看到的那批。
     */
    fun activities(
        page: Int = 1,
        joinableOnly: Boolean = false,
        campusOnly: Boolean = false,
        keyword: String = "",
        catalogId: String = "",
        status: String = "",
        sort: String = ""
    ): Result {
        val device = device() ?: return Result.NoSession
        val params = linkedMapOf(
            "page" to page.coerceAtLeast(1).toString(),
            "joinStartTime" to "",
            "startTime" to "",
            "endTime" to "",
            "joinEndTime" to "",
            "specialFlag" to "",
            "catalogId2" to "",
            "level" to "",
            "joinFlag" to if (joinableOnly) "1" else "",
            "collegeFlag" to if (campusOnly) "1" else "",
            "catalogId" to catalogId,
            "status" to status,
            "sort" to sort,
            "keyword" to keyword
        )
        return when (val outcome = client.call(ENDPOINT_ACTIVITIES, params, device)) {
            is AppV2Client.Outcome.Ok -> {
                val data = outcome.data.optJSONObject("data") ?: outcome.data
                val array = data.optJSONArray("list")
                    ?: return Result.Malformed("响应里没有 list 数组")
                val rows = ArrayList<JSONObject>(array.length())
                for (index in 0 until array.length()) {
                    array.optJSONObject(index)?.let { rows += it }
                }
                Result.Page(rows, data.optBoolean("haveMore", false))
            }
            else -> map(outcome)
        }
    }

    /**
     * 活动详情。
     *
     * ⚠ **必须带 `userId`**（或 `jPushId`）：只传 `activityId` 会得到 11002。
     */
    fun detail(activityId: String): Result {
        val device = device() ?: return Result.NoSession
        val params = linkedMapOf("activityId" to activityId, "userId" to device.uid)
        return when (val outcome = client.call(ENDPOINT_DETAIL, params, device)) {
            is AppV2Client.Outcome.Ok -> {
                val data = outcome.data.optJSONObject("data") ?: outcome.data
                Result.Detail(data)
            }
            else -> map(outcome)
        }
    }

    /**
     * 报名前置信息（报名窗口、名额、验证码、规则提示）。
     *
     * 实测：`{activityId, jPushId}` →
     *
     * ```
     * {"code":"100","data":{
     *    openCaptcha:false, needCaptcha:false, schoolId:418,
     *    joinMaxNum:30, joinTip:"已有固定名单",
     *    serverTimestamp:1796134647381 }}
     * ```
     *
     * 还有一类活动返回 `11111 报名未开始`，说明接口本身活着、只是窗口没开。
     *
     * ⚠ 字段名是 **`activityId`**（大写 I）；`activityid`/`id` 会变成 `-2000`。
     */
    fun signupInfo(activityId: String): Result {
        val device = device(requirePushId = true) ?: return Result.NoSession
        // 契约实测的是 `{activityId, jPushId}`：缺 jPushId 会被网关判参数错误。
        // 注意不能改成 userId —— 这条路由只认 jPushId。
        val params = linkedMapOf(
            "activityId" to activityId,
            "jPushId" to device.jPushId
        )
        return when (val outcome = client.call(ENDPOINT_SIGNUP_INFO, params, device)) {
            is AppV2Client.Outcome.Ok -> {
                val data = outcome.data.optJSONObject("data") ?: outcome.data
                Result.SignupInfo(
                    JoinInfo(
                        needCaptcha = data.optBoolean("needCaptcha", false),
                        openCaptcha = data.optBoolean("openCaptcha", false),
                        joinMaxNum = data.optInt("joinMaxNum", -1),
                        joinTip = data.optString("joinTip", "").ifBlank { null },
                        schoolId = data.optString("schoolId", "").ifBlank { null }
                    )
                )
            }
            else -> map(outcome)
        }
    }

    /**
     * 提交报名（**写操作**，会真实占用名额）。
     *
     * 2026-12-01 实测成功：
     *
     * ```
     * {activityId:"17223923", data:"[]", remark:"", useNumber:"0", jPushId}
     * → {"code":"100","data":{"getResult":false,"signUpId":"REDACTED_SIGNUP_ID"}}
     * ```
     *
     * `data` 传空数组就够，不需要社区实现里那串 `info` 对象数组。
     *
     * ⚠ 调用前必须让用户确认活动与后果；评审制活动提交后仍需审核。
     * ⚠ 失败可能返回"此活动你已经报名,不能重复报名"，按 [Result.Biz] 原样带出。
     */
    fun submit(activityId: String): Result {
        val device = device(requirePushId = true) ?: return Result.NoSession
        if (activityId.isBlank()) return Result.MissingParam("活动 id 为空")
        // 契约记录里 submit 需要 jPushId 做设备绑定；缺了会被判参数错误。
        val params = linkedMapOf(
            "activityId" to activityId,
            "data" to "[]",
            "remark" to "",
            "useNumber" to "0",
            "jPushId" to device.jPushId
        )
        return when (val outcome = client.call(ENDPOINT_SIGNUP_SUBMIT, params, device)) {
            is AppV2Client.Outcome.Ok -> {
                val data = outcome.data.optJSONObject("data") ?: outcome.data
                Result.Submitted(
                    signUpId = data.optString("signUpId", "").ifBlank { null },
                    getResult = data.optBoolean("getResult", false)
                )
            }
            else -> map(outcome)
        }
    }

    /**
     * 取消报名（**写操作**）。
     *
     * 2026-12-01 实测：只需 `signUpId`，返回 `{"code":"100"}`，
     * 随后详情里 `signUpId` 回到 `0`。
     *
     * ⚠ 取消后**不会被重新录取**，且部分活动取消会影响诚信分，调用前须用户确认。
     */
    fun cancel(signUpId: String): Result {
        val device = device() ?: return Result.NoSession
        if (signUpId.isBlank()) return Result.MissingParam("报名 id 为空")
        val params = linkedMapOf("signUpId" to signUpId)
        return when (val outcome = client.call(ENDPOINT_SIGNUP_CANCEL, params, device)) {
            is AppV2Client.Outcome.Ok -> Result.Cancelled
            else -> map(outcome)
        }
    }

    /** 活动所属部落的引用信息（来自详情里的 `tribeVo`）。 */
    data class TribeRef(
        val tribeId: String,
        val name: String?,
        val imageUrl: String?
    )

    /**
     * 报名结果（DM-016）。
     *
     * 2026-12-02 找到 `/v2/signup/result`。**它不接受任何业务参数** ——
     * 实测传 `activityId` 直接回 `11002 参数错误`；只有空参数才回数据：
     *
     * ```json
     * {"code":"100","data":{"success":false,"waitingTime":0,
     *                       "title":"","desc":"原因：请求超时","reason":""}}
     * ```
     *
     * 也就是说它是**用户级**的结果（当前账号的最近一次报名结果），
     * 不是按活动查的。所以这里不接 activityId。
     *
     * 没有结果时给的就是这个「超时」默认值 —— **不能把它当成失败**，
     * UI 文案用 [SignupResult.describe]。
     */
    fun signupResult(): Result {
        val device = device() ?: return Result.NoSession
        return when (val outcome = client.call(ENDPOINT_SIGNUP_RESULT, emptyMap(), device)) {
            is AppV2Client.Outcome.Ok -> {
                val data = outcome.data.optJSONObject("data") ?: outcome.data
                Result.ResultRow(
                    SignupResult(
                        success = data.optBoolean("success", false),
                        waitingTime = data.optString("waitingTime", "").toIntOrNull(),
                        title = data.optString("title", "").ifBlank { null },
                        desc = data.optString("desc", "").ifBlank { null },
                        reason = data.optString("reason", "").ifBlank { null }
                    )
                )
            }
            else -> map(outcome)
        }
    }

    /**
     * 报名结果的展示形态。
     *
     * 字段语义只按实测能确认的部分写：
     * - `success` 是不是中签/成功
     * - `waitingTime` 等待时长（秒？接口没写单位，**不做换算**）
     * - `title` / `desc` / `reason` 服务端给的文案
     */
    data class SignupResult(
        val success: Boolean,
        val waitingTime: Int?,
        val title: String?,
        val desc: String?,
        val reason: String?
    ) {
        /** 一句话结论。没有可识别字段时明确说"服务端没有返回明细"。 */
        fun describe(): String {
            val head = if (success) "已出结果：成功" else "尚未出结果"
            val parts = ArrayList<String>(3)
            title?.let { parts += it }
            desc?.let { parts += it }
            reason?.let { parts += "原因：$it" }
            return if (parts.isEmpty()) "$head（服务端没有返回明细）"
            else "$head —— " + parts.joinToString("；")
        }

        /** 接口没给单位，只按原值说明，不换算成分钟。 */
        fun waitingText(): String? =
            waitingTime?.takeIf { it > 0 }?.let { "等待时长：$it" }
    }

    private fun map(outcome: AppV2Client.Outcome): Result = when (outcome) {
        is AppV2Client.Outcome.Ok -> Result.Malformed("成功但无数据")
        AppV2Client.Outcome.NotFound -> Result.NotFound
        is AppV2Client.Outcome.MissingParam -> Result.MissingParam(outcome.message)
        is AppV2Client.Outcome.Rejected -> Result.Rejected(outcome.message)
        is AppV2Client.Outcome.NotStarted -> Result.Rejected(outcome.message)
        AppV2Client.Outcome.SessionExpired -> Result.SessionExpired
        is AppV2Client.Outcome.Biz -> Result.Biz(outcome.code, outcome.message)
        is AppV2Client.Outcome.Malformed -> Result.Malformed(outcome.detail)
        is AppV2Client.Outcome.Network -> Result.Network(outcome.detail)
    }

    companion object {
        const val ENDPOINT_ACTIVITIES = "/v2/activity/activities"
        const val ENDPOINT_DETAIL = "/v2/activity/detail"
        const val ENDPOINT_LABEL = "/v2/activity/label"
        const val ENDPOINT_SIGNUP_INFO = "/v2/signup/info"
        const val ENDPOINT_SIGNUP_SUBMIT = "/v2/signup/submit"
        const val ENDPOINT_SIGNUP_CANCEL = "/v2/signup/cancel"
        const val ENDPOINT_SIGNUP_RESULT = "/v2/signup/result"

        /**
         * 报名方式（`joinWay`）—— 官方文档定义。
         *
         * 来源：开放平台 `/activity/list` 字段说明
         * 「报名方式：中签制、报名制、评审制」。实测 `joinWay=3` 是评审制。
         *
         * | 方式 | 报名后 |
         * |---|---|
         * | 中签制 | 进抽签池，抽不中就清掉 |
         * | 报名制 | 先到先得，报名即占名额 |
         * | 评审制 | 等管理员审核，没通过就清掉 |
         *
         * 只有「报名制」才能说"报名成功"，另两种只能说"已提交"。
         */
        val JOIN_WAY = linkedMapOf(
            "1" to "中签制",
            "2" to "报名制",
            "3" to "评审制"
        )

        /**
         * 活动状态枚举（实测解出）。
         *
         * `/v2/activity/activities` 的 `status` 参数取这些值，
         * 各状态都能筛出 36~40 条。
         */
        val ACTIVITY_STATUS = linkedMapOf(
            "1" to "审核中",
            "2" to "规划中",
            "3" to "报名中",
            "4" to "等待中",
            "5" to "进行中",
            "6" to "已结束",
            "7" to "已取消"
        )

        /** 从一行活动里取标题，取不到返回 null，不编造。 */
        fun titleOf(row: JSONObject): String? = sequenceOf("name", "activityName", "title")
            .mapNotNull { row.optString(it, "").ifBlank { null } }.firstOrNull()

        /** 活动 id：列表里是 `aid`，详情里是 `id`/`activityId`。 */
        fun activityIdOf(row: JSONObject): String? =
            sequenceOf("aid", "activityId", "id")
                .mapNotNull { row.optString(it, "").ifBlank { null } }.firstOrNull()

        /** 状态文案。 */
        fun statusOf(row: JSONObject): String? =
            sequenceOf("statusText", "status")
                .mapNotNull { row.optString(it, "").ifBlank { null } }.firstOrNull()

        /** 展示用的一行摘要：分类 / 学分 / 时间，缺的省略。 */
        fun summaryOf(row: JSONObject): String {
            val parts = ArrayList<String>(3)
            row.optString("catalog2name", "").ifBlank { null }?.let { parts += it }
            row.optString("maxScore", "").ifBlank { null }?.let { parts += "+" + it }
            row.optString("activitytime", "").ifBlank { null }?.let { parts += it }
            return parts.joinToString(" · ")
        }

        /** 图片地址（列表接口给的是 http，统一升到 https 以免被系统拦）。 */
        fun imageOf(row: JSONObject): String? =
            row.optString("imageUrl", "").ifBlank { null }
                ?.replaceFirst("http://", "https://")

        /**
         * 从详情里取部落信息。
         *
         * 实测字段：`tribeVo = {tribeId, name, imageUrl, ...}`。
         * 没有这个字段说明活动不属于任何部落。
         *
         * 这也是部落数据的**唯一来源** —— 独立的部落接口不存在（13 个候选全 404）。
         */
        fun tribeOf(detail: JSONObject): TribeRef? {
            val vo = detail.optJSONObject("tribeVo") ?: return null
            val id = vo.optString("tribeId", "").ifBlank { null } ?: return null
            return TribeRef(
                tribeId = id,
                name = vo.optString("name", "").ifBlank { null },
                imageUrl = vo.optString("imageUrl", "").ifBlank { null }
                    ?.replaceFirst("http://", "https://")
            )
        }

        /**
         * 从活动详情里读出「我」与这个活动的关系。
         *
         * 详情接口 `code:100` 时返回 **97 个字段**，其中这几个直接表达了
         * 当前用户的报名/签到状态 —— 也就是说**「我的活动」不需要单独接口**，
         * 状态本来就在详情里：
         *
         * | 字段 | 含义 |
         * |---|---|
         * | `signUpId` | 报名 id；**0 表示没报名**，非 0 表示已报名 |
         * | `injoin` | 是否处于报名中 |
         * | `signinFlag` | 是否已签到 |
         * | `joinCanCancel` | 能否取消报名 |
         * | `canJoin` | 当前是否可报名 |
         * | `countdownText` | 倒计时文案，如"报名开始倒计时" |
         * | `joinWay` / `joinWayDesc` | 报名方式（3 = 评审制，不是先到先得） |
         * | `buttonType` | 客户端按钮状态 |
         */
        fun myStatusOf(detail: JSONObject): MyStatus {
            val signUpId = detail.optString("signUpId", "0").ifBlank { "0" }
            return MyStatus(
                joined = signUpId != "0" && signUpId.isNotBlank(),
                signUpId = if (signUpId == "0") null else signUpId,
                inJoin = detail.optBoolean("injoin", false),
                signinFlag = detail.optBoolean("signinFlag", false),
                canJoin = detail.optBoolean("canJoin", false),
                canCancel = detail.optBoolean("joinCanCancel", false),
                countdownText = detail.optString("countdownText", "").ifBlank { null },
                joinWayDesc = detail.optString("joinWayDesc", "").ifBlank { null }
                    ?.replace(Regex("\\s+"), " "),
                statusText = detail.optString("statusText", "").ifBlank { null },
                joinNum = detail.optInt("joinNum", -1).takeIf { it >= 0 },
                needCheckin = detail.optBoolean("isCheckWay", false) ||
                    detail.optBoolean("checkWay", false),
                canSetSigninCode = detail.optBoolean("canSetSiginCode", false),
                buttonType = detail.optInt("buttonType", -1),
                tribe = tribeOf(detail),
                joinWay = detail.optString("joinWay", "").ifBlank { null }
            )
        }
    }

    /**
     * 「我与这个活动」的关系，全部来自详情接口，不额外请求。
     *
     * 注意 `joined` 只代表"存在报名记录"，**不代表已录取** ——
     * 录取状态由 `passStatus` 表达（评审制活动 `joinWay=3` 尤其明显）。
     */
    data class MyStatus(
        val joined: Boolean,
        val signUpId: String?,
        val inJoin: Boolean,
        val signinFlag: Boolean,
        val canJoin: Boolean,
        val canCancel: Boolean,
        val countdownText: String?,
        val joinWayDesc: String?,
        val statusText: String?,
        val joinNum: Int?,
        /** 该活动是否需要签到（详情里的 `isCheckWay`/`checkWay`）。 */
        val needCheckin: Boolean = false,
        /** 是否有权限设置签到码。 */
        val canSetSigninCode: Boolean = false,
        /** 客户端按钮状态；进行中活动实测为 5，很可能对应"签到"按钮。 */
        val buttonType: Int = -1,
        /**
         * 所属部落。
         *
         * ⚠ **部落没有独立的 `/v2/tribe/…` 接口**（13 个候选全 404）。
         * 它是以 `tribeVo` 内嵌在活动详情里返回的 —— 这也是为什么之前
         * 一直找不到部落接口。
         */
        val tribe: TribeRef? = null,
        /**
         * 报名方式：`1` 中签制 / `2` 报名制 / `3` 评审制。
         *
         * 见 [JOIN_WAY] 的说明 —— 它决定报名后该说什么话。
         */
        val joinWay: String? = null
    ) {
        /** 报名方式的中文名。 */
        fun joinWayName(): String? = joinWay?.let { JOIN_WAY[it] }

        /**
         * 报名提交后该显示的文案。
         *
         * **只有报名制才是"报名成功"**；中签制要抽签、评审制要审核。
         * 这一条是根据官方文档的 `joinWay` 定义得出的，不能含糊。
         */
        fun submitOutcomeText(): String = when (joinWay) {
            "2" -> "报名成功"
            "1" -> "已提交，等待抽签"
            "3" -> "已提交，等待审核"
            else -> "已提交"
        }
        /** 一句话描述当前状态，给界面直接用。 */
        fun describe(): String {
            val parts = ArrayList<String>(3)
            when {
                joined -> parts += "已报名"
                canJoin -> parts += "可报名"
                else -> parts += "未报名"
            }
            if (signinFlag) parts += "已签到"
            if (canCancel) parts += "可取消"
            countdownText?.let { parts += it }
            return parts.joinToString(" · ")
        }
    }
}
