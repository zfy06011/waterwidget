package com.water.widget.plugin.daomeng.repository

import com.water.widget.plugin.daomeng.api.ApiClient
import com.water.widget.plugin.daomeng.api.ApiEnvelope
import com.water.widget.plugin.daomeng.api.ApiOutcome
import com.water.widget.plugin.daomeng.api.ApiRequest
import com.water.widget.plugin.daomeng.api.Base
import com.water.widget.plugin.daomeng.api.ContractStatus
import com.water.widget.plugin.daomeng.api.Endpoint
import com.water.widget.plugin.daomeng.api.EndpointRegistry
import com.water.widget.plugin.daomeng.auth.SessionManager
import org.json.JSONObject

/**
 * apph5 业务仓库（DM-007 / DM-008 / DM-027 / DM-030 / DM-032 / DM-039 / DM-040）。
 *
 * ## 怎么拿到权限
 *
 * apph5 不自己登录，它从 UA 里读容器注入的凭证：
 * `dmToken/<token>/dmToken` + `dmUid/<uid>/dmUid`，同时带 `api_token` 头与 `type: 1`。
 * 所以这里直接用 [SessionManager] 里手机号登录得到的 `token` + `uid`。
 *
 * ## 验证状态（重要）
 *
 * - **路由存在**：已实测（空 POST → `-2000`，对照组 404）
 * - **鉴权机制**：来自 apph5 bundle 源码，机制确定
 * - **App token 能否通过校验**：**未验证** —— 需要一个真实账号
 *
 * 因此所有方法返回的都是**原始 JSON**，不解析成业务模型 ——
 * 字段结构没验证过，硬解会造假。
 */
