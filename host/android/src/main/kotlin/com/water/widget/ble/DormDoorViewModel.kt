package com.water.widget.ble

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 首页「宿舍门锁」动作按钮的状态和用户操作。 */
class DormDoorViewModel(application: Application) : AndroidViewModel(application) {

    private val store = DoorBindingStore(application)
    private val transport = BleDoorTransport(application)
    private val coordinator = DoorUnlockCoordinator.get(application)
    private val statsStore = DormDoorStatsStore(application)
    private val batteryStore = DoorBatteryStore(application)

    private val _state = MutableStateFlow(DormDoorUiState())
    val state: StateFlow<DormDoorUiState> = _state.asStateFlow()

    private var observedKey: String? = null
    internal val displayedBinding: String? get() = observedKey
    private var displayedSnapshot: UnlockSnapshot? = null
    private var observationJob: Job? = null

    init {
        refresh()
    }

    /** 重新读蓝牙开关、权限、绑定、统计与电量。页面回到前台时调用。 */
    fun refresh() = refresh(resolveBinding())

    private fun refresh(binding: DoorLockBinding?) {
        val key = binding?.identity
        val reading = key?.let(batteryStore::read)
        val changed = observedKey != key
        observedKey = key
        _state.value = _state.value.copy(
            hasBinding = binding != null,
            label = binding?.displayLabel.orEmpty(),
            bluetoothReady = transport.isBluetoothEnabled(),
            permissionGranted = transport.hasPermissions(),
            stats = statsStore.read(),
            batteryText = DoorBatteryStore.describe(reading),
            batteryLow = reading != null && reading.percent <= DoorBatteryStore.LOW_THRESHOLD
        )
        if (!changed) return

        observationJob?.cancel()
        displayedSnapshot = null
        _state.value = _state.value.copy(
            busy = false, stage = DoorStage.IDLE, message = "", elapsedMillis = null, unlockSnapshot = null
        )
        if (key == null) return

        showSnapshot(key, coordinator.observe(key))
        observationJob = viewModelScope.launch {
            coordinator.observeChanges(key).collect { showSnapshot(key, it) }
        }
    }

    /** 绑定来自校园账号登录，优先使用本地当前选中的锁。 */
    private fun resolveBinding(): DoorLockBinding? {
        val current = store.currentIdentity()
        if (current.isNotBlank()) {
            store.read(current)?.let { return it }
        }
        return store.readAll().firstOrNull()
    }

    /**
     * 用户按下「开门」。条件不足时只把原因写进副标题，不发蓝牙流量。
     */
    fun requestUnlock() {
        unlock()
    }

    internal fun requestConfirmedUnlock(expected: String): Boolean {
        val binding = resolveBinding()
        if (binding?.identity != expected) {
            refresh(binding)
            return false
        }
        unlock(binding)
        return true
    }

    /** 提交一次开门。同一把锁的重复提交由协调器去重，这里不再自行拦截。 */
    fun unlock() = unlock(resolveBinding())

