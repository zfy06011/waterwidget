package com.water.widget.ble

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class UnlockTicket(val operationId: String, val deduplicated: Boolean)

data class UnlockSnapshot(
    val operationId: String,
    val stage: DoorStage,
    /** null 表示仍在进行中。 */
    val terminal: DoorOpenResult?,
    val startedAtMillis: Long,
    /** 该操作是从上次进程残留状态恢复出来的。 */
    val recoveredFromCrash: Boolean = false
)

interface DoorUnlockCoordinatorApi {
    suspend fun requestUnlock(lockKey: String): UnlockTicket
    fun observe(lockKey: String): UnlockSnapshot?
}

enum class DoorUnlockRecordStatus { RUNNING, CANCELLED, FINISHED }

/** 每把锁最后一次操作的持久化记录。 */
data class DoorUnlockRecord(
    val operationId: String,
    val lockKey: String,
    val stage: DoorStage,
    val startedAtMillis: Long,
    val terminalMarker: String? = null,
    val status: DoorUnlockRecordStatus = if (terminalMarker == null) {
        DoorUnlockRecordStatus.RUNNING
    } else {
        DoorUnlockRecordStatus.FINISHED
    }
)

interface DoorUnlockStorage {
    fun readAll(): List<DoorUnlockRecord>

    /** 返回前完成落盘。不同锁的写入可以并发。 */
    fun write(record: DoorUnlockRecord)
}

class DoorUnlockCoordinator(
    private val runnerFactory: (lockKey: String) -> UnlockRunner,
    private val clock: () -> Long,
    private val storage: DoorUnlockStorage
) : DoorUnlockCoordinatorApi {
    private val admission = Mutex()
    private class LockState(initial: UnlockSnapshot? = null) {
        val snapshots = MutableStateFlow(initial)
        // 只在 admission 内读写，供加入中的请求等待同一次操作的结果。
        var completion: CompletableDeferred<DoorOpenResult?>? = null
    }

    private class Submission(
        val ticket: UnlockTicket,
        val completion: CompletableDeferred<DoorOpenResult?>
    )

    private val locks = ConcurrentHashMap<String, LockState>()
    private var sequence = 0L

    init {
        for (record in storage.readAll()) {
            val previousSequence = record.operationId.substringAfterLast('-').toLongOrNull() ?: 0L
            sequence = maxOf(sequence, previousSequence)
            if (record.status == DoorUnlockRecordStatus.CANCELLED) continue
            locks[record.lockKey] = LockState(UnlockSnapshot(
                operationId = record.operationId,
                stage = record.stage,
                terminal = record.terminalMarker.toResult(),
                startedAtMillis = record.startedAtMillis,
                recoveredFromCrash = record.status == DoorUnlockRecordStatus.RUNNING
            ))
        }
    }

    override suspend fun requestUnlock(lockKey: String): UnlockTicket = submit(lockKey).ticket

    /** 提供此 ticket 对应的结果，包括加入已在执行的操作的情况。 */
    internal suspend fun requestUnlock(
        lockKey: String,
        onSubmitted: suspend (UnlockTicket, Deferred<DoorOpenResult?>) -> Unit
    ): UnlockTicket {
        val submission = submit(lockKey)
        onSubmitted(submission.ticket, submission.completion)
        return submission.ticket
    }

    private suspend fun submit(lockKey: String): Submission = withContext(Dispatchers.IO) {
        try {
            Result.success(executeUnlock(lockKey))
        } catch (cancelled: CancellationException) {
            // 让调用方抛出原异常，避免跨调度器时协程的栈恢复复制异常。
            Result.failure(cancelled)
        }
    }.getOrThrow()

    private suspend fun executeUnlock(lockKey: String): Submission {
        val state = lockState(lockKey)
        val completion = CompletableDeferred<DoorOpenResult?>()
        val operation = admission.withLock {
            val current = state.snapshots.value
            if (current != null && current.terminal == null) {
                return Submission(
                    UnlockTicket(current.operationId, deduplicated = true),
                    checkNotNull(state.completion)
                )
            }

            val startedAt = clock()
            UnlockSnapshot("$startedAt-${++sequence}", DoorStage.IDLE, null, startedAt).also {
                // 在调用 runner 前持久化，确保进程退出后仍有可恢复的操作记录。
                storage.write(it.toRecord(lockKey))
                state.completion = completion
                state.snapshots.value = it
            }
        }

        return try {
            val result = try {
                currentCoroutineContext().ensureActive()
                val runnerResult = runnerFactory(lockKey).run { stage ->
                    update(lockKey, state) { it.copy(stage = stage) }
                }
                // 生产 runner 下层可能把取消转成普通失败结果。
                currentCoroutineContext().ensureActive()
                runnerResult
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                DoorOpenResult.Failed(DoorFailure.UNKNOWN, error.message.orEmpty())
            }

            val finalStage = if (result is DoorOpenResult.Failed) DoorStage.FAILED else DoorStage.DONE
            update(lockKey, state) { it.copy(stage = finalStage, terminal = result) }
            completion.complete(result)
            Submission(UnlockTicket(operation.operationId, deduplicated = false), completion)
        } catch (cancelled: CancellationException) {
            val current = checkNotNull(state.snapshots.value)
            if (current.stage < DoorStage.UNLOCKING) {
                try {
                    storage.write(current.toRecord(lockKey).copy(status = DoorUnlockRecordStatus.CANCELLED))
                } catch (error: Exception) {
                    if (error !== cancelled) cancelled.addSuppressed(error)
                }
            } else {
                // 保留落盘的 RUNNING 记录。当前进程同样提示指令可能已经发出。
                val unconfirmed = current.unconfirmed()
                state.snapshots.value = current.copy(terminal = unconfirmed)
                completion.complete(unconfirmed)
            }
            throw cancelled
        } finally {
            val current = state.snapshots.value
            if (current?.operationId == operation.operationId && current.terminal == null) {
                state.snapshots.value = null
            }
            completion.complete(null)
        }
    }

    /** 每把锁保留最近的终态，直到该锁有新操作。 */
    override fun observe(lockKey: String): UnlockSnapshot? = locks[lockKey]?.snapshots?.value?.withRecoveryResult()

    fun observeChanges(lockKey: String): Flow<UnlockSnapshot?> =
        lockState(lockKey).snapshots.map { it?.withRecoveryResult() }

    private fun lockState(lockKey: String): LockState = locks.computeIfAbsent(lockKey) { LockState() }

    private fun UnlockSnapshot.withRecoveryResult(): UnlockSnapshot =
        if (recoveredFromCrash) copy(terminal = unconfirmed()) else this

    private fun UnlockSnapshot.unconfirmed(): DoorOpenResult.Unconfirmed =
        DoorOpenResult.Unconfirmed((clock() - startedAtMillis).coerceAtLeast(0L))

    private fun update(lockKey: String, state: LockState, transform: (UnlockSnapshot) -> UnlockSnapshot) {
        val next = transform(checkNotNull(state.snapshots.value))
        storage.write(next.toRecord(lockKey))
        state.snapshots.value = next
    }

    companion object {
        @Volatile
        private var instance: DoorUnlockCoordinator? = null

        fun get(context: Context): DoorUnlockCoordinator = instance ?: synchronized(this) {
            instance ?: context.applicationContext.let { appContext ->
                DoorUnlockCoordinator(
                    runnerFactory = { lockKey -> BleUnlockRunner(appContext, lockKey) },
                    clock = System::currentTimeMillis,
                    storage = SharedPreferencesDoorUnlockStorage(
                        appContext.getSharedPreferences("dorm_door_operation", Context.MODE_PRIVATE)
                    )
                ).also { instance = it }
            }
        }
    }
}

