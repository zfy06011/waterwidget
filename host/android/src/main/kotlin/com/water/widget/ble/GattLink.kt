package com.water.widget.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.content.pm.PackageManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference

/**
 * 一条可复用的 GATT 句柄。
 *
 * 与旧实现的根本区别：`BluetoothGatt` 对象、它绑定的回调、以及已发现的特征，
 * 全部**跨多次开门存活**。旧的每次开门 `connectGatt` → `close` 会让系统侧
 * GATT client 累积不注销（`gatt_if` +2、44 次 register 对 5 次 unregister），
 * 后续连接事件被协议栈当未知 conn ID 丢弃，表现为 GATT 状态 133。
 *
 * 复用同一个 client 时 `gatt_if` 不增长，133 的触发条件就不成立。
 */
internal class GattLinkImpl(
    private val context: Context,
    override val mac: String
) : GattLink {

    override var linkState: GattLinkState = GattLinkState.CREATED
    override var idleSinceMillis: Long = 0L
    override var activeOperations: Int = 0

    var gatt: BluetoothGatt? = null
        private set

    override var write: BluetoothGattCharacteristic? = null
        private set

    override var notify: BluetoothGattCharacteristic? = null
        private set

    /** 与 `BluetoothGatt` 同生共死：`connectGatt` 只接受一次回调对象。 */
    val session = GattSession(this)

    /** 连续失败次数。超过阈值就放弃复用，改回新建句柄。 */
    var consecutiveFailures: Int = 0

    override fun bind(write: BluetoothGattCharacteristic, notify: BluetoothGattCharacteristic) {
        this.write = write
        this.notify = notify
    }

    /**
     * 打开（或恢复）这条句柄。
     *
     * @return null 表示可用；否则为失败原因，可直接展示给用户。
     */
    @SuppressLint("MissingPermission")
    suspend fun open(device: BluetoothDevice, action: GattReuseAction): String? {
        session.beginOperation()
        when (action) {
            GattReuseAction.REUSE -> {
                // 句柄仍就绪：不 connectGatt、不重订阅，直接返回。
                android.util.Log.i(TAG, "GATT 复用：$mac 仍在连接中，跳过建链")
                linkState = GattLinkState.READY
                return null
            }

            GattReuseAction.CREATE -> {
                // 新建 client 是唯一会触发 133 的路径。这段等待只服务于
                // 「上一条句柄刚被回收」的场景，正常路径走复用根本不进这里。
                delay(RELEASE_WINDOW)
                val created = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    device.connectGatt(context, false, session, BluetoothDevice.TRANSPORT_LE)
                } else {
                    @Suppress("DEPRECATION")
                    device.connectGatt(context, false, session)
                } ?: return "系统未创建 GATT 连接"
                gatt = created
                android.util.Log.i(TAG, "GATT 新建：$mac（gatt_if 将增长一次）")
            }

            GattReuseAction.RECONNECT -> {
                val existing = gatt
                if (existing == null) {
                    // 句柄引用丢了，只能降级到新建。
                    android.util.Log.w(TAG, "GATT 复用：$mac 句柄引用丢失，降级新建")
                    return open(device, GattReuseAction.CREATE)
                }
                android.util.Log.i(TAG, "GATT 复用重连：$mac failures=$consecutiveFailures")
                if (!runCatching { existing.connect() }.getOrDefault(false)) {
                    consecutiveFailures++
                    return "复用连接重连被拒"
                }
            }
        }

        session.awaitServices(SERVICE_TIMEOUT)?.let {
            consecutiveFailures++
            // 复用句柄重连失败时标记 BROKEN，交给上层决定是否丢弃。
            if (linkState == GattLinkState.READY) linkState = GattLinkState.BROKEN
            return it
        }

        session.subscribe()?.let {
            consecutiveFailures++
            if (linkState == GattLinkState.READY) linkState = GattLinkState.BROKEN
            return it
        }

        linkState = GattLinkState.READY
        consecutiveFailures = 0
        return null
    }

    override fun closeNow() {
        linkState = GattLinkState.CLOSED
        session.endSession()
        // 先 disconnect 再 close：断开回调仍会进 session，
        // 让协议栈把 client 正常注销掉（旧实现里 activeAttempt 提前置空，回调被丢弃）。
        val canDisconnect = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        if (canDisconnect) runCatching { gatt?.disconnect() }
        // close() releases the local GATT client even if BLUETOOTH_CONNECT was revoked.
        runCatching { gatt?.close() }
        gatt = null
        write = null
        notify = null
    }

    companion object {
        private const val TAG = "BleDoor"

        /** 等特征就绪的上限。 */
        private const val SERVICE_TIMEOUT = 8_000L

        /**
         * 新建 client 前的释放窗口。
         *
         * 历史数据：0ms → 6 次连测 4 次 133；400ms → 4/6；500ms → 2/6；
         * 再改 `releaseGatt` 回调处理 → 2/8。这里保留 500ms，只给
         * 「最后一条句柄被回收后立刻新建」这种少见路径兜底。
         */
        private const val RELEASE_WINDOW = 500L
    }
}

