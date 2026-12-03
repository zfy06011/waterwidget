package com.water.widget.plugin.weilai.model

/**
 * 钱包余额流水的一条记录（文档 W09 / W10）。
 *
 * ## 字段来源
 *
 * 反编译 `wlxy/app/model/user/WalletModel.dart` 里的 `LedgerModel`：
 * `id`、`userId`、`tradeNo`、`changeItem`、`direction`、`amount`、
 * `openBalance`、`closeBalance`、`remark`、`timestampDisplay`。
 *
 * 金额字段在 Dart 侧声明为 `double?`，即**元**的十进制小数。
 * 这里一律用 [Money] 换算成**分**的 Long，绝不让 Double 参与累加，
 * 否则多笔求和会差钱（文档第八章硬性要求）。
 *
 * ## direction 的含义
 *
 * 服务端用整数表示收支方向。`WalletController.changeDirection` 只做
 * 界面切换，取值语义未在真机上取到样本，因此 [Direction.fromServer]
 * 对未知值返回 [Direction.UNKNOWN]，**不猜**收支方向，账单汇总时
 * 也不把 UNKNOWN 计入收入或支出。
 */
enum class LedgerDirection(val label: String) {
    /** 收入（余额增加）。 */
    INCOME("收入"),

    /** 支出（余额减少）。 */
    EXPENSE("支出"),

    /** 未观测到的方向值，汇总时不计入任何一侧。 */
    UNKNOWN("方向待确认");

    companion object {
        /**
         * 解析服务端 `direction`。
         *
         * 已知约定：`1` 表示收入、`2` 表示支出（原 App 的两档筛选）。
         * 这只是从筛选器两档推出的约定，未见真实流水样本，故同时保留
         * [UNKNOWN] 兜底。若真机取到样本与此不符，改这里一处即可。
         *
         * @param raw 服务端 `direction`。
         */
        fun fromServer(raw: Int?): LedgerDirection = when (raw) {
            1 -> INCOME
            2 -> EXPENSE
            else -> UNKNOWN
        }
    }
}

/**
 * 一条余额流水。
 *
 * @param id 记录主键。
 * @param tradeNo 交易号，可能为空。
 * @param changeItem 变动项名称，如「洗衣消费」。
 * @param direction 收支方向。
 * @param amountMinor 变动金额（分，恒为正数，方向看 [direction]）。
 * @param openBalanceMinor 变动前余额（分）。
 * @param closeBalanceMinor 变动后余额（分）。
 * @param remark 备注。
 * @param timestampDisplay 服务端直接给的展示时间文本，可能为空。
 */
data class LedgerEntry(
    val id: String,
    val tradeNo: String?,
    val changeItem: String?,
    val direction: LedgerDirection,
    val amountMinor: Long?,
    val openBalanceMinor: Long?,
    val closeBalanceMinor: Long?,
    val remark: String?,
    val timestampDisplay: String?,
) {
    /** 带符号的展示金额，如 `-0.57`；方向未知时不加符号。 */
    val signedAmountYuan: String
        get() {
            val text = MoneyText.of(amountMinor)
            return when (direction) {
                LedgerDirection.INCOME -> "+$text"
                LedgerDirection.EXPENSE -> "-$text"
                LedgerDirection.UNKNOWN -> text
            }
        }
}

/**
 * 一个充值档位。
 *
 * 来源 `RechargeConfigs`：`id`、`schoolId`、`rechargeAmount`、`giveCoinAmount`、
 * `payAmount`、`sortNum`、`status`、`hasActivity`、`configType`。
 *
 * 语义：用户付 [payAmountMinor]，到账 [rechargeAmountMinor]，额外赠送
 * [giveCoinMinor] 金币。三个金额都可能为空，为空时界面显示「—」而不是 0。
 */
data class RechargeConfig(
    val id: String,
    val schoolId: String,
    /** 到账金额（分）。 */
    val rechargeAmountMinor: Long?,
    /** 赠送金币（分）。 */
    val giveCoinMinor: Long?,
    /** 实付金额（分）。 */
    val payAmountMinor: Long?,
    val sortNum: Int,
    /** 服务端 `configType`，创建充值单时要原样回传。 */
    val configType: Int?,
    val hasActivity: Boolean,
) {
    /** 列表展示文案，如「充 10.00 得 12.00 · 实付 10.00」。 */
    val displayText: String
        get() {
            val give = giveCoinMinor ?: 0L
            val arrive = rechargeAmountMinor
            val pay = payAmountMinor
            val head = when {
                arrive != null && give > 0L ->
                    "充 ${MoneyText.of(arrive)} 赠 ${MoneyText.of(give)}"
                arrive != null -> "充值 ${MoneyText.of(arrive)}"
                else -> "充值档位"
            }
            return if (pay != null) "$head · 实付 ${MoneyText.of(pay)}" else head
        }
}

/**
 * 学校充值配置。
 *
 * @param schoolId 学校 id。
 * @param rechargeEnabled 服务端 `isEnableRecharge`，0 表示该校未开通充值。
 * @param hasActivity 是否有充值活动。
 * @param configs 档位列表，按 `sortNum` 升序。
 */
data class RechargeSettings(
    val schoolId: String,
    val rechargeEnabled: Boolean,
    val hasActivity: Boolean,
    val configs: List<RechargeConfig>,
)

/**
 * 创建充值单的结果。
 *
 * 与 W06 的设备启动同构：**超时不等于失败**，必须让用户回官方 App
 * 核对订单，避免重复下单。
 */
sealed interface RechargeOutcome {
    /** 服务端返回了订单号。支付仍需回官方 App 完成。 */
    data class Created(val orderNo: String) : RechargeOutcome

    /** 指令已发出但结果未知（超时/断网/5xx）。不得自动重试。 */
    data class Unconfirmed(val reason: String) : RechargeOutcome

    /** 服务端明确拒绝。 */
    data class Rejected(val reason: String) : RechargeOutcome
}

/**
 * 金额格式化的小工具。
 *
 * 独立成一个对象而不是直接调 `Money.minorToYuanText`，是为了让 model
 * 层不依赖 util 包的具体实现细节 —— 目前只是转调，将来换实现不影响模型。
 */
internal object MoneyText {
    /**
     * 把分格式化成两位小数的元。
     * @param minor 分；null 返回占位符 `—`。
     */
    fun of(minor: Long?): String = com.water.widget.plugin.weilai.util.Money.minorToYuanText(minor)
}