class Apph5Repository(
    private val session: SessionManager,
    private val client: ApiClient = ApiClient()
) {

    sealed interface Result {
        /** 成功，`data` 是原始 JSON（字段未验证，交给调用方按需取）。 */
        data class Ok(val data: JSONObject) : Result

        /** 本地没有会话（未登录）。**不会发请求**。 */
        data object NoSession : Result

        /** 服务端判定会话失效（`-1004` / `10005` / `10007` / `401` / `4001`）。 */
        data object SessionExpired : Result

        /**
         * apph5 的 `-2000`。
         *
         * 实测：**无 token 时**它返回的就是这个码（"数据出现异常了，请重新操作。"）。
         * 与 www 的 `-2000`（风控）同码不同义，所以单独建一类，不混进风控。
         */
        data class DataException(val message: String?) : Result

        /** 其它业务码，原样带出。 */
        data class Biz(val code: String?, val message: String?) : Result

        /** 响应不是合法 JSON 或结构不符。 */
        data class Malformed(val detail: String) : Result

        /** 网络层失败。 */
        data class Network(val cause: Throwable) : Result
    }

    // ── 已实测存在、机制已还原的接口 ──

    /** DM-007 用户资料 */
    fun userInfo(): Result = call(EndpointRegistry.apph5UserInfo)

    /** DM-008 个人主页（含学分/工时/奖项摘要） */
    fun homepage(): Result = call(EndpointRegistry.apph5Homepage)

    /** DM-030 荣誉与奖项 */
    fun honors(): Result = call(EndpointRegistry.apph5Honor)

    /** DM-027 学分明细 */
    /**
     * 学分详情。
     *
     * 必填 `ruleId` —— 页面脚本里是 `e.append("ruleId", L.ruleId)`，
     * 而 `ruleId` 来自 URL query（App 侧构造链接时带进来）。
     *
     * **实测 `ruleId=1` 直接返回 `code:100`**，数据里是总学分与各分项、按学年拆分。
     * 我们没找到能列出所有 ruleId 的接口（`/api/credits/rule/list` 等一批全是 404），
     * 所以默认用 1；如果换学校/换学年规则变了，这个默认值会失效，
     * 界面上会把原始 JSON 一起给出来，方便发现。
     */
    fun creditDetail(ruleId: String = DEFAULT_RULE_ID): Result =
        call(EndpointRegistry.apph5CreditDetail, linkedMapOf("ruleId" to ruleId))

    /**
     * 成绩单统计（排名与总学分）。
     *
     * 必填 `accountTypeId`（页面脚本：`l.append("accountTypeId", a.accountTypeId)`）。
     * **实测 `accountTypeId=1` 返回 `code:100`**：`grade` / 各类排名 / `totalNumber` /
     * `activityNumber` / `locusNumber`。
     */
    fun scoreStatistics(accountTypeId: String = DEFAULT_ACCOUNT_TYPE_ID): Result =
        call(EndpointRegistry.apph5ScoreStatistics, linkedMapOf("accountTypeId" to accountTypeId))

    /**
     * 成绩单状态 / 预览（DM-033）。
     *
     * 实测 `{token, uid, accountTypeId:"1"}` → `code:100`，返回生成成绩单时要填的字段：
     * 姓名、学校、学院、学号、专业、参与次数、学分、学时、最难忘活动。
     *
     * **不返回证书号** —— 除非已经生成过成绩单。生成是写操作（`score/create`，
     * 会消耗生成次数），所以这里只读，不触发。
     */
    fun scoreDetail(accountTypeId: String = DEFAULT_ACCOUNT_TYPE_ID): Result =
        call(EndpointRegistry.apph5ScoreDetail, linkedMapOf("accountTypeId" to accountTypeId))

    /** DM-032 成绩单生成（写操作，未接入界面） */
    fun scoreCreate(): Result = call(EndpointRegistry.apph5ScoreCreate)

    /** DM-013 全国活动推荐 */
    fun nationwideActivity(): Result = call(EndpointRegistry.apph5NationwideActivity)

    /** DM-039 消息列表 */
    fun noticeList(): Result = call(EndpointRegistry.apph5NoticeList)

    /** DM-040 消息详情。参数名未验证，先传 `id`。 */
    fun noticeDetail(id: String): Result =
        call(EndpointRegistry.apph5NoticeDetail, mapOf("id" to id))

    /** 请假列表（无独立需求编号，D05 相关） */
    fun leaveList(): Result = call(EndpointRegistry.apph5LeaveList)

    // ── 核心调用 ──

    /**
     * 核心调用。
     *
     * ## `{token, uid}` 必须放进表单（2026-12-01 真账号实测）
     *
     * H5 端只把凭证放在 **UA 的 `dmToken/…/dmToken` + `api_token` 头** 里。
     * 但服务端**也认表单参数**：
     *
     * ```
     * POST /api/user/info
     *   空 / 只加 userid / 只加 userId / 只带 api_token 头 → -2000 数据出现异常
     *   form {uid, token}                                  → code:100 + 真实用户数据
     * ```
     *
     * 也就是说：**只要手机号密码登录拿到 token+uid，apph5 的学生端接口就能全部打通**，
     * 不需要浏览器扫码会话。这一点是整条链路的关键，写在方法里而不是散在调用点，
     * 免得以后有人"顺手"把它去掉。
     */
    private fun call(ep: Endpoint, form: Map<String, String> = emptyMap()): Result {
        if (ep.base != Base.APPH5) {
            return Result.Malformed("${ep.id} 不在 apph5 后端，调用方用错了仓库")
        }
        check(ep.status == ContractStatus.AUTH_REQUIRED || ep.status == ContractStatus.OBSERVED) {
            "${ep.id} 状态为 ${ep.status}，不可调用"
        }

        val (uid, token) = session.appSession() ?: return Result.NoSession

        // 凭证既走头（H5 的真实形态），也走表单（服务端同样接受，实测更可靠）
        val body = LinkedHashMap<String, String>(form.size + 2)
        body.putAll(form)
        body["token"] = token
        body["uid"] = uid

        val outcome = client.call(
            ApiRequest(
                endpoint = ep,
                form = body,
                apiToken = token,
                apiUid = uid
            )
        )
        return map(outcome)
    }

    private fun map(outcome: ApiOutcome<ApiEnvelope>): Result = when (outcome) {
        is ApiOutcome.Transport -> Result.Network(outcome.cause)
        is ApiOutcome.SessionExpired -> Result.SessionExpired
        is ApiOutcome.RiskControlled -> Result.DataException(outcome.message)
        is ApiOutcome.Malformed -> Result.Malformed(outcome.reason)
        is ApiOutcome.Biz -> Result.Biz(outcome.code, outcome.message)
        is ApiOutcome.Ok -> {
            val env = outcome.value
            val data = env.resultObject ?: jsonData(env.rawBody)
            if (data == null) {
                Result.Malformed("响应里既没有 result 也没有 data")
            } else {
                Result.Ok(data)
            }
        }
    }

    private fun jsonData(body: String): JSONObject? = runCatching {
        JSONObject(body).optJSONObject("data")
    }.getOrNull()

    companion object {
        /**
         * 学分规则的默认 id。
         *
         * 实测 `ruleId=1` 能拿到本校规则（总学分 + 分项 + 按学年拆分）。
         * 没有找到能枚举 ruleId 的接口 —— `/api/credits/rule/list`、`/info`、`/all`、
         * `/user/list`、`/config` 全是 404 —— 所以只能给一个默认值，
         * 并在界面上一并展示原始 JSON，方便规则变了的时候被发现。
         */
        const val DEFAULT_RULE_ID = "1"

        /** 成绩单统计的默认 accountTypeId，实测 1 可用。 */
        const val DEFAULT_ACCOUNT_TYPE_ID = "1"

        /** 这些接口的状态摘要，供 UI 诚实展示。 */
        fun supportedEndpoints(): List<Endpoint> = listOf(
            EndpointRegistry.apph5UserInfo,
            EndpointRegistry.apph5Homepage,
            EndpointRegistry.apph5Honor,
            EndpointRegistry.apph5CreditDetail,
            EndpointRegistry.apph5ScoreStatistics,
            EndpointRegistry.apph5ScoreCreate,
            EndpointRegistry.apph5ScoreDetail,
            EndpointRegistry.apph5NationwideActivity,
            EndpointRegistry.apph5NoticeList,
            EndpointRegistry.apph5NoticeDetail,
            EndpointRegistry.apph5LeaveList
        )
    }
}
