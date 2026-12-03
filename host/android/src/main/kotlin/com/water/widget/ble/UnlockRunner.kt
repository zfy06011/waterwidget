package com.water.widget.ble

import android.content.Context
import android.util.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 一次开锁的执行体。 */
interface UnlockRunner {
    suspend fun run(onStage: (DoorStage) -> Unit): DoorOpenResult
}

/** 生产环境以 DoorLockBinding.identity 作为 lockKey。 */
internal class BleUnlockRunner(
    private val context: Context,
    private val lockKey: String
) : UnlockRunner {
    override suspend fun run(onStage: (DoorStage) -> Unit): DoorOpenResult {
        val binding = DoorBindingStore(context).read(lockKey)
            ?: return DoorOpenResult.Failed(DoorFailure.NO_BINDING)
        val transport = BleDoorTransport(context)
        val result = try {
            BleDoorUnlocker(transport).unlock(binding, onStage)
        } finally {
            transport.close()
        }
        currentCoroutineContext().ensureActive()
        val battery = when (result) {
            is DoorOpenResult.Opened -> result.batteryPercent
            is DoorOpenResult.Unconfirmed -> result.batteryPercent
            is DoorOpenResult.Failed -> result.batteryPercent
        }
        battery?.let { percent ->
            runCatching { DoorBatteryStore(context).record(lockKey, percent) }
                .onFailure { Log.w("BleDoor", "无法保存门锁电量", it) }
        }
        return result
    }
}
