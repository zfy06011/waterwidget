package com.water.widget.plugin.weilai.repository

import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.model.DeviceType
import com.water.widget.plugin.weilai.model.DeviceType.Companion.toCategoryCode
import com.water.widget.plugin.weilai.model.FaqItem
import com.water.widget.plugin.weilai.model.ServiceTimeMenu
import org.json.JSONArray
import org.json.JSONObject

/**
 * 帮助与报修、服务时间（文档 W11 / W05）。
 *
 * ## W11 的能力边界
 *
 * 服务端只有 FAQ 查询，没有报修提交。所以这里**只做两件事**：
 * 拉 FAQ、给官方客服入口。界面不得出现「提交报修」按钮，
 * 因为没有接口能承接它 —— 点了只能伪造成功，那是欺骗用户。
 *
 * ## W05 的能力边界
 *
 * 没有预约接口。这里只查「各楼栋服务时段」和「单台设备是否在服务时间内」，
 * 结果**只读展示**。原 App 的预约状态机在本版本无法实现。
 */
class SupportRepository(
    private val client: WeilaiApiClient,
) {

    /**
     * 拉常见问题。
     *
     * 反编译里 body 是 `{category: <参数>, isShow: 2}`。`category` 在
     * 调用处传入，实测可传空串拿到全部。`isShow: 2` 是服务端固定的
     * 「显示」筛选值，照抄。
     *
     * @param category 分类筛选，空串表示全部。
     */
    suspend fun faq(category: String = ""): WeilaiResult<List<FaqItem>> {
        val body = JSONObject()
            .put("category", category)
            .put("isShow", 2)
        return when (val result = client.post(WeilaiApi.FAQ, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> WeilaiResult.Ok(parseFaq(result.value))
        }
    }

    /**
     * 解析 FAQ 列表。响应 `data` 是数组。
     * @param response 完整响应。
     */
    internal fun parseFaq(response: JSONObject): List<FaqItem> {
        val array: JSONArray = response.opt("data") as? JSONArray ?: return emptyList()
        val out = ArrayList<FaqItem>(array.length())
        for (index in 0 until array.length()) {
            val raw = array.optJSONObject(index) ?: continue
            val id = raw.opt("id")?.toString().orEmpty()
            val problem = raw.optString("problem")
            // 没有问题文本的条目对用户无意义，直接丢弃，不占位。
            if (id.isBlank() || problem.isBlank()) continue
            out.add(
                FaqItem(
                    id = id,
                    category = raw.optString("faqCategory").ifBlank { null },
                    problem = problem,
                    answer = raw.optString("answer"),
                    sortNum = (raw.opt("sortNum") as? Number)?.toInt() ?: 0,
                ),
            )
        }
        return out.sortedBy { it.sortNum }
    }

    /**
     * 按楼栋查服务时段。
     *
     * 反编译 body：`{catCode: <品类编码>, schoolId: <学校id>}`。
     * 注意这里字段名是 `catCode`（不是楼栋接口用的 `categoryCode`）——
     * 两个接口字段名不一致是服务端的实际情况，照抄源码。
     *
     * @param schoolId 学校 id。
     * @param type 设备类型，用于推导 `catCode`。
     */
    suspend fun serviceTimes(
        schoolId: String,
        type: DeviceType,
    ): WeilaiResult<List<ServiceTimeMenu>> {
        if (schoolId.isBlank()) {
            return WeilaiResult.Err(WeilaiError.BadRequest("尚未绑定校园"))
        }
        val body = JSONObject()
            .put("catCode", type.toCategoryCode())
            .put("schoolId", schoolId)
        return when (val result = client.post(WeilaiApi.SERVICE_TIME_MENU, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> WeilaiResult.Ok(parseServiceTimes(result.value))
        }
    }

    /**
     * 解析服务时段列表。响应 `data` 是数组。
     * @param response 完整响应。
     */
    internal fun parseServiceTimes(response: JSONObject): List<ServiceTimeMenu> {
        val array: JSONArray = response.opt("data") as? JSONArray ?: return emptyList()
        val out = ArrayList<ServiceTimeMenu>(array.length())
        for (index in 0 until array.length()) {
            val raw = array.optJSONObject(index) ?: continue
            val buildingId = raw.opt("buildingId")?.toString().orEmpty()
            if (buildingId.isBlank()) continue
            val times = raw.optJSONArray("serviceTimes")
            val list = ArrayList<String>(times?.length() ?: 0)
            if (times != null) {
                for (timeIndex in 0 until times.length()) {
                    val text = times.optString(timeIndex)
                    if (text.isNotBlank()) list.add(text)
                }
            }
            out.add(
                ServiceTimeMenu(
                    buildingId = buildingId,
                    buildingName = raw.optString("buildingName").ifBlank { buildingId },
                    serviceTimes = list,
                ),
            )
        }
        return out
    }

    /**
     * 单台设备当前是否在服务时间内。
     *
     * 服务端返回 `data` 是 bool。**返回值缺失时按「未知」处理**，
     * 用 null 表示，调用方不得把 null 当成「可以启动」。
     *
     * @param deviceCode 设备编码。
     */
    suspend fun checkServiceTime(deviceCode: String): WeilaiResult<Boolean?> {
        if (deviceCode.isBlank()) {
            return WeilaiResult.Err(WeilaiError.BadRequest("设备编码为空"))
        }
        val body = JSONObject().put("deviceCode", deviceCode)
        return when (val result = client.post(WeilaiApi.CHECK_SERVICE_TIME, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> {
                val data = result.value.opt("data")
                WeilaiResult.Ok(
                    when (data) {
                        is Boolean -> data
                        is String -> when (data.lowercase()) {
                            "true" -> true
                            "false" -> false
                            else -> null
                        }
                        else -> null
                    },
                )
            }
        }
    }

    /** 官方客服入口。服务端没有报修接口，W11 只能引导到这里。 */
    fun officialSupportHint(): String =
        "服务端未提供在线报修接口。设备故障请联系楼栋管理员或蔚来校园官方客服" +
            "（App 内「我的-客服」入口），并说明设备编码。"
}
