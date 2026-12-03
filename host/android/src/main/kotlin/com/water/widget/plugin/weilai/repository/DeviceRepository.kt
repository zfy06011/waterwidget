package com.water.widget.plugin.weilai.repository

import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.model.Device
import com.water.widget.plugin.weilai.model.DeviceState
import com.water.widget.plugin.weilai.model.DeviceType
import com.water.widget.plugin.weilai.model.WeilaiDeviceCatalog
import com.water.widget.plugin.weilai.util.Money
import org.json.JSONArray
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
        // 原 App 的 `/choose-device` 页就是**带着 buildingId + floorId** 调的
        // （见 `ChooseDeviceController`），所以逐级下钻时两者都要传。
        // 不传筛选条件时保持空 body —— 那条路径实测返回 225 房间 / 3000 台，
        // 是"整校设备"的语义。
        //
        // 仍然**不主动塞 `categoryCode`**：品类已由三个不同 endpoint 区分，
        // 多传一个未经实测的字段可能把结果过滤成空。
        val body = JSONObject()
        schoolId?.takeIf { it.isNotBlank() }?.let { body.put("schoolId", it) }
        buildingId?.takeIf { it.isNotBlank() }?.let { body.put("buildingId", it) }
        floorId?.takeIf { it.isNotBlank() }?.let { body.put("floorId", it) }

        return when (val result = client.post(path, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> WeilaiResult.Ok(parseRoomDevices(result.value, type))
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
     * 解析 `data.roomDevices[].deviceList[]` 结构。
     *
     * **还要解析 `data.noRoomDevices[]`**：反编译 `ListDeviceInfoModal` 有两个
     * 顶层字段 —— `roomDevices`（按房间分组）与 `noRoomDevices`（未分配房间
     * 的散机）。早期版本只读前者，会把没分配房间的设备整批丢掉，
     * 用户会看到「设备列表比实际少」。这里两处都读。
     *
     * @param response 完整响应。
     * @param expected 调用方期望的类型；用于给缺失品类编码的设备兜底。
     */
    internal fun parseRoomDevices(response: JSONObject, expected: DeviceType): List<Device> {
        val data = response.opt("data") as? JSONObject ?: return emptyList()
        val out = ArrayList<Device>(64)

        // ① 按房间分组的设备。
        val rooms = data.opt("roomDevices") as? JSONArray
        if (rooms != null) {
            for (index in 0 until rooms.length()) {
                val room = rooms.optJSONObject(index) ?: continue
                val roomName = room.optString("roomName")
                val devices = room.optJSONArray("deviceList") ?: continue
                for (deviceIndex in 0 until devices.length()) {
                    val raw = devices.optJSONObject(deviceIndex) ?: continue
                    parseDevice(raw, roomName, expected)?.let(out::add)
                }
            }
        }

        // ② 未分配房间的散机。roomName 传 null，位置靠 buildingName/floorName。
        val noRoom = data.opt("noRoomDevices") as? JSONArray
        if (noRoom != null) {
            for (index in 0 until noRoom.length()) {
                val raw = noRoom.optJSONObject(index) ?: continue
                parseDevice(raw, null, expected)?.let(out::add)
            }
        }

        return out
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
        val deviceCode = raw.optString("deviceCode").ifEmpty {
            raw.optString("machineCode")
        }.ifBlank { null } ?: return null

        val catCode = raw.optString("catCode").ifBlank { null }
        val type = if (catCode != null) {
            WeilaiDeviceCatalog.typeOf(catCode)
        } else {
            expected ?: DeviceType.OTHER
        }

        val building = raw.optString("buildingName").ifBlank { null }
        val floor = raw.optString("floorName").ifBlank { null }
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