/**
 * 挂在一条句柄上的 GATT 回调。
 *
 * 一个操作（一次开门）开始前调用 [beginOperation] 重置等待器，
 * 因此同一个回调对象可以在多次开门之间复用，而不会把上一次的残留
 * 结果算到这一次头上。
 */
internal class GattSession(private val link: GattLinkImpl) : BluetoothGattCallback() {

    /** 收到的一条通知（可能只是帧的一个分片）。跨操作保留，避免丢帧。 */
    val incoming = Channel<ByteArray>(Channel.BUFFERED)

    /** 写入回执。跨操作保留。 */
    val writes = Channel<Int>(Channel.UNLIMITED)

    private val failure = AtomicReference<String?>(null)
    private var servicesWaiter: CompletableDeferred<Unit>? = null
    private var descriptorWaiter: CompletableDeferred<Unit>? = null

    /** 最近一次 GATT 错误码，供上层把原始状态带给用户。 */
    @Volatile
    var lastStatus: Int = 0
        private set

    @Volatile
    private var closed = false

    fun beginOperation() {
        closed = false
        failure.set(null)
        lastStatus = 0
        servicesWaiter = CompletableDeferred()
        descriptorWaiter = CompletableDeferred()
        drain(writes)
        drain(incoming)
    }

    fun endSession() {
        closed = true
        servicesWaiter?.complete(Unit)
        descriptorWaiter?.complete(Unit)
    }

    private fun drain(channel: Channel<*>) {
        while (channel.tryReceive().isSuccess) { /* 丢弃遗留 */ }
    }

    private fun fail(stage: String, status: Int = BluetoothGatt.GATT_SUCCESS) {
        if (closed) return
        lastStatus = status
        failure.compareAndSet(
            null,
            if (status == BluetoothGatt.GATT_SUCCESS) stage else "$stage（GATT 状态 $status）"
        )
        servicesWaiter?.complete(Unit)
        descriptorWaiter?.complete(Unit)
    }

    /** 等连接建立 + 服务发现完成。 */
    suspend fun awaitServices(timeoutMillis: Long): String? {
        val waiter = servicesWaiter ?: return "GATT 会话未初始化"
        val finished = withTimeoutOrNull(timeoutMillis) { waiter.await() }
        failure.get()?.let { return it }
        if (finished == null) return "等待 GATT 连接或服务发现超时"
        if (link.write == null || link.notify == null) {
            return "缺少预期的 GATT 读写特征（2B11/2B10）"
        }
        return null
    }

    /**
     * 启用通知并写 CCCD。
     *
     * 部分固件不回调 `onDescriptorWrite`，超时后仍放行；收到明确的失败状态才结束。
     */
    @SuppressLint("MissingPermission")
    suspend fun subscribe(): String? {
        val gatt = link.gatt ?: return "GATT 句柄已丢失"
        val notify = link.notify ?: return "缺少通知特征"
        if (!gatt.setCharacteristicNotification(notify, true)) {
            return failure.get() ?: "系统拒绝启用通知"
        }
        val cccd = notify.getDescriptor(DoorGatt.CCCD) ?: return null
        val value =
            if (notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 ||
                notify.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE == 0
            ) {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            } else {
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            }
        android.util.Log.i(TAG, "订阅 CCCD value=${hex(value)}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val status = gatt.writeDescriptor(cccd, value)
            if (status != BluetoothGatt.GATT_SUCCESS) {
                return failure.get() ?: "系统拒绝写入 CCCD（GATT 状态 $status）"
            }
        } else {
            @Suppress("DEPRECATION")
            cccd.value = value
            @Suppress("DEPRECATION")
            if (!gatt.writeDescriptor(cccd)) return failure.get() ?: "系统拒绝写入 CCCD"
        }
        withTimeoutOrNull(DESCRIPTOR_TIMEOUT) { descriptorWaiter?.await() }
        return failure.get()
    }

