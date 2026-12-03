package com.water.widget.plugin.weilai.repository

import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.model.LedgerDirection
import com.water.widget.plugin.weilai.model.LedgerEntry
import com.water.widget.plugin.weilai.model.RechargeConfig
import com.water.widget.plugin.weilai.model.RechargeOutcome
import com.water.widget.plugin.weilai.model.RechargeSettings
import com.water.widget.plugin.weilai.util.Money
import org.json.JSONArray
import org.json.JSONObject

/**
 * 钱包、充值档位与余额流水（文档 W09 / W10）。
 *
 * ## 三个接口，各自独立
 *
 * | 用途 | 接口 | body |
 * |---|---|---|
 * | 充值档位 | `getSchoolRechargeConfig` | `{id: <schoolId>}` |
 * | 创建充值单 | `rechargeOrder/create` | `{configType, originalUserId, rechargeConfigId, schoolId}` |
 * | 余额流水 | `pageListBalanceLedger` | `{pageNo, pageSize, direction}` |
 *
 * ## 充值只做到下单
 *
 * 原 App 创建充值单后跳 `/payment-center` 拉起微信/支付宝收银台。
 * 本插件**不接支付渠道**，只负责把订单建出来并给出订单号，
 * 支付必须回官方 App。这是能力边界，不是偷懒 —— 插件内嵌支付会
 * 触碰用户资金链路，而这条链路需要商户资质与回调验签，不属于插件职责。
 *
 * ## 金额精度
 *
 * `rechargeAmount`、`payAmount`、`amount` 在 Dart 侧是 `double?`（元）。
 * 全部经 [Money.yuanToMinor] 转成分的 Long；解析不了就是 null，
 * 界面显示「—」，**绝不当 0**。
 */
