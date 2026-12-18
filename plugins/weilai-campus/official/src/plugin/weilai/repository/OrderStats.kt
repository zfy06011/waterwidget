package com.water.widget.plugin.weilai.repository

import com.water.widget.plugin.weilai.model.DeviceOrder
import com.water.widget.plugin.weilai.model.OrderStatus

/**
 * 账单与消费统计（文档 W10）。
 *
 * ## 为什么是纯函数
 *
 * 统计不需要新接口：订单分页接口已经返回每笔的金额、设备、状态、时间。
 * 把汇总做成不依赖网络与 Android 的纯函数，才能用单元测试把
 * 「不丢分、不把未知金额当 0、不把未知状态算成已完成」这几条钉死。
 *
 * ## 三条硬规则
 *
 * 1. **金额只用分累加**（Long），全程不碰 Double。
 * 2. **金额未知（null）的订单不计入总额**，但计入 [BillSummary.unknownAmountCount]，
 *    界面必须把这个数字显示出来，否则用户会以为总额是完整的。
 * 3. **状态未知的订单不算已完成**，单独计入 [BillSummary.unknownStatusCount]。
 */
object OrderStats {

    /**
     * 账单汇总。
     *
     * @param orderCount 参与统计的订单数。
     * @param totalMinor 已确认金额合计（分）。
     * @param completedCount 已完成订单数。
     * @param unknownAmountCount 金额未知的订单数。
     * @param unknownStatusCount 状态未知的订单数。
     * @param byDevice 按设备编码聚合的金额，key 为设备编码。
     * @param byDay 按自然日聚合的金额，key 为 `yyyy-MM-dd`。
     */
    data class BillSummary(
        val orderCount: Int = 0,
        val totalMinor: Long = 0L,
        val completedCount: Int = 0,
        val unknownAmountCount: Int = 0,
        val unknownStatusCount: Int = 0,
        val byDevice: Map<String, Long> = emptyMap(),
        val byDay: Map<String, Long> = emptyMap(),
    ) {
        /** 总额的元文本。 */
        val totalYuan: String
            get() = com.water.widget.plugin.weilai.util.Money.minorToYuanText(totalMinor)
    }

    /**
     * 汇总一组订单。
     *
     * @param orders 订单列表（可以是分页拉到的任意子集）。
     * @param dayKey 把时间戳转成自然日 key；默认按设备本地时区取日期。
     */
    fun summarize(
        orders: List<DeviceOrder>,
        dayKey: (Long) -> String = ::defaultDayKey,
    ): BillSummary {
        var total = 0L
        var completed = 0
        var unknownAmount = 0
        var unknownStatus = 0
        val byDevice = LinkedHashMap<String, Long>()
        val byDay = LinkedHashMap<String, Long>()

        for (order in orders) {
            val amount = order.amountMinor
            if (amount == null) {
                unknownAmount++
            } else {
                total += amount
                order.deviceCode?.takeIf { it.isNotBlank() }?.let { code ->
                    byDevice[code] = (byDevice[code] ?: 0L) + amount
                }
                order.createdAt?.let { created ->
                    val key = dayKey(created)
                    byDay[key] = (byDay[key] ?: 0L) + amount
                }
            }
            when (order.status) {
                OrderStatus.COMPLETED -> completed++
                OrderStatus.UNKNOWN -> unknownStatus++
                else -> Unit
            }
        }

        return BillSummary(
            orderCount = orders.size,
            totalMinor = total,
            completedCount = completed,
            unknownAmountCount = unknownAmount,
            unknownStatusCount = unknownStatus,
            byDevice = byDevice,
            byDay = byDay,
        )
    }

    /**
     * 时间戳 → `yyyy-MM-dd`。
     *
     * 用 `java.time` 在设备默认时区换算。放这里而不是界面层，
     * 是为了让测试可以注入固定 [java.time.ZoneId] 之外的替代实现。
     *
     * @param epochMillis 毫秒时间戳。
     */
    fun defaultDayKey(epochMillis: Long): String {
        val instant = java.time.Instant.ofEpochMilli(epochMillis)
        val date = instant.atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return date.toString()
    }
}
