package com.water.widget.ble

import com.water.widget.wplug.WplugOfficial

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 快捷设置磁贴：一键开宿舍门。
 *
 * ## 为什么不在这里直接跑 BLE
 *
 * 早期版本在磁贴里自己 `launch` 协程开锁，真机上是「时好时坏」：
 *
 * ```
 * 17:00:49.790  磁贴：开始开锁
 * 17:00:54.082  请求 MTU=247      ← 中间空了 4.3 秒
 * 17:00:55.117  开锁结果 Opened   ← 真正的协议流程只用了 1 秒
 * ```
 *
 * 4.3 秒全耗在 BLE 扫描上 —— 磁贴触发时应用在后台，Android 12+ 对后台扫描限流降频，
 * 扫到设备的耗时从 1 秒级抖到 4~6 秒，越过阈值就成了「点了没反应」。
 *
 * 现在一律交给 [DoorUnlockService]（`connectedDevice` 前台服务）去扫去连，
 * 磁贴只负责：发指令、显示「开门中…」、把结果呈现出来。
 */
class DoorTileService : TileService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var receiver: BroadcastReceiver? = null

    /** 回退路径（[unlockInTile]）是否正在开锁。 */
    private var scope: CoroutineScope? = null

    @Volatile
    private var isUnlocking = false

    override fun onStartListening() {
        super.onStartListening()
        Log.i(TAG, "磁贴：onStartListening")
        registerResultReceiver()
        renderIdle()
    }

    override fun onStopListening() {
        super.onStopListening()
        unregisterResultReceiver()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        renderIdle()
    }

    override fun onDestroy() {
        Log.i(TAG, "磁贴：onDestroy isUnlocking=$isUnlocking")
        unregisterResultReceiver()
        mainHandler.removeCallbacksAndMessages(null)
        // 回退路径的开锁协程不取消：面板收起即销毁服务，而开锁要 4~6 秒。
        val running = scope
        scope = null
        if (running != null && !isUnlocking) running.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        if (!WplugOfficial.enabled(this, WplugOfficial.DOOR)) {
            renderIdle()
            return
        }
        // 不在锁屏时走 unlockAndRun：磁贴的正当场景就是「站在门口、手机锁着、点一下」，
        // 弹系统解锁既慢又会让取消/指纹失败后彻底开不了门。
        Log.i(TAG, "磁贴：onClick 触发")

        if (!hasBlePermissions()) {
            Log.w(TAG, "磁贴：缺少蓝牙权限")
            showToast("缺少蓝牙权限，请在 App 中授权后重试")
            openApp()
            return
        }
        // 先确认真的有绑定，再显示「开门中」。
        // 否则未绑定的用户会看到一个永远停在「开门中…」的磁贴。
        if (!hasBinding()) {
            Log.w(TAG, "磁贴：尚未绑定门锁")
            renderIdle()
            showToast("尚未绑定门锁，请先在「我的 → 宿舍门禁」登录")
            openApp()
            return
        }
        registerResultReceiver()
        // 磁贴 UI 更新放在提交任务之前，但单独兜住异常：
        // 一次 updateTile 出问题不该让整次开门落空。
        runCatching { updateTile(Tile.STATE_ACTIVE, "开门中…") }
        showToast("正在开门…")

        // 首选：交给 connectedDevice 前台服务，避免后台扫描被限流。
        val started = runCatching { DoorUnlockService.start(this) }
            .onFailure { Log.w(TAG, "磁贴：前台服务启动失败，回退到磁贴内开锁", it) }
            .isSuccess
        if (!started) {
            unlockInTile()
        } else {
            Log.i(TAG, "磁贴：已提交前台服务")
        }
    }

    /** 本地是否已有可用的门锁绑定。 */
    private fun hasBinding(): Boolean {
        val store = DoorBindingStore(applicationContext)
        return store.currentIdentity().takeIf { it.isNotBlank() }?.let { store.read(it) } != null ||
            store.readAll().isNotEmpty()
    }

    /**
     * 回退路径：直接在磁贴内开锁。
     *
     * 只在启动前台服务被系统拒绝（后台限制）时走这里。
     * 这是改造前一直在用的实现，能用在 App 前台/刚用过应用时成立；
     * 后台扫描可能因限流而超时，所以只当兜底，不再是主路径。
     */
    private fun unlockInTile() {
        if (isUnlocking) {
            Log.i(TAG, "磁贴：已有开锁在进行，忽略本次点击")
            return
        }
        val transport = BleDoorTransport(applicationContext)
        if (!transport.isBluetoothEnabled()) {
            Log.w(TAG, "磁贴：蓝牙未开启")
            showToast("蓝牙未开启")
            openApp()
            return
        }
        val store = DoorBindingStore(applicationContext)
        val binding = store.currentIdentity().takeIf { it.isNotBlank() }?.let { store.read(it) }
            ?: store.readAll().firstOrNull()
        if (binding == null) {
            Log.w(TAG, "磁贴：没有可用绑定")
            showToast("尚未绑定门锁，请先在「我的 → 宿舍门禁」登录")
            openApp()
            return
        }

        isUnlocking = true
        val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scope = it }
        jobScope.launch {
            Log.i(TAG, "磁贴：协程已启动")
            try {
                val result = BleDoorUnlocker(transport).unlock(binding) { stage ->
                    Log.i(TAG, "磁贴：阶段 $stage")
                }
                Log.i(TAG, "磁贴：开锁结果 $result")
                withContext(Dispatchers.Main) { presentResult(result) }
            } catch (error: Exception) {
                Log.e(TAG, "磁贴：开锁异常", error)
                withContext(Dispatchers.Main) {
                    renderIdle()
                    showToast("开门失败：${error.message ?: error.javaClass.simpleName}")
                }
            } finally {
                runCatching { transport.close() }
                isUnlocking = false
                jobScope.cancel()
            }
        }
    }

    /** 把一次开锁结果落到磁贴与 Toast 上。磁贴与回退路径共用。 */
    private fun presentResult(result: DoorOpenResult) {
        when (result) {
            is DoorOpenResult.Opened -> {
                updateTile(Tile.STATE_ACTIVE, "已开门 ${DormDoorText.seconds(result.elapsedMillis)}")
                showToast(DormDoorText.opened(result.elapsedMillis))
            }

            is DoorOpenResult.Unconfirmed -> {
                renderIdle()
                showToast("已发出开门指令，未收到回执。先确认门是否已开")
            }

            is DoorOpenResult.Failed -> {
                renderIdle()
                showToast(result.detail.ifBlank { DormDoorText.failure(result.reason) })
            }
        }
        mainHandler.postDelayed({ renderIdle() }, RESET_DELAY_MILLIS)
    }

    private fun hasBlePermissions(): Boolean {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                android.Manifest.permission.BLUETOOTH_SCAN,
                android.Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            listOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return required.all {
            androidx.core.content.ContextCompat.checkSelfPermission(this, it) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    private fun registerResultReceiver() {
        if (receiver != null) return
        val created = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != DoorUnlockService.ACTION_UNLOCK_RESULT) return
                val message = intent.getStringExtra(DoorUnlockService.EXTRA_MESSAGE).orEmpty()
                val elapsed = intent.getLongExtra(DoorUnlockService.EXTRA_ELAPSED, 0L)
                val failure = intent.getStringExtra(DoorUnlockService.EXTRA_FAILURE)
                Log.i(TAG, "磁贴：收到结果 failure=$failure elapsed=$elapsed msg=$message")
                // 三种状态要分开渲染：成功 / 未确认 / 失败。
                // 早期把「未确认」当成成功，磁贴会显示「已开门」而门可能没动。
                when (failure) {
                    null -> updateTile(
                        Tile.STATE_ACTIVE,
                        if (elapsed > 0) "已开门 ${DormDoorText.seconds(elapsed)}" else "已开门"
                    )

                    DoorFailure.UNCONFIRMED.name -> updateTile(Tile.STATE_INACTIVE, "未确认")

                    else -> renderIdle()
                }
                showToast(message)
                mainHandler.postDelayed({ renderIdle() }, RESET_DELAY_MILLIS)
            }
        }
        receiver = created
        val filter = IntentFilter(DoorUnlockService.ACTION_UNLOCK_RESULT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(created, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(created, filter)
        }
    }

    private fun unregisterResultReceiver() {
        receiver?.let { runCatching { unregisterReceiver(it) } }
        receiver = null
    }

    private fun renderIdle() {
        val ready = WplugOfficial.enabled(this, WplugOfficial.DOOR)
        updateTile(if (ready) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE,
            if (ready) LABEL else "请启用宿舍门禁")
    }

    private fun updateTile(state: Int, label: String) {
        getQsTile()?.let { tile ->
            tile.state = state
            tile.label = label
            tile.updateTile()
        }
    }

    private fun showToast(message: String) {
        if (message.isBlank()) return
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun openApp() {
        val intent = Intent(this, com.water.widget.ConfigActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = android.app.PendingIntent.getActivity(
                this, 0, intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pending)
        } else {
            startLegacyActivityAndCollapse(intent)
        }
    }

    // The PendingIntent overload is only available from Android 14.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun startLegacyActivityAndCollapse(intent: Intent) {
        startActivityAndCollapse(intent)
    }

    companion object {
        /** 与 BleDoorTransport / DoorUnlockService 同一个 tag。 */
        private const val TAG = "BleDoor"
        private const val LABEL = "开宿舍门"
        private const val RESET_DELAY_MILLIS = 3_000L
    }
}
