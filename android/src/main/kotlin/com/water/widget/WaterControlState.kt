package com.water.widget

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class WaterControlSession(
    val reservationId: Long,
    val accountKey: String,
    val deviceId: String,
    val starting: Boolean = true,
    val startedAtMillis: Long? = null
)

/** 仅保存当前进程的真实接水会话，不从历史记录恢复运行状态。 */
object WaterControlState {
    private val mutableState = MutableStateFlow<WaterControlSession?>(null)
    val state = mutableState.asStateFlow()
    private val mutableStopping = MutableStateFlow(0L)
    val stopping = mutableStopping.asStateFlow()

    internal fun beginStopping(id: Long): Boolean {
        if (mutableState.value?.let { it.reservationId == id && !it.starting } != true ||
            !mutableStopping.compareAndSet(0L, id)
        ) return false
        if (mutableState.value?.reservationId == id) return true
        finishStopping(id)
        return false
    }

    internal fun finishStopping(id: Long) {
        mutableStopping.compareAndSet(id, 0L)
    }

    @JvmStatic fun begin(id: Long, accountKey: String, deviceId: String) {
        mutableState.value = WaterControlSession(id, accountKey, deviceId)
    }
    @JvmStatic fun started(id: Long) {
        mutableState.update {
            if (it?.reservationId == id && it.starting) {
                it.copy(starting = false, startedAtMillis = System.currentTimeMillis())
            } else it
        }
    }
    @JvmStatic fun clear(id: Long) {
        mutableState.update { if (it?.reservationId == id) null else it }
        finishStopping(id)
    }
}
