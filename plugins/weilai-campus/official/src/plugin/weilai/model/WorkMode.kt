package com.water.widget.plugin.weilai.model

/**
 * 一个可选计费模式。
 *
 * 结构示例（数值为合成数据）：`/shareDevice/workMode/selectWorkModeV2` 返回
 * `data.workModes[]`，每项含 `workModeInfo`：
 *
 * ```json
 * { "id": 10000000000000123, "workModelCode": "4",
 *   "workModeDisplayName": "单脱水", "workModeDuration": 6,
 *   "price": 0.010000, "sortNum": 8 }
 * ```
 *
 * `price` 是**元**的十进制字符串，统一换算成 [priceMinor]（分）保存。
 */
data class WorkMode(
    /** 服务端主键 id，下单时作为 `workModeId` 使用。 */
    val id: String,
    /** 模式编码，如 `4`、`1`。 */
    val code: String,
    /** 展示名，如「单脱水」「多件洗」。 */
    val displayName: String,
    /** 时长，单位分钟。 */
    val durationMinutes: Int?,
    /** 价格，单位分。null 表示服务端没给价格，不能当 0 处理。 */
    val priceMinor: Long?,
    val sortNum: Int,
) {
    /** 价格的元表示，用于显示。 */
    val priceYuan: String
        get() = priceMinor?.let { minor ->
            val yuan = minor / 100
            val cents = minor % 100
            "$yuan.${cents.toString().padStart(2, '0')}"
        } ?: "—"

    /** 时长的可读表示。 */
    val durationText: String
        get() = durationMinutes?.takeIf { it > 0 }?.let { "$it 分钟" } ?: "时长未知"
}

/**
 * 设备运行状态。
 *
 * 与 [DeviceState] 不同：那个是「设备现在能不能用」，
 * 这个是「我这一单进行到哪一步」。文档 W06 第 6.4 节要求单独建模。
 */
enum class DeviceRunState(val label: String) {
    IDLE("未开始"),
    STARTING("启动中"),
    RUNNING("进行中"),
    STOPPING("停止中"),
    COMPLETED("已完成"),
    FAILED("失败"),
    UNKNOWN("状态待确认"),
}

/**
 * 一次设备操作的最终结论。
 *
 * 单独用密封类而不是布尔值，是因为文档反复强调：
 * **超时不等于失败**，「已发出但未确认」必须自成一档。
 */
sealed interface StartOutcome {
    /** 服务端明确确认订单已创建。 */
    data class Started(val orderNo: String, val amountMinor: Long?) : StartOutcome

    /**
     * 指令已发出但没拿到明确结果（超时、网络中断）。
     *
     * 此时**不允许自动重试**，必须先回查订单状态 —— 否则会重复扣费。
     */
    data class Unconfirmed(val reason: String) : StartOutcome

    /** 服务端明确拒绝。 */
    data class Rejected(val reason: String) : StartOutcome
}
