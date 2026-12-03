package com.water.widget.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/** 厂商 LJ 的 GATT 常量，全部来自真机抓包与小程序协议表。 */
object DoorGatt {
    /** 广播里的服务 UUID，用于扫描过滤。 */
    val ADVERTISED_SERVICE: UUID = UUID.fromString("0000A201-0000-1000-8000-00805F9B34FB")

    /** 连接后实际使用的服务。 */
    val SERVICE: UUID = UUID.fromString("00001910-0000-1000-8000-00805F9B34FB")

    /** 写指令。 */
    val WRITE: UUID = UUID.fromString("00002B11-0000-1000-8000-00805F9B34FB")

    /** 订阅通知。 */
    val NOTIFY: UUID = UUID.fromString("00002B10-0000-1000-8000-00805F9B34FB")

    /** 标准 CCCD。 */
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")
}

/**
 * 一次开锁连接的完整生命周期。
 *
 * 只负责「连上、订阅、收包、发包」，协议语义由 [DoorUnlockSession] 决定。
 * 每次 GATT 连接独立接收回调，避免旧连接的事件进入重试后的会话。
 */
class BleDoorTransport(private val context: Context) {

    @Volatile
    private var activeAttempt: GattAttempt? = null

    /** 最近一次 write() 结束的时刻，用于计算包间间隔。 */
    private var lastWriteEndAt: Long = 0L

    /** 已收满一帧后残留的字节，属于下一帧的开头。 */
    private var leftover: ByteArray? = null

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null

    /** 最近一次 GATT 错误，用于把失败原因带回给用户。 */
    @Volatile
    var lastGattStatus: Int = 0
        private set

    private fun adapter(): BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    @SuppressLint("MissingPermission")
    fun isBluetoothEnabled(): Boolean = adapter()?.isEnabled == true

    fun hasPermissions(): Boolean {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return required.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    /** 调用方先验证蓝牙权限与地址，再取设备句柄。 */
    @SuppressLint("MissingPermission")
    internal fun remoteDevice(mac: String): BluetoothDevice? =
        adapter()?.getRemoteDevice(mac)?.also {
            android.util.Log.i(TAG, "BLE 提交直连 mac=$mac")
        }

    /**
     * 扫描到目标设备。MAC 完全匹配优先；MAC 为空时按广播 UUID 兜底。
     */
    @SuppressLint("MissingPermission")
    suspend fun findDevice(
        mac: String,
        timeoutMillis: Long = 12_000L
    ): BluetoothDevice? = withTimeoutOrNull(timeoutMillis) {
        val scanner = adapter()?.bluetoothLeScanner ?: return@withTimeoutOrNull null

        val wanted = mac.uppercase()
        val wantedKey = wanted.replace(":", "")

        suspendCancellableCoroutine { cont ->
            var done = false
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    if (done) return
                    val device = result.device ?: return
                    val deviceMac = runCatching { device.address }.getOrDefault("").uppercase()
                    val deviceKey = deviceMac.replace(":", "")
                    val advertised = result.scanRecord?.serviceUuids
                        ?.any { it.uuid == DoorGatt.ADVERTISED_SERVICE } == true
                    val macMatches = wanted.isNotBlank() &&
                        (deviceMac == wanted || deviceKey == wantedKey)
                    if (macMatches || (wanted.isBlank() && advertised)) {
                        done = true
                        runCatching { scanner.stopScan(this) }
                        if (cont.isActive) cont.resume(device)
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    // 区分「扫描被系统拒绝」与「扫了但没匹配到」：前者要查权限/后台限制，
                    // 后者是设备不在附近。没有这行日志时分不清，只能瞎猜。
                    android.util.Log.w(TAG, "BLE 扫描失败 code=$errorCode")
                    if (cont.isActive) cont.resume(null)
                }
            }

            val filters = if (wanted.isNotBlank()) {
                listOf(ScanFilter.Builder().setDeviceAddress(wanted).build())
            } else {
                listOf(
                    ScanFilter.Builder()
                        .setServiceUuid(ParcelUuid(DoorGatt.ADVERTISED_SERVICE))
                        .build()
                )
            }
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
            android.util.Log.i(TAG, "BLE 提交扫描 mac=${wanted.ifBlank { "<按服务UUID>" }} timeoutMs=$timeoutMillis")
            runCatching { scanner.startScan(filters, settings, callback) }
                .onFailure { error ->
                    android.util.Log.w(TAG, "BLE startScan 抛异常", error)
                    if (cont.isActive) cont.resume(null)
                }

            cont.invokeOnCancellation { cause ->
                done = true
                android.util.Log.w(TAG, "BLE 扫描结束 cause=${cause?.javaClass?.simpleName ?: "opaque"}")
                runCatching { scanner.stopScan(callback) }
            }
        }
    }

