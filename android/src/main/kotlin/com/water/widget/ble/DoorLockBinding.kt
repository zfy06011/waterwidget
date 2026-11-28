package com.water.widget.ble

/**
 * 门锁绑定信息。
 *
 * ## 密钥来源
 *
 * 五段通信密钥全部由 [authKey] 与设备握手返回的 `srand` 运行时计算，
 * 不在此处保存任何密钥。公式见 [DoorKeyDerivation]。
 *
 * 因此本类只承载「连哪把锁、用什么凭据」的信息：认证用的 [authKey]、
 * 设备标识 [identity]、BLE 地址 [bleMac]，以及协议固定输入 [rand16Hex]。
 *
 * ## 已确认的边界
 *
 * - [rand16Hex] 与 `DoorKeyDerivation.LOGIN_KEY_HEX` 是协议约定的固定输入，
 *   不是推导产物。二者仅在同一台设备上验证过，跨设备普适性未验证。
 */
data class DoorLockBinding(
    /** 服务端 `lockDetail.deviceId`，仅用于展示与去重。 */
    val serviceDeviceId: String = "",
    /** 服务端 `lockDetail.identity`，同时也是 BLE 广播解析出的 `macid`。 */
    val identity: String,
    /** 门的可读名称，如「9号男生宿舍 5层 536」。 */
    val label: String = "",
    /** BLE MAC。App 通过它直连；老系统里它可能与 identity 不同。 */
    val bleMac: String = "",
    /** 32 字符 authKey。 */
    val authKey: String,
    /** 协议固定 IV，实测为 b4e5ee57b1891da80026e0764477ad86。 */
    val rand16Hex: String
) {
    init {
        require(identity.isNotBlank()) { "identity 不能为空" }
        require(authKey.length == 32) { "authKey 必须是 32 字符，实际 ${authKey.length}" }
        require(rand16Hex.length == 32) { "rand16 必须是 32 位十六进制" }
    }

    val displayLabel: String
        get() = label.ifBlank { "门锁 ${identity.takeLast(4)}" }
}

/**
 * 一次完整开锁会话的状态机阶段。
 *
 * 顺序严格对应真机抓包：先发首包、再发次包、收到设备信息、发身份、发开锁。
 */
enum class DoorStage {
    IDLE,
    CONNECTING,
    SUBSCRIBING,
    HANDSHAKE,
    IDENTITY,
    UNLOCKING,
    DONE,
    FAILED
}

/** 开锁失败的具体原因，用于给用户可读的提示而不是笼统的「失败」。 */
enum class DoorFailure {
    BLUETOOTH_OFF,
    PERMISSION_DENIED,
    LOCATION_OFF,
    NO_BINDING,
    DEVICE_NOT_FOUND,
    CONNECT_FAILED,
    SERVICE_NOT_FOUND,
    SUBSCRIBE_FAILED,
    WRITE_FAILED,
    HANDSHAKE_TIMEOUT,
    IDENTITY_REJECTED,
    UNLOCK_REJECTED,
    TIMEOUT,
    UNKNOWN,

    /**
     * 指令已发出但没收到门锁回执。
     *
     * 这不是「失败」：写成功只代表指令发出去了，门可能已经开了。
     * 单独一档是为了让磁贴/界面能如实显示「未知」，而不是误报成「已开门」。
     */
    UNCONFIRMED
}

/** 开锁结果。 */
sealed interface DoorOpenResult {
    /**
     * 锁已确认开启。
     *
     * @param batteryPercent 本次开锁过程中顺带拿到的门锁电量（0–100）；
     *        设备没在回执窗口内上报状态时为 null。
     */
    data class Opened(
        val elapsedMillis: Long,
        val batteryPercent: Int? = null
    ) : DoorOpenResult

    /** 已发出但未在超时内确认；不是失败，不能当失败重发。 */
    data class Unconfirmed(
        val elapsedMillis: Long,
        val batteryPercent: Int? = null
    ) : DoorOpenResult

    data class Failed(
        val reason: DoorFailure,
        val detail: String = "",
        val batteryPercent: Int? = null
    ) : DoorOpenResult
}
