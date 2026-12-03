package com.water.widget.ble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 磁贴开门的前台服务。
 *
 * ## 为什么必须有它
 *
 * 真机日志证明：磁贴点了之后，从 `开始开锁` 到 `请求 MTU` 之间空了 **4.3 秒**，
 * 而真正的握手→认证→开锁只花 1 秒多。也就是说 4.3 秒全耗在 `findDevice` 的 BLE 扫描上。
 *
 * 原因是磁贴触发时应用处于后台，Android 12+ 会对后台 BLE 扫描**限流降频**，
 * 扫到设备的时间从 1 秒级抖到 4~6 秒，一旦越过超时阈值就表现成「点了没反应」。
 * 这也解释了为什么同一个 `BleDoorUnlocker` 在 App 前台用时正常、走磁贴就时好时坏。
 *
 * 提升为 `connectedDevice` 类型的前台服务后，扫描按前台优先级执行，不再被限流。
 *
 * ## 边界
 *
 * - 提交或等待协调器里的操作，所有请求结束后停止服务。
 * - 通知走低优先级渠道，不响铃不震动，不打扰。
 * - 失败原因通过 [EXTRA_RESULT] 广播回磁贴；磁贴不在监听时忽略即可。
 */
class DoorUnlockService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pendingStarts = 0
    private var latestStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {

        latestStartId = startId
        pendingStarts++

        // startForeground 可能因后台限制被拒（ForegroundServiceStartNotAllowedException）。
        // 放在 try 里单独处理，不让它把整次请求打断在半路。
        val promoted = runCatching { startAsForeground() }
            .onFailure { Log.e(TAG, "服务：提升前台失败", it) }
            .isSuccess
        if (!promoted) {
            publishResult(this, DoorFailure.UNKNOWN, 0L, "无法在后台启动开门任务，请打开 App 再试")
            finishStart()
            return START_NOT_STICKY
        }

        scope.launch {
            try {
                runUnlock(applicationContext) { startId == latestStartId }
            } finally {
                finishStart()
            }
        }
        return START_NOT_STICKY
    }

    private fun finishStart() {
        // 避免加入请求提前结束前台服务，导致服务持有的其他操作被取消。
        pendingStarts--
        if (pendingStarts == 0) stopSelfResult(latestStartId)
    }

    private fun startAsForeground() {
        ensureChannel()
        val notification: Notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("正在开门")
            .setContentText("正在连接门锁…")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "开门",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "BleDoor"
        private const val CHANNEL_ID = "dorm_door_unlock"
        private const val NOTIFICATION_ID = 0x0d001
        private val fallbackScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

        const val ACTION_UNLOCK_RESULT = "com.water.widget.ble.UNLOCK_RESULT"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_ELAPSED = "elapsed"
        const val EXTRA_FAILURE = "failure"

        private suspend fun runUnlock(context: Context, shouldPublish: () -> Boolean = { true }) {
            try {
                val store = DoorBindingStore(context)
                val binding = store.currentIdentity().takeIf { it.isNotBlank() }?.let { store.read(it) }
                    ?: store.readAll().firstOrNull()
                if (binding == null) {
                    if (shouldPublish()) publishResult(
                        context, DoorFailure.NO_BINDING, 0L,
                        "尚未绑定门锁，请先在「我的 → 宿舍门禁」用校园账号登录"
                    )
                    return
                }

                submitUnlock(
                    DoorUnlockCoordinator.get(context), binding,
                    onJoined = { Log.i(TAG, "服务：加入已有开锁 ${it.operationId}") }
                ) { result -> if (shouldPublish()) publishResult(context, result) }
            } catch (cancelled: CancellationException) {
                Log.i(TAG, "服务：开锁被取消")
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "服务：开锁异常", error)
                if (shouldPublish()) {
                    publishResult(context, DoorFailure.UNKNOWN, 0L, error.message ?: "开门失败")
                }
            }
        }

        private fun publishResult(context: Context, result: DoorOpenResult?) {
            when (result) {
                is DoorOpenResult.Opened ->
                    publishResult(context, null, result.elapsedMillis, DormDoorText.opened(result.elapsedMillis))
                is DoorOpenResult.Unconfirmed -> publishResult(
                    context, DoorFailure.UNCONFIRMED, result.elapsedMillis, DormDoorText.failure(DoorFailure.UNCONFIRMED)
                )
                is DoorOpenResult.Failed -> publishResult(
                    context, result.reason, 0L, result.detail.ifBlank { DormDoorText.failure(result.reason) }
                )
                // 取消且尚未进入开锁阶段，只让磁贴归位。
                null -> publishResult(context, DoorFailure.UNKNOWN, 0L, "")
            }
        }

        /** 把结果广播给磁贴/界面；没有接收者也无害。 */
        private fun publishResult(context: Context, failure: DoorFailure?, elapsedMillis: Long, message: String) {
            val intent = Intent(ACTION_UNLOCK_RESULT).apply {
                setPackage(context.packageName)
                putExtra(EXTRA_MESSAGE, message)
                putExtra(EXTRA_ELAPSED, elapsedMillis)
                putExtra(EXTRA_FAILURE, failure?.name)
            }
            context.sendBroadcast(intent)
        }

        internal suspend fun submitUnlock(
            coordinator: DoorUnlockCoordinator,
            binding: DoorLockBinding,
            onJoined: (UnlockTicket) -> Unit = {},
            onResult: (DoorOpenResult?) -> Unit
        ): UnlockTicket = coordinator.requestUnlock(binding.identity) { ticket, completion ->
            if (ticket.deduplicated) onJoined(ticket)
            onResult(completion.await())
        }

        /** 启动一次开锁。 */
        fun start(context: Context) {
            val started = runCatching {
                val intent = Intent(context, DoorUnlockService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { Log.w(TAG, "前台服务启动失败，改由协调器执行回退", it) }.getOrNull()
            if (started == null) {
                // 在这里处理回退，避免启动异常落到磁贴原有的直接 BLE 路径。
                val appContext = context.applicationContext
                fallbackScope.launch { runUnlock(appContext) }
            }
        }
    }
}
