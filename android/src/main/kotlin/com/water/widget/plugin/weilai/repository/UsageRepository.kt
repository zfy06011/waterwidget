package com.water.widget.plugin.weilai.repository

import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.model.StartOutcome
import com.water.widget.plugin.weilai.model.WorkMode
import com.water.widget.plugin.weilai.util.Money
import org.json.JSONArray
import org.json.JSONObject

/**
 * 设备使用与控制（文档 W06）。
 *
 * ## 会真实扣费，因此约束极严
 *
 * | 约束 | 实现 |
 * |---|---|
 * | 启动必须由用户明确发起 | 本类**没有任何自动调用**，只有 [createOrder] 一个入口 |
 * | 不得自动重复提交 | 不重试；相同 deviceCode 的并发请求在 Controller 层挡住 |
 * | 超时不能直接判失败 | 返回 [StartOutcome.Unconfirmed]，调用方必须回查订单 |
 * | 停止仅在服务端支持时开放 | 四个操作各自调用独立接口，失败即明确报错 |
 *
 * ## 实测确认的参数
 *
 * `createDrinkBathOrder` 的**最小必填字段只有 `deviceCode`**：
 * 空 body 返回「设备编码不能为空」，只传 `deviceCode` 就进入业务层
 * （返回「设备已被他人使用」）。因此价格确认的责任在客户端 ——
 * 必须先调 [workModes] 取价格给用户看。
 */
class UsageRepository(
    private val client: WeilaiApiClient,
) {

    /**
     * 查设备的可选计费模式。
     *
     * @param deviceCode 设备编码。
     * @return 模式列表，按服务端 `sortNum` 排序。
     */
    suspend fun workModes(deviceCode: String): WeilaiResult<List<WorkMode>> {
        if (deviceCode.isBlank()) {
            return WeilaiResult.Err(WeilaiError.BadRequest("设备编码为空"))
        }
        val body = JSONObject().put("deviceCode", deviceCode)
        return when (val result = client.post(WeilaiApi.WORK_MODES, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> {
                val data = result.value.opt("data") as? JSONObject
                    ?: return WeilaiResult.Ok(emptyList())
                WeilaiResult.Ok(parseWorkModes(data))
            }
        }
    }

    /**
     * 解析 `data.workModes[].workModeInfo`。
     * @param data 响应里的 `data` 对象。
     */
    internal fun parseWorkModes(data: JSONObject): List<WorkMode> {
        val array: JSONArray = data.optJSONArray("workModes") ?: return emptyList()
        val out = ArrayList<WorkMode>(array.length())
        for (index in 0 until array.length()) {
            val entry = array.optJSONObject(index) ?: continue
            val info = entry.optJSONObject("workModeInfo") ?: continue
            val id = info.opt("id")?.toString().orEmpty()
            if (id.isBlank()) continue
            out.add(
                WorkMode(
                    id = id,
                    code = info.optString("workModelCode"),
                    displayName = info.optString("workModeDisplayName").ifBlank {
                        info.optString("realWorkModelName")
                    },
                    durationMinutes = info.opt("workModeDuration")
                        ?.let { if (it is Number) it.toInt() else null },
                    priceMinor = Money.yuanToMinor(info.opt("price")),
                    sortNum = (info.opt("sortNum") as? Number)?.toInt() ?: 0,
                ),
            )
        }
        return out.sortedBy { it.sortNum }
    }

    /**
     * 创建订单。**会真实扣费。**
     *
     * 调用方必须已经向用户展示过设备与金额并获得确认。
     *
     * @param deviceCode 设备编码。
     * @param workModeId 计费模式的 `id`；不传则用服务端默认模式。
     * @return 明确成功 / 明确拒绝 / 未确认三种之一。
     */
    suspend fun createOrder(
        deviceCode: String,
        workModeId: String? = null,
    ): StartOutcome {
        if (deviceCode.isBlank()) return StartOutcome.Rejected("设备编码为空")

        val body = JSONObject().put("deviceCode", deviceCode)
        if (!workModeId.isNullOrBlank()) body.put("workModeId", workModeId)

        return when (val result = client.post(WeilaiApi.CREATE_ORDER, body)) {
            is WeilaiResult.Ok -> {
                val data = result.value.opt("data")
                val orderNo = when (data) {
                    is JSONObject -> data.optString("orderNo")
                    is String -> data
                    else -> ""
                }
                val amount = (data as? JSONObject)
                    ?.let { Money.yuanToMinor(it.opt("paidAmount")) ?: Money.yuanToMinor(it.opt("payableAmount")) }
                StartOutcome.Started(
                    orderNo = orderNo.ifBlank { "已创建" },
                    amountMinor = amount,
                )
            }
            is WeilaiResult.Err -> when (val error = result.error) {
                // 超时是「不知道结果」，不是失败。必须让调用方回查订单。
                is WeilaiError.Timeout -> StartOutcome.Unconfirmed(
                    "启动请求超时，结果未知。请先查询订单，不要重复启动",
                )
                is WeilaiError.Network -> StartOutcome.Unconfirmed(
                    "网络中断，结果未知。请先查询订单，不要重复启动",
                )
                is WeilaiError.AuthExpired -> StartOutcome.Rejected("登录已过期，请重新登录")
                is WeilaiError.BadRequest -> StartOutcome.Rejected(error.describe())
                is WeilaiError.Business -> StartOutcome.Rejected(error.describe())
                is WeilaiError.Server -> StartOutcome.Unconfirmed(
                    "服务端异常（${error.detail}），结果未知。请先查询订单",
                )
                is WeilaiError.Parse -> StartOutcome.Unconfirmed(
                    "响应无法解析，结果未知。请先查询订单",
                )
            }
        }
    }

    /**
     * 暂停或继续。
     * @param orderNo 订单号。
     */
    suspend fun pause(orderNo: String): WeilaiResult<Unit> =
        simpleOperation(WeilaiApi.PAUSE_ORDER, orderNo)

    /**
     * 完成/结束使用。
     * @param orderNo 订单号。
     */
    suspend fun complete(orderNo: String): WeilaiResult<Unit> =
        simpleOperation(WeilaiApi.COMPLETE_ORDER, orderNo)

    /**
     * 取消订单。
     * @param orderNo 订单号。
     */
    suspend fun cancel(orderNo: String): WeilaiResult<Unit> =
        simpleOperation(WeilaiApi.CANCEL_ORDER, orderNo)

    /**
     * 四个操作共用同一套参数与错误处理。
     *
     * @param path 接口路径。
     * @param orderNo 订单号。
     */
    private suspend fun simpleOperation(path: String, orderNo: String): WeilaiResult<Unit> {
        if (orderNo.isBlank()) {
            return WeilaiResult.Err(WeilaiError.BadRequest("订单号为空"))
        }
        val body = JSONObject().put("orderNo", orderNo)
        return when (val result = client.post(path, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> WeilaiResult.Ok(Unit)
        }
    }
}