    private fun unlock(binding: DoorLockBinding?) {
        refresh(binding)

        val current = _state.value
        val unavailable = when {
            binding == null -> "尚未绑定门锁，请先在「我的 → 宿舍门禁」用校园账号登录"
            !current.permissionGranted -> "需要允许「附近的设备」权限才能开门"
            !current.bluetoothReady -> "请先打开蓝牙"
            else -> null
        }
        if (unavailable != null) {
            _state.value = current.copy(message = unavailable)
            return
        }
        if (binding == null) return

        viewModelScope.launch {
            try {
                submitUnlock(coordinator, binding) { ticket, result ->
                    recordAttempt(binding.identity, ticket, result)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (observedKey == binding.identity && !_state.value.busy) {
                    _state.value = _state.value.copy(
                        message = error.message ?: DormDoorText.failure(DoorFailure.UNKNOWN)
                    )
                }
            }
        }
    }

    private fun showSnapshot(key: String, snapshot: UnlockSnapshot?) {
        if (key != observedKey) return
        val previous = displayedSnapshot
        if (snapshot == previous || (snapshot?.operationId == previous?.operationId &&
                snapshot?.terminal != null && previous?.terminal != null)
        ) return

        displayedSnapshot = snapshot
        val result = snapshot?.terminal
        val current = _state.value
        if (result == null) {
            _state.value = current.copy(
                unlockSnapshot = snapshot,
                busy = snapshot != null,
                stage = when (snapshot?.stage) {
                    null -> DoorStage.IDLE
                    DoorStage.IDLE -> DoorStage.CONNECTING
                    else -> snapshot.stage
                },
                message = "",
                elapsedMillis = null
            )
            return
        }

        val reading = batteryStore.read(key)
        val elapsed = when (result) {
            is DoorOpenResult.Opened -> result.elapsedMillis.takeIf { it > 0 }
            is DoorOpenResult.Unconfirmed -> result.elapsedMillis.takeIf { it > 0 && !snapshot.recoveredFromCrash }
            is DoorOpenResult.Failed -> null
        }
        _state.value = current.copy(
            unlockSnapshot = snapshot,
            busy = false,
            stage = if (result is DoorOpenResult.Failed) DoorStage.FAILED else DoorStage.DONE,
            message = when (result) {
                is DoorOpenResult.Opened -> elapsed?.let(DormDoorText::opened) ?: "门已打开"
                is DoorOpenResult.Unconfirmed -> DormDoorText.failure(DoorFailure.UNCONFIRMED)
                is DoorOpenResult.Failed -> failureMessage(result, current.stats)
            },
            elapsedMillis = elapsed,
            batteryText = DoorBatteryStore.describe(reading),
            batteryLow = reading != null && reading.percent <= DoorBatteryStore.LOW_THRESHOLD
        )
    }

    /** 失败文案；连续失败到阈值时补一句排查提示，避免用户反复拨。 */
    private fun failureMessage(result: DoorOpenResult.Failed, stats: DormDoorStats): String {
        val base = result.detail.ifBlank { DormDoorText.failure(result.reason) }
        return if (stats.consecutiveFailures >= DormDoorStats.CONSECUTIVE_FAILURE_HINT) {
            "$base（已连续失败 ${stats.consecutiveFailures} 次，可到「我的 → 宿舍门禁」重新登录）"
        } else {
            base
        }
    }

    private fun recordAttempt(key: String, ticket: UnlockTicket, result: DoorOpenResult) {
        val attempt = when (result) {
            is DoorOpenResult.Opened -> DormDoorAttempt(opened = true, elapsedMillis = result.elapsedMillis)
            is DoorOpenResult.Failed -> DormDoorAttempt(opened = false, elapsedMillis = 0L, failure = result.reason)
            is DoorOpenResult.Unconfirmed -> return
        }
        val stats = statsStore.read().record(attempt)
        statsStore.write(stats)
        val current = _state.value
        _state.value = current.copy(
            stats = stats,
            message = if (observedKey == key && displayedSnapshot?.operationId == ticket.operationId &&
                result is DoorOpenResult.Failed
            ) failureMessage(result, stats) else current.message
        )
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = "")
    }

    override fun onCleared() {
        super.onCleared()
        transport.close()
    }

    companion object {
        /** 首页统计只记由首页实际执行的操作，进度统一由订阅展示。 */
        internal suspend fun submitUnlock(
            coordinator: DoorUnlockCoordinator,
            binding: DoorLockBinding,
            onAttempt: (UnlockTicket, DoorOpenResult) -> Unit
        ): UnlockTicket = coordinator.requestUnlock(binding.identity) { ticket, completion ->
            if (!ticket.deduplicated) completion.await()?.let { onAttempt(ticket, it) }
        }

        fun factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    DormDoorViewModel(application) as T
            }
    }
}

/**
 * 开门统计的持久化。
 *
 * 不含任何凭据，用普通 `SharedPreferences` 即可；与绑定表分开，清绑定不影响统计。
 */
class DormDoorStatsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun read(): DormDoorStats = DormDoorStatsCodec.decode(prefs.getString(KEY_STATS, "").orEmpty())

    fun write(stats: DormDoorStats) {
        prefs.edit().putString(KEY_STATS, DormDoorStatsCodec.encode(stats)).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_STATS).apply()
    }

    private companion object {
        const val PREFS = "dorm_door_stats"
        const val KEY_STATS = "attempts"
    }
}