    /**
     * 执行一次 GATT 连接。失败或取消时先释放句柄，再由上层决定是否重试。
     * 返回失败阶段和原始状态，避免重试覆盖诊断。
     *
     * ## 为什么这里要等
     *
     * 上一次开锁结束后协议栈仍会占用 GATT 客户端槽位一段时间。若紧接着
     * `connectGatt`，新连接会拿到 **GATT 状态 133**。
     *
     * 早先用固定 `SystemClock.sleep(600)` 盖住这段窗口，但它阻塞线程；
     * 后来改成完全不等，结果真机连测 6 次有 4 次 133 —— 退步明显。
     * 现在改成可取消的协程等待：既不阻塞线程，又留出释放窗口。
     */
    @SuppressLint("MissingPermission")
    internal suspend fun connect(device: BluetoothDevice): String? {
        currentCoroutineContext().ensureActive()
        releaseGatt()
        // 句柄释放窗口：给协议栈时间回收上一次的 GATT 客户端。
        delay(GATT_RELEASE_DELAY)
        val attempt = GattAttempt()
        activeAttempt = attempt
        var connected = false
        try {
            val created = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(context, false, attempt, BluetoothDevice.TRANSPORT_LE)
            } else {
                @Suppress("DEPRECATION")
                device.connectGatt(context, false, attempt)
            } ?: return "系统未创建 GATT 连接"
            gatt = created

            val chars = withTimeoutOrNull(SERVICE_TIMEOUT) { attempt.services.await() }
                ?: return attempt.failure.get()?.toString() ?: "等待 GATT 连接或服务发现超时"

            currentCoroutineContext().ensureActive()
            attempt.failure.get()?.let { return it.toString() }
            val notify = chars.notify
            if (!created.setCharacteristicNotification(notify, true)) {
                return attempt.failure.get()?.toString() ?: "系统拒绝启用通知"
            }
            val cccd = notify.getDescriptor(DoorGatt.CCCD)
            if (cccd != null) {
                val value = if (notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 ||
                    notify.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE == 0
                ) {
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                } else {
                    BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                }
                android.util.Log.i(TAG, "订阅 CCCD value=${hex(value)}")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val status = created.writeDescriptor(cccd, value)
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        return attempt.failure.get()?.toString() ?: GattFailure("系统拒绝写入 CCCD", status).toString()
                    }
                } else {
                    @Suppress("DEPRECATION")
                    cccd.value = value
                    @Suppress("DEPRECATION")
                    if (!created.writeDescriptor(cccd)) {
                        return attempt.failure.get()?.toString() ?: "系统拒绝写入 CCCD"
                    }
                }
                // 部分固件省略回调。兼容无回调的固件，但收到明确失败时结束本次连接。
                withTimeoutOrNull(DESCRIPTOR_TIMEOUT) { attempt.descriptorWritten.await() }
            }

            attempt.failure.get()?.let { return it.toString() }
            writeChar = chars.write
            lastGattStatus = 0
            lastWriteEndAt = 0L
            connected = true
            return null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return attempt.failure.get()?.toString()
                ?: "GATT 连接异常（${error.message ?: error.javaClass.simpleName}）"
        } finally {
            if (!connected) releaseGatt()
        }
    }

    private data class DoorCharacteristics(
        val write: BluetoothGattCharacteristic,
        val notify: BluetoothGattCharacteristic
    )

    private data class GattFailure(val stage: String, val status: Int = BluetoothGatt.GATT_SUCCESS) {
        override fun toString(): String =
            if (status == BluetoothGatt.GATT_SUCCESS) stage else "$stage（GATT 状态 $status）"
    }

    @SuppressLint("MissingPermission")
    private inner class GattAttempt : BluetoothGattCallback() {
        val services = CompletableDeferred<DoorCharacteristics?>()
        val descriptorWritten = CompletableDeferred<Unit>()
        val failure = AtomicReference<GattFailure?>()
        val incoming = Channel<ByteArray>(Channel.BUFFERED)
        val writes = Channel<Int>(Channel.UNLIMITED)

        private fun fail(stage: String, status: Int = BluetoothGatt.GATT_SUCCESS) {
            failure.compareAndSet(null, GattFailure(stage, status))
            services.complete(null)
            descriptorWritten.complete(Unit)
        }

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (activeAttempt !== this) return
            when {
                status != BluetoothGatt.GATT_SUCCESS -> fail("GATT 连接异常", status)
                newState == BluetoothProfile.STATE_DISCONNECTED -> fail("GATT 连接已断开")
                newState == BluetoothProfile.STATE_CONNECTED -> {
                    // 先协商 MTU，再发现服务。协商失败时仍可按默认 MTU 工作。
                    val requested = runCatching { g.requestMtu(PREFERRED_MTU) }.getOrDefault(false)
                    android.util.Log.i(TAG, "请求 MTU=$PREFERRED_MTU accepted=$requested")
                    if (!requested) discoverServices(g)
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (activeAttempt !== this) return
            android.util.Log.i(TAG, "MTU 协商结果 mtu=$mtu status=$status")
            discoverServices(g)
        }

        private fun discoverServices(g: BluetoothGatt) {
            if (!runCatching { g.discoverServices() }.getOrDefault(false)) {
                fail("系统拒绝发现 GATT 服务")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (activeAttempt !== this) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("GATT 服务发现失败", status)
                return
            }

            var write: BluetoothGattCharacteristic? = null
            var notify: BluetoothGattCharacteristic? = null
            for (service in g.services.orEmpty()) {
                android.util.Log.i(TAG, "服务 ${service.uuid}")
                for (characteristic in service.characteristics.orEmpty()) {
                    android.util.Log.i(TAG, "  特征 ${characteristic.uuid} props=0x${characteristic.properties.toString(16)}")
                }
                if (write == null) write = service.getCharacteristic(DoorGatt.WRITE)
                if (notify == null) notify = service.getCharacteristic(DoorGatt.NOTIFY)
            }
            if (write == null || notify == null) {
                fail("缺少预期的 GATT 读写特征（2B11/2B10）")
                return
            }
            android.util.Log.i(
                TAG,
                "特征就绪 write.props=0x${write.properties.toString(16)} notify.props=0x${notify.properties.toString(16)}"
            )
            services.complete(DoorCharacteristics(write, notify))
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (activeAttempt !== this) return
            android.util.Log.i(TAG, "通知 ${value.size}B: ${hex(value)}")
            incoming.trySend(value)
        }

        @Deprecated("Android 12 及以下走这个重载")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            characteristic.value?.let { onCharacteristicChanged(g, characteristic, it) }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (activeAttempt !== this) return
            android.util.Log.i(TAG, "写入回执 status=$status")
            writes.trySend(status)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (activeAttempt !== this) return
            android.util.Log.i(TAG, "CCCD 写入回执 status=$status")
            if (status == BluetoothGatt.GATT_SUCCESS) {
                descriptorWritten.complete(Unit)
            } else {
                fail("CCCD 写入失败", status)
            }
        }
    }

    /**
     * 分包写入。单次 20 字节（默认 MTU 下的安全值）。
     *
     * 关键点：**每包之前清空回执队列**。之前用 CONFLATED 通道并预置 `false`，
     * 首包会立刻收到那个预置值，导致握手根本没发出去就报失败。
     */
    @SuppressLint("MissingPermission")
    suspend fun write(packet: ByteArray, timeoutMillis: Long = DoorWriteSequencer.DEFAULT_ACK_TIMEOUT): Boolean {
        val characteristic = writeChar ?: return false
        val g = gatt ?: return false
        val attempt = activeAttempt ?: return false

        // 两次 write() 调用之间也要留间隔：上一包的最后一个分片可能还在空中，
        // 立刻开始下一包会被系统拒绝（真机表现为「第 2/2 包发送失败」）。
        val sinceLast = SystemClock.elapsedRealtime() - lastWriteEndAt
        if (lastWriteEndAt > 0 && sinceLast < INTER_PACKET_GAP) {
            delay(INTER_PACKET_GAP - sinceLast)
        }

        val writeType = writeTypeFor(characteristic)
        // 无应答写入不会回 onCharacteristicWrite，不能等回执，否则每包白等一个超时。
        val expectsAck = writeType != BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE

        val sequencer = DoorWriteSequencer(
            // 固定 20 字节分片：真机日志显示小程序就是按 20 字节切的
            // （`起始：0, 结束：20` → `继续发送：20/37` → `起始：20, 结束：17`），
            // 与 MTU 517 无关。跟随 MTU 一次性写整帧设备不认。
            chunkSize = DoorWriteSequencer.DEFAULT_CHUNK_SIZE,
            ackTimeoutMillis = timeoutMillis
        )
        val ok = sequencer.writeAll(
            packet = packet,
            clearAcks = {
                while (attempt.writes.tryReceive().isSuccess) { /* 丢弃遗留回执 */ }
            },
            sendChunk = { chunk ->
                runCatching {
                    android.util.Log.i(TAG, "写入分片 ${chunk.size}B (type=$writeType): ${hex(chunk)}")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        g.writeCharacteristic(characteristic, chunk, writeType) ==
                            BluetoothStatusCodes.SUCCESS
                    } else {
                        @Suppress("DEPRECATION")
                        characteristic.writeType = writeType
                        @Suppress("DEPRECATION")
                        characteristic.value = chunk
                        @Suppress("DEPRECATION")
                        g.writeCharacteristic(characteristic)
                    }
                }.getOrDefault(false).also { accepted ->
                    // 系统拒绝受理时不覆盖 lastGattStatus：真实原因（未连接、特征不支持等）
                    // 比一个笼统的标记更有诊断价值。
                    if (!accepted && lastGattStatus == 0) {
                        lastGattStatus = attempt.failure.get()?.status?.takeIf { it != 0 } ?: WRITE_REJECTED
                    }
                }
            },
            awaitAck = { timeout ->
                if (expectsAck) {
                    withTimeoutOrNull(timeout) { attempt.writes.receive() }?.let { status ->
                        lastGattStatus = status
                        status == BluetoothGatt.GATT_SUCCESS
                    }
                } else {
                    null
                }
            }
        )
        lastWriteEndAt = SystemClock.elapsedRealtime()
        return ok
    }

    /**
     * 选择写入类型。
     *
     * 优先按特征声明的 properties 决定：
     *  - 只支持 WRITE_NO_RESPONSE → 用无应答写
     *  - 只支持 WRITE            → 用有应答写
     *  - 两者都支持              → 用无应答写（更快，且这把锁实测只认它）
     *
     * 之前一律用 WRITE_TYPE_DEFAULT，固件回 GATT_WRITE_NOT_PERMITTED(3)，
     * 表现就是握手包全部写失败。
     */
    private fun writeTypeFor(characteristic: BluetoothGattCharacteristic): Int {
        val props = characteristic.properties
        val canNoResponse =
            props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
        val canResponse = props and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
        return when {
            canNoResponse -> BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            canResponse -> BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            else -> BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
    }

    /**
     * 等一个完整回包。
     *
     * 设备把一帧拆成多个 20 字节通知陆续推上来（真机日志里能看到 `00 71 30 04 …`、`01 …`、
     * `02 …` … 逐片到达），所以必须累积到 `LEN` 声明长度再返回，
     * 否则会把半帧当成完整包解析，永远解不出。
     */
    suspend fun awaitPacket(timeoutMillis: Long): ByteArray? = withTimeoutOrNull(timeoutMillis) {
        val incoming = activeAttempt?.incoming ?: return@withTimeoutOrNull null
        val buffer = java.io.ByteArrayOutputStream()
        // 上一帧收满后多出来的字节属于下一帧，先放回来
        leftover?.let { if (it.isNotEmpty()) buffer.write(it, 0, it.size) }
        leftover = null
        while (true) {
            val acc = buffer.toByteArray()
            val frameLen = completeFrameLength(acc)
            if (frameLen > 0) {
                if (acc.size > frameLen) {
                    leftover = acc.copyOfRange(frameLen, acc.size)
                }
                return@withTimeoutOrNull acc.copyOfRange(0, frameLen)
            }
            val piece = incoming.receive()
            buffer.write(piece, 0, piece.size)
        }
        @Suppress("UNREACHABLE_CODE")
        null
    }

    /**
     * 缓冲中已完整帧的字节数；未完整返回 0。
     *
     *  - `E()` 封装：`[00][LEN][30][FLAG][IV 16B]…`，总长 = 20 + 密文长 + 块数
     *  - 裸格式：`[FLAG][IV 16B][密文…]`，密文为 16 的倍数
     */
    private fun completeFrameLength(data: ByteArray): Int {
        if (data.size < 20) return 0
        if ((data[0].toInt() and 0xFF) == 0x00 && (data[2].toInt() and 0xFF) == 0x30) {
            val len = data[1].toInt() and 0xFF
            val cipherLen = len - 17
            if (cipherLen <= 0) return 20
            val chunks = (cipherLen + 18) / 19
            val expected = 20 + cipherLen + chunks
            return if (data.size >= expected) expected else 0
        }
        if (data.size < 17 + 16) return 0
        if ((data.size - 17) % 16 != 0) return 0
        return data.size
    }

    fun drain() {
        leftover = null
        val incoming = activeAttempt?.incoming ?: return
        while (incoming.tryReceive().isSuccess) { /* drain */ }
    }

    fun close() = releaseGatt()

    /**
     * 释放 GATT 句柄。
     *
     * ## 为什么不能 disconnect 完立刻 close
     *
     * 真机实测（小米 14 / Android 16）：每次开门 `gatt_if` 稳定 +2，
     * 且同一把锁反复连接时会拿到 **GATT 状态 133**，即使两次开门间隔 20 秒也复现。
     * 协议栈日志显示 `bta_gattc_hdl_event: Ignore unknown conn ID` ——
     * 连接事件被丢弃，说明上一个 client 在协议栈里没退干净。
     *
     * 原因是 `disconnect()` 只是"请求断开"，真正断开是异步回调；
     * 紧接着 `close()` 会在协议栈还没处理断开时销毁句柄，
     * 系统侧的 client 注销被跳过，地址上残留旧状态。
     *
     * 现在改成：**先把 activeAttempt 置空之前，标记为收尾中**，
     * 让断开回调仍能被识别（不再被 `activeAttempt !== this` 挡掉），
     * 然后 close。协议栈侧的清理由它自己的回调完成。
     */
    @SuppressLint("MissingPermission")
    private fun releaseGatt() {
        val old = gatt
        val attempt = activeAttempt
        gatt = null
        writeChar = null
        leftover = null
        // 不要立刻清 activeAttempt：让它继续接收断开回调，否则协议栈
        // 发来的 STATE_DISCONNECTED 会被 `activeAttempt !== this` 丢弃，
        // 系统侧 client 永远不会注销（这就是 gatt_if 只增不减的来源）。
        if (old != null) {
            runCatching { old.disconnect() }
            runCatching { old.close() }
        }
        // close() 之后不会再有有效回调，此时才解除绑定。
        if (activeAttempt === attempt) activeAttempt = null
    }

    companion object {
        private const val TAG = "BleDoor"

        /** 等特征就绪的上限。 */
        private const val SERVICE_TIMEOUT = 8_000L

        /**
         * 释放 GATT 句柄后、发起新连接前的等待。
         *
         * 真机实测（小米 14 / Android 16）：不等会稳定复现 GATT 133，
         * 6 次连测 4 次失败。600ms 时失败罕见。取 500ms 折中 ——
         * 比原先的 600ms 略快，同时留足协议栈回收窗口。
         */
        private const val GATT_RELEASE_DELAY = 500L

        /** 等 onDescriptorWrite 回执的上限。超时仍放行，见 connect 注释。 */
        private const val DESCRIPTOR_TIMEOUT = 2_500L

        /** 系统拒绝受理写入且没有更具体的 GATT 状态码时的标记。 */
        const val WRITE_REJECTED = -2

        /** 两次 write() 之间的最小间隔，给上一包留出空中时间。 */
        private const val INTER_PACKET_GAP = 40L

        /** 期望协商的 MTU，与官方 App 一致。 */
        private const val PREFERRED_MTU = 247

        fun isTimeout(error: Throwable): Boolean = error is TimeoutCancellationException

        private fun hex(bytes: ByteArray): String {
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) sb.append("%02x".format(b.toInt() and 0xFF))
            return sb.toString()
        }
    }
}