    override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
        if (closed) return
        when {
            status != BluetoothGatt.GATT_SUCCESS -> {
                // 133 等错误：句柄本身仍可复用，标记 BROKEN 供下次走重连。
                link.linkState = GattLinkState.BROKEN
                fail("GATT 连接异常", status)
            }

            newState == BluetoothProfile.STATE_DISCONNECTED -> {
                link.linkState = GattLinkState.BROKEN
                fail("GATT 连接已断开")
            }

            newState == BluetoothProfile.STATE_CONNECTED -> {
                // 先协商 MTU，再发现服务。协商失败时仍可按默认 MTU 工作。
                val requested = try {
                    g.requestMtu(PREFERRED_MTU)
                } catch (_: SecurityException) {
                    fail("蓝牙连接权限已撤销")
                    return
                } catch (_: RuntimeException) {
                    false
                }
                android.util.Log.i(TAG, "请求 MTU=$PREFERRED_MTU accepted=$requested")
                if (!requested) discover(g)
            }
        }
    }

    override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
        if (closed) return
        android.util.Log.i(TAG, "MTU 协商结果 mtu=$mtu status=$status")
        discover(g)
    }

    private fun discover(g: BluetoothGatt) {
        try {
            if (!g.discoverServices()) fail("系统拒绝发现 GATT 服务")
        } catch (_: SecurityException) {
            fail("蓝牙连接权限已撤销")
        } catch (_: RuntimeException) {
            fail("系统拒绝发现 GATT 服务")
        }
    }

    override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
        if (closed) return
        if (status != BluetoothGatt.GATT_SUCCESS) {
            fail("GATT 服务发现失败", status)
            return
        }
        var write: BluetoothGattCharacteristic? = null
        var notify: BluetoothGattCharacteristic? = null
        val services = try {
            g.services.orEmpty()
        } catch (_: SecurityException) {
            fail("蓝牙连接权限已撤销")
            return
        }
        for (service in services) {
            if (write == null) write = service.getCharacteristic(DoorGatt.WRITE)
            if (notify == null) notify = service.getCharacteristic(DoorGatt.NOTIFY)
        }
        if (write == null || notify == null) {
            fail("缺少预期的 GATT 读写特征（2B11/2B10）")
            return
        }
        link.bind(write, notify)
        android.util.Log.i(
            TAG,
            "特征就绪 write.props=0x${write.properties.toString(16)} notify.props=0x${notify.properties.toString(16)}"
        )
        servicesWaiter?.complete(Unit)
    }

    override fun onCharacteristicChanged(
        g: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray
    ) {
        if (closed) return
        android.util.Log.i(TAG, "通知 ${value.size}B: ${hex(value)}")
        incoming.trySend(value)
    }

    @Deprecated("Android 12 及以下走这个重载")
    override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        @Suppress("DEPRECATION")
        characteristic.value?.let { onCharacteristicChanged(g, characteristic, it) }
    }

    override fun onCharacteristicWrite(
        g: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int
    ) {
        if (closed) return
        android.util.Log.i(TAG, "写入回执 status=$status")
        writes.trySend(status)
    }

    override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
        if (closed) return
        android.util.Log.i(TAG, "CCCD 写入回执 status=$status")
        if (status == BluetoothGatt.GATT_SUCCESS) {
            descriptorWaiter?.complete(Unit)
        } else {
            fail("CCCD 写入失败", status)
        }
    }

    companion object {
        private const val TAG = "BleDoor"

        /** 期望协商的 MTU，与官方 App 一致。 */
        private const val PREFERRED_MTU = 247

        /** 等 `onDescriptorWrite` 回执的上限。超时仍放行。 */
        private const val DESCRIPTOR_TIMEOUT = 2_500L

        private fun hex(bytes: ByteArray): String {
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) sb.append("%02x".format(b.toInt() and 0xFF))
            return sb.toString()
        }
    }
}
