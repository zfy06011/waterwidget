package com.water.widget.plugin.weilai.model

/**
 * 常见问题（文档 W11）。
 *
 * ## 为什么只有 FAQ
 *
 * 111 条接口里没有报修提交路径，只有
 * `/shareDevice/faq/listFaqForClient`（实测 32 条）。所以 W11 的落地是：
 * 展示 FAQ + 引导用户走官方客服，**不伪造「提交成功」**。
 *
 * 字段来自反编译 `ProblemModel`：`id`、`faqCategory`、`problem`、`answer`、
 * `sortNum`、`isShow`。
 */
data class FaqItem(
    val id: String,
    /** 分类名，可能为空。 */
    val category: String?,
    /** 问题。 */
    val problem: String,
    /** 答案。 */
    val answer: String,
    val sortNum: Int,
)

/**
 * 服务时间菜单（文档 W05）。
 *
 * ## W05 为什么降级
 *
 * 服务端没有预约接口。能查到的只有「各楼栋的服务时段」，所以 W05 做成
 * **只读的服务时间展示**，不提供任何预约动作。
 *
 * 字段来自反编译 `BizServiceTimeModel`：`buildingId`、`buildingName`、
 * `serviceTimes[]`。
 */
data class ServiceTimeMenu(
    val buildingId: String,
    val buildingName: String,
    /** 服务时段文本列表，如 `["06:00-23:00"]`，原样展示。 */
    val serviceTimes: List<String>,
)

/**
 * 常用设备（文档 W07）。
 *
 * 纯本地数据：用户把常去的设备收藏起来，下次直接从这里进详情。
 * **不含任何服务端字段**，也不参与扣费逻辑 —— 收藏只是一个快捷方式，
 * 真正下单仍要重新拉取设备详情与实时状态。
 *
 * @param deviceCode 设备编码，服务端唯一标识。
 * @param deviceType 设备类型名，仅用于展示与图标。
 * @param location 收藏时的位置文本，仅用于展示（可能已过时）。
 * @param savedAt 收藏时间戳，用于排序。
 */
data class FavoriteDevice(
    val deviceCode: String,
    val deviceType: String,
    val location: String?,
    val savedAt: Long,
)
