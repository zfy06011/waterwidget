package com.water.widget.campus

import com.water.widget.ble.DoorKeyDerivation
import com.water.widget.ble.DoorLockBinding

/**
 * 把官方接口返回的 [CampusLock] 落成蓝牙开锁所需的 [DoorLockBinding]。
 *
 * ## 为什么单独一层
 *
 * 官方门锁对象里字段是「设备信息」，而开锁需要的是「协议参数」：
 *  `authKey`（32 字符）+ `identity`（16 字符）+ BLE MAC + 协议固定 `rand16`。
 * 两者字段名与校验规则都不同，混在一起写会让「哪一步失败」变得不可定位。
 *
 * ## 校验口径
 *
 * 与 [DoorLockBinding] 的 `init` 保持一致：不合格就**拒绝**，不构造出必然认证失败的绑定。
 * 拒绝原因用 [MappingResult.Rejected] 明确说出是哪一项不合格，而不是笼统的「数据错误」。
 */
object CampusLockMapper {

    /**
     * 映射结果。
     *
     * 独立成 sealed class 而不是 `DoorLockBinding?`：
     * 「没有锁」和「有锁但字段不对」是两种完全不同的处置（前者引导去绑定，
     * 后者要去后台看设备配置），不能都返回 null。
     */
    sealed class MappingResult {
        data class Ok(val binding: DoorLockBinding) : MappingResult()

        data class Rejected(val reason: String) : MappingResult()
    }

    /**
     * 映射一把锁。
     *
     * @param rand16Hex 协议固定 IV。默认取 [DoorKeyDerivation.RAND16_HEX]（已在真机验证过的常量）
     */
    fun map(
        lock: CampusLock,
        rand16Hex: String = DoorKeyDerivation.RAND16_HEX
    ): MappingResult {
        val authKey = lock.authKey.trim()
        val identity = lock.identity.trim()
        val mac = lock.bleMac.trim()

        if (authKey.length != 32) {
            return MappingResult.Rejected(
                "authKey 长度应为 32，实际 ${authKey.length}（设备：${lock.displayLabel}）"
            )
        }
        if (identity.isBlank()) {
            return MappingResult.Rejected("identity 为空（设备：${lock.displayLabel}）")
        }
        if (mac.isBlank()) {
            // 没有 MAC 也能靠广播 UUID 兜底，但那样会明显变慢且容易扫到别的锁；
            // 这里判定为「数据不完整」，让用户知道该去后台补设备信息。
            return MappingResult.Rejected(
                "缺少蓝牙 MAC（设备：${lock.displayLabel}），无法稳定连接"
            )
        }
        if (!isMacShape(mac)) {
            return MappingResult.Rejected("蓝牙 MAC 格式不对：$mac")
        }
        if (rand16Hex.length != 32) {
            return MappingResult.Rejected("协议 rand16 配置错误，长度 ${rand16Hex.length}")
        }

        return MappingResult.Ok(
            DoorLockBinding(
                serviceDeviceId = lock.deviceId,
                identity = identity,
                // 用官方给的房间信息做展示名，比「门锁 xxxx」可读
                label = lock.displayLabel,
                bleMac = mac,
                authKey = authKey,
                rand16Hex = rand16Hex
            )
        )
    }

    /** 批量映射，跳过不合格项。返回 (可用绑定, 被拒原因列表)。 */
    fun mapAll(locks: List<CampusLock>): Pair<List<DoorLockBinding>, List<String>> {
        val bindings = mutableListOf<DoorLockBinding>()
        val rejections = mutableListOf<String>()
        locks.forEach { lock ->
            when (val result = map(lock)) {
                is MappingResult.Ok -> bindings += result.binding
                is MappingResult.Rejected -> rejections += result.reason
            }
        }
        return bindings to rejections
    }

    /** `AA:BB:CC:DD:EE:FF` 形态。宽松接受大小写。 */
    private fun isMacShape(mac: String): Boolean =
        mac.matches(Regex("^[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}$"))
}
