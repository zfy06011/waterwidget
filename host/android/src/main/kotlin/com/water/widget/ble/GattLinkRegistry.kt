package com.water.widget.ble

/**
 * GATT 句柄复用层。
 *
 * ## 为什么要有这一层
 *
 * 真机实测（小米 14 / Android 16）的结果指向同一件事：
 *
 * | 观测 | 数据 |
 * |---|---|
 * | `gatt_if` 每次开门增量 | 稳定 **+2**（108 → 110 → 112） |
 * | `dumpsys` 里的注册/注销 | 44 次 `registerClient` vs 5 次 `REASON_UNREGISTER_CLIENT` |
 * | 间隔 20 秒再开 | **仍然 133**（不是「用得太快」） |
 * | 冷启动后首次 | 正常 |
 *
 * 也就是说：每开一次门就 `connectGatt` → `disconnect` → `close`，系统侧 client
 * 没有真正退干净。再往后 `GATT_Connect: Starting direct connect` 之后，
 * `bta_gattc_hdl_event` 会把连接事件当未知 conn ID 丢掉，应用层拿到 **GATT 状态 133**。
 *
 * 加等待时长只是把窗口挪开一点点（400ms→500ms：4/6 失败 → 2/6，改 `releaseGatt`
 * 后 2/8），**这条路线已经被证伪**。所以这里换思路：
 *
 *  - 一条 MAC 只保留**一个** `BluetoothGatt` 句柄；
 *  - 开门结束不销毁句柄，标记为空闲并保留一段 TTL，下次开门直接复用；
 *  - 连接掉了也不新建句柄，用 `gatt.connect()` 恢复**同一个** client
 *    （不增加 `gatt_if`，正好绕开 133 的触发条件）。
 *
 * 本文件只含决策逻辑与内存表，状态机与回收策略都能在 JVM 单测里逐条验证。
 */

/**
 * 池内一条 GATT 句柄的生命周期状态。
 *
 * 状态迁移只由四个地方驱动：新建（CREATED）、订阅完成（READY）、
 * 连接掉线（BROKEN）、显式关闭（CLOSED）。
 */
internal enum class GattLinkState {
    /** 句柄已建立，连接尚未就绪。 */
    CREATED,

    /** 已连接、服务已发现、通知已订阅，可以直接收发。 */
    READY,

    /** 曾经就绪，连接已断；句柄还在，可用 `gatt.connect()` 复用同一个 client。 */
    BROKEN,

    /** 已 `close()`，不可再用。 */
    CLOSED
}

/** 面对一条已有句柄时该采取的动作。 */
internal enum class GattReuseAction {
    /** 池里没有可用句柄：新建 `BluetoothGatt`。 */
    CREATE,

    /** 句柄仍 READY：直接收发，既不 `connectGatt` 也不重订阅。 */
    REUSE,

    /** 句柄还在但连接断了：`gatt.connect()` 恢复同一个 client。 */
    RECONNECT
}

/** 复用决策与回收阈值。纯函数，便于单测覆盖每一条分支。 */
internal object GattReusePolicy {

    /**
     * 空闲句柄保留时长。
     *
     * 取 3 分钟：站在门口连点两次门、或者开完门再确认一次的间隔都在这个量级内，
     * 而长时间不用时句柄会被回收，不会白占蓝牙栈资源、也不至于常驻耗电。
     */
    const val IDLE_TTL_MILLIS = 180_000L

    /** 同时保留的句柄上限。一台设备上通常只有一个宿舍门锁。 */
    const val MAX_LIVE_LINKS = 3

    /** 依状态决定本次该新建、复用还是重连。 */
    fun actionFor(state: GattLinkState?): GattReuseAction = when (state) {
        GattLinkState.READY -> GattReuseAction.REUSE
        GattLinkState.CREATED, GattLinkState.BROKEN -> GattReuseAction.RECONNECT
        GattLinkState.CLOSED, null -> GattReuseAction.CREATE
    }

    /**
     * 是否该把这个句柄关掉。
     *
     * 已关闭的立即清出表；就绪或断开的按空闲时长回收；仍有操作在跑的一律不回收。
     */
    fun shouldEvict(
        state: GattLinkState,
        idleSinceMillis: Long,
        nowMillis: Long,
        activeOperations: Int
    ): Boolean = when {
        state == GattLinkState.CLOSED -> true
        activeOperations > 0 -> false
        state == GattLinkState.READY || state == GattLinkState.BROKEN ->
            idleSinceMillis > 0L && nowMillis - idleSinceMillis >= IDLE_TTL_MILLIS
        else -> false
    }
}

/** 注册表持有的句柄抽象。真机实现是 [GattLinkImpl]，单测实现是内存假件。 */
internal interface GattLink {
    /** 归一化（大写）后的 MAC，作为表的键。 */
    val mac: String

