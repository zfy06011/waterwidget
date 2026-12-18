package com.water.widget.plugin.weilai.model

/**
 * 设备类型。
 *
 * 这是插件内部的统一分类，**不代表服务端使用相同编号**。
 * 服务端的 `catCode` 映射见 [WeilaiDeviceCatalog]。
 */
enum class DeviceType(val label: String) {
    WASHER("洗衣机"),
    DRYER("烘干机"),
    HAIR_DRYER("吹风机"),
    WATER_DISPENSER("饮水机"),
    SHOWER("淋浴"),
    SHOE_WASHER("洗鞋机"),
    OTHER("其他设备");

    /**
     * 转成服务端 `categoryCode`。
     *
     * 实测楼栋/楼层接口要的是 `categoryCode`，取值与设备列表里的 `catCode`
     * 同一套（`C0001` 等），只是字段名不同。见 [Companion]。
     */
    companion object {
        /** 类型到 `categoryCode` 的映射，取值来自实测的 `catCode`。 */
        fun DeviceType.toCategoryCode(): String = when (this) {
            DeviceType.WASHER, DeviceType.DRYER, DeviceType.SHOE_WASHER -> "C0001"
            DeviceType.WATER_DISPENSER -> "C0005"
            DeviceType.HAIR_DRYER -> "C0003"
            DeviceType.SHOWER, DeviceType.OTHER -> "C0001"
        }
    }
}

/**
 * 当前账号档案。
 *
 * 校园来自**账号绑定**（`bindSchoolId`），不是用户选择 —— 服务端没有
 * 切换校园的接口。界面只能展示，不能提供切换。
 */
data class CampusProfile(
    val userId: String,
    val nickname: String,
    val phone: String,
    val schoolId: String,
    val schoolName: String,
    val isBound: Boolean,
    val wallet: Wallet,
)


/**
 * 设备状态。
 *
 * [UNKNOWN] 表示服务端没有给出可识别的状态 —— 界面上不得把它显示为可用。
 */
enum class DeviceState(val label: String) {
    AVAILABLE("可使用"),
    BUSY("使用中"),
    RESERVED("已预约"),
    OFFLINE("暂不可用"),
    MAINTENANCE("维护中"),
    FAULT("设备故障"),
    UNKNOWN("状态待确认"),
}

/**
 * 一台设备。
 *
 * @param deviceCode 服务端的 `deviceCode`，也是扫码拿到的设备编码。
 * @param rawCatCode 服务端原始 `catCode`，保留用于调试与类型映射。
 */
data class Device(
    val id: String,
    val name: String,
    val type: DeviceType,
    val deviceCode: String?,
    val campusId: String,
    val location: String?,
    val state: DeviceState,
    val priceDescription: String? = null,
    val lastUpdated: Long? = null,
    val rawCatCode: String? = null,
    val buildingName: String? = null,
    val floorName: String? = null,
) {
    /** 设备是否可以被本次操作使用。未知状态一律不算可用。 */
    val usable: Boolean get() = state == DeviceState.AVAILABLE
}