class WalletRepository(
    private val client: WeilaiApiClient,
) {

    /** 一页流水。 */
    data class LedgerPage(
        val entries: List<LedgerEntry>,
        val total: Int,
        val page: Int,
        val pages: Int,
    )

    // ---- W09 充值档位 ----

    /**
     * 查学校充值档位。
     *
     * @param schoolId 学校 id，取自账号档案 `CampusProfile.schoolId`。
     */
    suspend fun rechargeSettings(schoolId: String): WeilaiResult<RechargeSettings> {
        if (schoolId.isBlank()) {
            return WeilaiResult.Err(WeilaiError.BadRequest("尚未绑定校园，无法查询充值档位"))
        }
        val body = JSONObject().put("id", schoolId)
        return when (val result = client.post(WeilaiApi.RECHARGE_CONFIG, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> {
                val data = result.value.opt("data") as? JSONObject
                    ?: return WeilaiResult.Err(WeilaiError.Parse("充值配置响应里没有 data"))
                WeilaiResult.Ok(parseRechargeSettings(data))
            }
        }
    }

    /**
     * 解析充值配置。
     *
     * 服务端 `isEnableRecharge` / `hasActivity` 用 0/1 表示。
     * 档位数组字段名是 `rechargeConfigs`。
     *
     * @param data 响应 `data`。
     */
    internal fun parseRechargeSettings(data: JSONObject): RechargeSettings {
        val array: JSONArray = data.optJSONArray("rechargeConfigs") ?: JSONArray()
        val configs = ArrayList<RechargeConfig>(array.length())
        for (index in 0 until array.length()) {
            val raw = array.optJSONObject(index) ?: continue
            val id = raw.opt("id")?.toString().orEmpty()
            if (id.isBlank()) continue
            configs.add(
                RechargeConfig(
                    id = id,
                    schoolId = raw.opt("schoolId")?.toString().orEmpty(),
                    rechargeAmountMinor = Money.yuanToMinor(raw.opt("rechargeAmount")),
                    giveCoinMinor = Money.yuanToMinor(raw.opt("giveCoinAmount")),
                    payAmountMinor = Money.yuanToMinor(raw.opt("payAmount")),
                    sortNum = (raw.opt("sortNum") as? Number)?.toInt() ?: 0,
                    configType = (raw.opt("configType") as? Number)?.toInt(),
                    hasActivity = (raw.opt("hasActivity") as? Number)?.toInt() == 1,
                ),
            )
        }
        return RechargeSettings(
            schoolId = data.opt("schoolId")?.toString().orEmpty(),
            rechargeEnabled = (data.opt("isEnableRecharge") as? Number)?.toInt() == 1,
            hasActivity = (data.opt("hasActivity") as? Number)?.toInt() == 1,
            configs = configs.sortedBy { it.sortNum },
        )
    }

    /**
     * 创建充值单。**会生成真实待支付订单。**
     *
     * 调用方必须已向用户展示过档位与金额。本方法**不发起支付**，
     * 支付在官方 App 完成。
     *
     * @param config 用户选中的档位。
     * @param originalUserId 账号 `originalUserId`（不是 `id`，反编译里取的是它）。
     * @param schoolId 学校 id。
     */
    suspend fun createRecharge(
        config: RechargeConfig,
        originalUserId: String,
        schoolId: String,
    ): RechargeOutcome {
        if (originalUserId.isBlank() || schoolId.isBlank()) {
            return RechargeOutcome.Rejected("账号信息不完整，请重新登录后再试")
        }
        val configType = config.configType
            ?: return RechargeOutcome.Rejected("该档位缺少 configType，无法下单")
        val body = JSONObject()
            .put("configType", configType)
            .put("originalUserId", originalUserId)
            .put("rechargeConfigId", config.id)
            .put("schoolId", schoolId)

        return when (val result = client.post(WeilaiApi.RECHARGE_CREATE, body)) {
            is WeilaiResult.Ok -> {
                val data = result.value.opt("data")
                val orderNo = when (data) {
                    is JSONObject -> data.optString("orderNo")
                    is String -> data
                    else -> ""
                }
                RechargeOutcome.Created(orderNo.ifBlank { "已创建" })
            }
            is WeilaiResult.Err -> when (val error = result.error) {
                // 超时/断网/5xx 都可能是"已创建但没收到回执"，不得自动重试。
                is WeilaiError.Timeout -> RechargeOutcome.Unconfirmed(
                    "充值下单超时，结果未知。请回官方 App 查看待支付订单，不要重复下单",
                )
                is WeilaiError.Network -> RechargeOutcome.Unconfirmed(
                    "网络中断，结果未知。请回官方 App 查看待支付订单",
                )
                is WeilaiError.Server -> RechargeOutcome.Unconfirmed(
                    "服务端异常（${error.detail}），结果未知。请回官方 App 核对订单",
                )
                is WeilaiError.Parse -> RechargeOutcome.Unconfirmed(
                    "响应无法解析，结果未知。请回官方 App 核对订单",
                )
                is WeilaiError.AuthExpired -> RechargeOutcome.Rejected("登录已过期，请重新登录")
                is WeilaiError.BadRequest -> RechargeOutcome.Rejected(error.describe())
                is WeilaiError.Business -> RechargeOutcome.Rejected(error.describe())
            }
        }
    }

    // ---- W10 余额流水 ----

    /**
     * 分页查余额流水。
     *
     * @param page 从 1 开始。
     * @param pageSize 每页条数。
     * @param direction 方向筛选：`1` 收入、`2` 支出、`0` 全部。
     */
    suspend fun ledger(
        page: Int = 1,
        pageSize: Int = 20,
        direction: Int = 0,
    ): WeilaiResult<LedgerPage> {
        val body = JSONObject()
            .put("pageNo", page.coerceAtLeast(1))
            .put("pageSize", pageSize.coerceIn(1, 100))
            .put("direction", direction)
        return when (val result = client.post(WeilaiApi.BALANCE_LEDGER_PAGE, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> {
                val data = result.value.opt("data") as? JSONObject
                    ?: return WeilaiResult.Err(WeilaiError.Parse("流水响应里没有 data"))
                val records = data.optJSONArray("records") ?: JSONArray()
                val entries = ArrayList<LedgerEntry>(records.length())
                for (index in 0 until records.length()) {
                    val raw = records.optJSONObject(index) ?: continue
                    parseLedger(raw)?.let(entries::add)
                }
                WeilaiResult.Ok(
                    LedgerPage(
                        entries = entries,
                        total = data.optInt("total", entries.size),
                        page = data.optInt("current", page),
                        pages = data.optInt("pages", 1),
                    ),
                )
            }
        }
    }

    /**
     * 解析一条流水。
     *
     * @param raw 服务端单条流水。
     * @return 流水；缺主键时返回 null（无法定位的记录不展示）。
     */
    internal fun parseLedger(raw: JSONObject): LedgerEntry? {
        val id = raw.opt("id")?.toString().orEmpty()
        if (id.isBlank()) return null
        return LedgerEntry(
            id = id,
            tradeNo = raw.optString("tradeNo").ifBlank { null },
            changeItem = raw.optString("changeItem").ifBlank { null },
            direction = LedgerDirection.fromServer((raw.opt("direction") as? Number)?.toInt()),
            // amount 恒取绝对值：方向由 direction 表达，避免出现双重负号。
            amountMinor = Money.yuanToMinor(raw.opt("amount"))?.let { if (it < 0) -it else it },
            openBalanceMinor = Money.yuanToMinor(raw.opt("openBalance")),
            closeBalanceMinor = Money.yuanToMinor(raw.opt("closeBalance")),
            remark = raw.optString("remark").ifBlank { null },
            timestampDisplay = raw.optString("timestampDisplay").ifBlank { null },
        )
    }
}