    var linkState: GattLinkState

    /** 进入空闲状态的时刻；0 表示正在使用中。 */
    var idleSinceMillis: Long

    /** 正在使用这条句柄的操作数。回收时必须为 0。 */
    var activeOperations: Int

    /** 写特征；服务发现完成后由会话填入。 */
    val write: android.bluetooth.BluetoothGattCharacteristic?

    /** 通知特征；服务发现完成后由会话填入。 */
    val notify: android.bluetooth.BluetoothGattCharacteristic?

    /** 服务发现完成后绑定读写特征，避免再次 `discoverServices()`。 */
    fun bind(
        write: android.bluetooth.BluetoothGattCharacteristic,
        notify: android.bluetooth.BluetoothGattCharacteristic
    )

    /** 真正释放系统句柄。必须幂等。 */
    fun closeNow()
}

/**
 * 进程级的句柄表。
 *
 * 全部方法都是同步的：表操作只碰内存，没有 I/O，不需要协程。
 * 这样 `close()` 这种在 `finally` 里调用的收尾也能安全使用。
 */
internal class GattLinkRegistry(
    private val clock: () -> Long = System::currentTimeMillis
) {

    internal data class Acquired(val link: GattLink, val action: GattReuseAction)

    private val links = LinkedHashMap<String, GattLink>()

    /** 取一条句柄，并告知调用方该新建、复用还是重连。 */
    @Synchronized
    fun acquire(mac: String, factory: () -> GattLink): Acquired {
        sweep()
        val key = mac.uppercase()
        val existing = links[key]
        if (existing != null) {
            val action = GattReusePolicy.actionFor(existing.linkState)
            if (action != GattReuseAction.CREATE) {
                // 重新投入使用时清掉空闲时间戳，避免刚接手就被回收。
                existing.idleSinceMillis = 0L
                existing.activeOperations++
                return Acquired(existing, action)
            }
            links.remove(key)
            existing.closeNow()
        }
        enforceLimit()
        val created = factory()
        created.activeOperations = 1
        created.idleSinceMillis = 0L
        links[key] = created
        return Acquired(created, GattReuseAction.CREATE)
    }

    /** 开门结束：只标记空闲，不销毁句柄。 */
    @Synchronized
    fun release(mac: String) {
        val key = mac.uppercase()
        val link = links[key] ?: return
        if (link.linkState == GattLinkState.CLOSED) {
            links.remove(key)
            return
        }
        link.activeOperations = (link.activeOperations - 1).coerceAtLeast(0)
        if (link.activeOperations == 0) link.idleSinceMillis = clock()
    }

    /** 标记连接结果，供下次决策使用。 */
    @Synchronized
    fun noteState(mac: String, state: GattLinkState) {
        val link = links[mac.uppercase()] ?: return
        link.linkState = state
        if (state == GattLinkState.READY) link.idleSinceMillis = 0L
    }

    /** 丢弃并关闭某条句柄，用于重连失败后改走全新连接。 */
    @Synchronized
    fun drop(mac: String) {
        links.remove(mac.uppercase())?.closeNow()
    }

    /** 回收到期的句柄，返回本次被关掉的对象。 */
    @Synchronized
    fun sweep(): List<GattLink> {
        val now = clock()
        val victims = links.entries
            .filter {
                GattReusePolicy.shouldEvict(
                    it.value.linkState,
                    it.value.idleSinceMillis,
                    now,
                    it.value.activeOperations
                )
            }
            .map { it.key to it.value }
        victims.forEach { (key, link) ->
            links.remove(key)
            link.closeNow()
        }
        return victims.map { it.second }
    }

    /** 进程级收尾：全部关掉。 */
    @Synchronized
    fun shutdown() {
        links.values.toList().forEach { it.closeNow() }
        links.clear()
    }

    /** 只读快照，供诊断日志与单测断言。 */
    @Synchronized
    fun peek(mac: String): GattLink? = links[mac.uppercase()]

    @Synchronized
    fun size(): Int = links.size

    /** 超过上限先踢掉必然用不上的（非 READY 且空闲），再踢最久空闲的 READY。 */
    @Synchronized
    fun enforceLimit() {
        if (links.size < GattReusePolicy.MAX_LIVE_LINKS) return
        val victim = links.entries
            .filter { it.value.activeOperations == 0 && it.value.linkState != GattLinkState.READY }
            .minByOrNull { it.value.idleSinceMillis }
            ?: links.entries
                .filter { it.value.activeOperations == 0 && it.value.linkState == GattLinkState.READY }
                .minByOrNull { it.value.idleSinceMillis }
            ?: return
        links.remove(victim.key)
        victim.value.closeNow()
    }
}

/** 进程级单例。前台服务、首页 ViewModel、磁贴回退共用同一张表。 */
internal object GattLinkPool {
    val registry = GattLinkRegistry()
}
