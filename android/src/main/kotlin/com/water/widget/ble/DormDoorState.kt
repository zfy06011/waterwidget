package com.water.widget.ble

import java.util.Locale
import java.util.concurrent.TimeUnit

internal enum class DormDoorAction(val label: String) {
    IDLE("开门"),
    PROCESSING("正在处理"),
    CONFIRMED("已确认"),
    UNCONFIRMED("未确认"),
    FAILED("失败")
}

/**
 * 首页门锁展示状态。动作按钮和操作时间由协调器快照决定。
 */
data class DormDoorUiState(
    /** 本地是否已有绑定。false 时开门按钮不可点，并提示去登录。 */
    val hasBinding: Boolean = false,
    /** 门锁名，例如「9号宿舍 536」。 */
    val label: String = "",
    val bluetoothReady: Boolean = false,
    val permissionGranted: Boolean = false,
    val busy: Boolean = false,
    val stage: DoorStage = DoorStage.IDLE,
    /** 最近一次结果的文案。开门开始时清空。 */
    val message: String = "",
    /** 最近一次开锁耗时，仅成功时有值。 */
    val elapsedMillis: Long? = null,
    /** 最近若干次开门的统计，用于判断 GATT 133 是否频繁。 */
    val stats: DormDoorStats = DormDoorStats(),
    /** 门锁电量文案（如「电量 30%（3 小时前）」）；从未开门时为空。 */
    val batteryText: String = "",
    /** 电量是否偏低，界面据此给出更醒目的提示。 */
    val batteryLow: Boolean = false,
    val unlockSnapshot: UnlockSnapshot? = null
) {
    internal val action: DormDoorAction
        get() {
            val snapshot = unlockSnapshot ?: return DormDoorAction.IDLE
            return when (snapshot.terminal) {
                null -> DormDoorAction.PROCESSING
                is DoorOpenResult.Opened -> DormDoorAction.CONFIRMED
                is DoorOpenResult.Unconfirmed -> DormDoorAction.UNCONFIRMED
                is DoorOpenResult.Failed -> DormDoorAction.FAILED
            }
        }

    internal val canUnlock: Boolean get() = hasBinding && action != DormDoorAction.PROCESSING
    val lastOperationAtMillis: Long? get() = unlockSnapshot?.startedAtMillis

    /** 是否需要用户在卡片上补一个动作（授权 / 打开蓝牙）。 */
    val needsPermission: Boolean get() = hasBinding && !permissionGranted

    val needsBluetooth: Boolean get() = hasBinding && permissionGranted && !bluetoothReady

    /**
     * 设置页「宿舍门禁」栏目的副标题。
     *
     * 已绑定时直接显示锁名，让用户一眼确认绑的是哪扇门；
     * 未绑定时给操作引导，而不是一句没信息量的「未绑定」。
     */
    val bindingSummary: String
        get() = if (hasBinding && label.isNotBlank()) {
            "已绑定 $label · 点击重新登录或换锁"
        } else {
            // 不承诺「登录后就能开门」：登录可能成功但该账号名下没有可用门锁。
            "手机号登录，获取名下门锁"
        }
}

/**
 * 门锁状态和操作时间的展示文案。
 */
object DormDoorText {

    fun relativeTime(operationAtMillis: Long, nowMillis: Long): String {
        val elapsed = (nowMillis - operationAtMillis).coerceAtLeast(0L)
        val hours = TimeUnit.MILLISECONDS.toHours(elapsed)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(elapsed)
        return when {
            hours > 0 -> "$hours 小时前"
            minutes > 0 -> "$minutes 分钟前"
            else -> "刚刚"
        }
    }

    fun stage(stage: DoorStage): String = when (stage) {
        DoorStage.IDLE -> ""
        DoorStage.CONNECTING -> "正在连接门锁…"
        DoorStage.SUBSCRIBING -> "正在建立安全通道…"
        DoorStage.HANDSHAKE -> "正在校验钥匙…"
        DoorStage.IDENTITY -> "正在认证身份…"
        DoorStage.UNLOCKING -> "正在开门…"
        DoorStage.DONE -> "已发送开门指令"
        DoorStage.FAILED -> "开门失败"
    }

    /** 开门成功的回执。带上真机实测的耗时，用户能判断这次是不是真开了。 */
    fun opened(elapsedMillis: Long): String = "门已打开 · 用时 ${seconds(elapsedMillis)}"

    fun seconds(elapsedMillis: Long): String =
        String.format(Locale.ROOT, "%.1f 秒", elapsedMillis / 1000.0)

    /** 失败原因。原文案与 BleDoorViewModel 保持一致，不另造一套说法。 */
    fun failure(reason: DoorFailure): String = when (reason) {
        DoorFailure.BLUETOOTH_OFF -> "蓝牙未开启"
        DoorFailure.PERMISSION_DENIED -> "缺少蓝牙权限"
        DoorFailure.LOCATION_OFF -> "请打开定位权限后重试"
        DoorFailure.NO_BINDING -> "尚未绑定门锁"
        DoorFailure.DEVICE_NOT_FOUND -> "附近没有找到这把门锁，请靠近后重试"
        DoorFailure.CONNECT_FAILED -> "连接门锁失败，请靠近后重试"
        DoorFailure.SERVICE_NOT_FOUND -> "门锁不支持当前协议"
        DoorFailure.SUBSCRIBE_FAILED -> "门锁未响应订阅请求"
        DoorFailure.WRITE_FAILED -> "向门锁发送数据失败"
        DoorFailure.HANDSHAKE_TIMEOUT -> "门锁没有响应，请靠近后重试"
        DoorFailure.IDENTITY_REJECTED -> "门锁拒绝了身份认证，可能需要重新绑定"
        DoorFailure.UNLOCK_REJECTED -> "门锁拒绝开门"
        DoorFailure.TIMEOUT -> "等待门锁响应超时"
        DoorFailure.UNKNOWN -> "开门失败，请重试"
        DoorFailure.UNCONFIRMED -> "已发出开门指令，未收到回执。先确认门是否已开"
    }

    /**
     * 卡片副标题。
     *
     * 顺序有意为之：**先报客观条件，再报历史结果**。
     * 否则关掉蓝牙后仍显示「门已打开」，会让人误以为还能再开一次。
     */
    fun subtitle(state: DormDoorUiState, compact: Boolean = false): String = when {
        !state.hasBinding -> "尚未绑定门锁，请到「我的 → 宿舍门禁」登录"
        state.action == DormDoorAction.PROCESSING ->
            stage(state.unlockSnapshot?.stage?.takeUnless { it == DoorStage.IDLE } ?: DoorStage.CONNECTING)
        state.busy -> stage(state.stage)
        !state.permissionGranted -> "需要允许「附近的设备」权限才能开门"
        !state.bluetoothReady -> "蓝牙未开启，打开后即可直接开门"
        state.message.isNotBlank() -> state.message
        else -> if (compact) "请靠近门锁" else "靠近门锁，点击右侧按钮即可开门"
    }
}
