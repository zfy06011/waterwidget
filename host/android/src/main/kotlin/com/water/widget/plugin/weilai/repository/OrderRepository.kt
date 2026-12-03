package com.water.widget.plugin.weilai.repository

import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.model.DeviceOrder
import com.water.widget.plugin.weilai.model.OrderStatus
import com.water.widget.plugin.weilai.model.PaymentStatus
import com.water.widget.plugin.weilai.util.Money
import org.json.JSONArray
import org.json.JSONObject

/**
 * 订单数据。
 *
 * ## 实测确认的分页参数
 *
 * `/shareDevice/deviceOrder/pageListForClient` 需要 **`pageNo` + `pageSize` +
 * `orderStatus`** 三个参数，缺 `orderStatus` 会返回
 * 「参数校验不通过，错误是：设备订单状态不能为空」。
 * `orderStatus` 传 `"0"` 表示全部。
 *
 * ## 状态与支付状态是两件事
 *
 * 文档第八章要求区分。服务端只给 `orderStatus`（整数）与 `payTimestamp`、
 * `isSettlement`、`refundNo`，后者用于推导支付状态，规则见
 * [PaymentStatus.fromServer]。**未观测过的 orderStatus 取值不猜**，
 * 一律 [OrderStatus.UNKNOWN]。
 */
class OrderRepository(
    private val client: WeilaiApiClient,
) {

    /** 一页订单。 */
    data class Page(
        val orders: List<DeviceOrder>,
        val total: Int,
        val page: Int,
        val pages: Int,
    )

    /**
     * 分页查历史订单。
     * @param page 从 1 开始。
     * @param pageSize 每页条数。
     * @param orderStatus 状态筛选，`"0"` 为全部。
     */
    suspend fun page(
        page: Int = 1,
        pageSize: Int = 20,
        orderStatus: String = "0",
    ): WeilaiResult<Page> {
        val body = JSONObject()
            .put("pageNo", page.coerceAtLeast(1))
            .put("pageSize", pageSize.coerceIn(1, 100))
            .put("orderStatus", orderStatus.ifBlank { "0" })
        return when (val result = client.post(WeilaiApi.ORDER_PAGE, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> {
                val data = result.value.opt("data") as? JSONObject
                    ?: return WeilaiResult.Err(WeilaiError.Parse("订单响应里没有 data"))
                val records = data.optJSONArray("records") ?: JSONArray()
                val orders = ArrayList<DeviceOrder>(records.length())
                for (index in 0 until records.length()) {
                    val raw = records.optJSONObject(index) ?: continue
                    parseOrder(raw)?.let(orders::add)
                }
                WeilaiResult.Ok(
                    Page(
                        orders = orders,
                        total = data.optInt("total", orders.size),
                        page = data.optInt("current", page),
                        pages = data.optInt("pages", 1),
                    ),
                )
            }
        }
    }

    /**
     * 欠费单。实测该接口返回 `roomDevices` 之外的另一套结构，
     * 这里只确认调用成功，不解析业务字段（未取样到欠费订单）。
     */
    suspend fun owe(): WeilaiResult<JSONObject> = client.post(WeilaiApi.ORDER_OWE)

    /**
     * 解析一笔订单。
     *
     * 服务端同时给出 `id`（Mongo ObjectId，合成示例如
     * `000000000000000000000123`）与 `orderNo`（业务单号，如
     * `1000000000000000123`）。两者用途不同：
     *  - `orderId` 取 `id`，用于接口定位；
     *  - 展示与用户沟通用 `orderNo`，用户看到的是业务单号。
     * 这里把业务单号也保留在 [DeviceOrder.orderNo]。
     *
     * @param raw 服务端单条订单。
     * @return 订单；缺少任何单号标识时返回 null（无法定位的单不展示）。
     */
    internal fun parseOrder(raw: JSONObject): DeviceOrder? {
        val orderNo = raw.optString("orderNo").ifBlank { null }
        val objectId = raw.optString("id").ifBlank { null }
        if (orderNo == null && objectId == null) return null
        val detail = raw.optJSONObject("deviceInfo")
        return DeviceOrder(
            orderId = objectId ?: orderNo!!,
            orderNo = orderNo,
            deviceId = detail?.opt("id")?.toString()?.takeIf { it != "0" && it.isNotBlank() },
            deviceName = raw.optString("deviceWorkModeName").ifBlank { null },
            deviceCode = raw.optString("deviceCode").ifBlank { null },
            orderType = raw.optString("productCategoryCode").ifBlank { null },
            // 只看**实付** `paidAmount`。
            //
            // 早先会在 paidAmount 缺失时回退到 `payableAmount`（应付）。但那样
            // 一笔「待支付/已取消」的订单会被算进「已确认消费合计」，
            // 账单直接就虚高了。实付未知就留 null，由 OrderStats 单独计数。
            amountMinor = Money.yuanToMinor(raw.opt("paidAmount")),
            status = OrderStatus.fromServer(
                // 只认精确整数：`5.9` 被 toInt() 截断成 5 会误判为已完成。
                raw.opt("orderStatus")?.let { if (it is Int) it else null },
            ),
            paymentStatus = PaymentStatus.fromServer(
                payTimestamp = raw.optLong("payTimestamp", 0L).takeIf { it > 0L },
                isSettlement = raw.opt("isSettlement")?.let { if (it is Int) it else null },
                // JSON 显式 null 经 optString() 会变成字面 "null"，必须排除。
                refundNo = raw.optString("refundNo").ifBlank { null }
                    ?.takeIf { it != "null" },
            ),
            createdAt = raw.optLong("createTimestamp", 0L).takeIf { it > 0L },
            completedAt = raw.optLong("updateTimestamp", 0L).takeIf { it > 0L },
            workModeName = raw.optString("deviceWorkModeName").ifBlank { null },
        )
    }
}
