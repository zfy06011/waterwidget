package com.water.widget.plugin.weilai.repository

import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.model.Device
import com.water.widget.plugin.weilai.model.DeviceState
import com.water.widget.plugin.weilai.model.DeviceType
import com.water.widget.plugin.weilai.model.DeviceType.Companion.toCategoryCode
import com.water.widget.plugin.weilai.model.WeilaiDeviceCatalog
import com.water.widget.plugin.weilai.util.Money
import org.json.JSONObject

/**
 * 设备数据。
 *
 * ## 实测到的数据规模
 *
 * `/shareDevice/device/listWaterDeviceForClient` 对当前账号返回
 * **225 个房间 / 3000 台设备**，序列化后 **73 MB**。直接全量放内存并序列化
 * 会 OOM。因此这里是**流式逐条解析**，只保留界面需要的字段，并把结果
 * 按房间折叠。
 *
 * ## 字段取舍
 *
 * 每台设备服务端返回 40+ 字段，其中 `imei`、`iccid`、`imsi`、`projectId`
 * 等与展示无关且属设备隐私，**不进入 [Device] 模型**。
 */
class DeviceRepository(
    private val client: WeilaiApiClient,
) {

    /**
     * 拉取某类设备。
     *
     * @param type 设备类型；[DeviceType.OTHER] 会返回空，因为服务端没有
     *   "全部设备"接口，必须按品类分别拉。
     * @param schoolId 学校 id；传入后服务端按校区过滤。
     * @param buildingId 楼栋 id；空表示不按楼栋过滤。
     * @param floorId 楼层 id；空表示不按楼层过滤。
     * @return 设备列表，已按房间顺序；失败返回分类错误。
     */
    suspend fun list(
        type: DeviceType,
        schoolId: String? = null,
        buildingId: String? = null,
        floorId: String? = null,
    ): WeilaiResult<List<Device>> {
        val path = when (type) {
            DeviceType.WASHER, DeviceType.DRYER, DeviceType.SHOE_WASHER -> WeilaiApi.LIST_WASH
            DeviceType.WATER_DISPENSER -> WeilaiApi.LIST_WATER
            DeviceType.HAIR_DRYER -> WeilaiApi.LIST_AIR
            DeviceType.SHOWER, DeviceType.OTHER -> return WeilaiResult.Ok(emptyList())
        }
        // 请求体字段名来自反编译 ReqListDeviceForClientModel：
        // `buildingId / categoryCode / floorId / schoolId / userReduceAmountRecordId`。
        //
        // 列表和楼栋接口使用同一设备类别编码，洗护类共用一个类别。
        val body = JSONObject().put("categoryCode", type.toCategoryCode())
        schoolId?.takeIf { it.isNotBlank() }?.let { body.put("schoolId", it) }
        buildingId?.takeIf { it.isNotBlank() }?.let { body.put("buildingId", it) }
        floorId?.takeIf { it.isNotBlank() }?.let { body.put("floorId", it) }

        return client.postStream(path, body, maxBytes = 96L * 1024 * 1024) { reader ->
            NearbyDeviceResponse.read(reader, type, path == WeilaiApi.LIST_WASH, ::parseDevice)
        }
    }

    /**
     * 按设备编码查单台设备。扫码走这条。
     *
     * 实测：`getByDeviceCode` 返回 44 个字段的单台设备。
     *
     * @param deviceCode 二维码里解析出的编码。
     */
    suspend fun byDeviceCode(deviceCode: String): WeilaiResult<Device> {
        if (deviceCode.isBlank()) {
            return WeilaiResult.Err(WeilaiError.BadRequest("设备编码为空"))
        }
        val body = JSONObject().put("deviceCode", deviceCode)
        return when (val result = client.post(WeilaiApi.GET_BY_DEVICE_CODE, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> {
                val data = result.value.opt("data") as? JSONObject
                    ?: return WeilaiResult.Err(WeilaiError.Parse("设备查询无数据"))
                val device = parseDevice(data)
                    ?: return WeilaiResult.Err(WeilaiError.Parse("设备字段缺失"))
                WeilaiResult.Ok(device)
            }
        }
    }


    /**
     * 解析单台设备。
     *
     * 状态判定按实测字段：`isOnline` 0/1、`isWorking` 0/1、`isAlarm` 0/1、
     * `deactivated`。**任何一项目无法判断时给 [DeviceState.UNKNOWN]**，
     * 不给 AVAILABLE —— 文档要求未知状态不得显示为可用。
     *
     * @param raw 原始 JSON。
     * @param roomName 所属房间名，用于补全位置。
     * @param expected 期望类型，用于品类编码缺失时兜底。
     */
    internal fun parseDevice(
        raw: JSONObject,
        roomName: String? = null,
        expected: DeviceType? = null,
    ): Device? {
        fun field(key: String) = raw.optString(key).trim().takeUnless { it.isEmpty() || it == "null" }
        val deviceCode = field("deviceCode") ?: field("machineCode") ?: return null

        val catCode = raw.optString("catCode").ifBlank { null }
        val type = if (catCode != null) {
            WeilaiDeviceCatalog.typeOf(catCode)
        } else {
            expected ?: DeviceType.OTHER
        }

        val building = field("buildingName")
        val floor = field("floorName")
        // 服务端没有独立的"设备名"字段（反编译确认 `DeviceListItem` 里
        // 只有 `deviceCode`/`machineCode` 标识，没有 `deviceName`）。
        // 但有一份拼好的详细地址 `addressDetailed`，比我们自己拼的
        // "楼栋 · 楼层 · 房间" 更准（它可能带单元号、区域名）。
        // 优先用它，缺失时退回自拼。
        val addressDetailed = raw.optString("addressDetailed")
            .takeIf { it.isNotBlank() && it != "null" }
        val composed = listOfNotNull(building, floor, roomName?.ifBlank { null })
            .distinct()
            .joinToString(" · ")
            .ifBlank { null }
        val location = addressDetailed ?: composed

        return Device(
            id = raw.opt("id")?.toString().orEmpty().ifEmpty { deviceCode },
            // name 保持等于 location：这是**位置描述**，不是设备名。
            // UI 上设备名一行显示编码，位置一行显示 loc，别把编码当名字重复。
            name = location ?: deviceCode,
            type = type,
            deviceCode = deviceCode,
            campusId = raw.optString("schoolId"),
            location = location,
            state = resolveState(raw),
            priceDescription = null,
            lastUpdated = raw.optLong("updateTime", 0L).takeIf { it > 0L },
            rawCatCode = catCode,
            buildingName = building,
            floorName = floor,
        )
    }

    /**
     * 从服务端字段推断设备状态。
     *
     * 判定顺序：停用 → 告警 → 离线 → 运行中 → 待机。
     * `deactivated` 实测出现 `0`（正常）与 `"启用"` 等字符串，非 0 一律视为维护。
     *
     * @param raw 原始设备 JSON。
     */
    internal fun resolveState(raw: JSONObject): DeviceState {
        if (raw.optInt("deactivated", 0) != 0) return DeviceState.MAINTENANCE
        if (raw.optInt("isAlarm", 0) != 0) return DeviceState.FAULT
        val online = raw.opt("isOnline")
        if (online == null) return DeviceState.UNKNOWN
        if (raw.optInt("isOnline", -1) == 0) return DeviceState.OFFLINE
        if (raw.optInt("isOnline", -1) != 1) return DeviceState.UNKNOWN
        return when (raw.optInt("isWorking", -1)) {
            1 -> DeviceState.BUSY
            0 -> DeviceState.AVAILABLE
            else -> DeviceState.UNKNOWN
        }
    }

    /** 供界面显示金额时复用。 */
    fun formatAmount(raw: Any?): String = Money.minorToYuanText(Money.yuanToMinor(raw))
}
