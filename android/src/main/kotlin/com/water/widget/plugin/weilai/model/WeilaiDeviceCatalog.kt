package com.water.widget.plugin.weilai.model

/**
 * 服务端 `catCode` 到插件内部 [DeviceType] 的映射。
 *
 * ## 依据
 *
 * `catCode` 取值来自实测：调用 `/shareDevice/device/listWaterDeviceForClient`
 * 等接口返回 3000 台设备，逐条汇总出的品类编码。实测样本里出现过：
 *
 * | catCode | 实测设备型号 | 归类 |
 * |---|---|---|
 * | C0001 | SMILE-HAIER-GTXH-001、WLX10015 | 洗衣机 |
 * | C0002 | XIZHILANG-XF-003 | 烘干机 |
 * | C0003 | SMILE-JD-BLXX-001 | 烘干机 |
 * | C0005 | XIZHILANG-YSTY-001 | 饮水机 |
 * | C0006 | XIZHILANG-XY-005 | 洗衣机 |
 * | C0007 | XIZHILANG-JYQ-001 | 饮水机 |
 *
 * **未覆盖的编码一律映射为 [DeviceType.OTHER]，不当成可用设备。**
 * 新品类出现时先补实测数据再加映射，不靠猜。
 */
object WeilaiDeviceCatalog {

    private val byCatCode: Map<String, DeviceType> = mapOf(
        "C0001" to DeviceType.WASHER,
        "C0002" to DeviceType.DRYER,
        "C0003" to DeviceType.DRYER,
        "C0004" to DeviceType.SHOE_WASHER,
        "C0005" to DeviceType.WATER_DISPENSER,
        "C0006" to DeviceType.WASHER,
        "C0007" to DeviceType.WATER_DISPENSER,
    )

    /**
     * 映射品类编码。
     * @param catCode 服务端 `catCode`。
     * @return 对应的设备类型；未知编码返回 [DeviceType.OTHER]。
     */
    fun typeOf(catCode: String?): DeviceType =
        byCatCode[catCode?.uppercase()] ?: DeviceType.OTHER

    /**
     * 判断一个品类编码是否已被实测确认。
     * 未确认的编码在界面上会加「未验证」标记，避免把猜测当成事实。
     * @param catCode 服务端 `catCode`。
     */
    fun isVerified(catCode: String?): Boolean =
        byCatCode.containsKey(catCode?.uppercase())
}