private fun UnlockSnapshot.toRecord(lockKey: String): DoorUnlockRecord = DoorUnlockRecord(
    operationId = operationId,
    lockKey = lockKey,
    stage = stage,
    startedAtMillis = startedAtMillis,
    terminalMarker = when (val result = terminal) {
        null -> null
        is DoorOpenResult.Opened -> "OPENED"
        is DoorOpenResult.Unconfirmed -> "UNCONFIRMED"
        is DoorOpenResult.Failed -> "FAILED:${result.reason.name}"
    }
)

// 落盘只保留终态标识。重启后的已完成操作仅恢复结果类别和失败原因。
private fun String?.toResult(): DoorOpenResult = when (this) {
    null, "UNCONFIRMED" -> DoorOpenResult.Unconfirmed(0L)
    "OPENED" -> DoorOpenResult.Opened(0L)
    else -> DoorOpenResult.Failed(
        DoorFailure.entries.firstOrNull { this == "FAILED:${it.name}" } ?: DoorFailure.UNKNOWN
    )
}

internal class SharedPreferencesDoorUnlockStorage(
    private val preferences: SharedPreferences
) : DoorUnlockStorage {
    override fun readAll(): List<DoorUnlockRecord> =
        preferences.all.values.mapNotNull { value ->
            val json = value as? String ?: return@mapNotNull null
            try {
                val record = JSONObject(json)
                val stage = DoorStage.entries.firstOrNull { it.name == record.getString("stage") }
                    ?: return@mapNotNull null
                val terminalMarker = if (record.isNull("terminalMarker")) null else record.getString("terminalMarker")
                val status = DoorUnlockRecordStatus.entries.firstOrNull { it.name == record.optString("status") }
                    ?: if (terminalMarker == null) DoorUnlockRecordStatus.RUNNING else DoorUnlockRecordStatus.FINISHED
                DoorUnlockRecord(
                    operationId = record.getString("operationId"),
                    lockKey = record.getString("lockKey"),
                    stage = stage,
                    startedAtMillis = record.getLong("startedAtMillis"),
                    terminalMarker = terminalMarker,
                    status = status
                )
            } catch (_: JSONException) {
                null
            }
        }

    override fun write(record: DoorUnlockRecord) {
        val json = JSONObject()
            .put("operationId", record.operationId)
            .put("lockKey", record.lockKey)
            .put("stage", record.stage.name)
            .put("startedAtMillis", record.startedAtMillis)
            .put("terminalMarker", record.terminalMarker)
            .put("status", record.status.name)
        check(preferences.edit().putString(record.lockKey, json.toString()).commit()) {
            "无法保存开锁操作状态"
        }
    }
}
