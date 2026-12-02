package com.water.widget.plugin.weilai.repository

import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.model.Device
import com.water.widget.plugin.weilai.model.DeviceState
import com.water.widget.plugin.weilai.model.WorkMode

/**
 * 设备详情（文档 W04）。
 *
 * 把「查设备 → 查模式 → 组成详情」这条链收在一起。
 * 单独成类是因为详情页要同时展示设备本身和它的计费模式，
 * 而这两次请求的失败要能分开处理：设备查不到就没必要再查模式。
 */
class DeviceDetailRepository(
    private val devices: DeviceRepository,
    private val usage: UsageRepository,
) {

    /** 设备详情。 */
    data class Detail(
        val device: Device,
        val workModes: List<WorkMode>,
        /** 模式查询是否成功。失败时 [workModes] 为空，但设备信息仍然可用。 */
        val modesLoaded: Boolean,
        /** 模式查询的失败原因；成功时为 null。 */
        val modesError: String?,
    )

    /**
     * 按设备编码取详情。
     *
     * 设备本身查不到时直接返回错误；设备查到了但模式查询失败时，
     * **仍然返回详情**（[modesError] 非空），因为设备位置、状态这些
     * 信息不该被计费接口的故障连累 —— 这是文档 W12「每种数据独立刷新」的要求。
     *
     * @param deviceCode 设备编码。
     */
    suspend fun detail(deviceCode: String): WeilaiResult<Detail> {
        val device = when (val result = devices.byDeviceCode(deviceCode)) {
            is WeilaiResult.Err -> return result
            is WeilaiResult.Ok -> result.value
        }

        return when (val modes = usage.workModes(deviceCode)) {
            is WeilaiResult.Ok -> WeilaiResult.Ok(
                Detail(
                    device = device,
                    workModes = modes.value,
                    modesLoaded = true,
                    modesError = null,
                ),
            )
            is WeilaiResult.Err -> WeilaiResult.Ok(
                Detail(
                    device = device,
                    workModes = emptyList(),
                    modesLoaded = false,
                    modesError = modes.error.describe(),
                ),
            )
        }
    }

    /**
     * 能否发起使用。
     *
     * 只有设备明确处于 [DeviceState.AVAILABLE] 才允许 —— 未知状态一律不允许，
     * 这是文档「状态未知不得默认显示可用」的直接落地。
     *
     * @param device 设备。
     */
    fun canStart(device: Device): Boolean = device.state == DeviceState.AVAILABLE

    /**
     * 不能发起时的原因，用于界面提示。
     * @param device 设备。
     */
    fun startBlockReason(device: Device): String? = when (device.state) {
        DeviceState.AVAILABLE -> null
        DeviceState.BUSY -> "设备正在使用中"
        DeviceState.OFFLINE -> "设备离线，暂时无法使用"
        DeviceState.FAULT -> "设备故障，请联系管理员"
        DeviceState.MAINTENANCE -> "设备维护中"
        DeviceState.RESERVED -> "设备已被预约"
        DeviceState.UNKNOWN -> "设备状态未知，请稍后刷新"
    }

    /** 空结果构造，便于界面在无数据时使用。 */
    fun empty(deviceCode: String): WeilaiResult.Err =
        WeilaiResult.Err(WeilaiError.BadRequest("设备 $deviceCode 不存在"))
}
