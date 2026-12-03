package com.water.widget.ble

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 把 [BleDoorTransport]（连接与收发）和 [DoorUnlockSession]（协议语义）组合成一次开锁。
 *
 * 三条硬规矩，与 HTTP 版门禁保持一致：
 *  1. 单次提交：同一时刻只允许一次开锁在跑。
 *  2. 不做乐观确认：只有收到门锁回包或写成功才算数，超时一律报「结果未确认」而非失败。
 *  3. 绑定信息缺失时立刻失败，不发任何蓝牙流量。
 */
class BleDoorUnlocker(
    private val transport: BleDoorTransport,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    /**
     * 执行一次开锁。
     *
     * @param onStage 阶段回调，用于 UI 展示「连接中 / 握手中 / 开锁中」。
     */
    suspend fun unlock(
        binding: DoorLockBinding,
        onStage: (DoorStage) -> Unit = {}
    ): DoorOpenResult = withContext(Dispatchers.IO) {
        val startedAt = clock()

        if (!transport.hasPermissions()) {
            return@withContext DoorOpenResult.Failed(
                DoorFailure.PERMISSION_DENIED,
                "需要蓝牙权限才能开门"
            )
        }
        if (!transport.isBluetoothEnabled()) {
            return@withContext DoorOpenResult.Failed(DoorFailure.BLUETOOTH_OFF, "请先打开蓝牙")
        }
        if (binding.authKey.isBlank()) {
            return@withContext DoorOpenResult.Failed(DoorFailure.NO_BINDING, "尚未绑定门锁")
        }

        try {
            onStage(DoorStage.CONNECTING)
            val connectionFailure = connectToDoor(
                mac = binding.bleMac,
                remoteDevice = transport::remoteDevice,
                scan = { mac -> transport.findDevice(mac) },
                connect = { device ->
                    onStage(DoorStage.SUBSCRIBING)
                    transport.connect(device)
                },
                onRetry = { message -> Log.w(TAG, message) }
            )
            if (connectionFailure != null) {
                Log.w(TAG, "BLE 连接结束 reason=${connectionFailure.reason}：${connectionFailure.detail}")
                return@withContext connectionFailure
            }

            val session = DoorUnlockSession(binding, clock)

            onStage(DoorStage.HANDSHAKE)
            val handshake = session.handshakePackets()
            handshake.forEachIndexed { index, packet ->
                if (!transport.write(packet)) {
                    val status = transport.lastGattStatus
                    return@withContext DoorOpenResult.Failed(
                        DoorFailure.WRITE_FAILED,
                        buildString {
                            append("握手数据第 ${index + 1}/${handshake.size} 包发送失败")
                            when {
                                status == BleDoorTransport.WRITE_REJECTED ->
                                    append("，蓝牙通道未就绪，请重试")
                                status != 0 -> append("（GATT 状态 $status）")
                            }
                        }
                    )
                }
            }

            // 设备信息回包是握手成功的凭据；拿不到就不继续，避免拿错密钥去认证。
            val deviceInfo = waitForDeviceInfo(transport, session)
                ?: return@withContext DoorOpenResult.Failed(
                    DoorFailure.HANDSHAKE_TIMEOUT,
                    "门锁没有响应握手，请靠近后重试"
                )
            if (deviceInfo.authKey.isNotBlank() && deviceInfo.authKey != binding.authKey) {
                // 锁换了或 authKey 被重置，需要重新绑定。
                return@withContext DoorOpenResult.Failed(
                    DoorFailure.IDENTITY_REJECTED,
                    "门锁密钥已变更，请重新绑定"
                )
            }

            onStage(DoorStage.IDENTITY)
            transport.drain()
            if (!transport.write(session.identityPacket())) {
                return@withContext DoorOpenResult.Failed(
                    DoorFailure.WRITE_FAILED,
                    "向门锁发送身份认证失败"
                )
            }

            onStage(DoorStage.UNLOCKING)
            if (!transport.write(session.unlockPacket())) {
                return@withContext DoorOpenResult.Failed(
                    DoorFailure.WRITE_FAILED,
                    "向门锁发送开锁指令失败"
                )
            }

            // 等业务的「开锁记录」帧。真机上 Cmd=0x8003 才是真正开锁成功的凭据；
            // 写入成功只代表指令发出去了，不等于门开了。
            val outcome = waitForUnlockRecord(transport, session)
            onStage(DoorStage.DONE)
            return@withContext if (outcome.opened) {
                DoorOpenResult.Opened(clock() - startedAt, outcome.batteryPercent)
            } else {
                // 拿不到确认只报「未确认」——不能当失败，否则用户会重复点。
                DoorOpenResult.Unconfirmed(clock() - startedAt, outcome.batteryPercent)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            DoorOpenResult.Failed(DoorFailure.PERMISSION_DENIED, "需要蓝牙权限才能开门")
        } catch (error: Exception) {
            DoorOpenResult.Failed(
                if (BleDoorTransport.isTimeout(error)) DoorFailure.TIMEOUT else DoorFailure.UNKNOWN,
                error.message.orEmpty()
            )
        } finally {
            runCatching { transport.close() }
        }
    }

    /**
     * 等待设备信息回包。中间可能穿插状态上报，跳过非 CMD_DEVICE_INFO 的包。
     */
    private suspend fun waitForDeviceInfo(
        transport: BleDoorTransport,
        session: DoorUnlockSession
    ): DoorDeviceInfo? {
        val deadline = clock() + HANDSHAKE_TIMEOUT_MILLIS
        while (clock() < deadline) {
            val packet = transport.awaitPacket(deadline - clock()) ?: return null
            val info = session.onDeviceInfo(packet)
            if (info != null) return info
        }
        return null
    }

    /**
     * 等开锁成功的业务凭据，顺带截获门锁电量。
     *
     * 真机上开锁后设备会依次回：
     *  - `Cmd=0x0002 Data=00` —— 开锁指令执行回执，`status=0` 表示成功（约 300ms）
     *  - `Cmd=0x8001`          —— 状态上报（电量），穿插出现
     *  - `Cmd=0x8003`          —— 开锁记录，带时间戳
     *
     * 收到 `0x0002 status=0` 即可判定门已开；只有写成功不算。
     *
     * 电量取自 `0x8001`：官方小程序就是在这个帧里把 `Dp_data[3]` 存成 `quantity`
     * （见 `pages/doorLock/scanOpen/index.vue`）。它原先落在 `else -> continue` 被丢掉，
     * 现在顺手带出去，用户每次开门都能看到电量，不需要额外操作。
     */
    private suspend fun waitForUnlockRecord(
        transport: BleDoorTransport,
        session: DoorUnlockSession
    ): UnlockOutcome {
        var battery: Int? = null
        val deadline = clock() + UNLOCK_ACK_TIMEOUT_MILLIS
        while (clock() < deadline) {
            val packet = transport.awaitPacket(deadline - clock()) ?: break
            val frame = session.onBusinessPacket(packet) ?: continue
            when (frame.cmd) {
                DoorFrame.CMD_DATA -> {
                    // 开锁指令回执：Data 首字节 0 表示执行成功
                    val status = frame.payload.firstOrNull()?.toInt()?.and(0xFF) ?: break
                    if (status == 0) return UnlockOutcome(opened = true, batteryPercent = battery)
                }

                DoorFrame.CMD_UNLOCK_RECORD -> {
                    if (session.parseUnlockTimestamp(frame) != null) {
                        return UnlockOutcome(opened = true, batteryPercent = battery)
                    }
                }

                DoorFrame.CMD_STATUS -> {
                    // 状态上报（电量）。解析失败不算错误，继续等真正的开锁回执。
                    session.parseBattery(frame)?.let { battery = it }
                }

                else -> continue
            }
        }
        return UnlockOutcome(opened = false, batteryPercent = battery)
    }

    /** 一次等待的结果：是否确认开启 + 顺带拿到的电量。 */
    private data class UnlockOutcome(val opened: Boolean, val batteryPercent: Int?)

    companion object {
        private const val TAG = "BleDoor"
        const val HANDSHAKE_TIMEOUT_MILLIS = 6_000L

        /** 等开锁记录的上限。真机实测约 300ms。 */
        const val UNLOCK_ACK_TIMEOUT_MILLIS = 3_000L
    }
}

private val BLE_MAC = Regex("(?:[0-9A-F]{2}:){5}[0-9A-F]{2}")

/**
 * 只在连接和订阅阶段重试。协议开始后由调用方按业务回执判定结果。
 *
 * GATT 句柄释放等待由 `BleDoorTransport.connect()` 内部负责
 * （见该函数的 `GATT_RELEASE_DELAY`），这里不重复 delay。
 */
internal suspend fun <Device : Any> connectToDoor(
    mac: String,
    remoteDevice: (String) -> Device?,
    scan: suspend (String) -> Device?,
    connect: suspend (Device) -> String?,
    onRetry: (String) -> Unit = {}
): DoorOpenResult.Failed? {
    val address = mac.uppercase().takeIf(BLE_MAC::matches)
    val directDevice = address?.let {
        try {
            remoteDevice(it)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
    val directFailure = if (directDevice != null) {
        val failure = connect(directDevice) ?: return null
        // 不再在这里额外等待：transport.connect() 内部已有 GATT 释放窗口。
        onRetry("直连失败：$failure，回退扫描")
        failure
    } else {
        null
    }

    val scannedDevice = try {
        scan(address.orEmpty())
    } catch (_: SecurityException) {
        val detail = if (directFailure == null) "需要蓝牙权限才能开门"
        else "直连失败：$directFailure。回退扫描失败：需要蓝牙权限"
        return DoorOpenResult.Failed(DoorFailure.PERMISSION_DENIED, detail)
    }
    if (scannedDevice == null) {
        return if (directFailure == null) {
            DoorOpenResult.Failed(DoorFailure.DEVICE_NOT_FOUND, "附近没有找到这把门锁，请靠近门锁后重试")
        } else {
            DoorOpenResult.Failed(DoorFailure.CONNECT_FAILED, "直连失败：$directFailure。回退扫描未找到门锁，请靠近后重试")
        }
    }
    val scannedFailure = connect(scannedDevice) ?: return null
    if (directFailure != null) {
        return DoorOpenResult.Failed(
            DoorFailure.CONNECT_FAILED,
            "直连失败：$directFailure。回退扫描后连接失败：$scannedFailure，请靠近后重试"
        )
    }

    // 原有的纯扫描路径，保留一次 GATT 重连。
    // 等待由 transport.connect() 内部的释放窗口负责，这里不再重复 delay。
    onRetry("扫描后首次连接失败：$scannedFailure，重试一次")
    val retryFailure = connect(scannedDevice) ?: return null
    return DoorOpenResult.Failed(DoorFailure.CONNECT_FAILED, "连接门锁失败（$retryFailure），请靠近后重试")
}
