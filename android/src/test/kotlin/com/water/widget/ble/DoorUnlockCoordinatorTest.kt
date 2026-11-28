package com.water.widget.ble

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class DoorUnlockCoordinatorTest {
    private val now = AtomicLong(1_000L)

    @Test
    fun `overlapping requests for the same key run once`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val factories = AtomicInteger()
        val calls = AtomicInteger()
        val coordinator = coordinator {
            factories.incrementAndGet()
            runner {
                calls.incrementAndGet()
                started.complete(Unit)
                finish.await()
                DoorOpenResult.Opened(15L)
            }
        }

        val first = async { coordinator.requestUnlock("a") }
        started.await()
        val second = coordinator.requestUnlock("a")
        assertEquals(UnlockTicket("1000-1", deduplicated = true), second)
        assertFalse(first.isCompleted)
        finish.complete(Unit)
        assertEquals(UnlockTicket(second.operationId, deduplicated = false), first.await())
        assertEquals(1, factories.get())
        assertEquals(1, calls.get())
    }

    @Test
    fun `requests for different keys overlap independently`() = runBlocking {
        val startedA = CompletableDeferred<Unit>()
        val startedB = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val coordinator = coordinator { lockKey ->
            runner {
                calls.incrementAndGet()
                (if (lockKey == "a") startedA else startedB).complete(Unit)
                finish.await()
                DoorOpenResult.Opened(15L)
            }
        }

        val first = async { coordinator.requestUnlock("a") }
        startedA.await()
        val second = async { coordinator.requestUnlock("b") }
        startedB.await()
        assertEquals(2, calls.get())
        assertNull(coordinator.observe("a")!!.terminal)
        assertNull(coordinator.observe("b")!!.terminal)
        finish.complete(Unit)
        assertFalse(first.await().deduplicated)
        assertFalse(second.await().deduplicated)
        assertNotEquals(first.await().operationId, second.await().operationId)
    }

    @Test
    fun `terminal result stays visible and a new request gets a new id`() = runBlocking {
        val calls = AtomicInteger()
        val result = DoorOpenResult.Opened(12L, batteryPercent = 75)
        val coordinator = coordinator {
            runner {
                calls.incrementAndGet()
                result
            }
        }

        val first = coordinator.requestUnlock("a")
        assertEquals("1000-1", first.operationId)
        val finished = UnlockSnapshot(first.operationId, DoorStage.DONE, result, 1_000L)
        now.addAndGet(59_999L)
        repeat(4) { assertEquals(finished, coordinator.observe("a")) }
        now.addAndGet(1L)
        assertEquals(finished, coordinator.observe("a"))

        val second = coordinator.requestUnlock("a")
        val third = coordinator.requestUnlock("a")
        assertEquals(UnlockTicket("61000-2", deduplicated = false), second)
        assertEquals(UnlockTicket("61000-3", deduplicated = false), third)
        assertEquals(3, calls.get())
        assertEquals(third.operationId, coordinator.observe("a")!!.operationId)
    }

    @Test
    fun `runner exception persists an unknown failure and allows retry`() = runBlocking {
        val storage = InMemoryStorage()
        val calls = AtomicInteger()
        val coordinator = coordinator(storage) {
            runner {
                if (calls.incrementAndGet() == 1) throw IllegalStateException("runner error")
                DoorOpenResult.Opened(15L)
            }
        }

        val first = coordinator.requestUnlock("a")
        assertEquals(
            UnlockSnapshot(
                first.operationId, DoorStage.FAILED,
                DoorOpenResult.Failed(DoorFailure.UNKNOWN, "runner error"), 1_000L
            ),
            coordinator.observe("a")
        )
        assertEquals("FAILED:UNKNOWN", storage.readAll().single().terminalMarker)
        val retry = coordinator.requestUnlock("a")
        assertFalse(retry.deduplicated)
        assertNotEquals(first.operationId, retry.operationId)
        assertEquals(DoorOpenResult.Opened(15L), coordinator.observe("a")!!.terminal)
    }

    @Test
    fun `cancellation propagates unchanged and releases the key`() = runBlocking {
        val storage = InMemoryStorage()
        val cancellation = CancellationException("runner cancelled")
        val calls = AtomicInteger()
        val coordinator = coordinator(storage) {
            runner {
                if (calls.incrementAndGet() == 1) throw cancellation
                DoorOpenResult.Opened(15L)
            }
        }

        val thrown = try {
            coordinator.requestUnlock("a")
            null
        } catch (error: CancellationException) {
            error
        }
        assertSame(cancellation, thrown)
        assertNull(coordinator.observe("a"))
        assertNull(storage.readAll().single().terminalMarker)
        assertEquals(UnlockTicket("1000-2", deduplicated = false), coordinator.requestUnlock("a"))
    }

    @Test
    fun `unfinished records restore as unconfirmed with nonnegative elapsed time`() {
        val storage = InMemoryStorage().apply {
            write(DoorUnlockRecord("700-1", "a", DoorStage.UNLOCKING, 700L))
            write(DoorUnlockRecord("1500-2", "b", DoorStage.IDENTITY, 1_500L))
        }
        val coordinator = coordinator(storage) { error("observe invoked a runner") }
        now.addAndGet(100L)

        assertEquals(
            UnlockSnapshot("700-1", DoorStage.UNLOCKING, DoorOpenResult.Unconfirmed(400L), 700L, true),
            coordinator.observe("a")
        )
        assertEquals(
            UnlockSnapshot("1500-2", DoorStage.IDENTITY, DoorOpenResult.Unconfirmed(0L), 1_500L, true),
            coordinator.observe("b")
        )
        assertTrue(storage.readAll().all { it.terminalMarker == null })
    }

    @Test
    fun `completed records preserve their terminal kind and failure reason after restart`() = runBlocking {
        val storage = InMemoryStorage()
        val results = mapOf(
            "opened" to DoorOpenResult.Opened(25L, batteryPercent = 75),
            "unconfirmed" to DoorOpenResult.Unconfirmed(20L),
            "failed" to DoorOpenResult.Failed(DoorFailure.CONNECT_FAILED, "details", batteryPercent = 75)
        )
        val original = coordinator(storage) { lockKey -> runner { results.getValue(lockKey) } }
        val tickets = results.keys.associateWith { original.requestUnlock(it) }
        now.addAndGet(61_000L)
        val restored = coordinator(storage) { error("observe invoked a runner") }

        val expected = mapOf(
            "opened" to DoorOpenResult.Opened(0L),
            "unconfirmed" to DoorOpenResult.Unconfirmed(0L),
            "failed" to DoorOpenResult.Failed(DoorFailure.CONNECT_FAILED)
        )
        repeat(4) {
            for ((key, result) in expected) {
                val snapshot = restored.observe(key)!!
                assertEquals(tickets.getValue(key).operationId, snapshot.operationId)
                assertEquals(result, snapshot.terminal)
                assertFalse(snapshot.recoveredFromCrash)
            }
        }
    }

    @Test
    fun `every stage is visible and persisted before the next callback`() = runBlocking {
        val storage = InMemoryStorage()
        val stages = listOf(
            DoorStage.CONNECTING, DoorStage.SUBSCRIBING, DoorStage.HANDSHAKE,
            DoorStage.IDENTITY, DoorStage.UNLOCKING, DoorStage.DONE
        )
        val observed = mutableListOf<DoorStage>()
        lateinit var coordinator: DoorUnlockCoordinator
        coordinator = coordinator(storage) {
            runner { onStage ->
                assertEquals(DoorStage.IDLE, coordinator.observe("a")!!.stage)
                for (stage in stages) {
                    onStage(stage)
                    val snapshot = coordinator.observe("a")!!
                    observed.add(snapshot.stage)
                    assertNull(snapshot.terminal)
                    assertEquals(stage, storage.readAll().single().stage)
                }
                DoorOpenResult.Opened(5L)
            }
        }

        val ticket = coordinator.requestUnlock("a")
        assertEquals(stages, observed)
        assertEquals(
            UnlockSnapshot(ticket.operationId, DoorStage.DONE, DoorOpenResult.Opened(5L), 1_000L),
            coordinator.observe("a")
        )
    }

    @Test
    fun `observing an unknown key returns null without running anything`() {
        val storage = InMemoryStorage()
        val coordinator = coordinator(storage) { error("observe invoked a runner") }

        assertNull(coordinator.observe("unknown"))
        assertTrue(storage.readAll().isEmpty())
    }

    @Test
    fun `get returns one instance for different context wrappers`() {
        val preferences = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)
        ) { _, method, _ ->
            check(method.name == "getAll")
            emptyMap<String, Any>()
        } as SharedPreferences
        val appContext = object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                assertEquals("dorm_door_operation", name)
                assertEquals(Context.MODE_PRIVATE, mode)
                return preferences
            }
        }
        val firstContext = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = appContext
        }
        val secondContext = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = appContext
        }

        assertSame(DoorUnlockCoordinator.get(firstContext), DoorUnlockCoordinator.get(secondContext))
    }

    @Test
    fun `cancellation during handshake is hidden after restart`() = runBlocking {
        val preferences = OperationPreferences()
        val storage = SharedPreferencesDoorUnlockStorage(preferences.prefs)
        val ready = CompletableDeferred<Unit>()
        val original = coordinator(storage) {
            runner { onStage ->
                onStage(DoorStage.HANDSHAKE)
                ready.complete(Unit)
                awaitCancellation()
            }
        }

        val request = async { original.requestUnlock("a") }
        ready.await()
        request.cancelAndJoin()

        assertNull(original.observe("a"))
        assertEquals(DoorUnlockRecordStatus.CANCELLED, storage.readAll().single().status)
        val restored = coordinator(SharedPreferencesDoorUnlockStorage(preferences.prefs)) {
            error("observe invoked a runner")
        }
        assertNull(restored.observe("a"))
    }

    @Test
    fun `cancellation while unlocking stays unconfirmed after restart`() = runBlocking {
        val preferences = OperationPreferences()
        val storage = SharedPreferencesDoorUnlockStorage(preferences.prefs)
        val ready = CompletableDeferred<Unit>()
        val original = coordinator(storage) {
            runner { onStage ->
                onStage(DoorStage.UNLOCKING)
                ready.complete(Unit)
                awaitCancellation()
            }
        }

        val request = async { original.requestUnlock("a") }
        ready.await()
        now.addAndGet(24L)
        request.cancelAndJoin()

        assertEquals(DoorOpenResult.Unconfirmed(24L), original.observe("a")?.terminal)
        assertEquals(DoorUnlockRecordStatus.RUNNING, storage.readAll().single().status)
        assertNull(storage.readAll().single().terminalMarker)
        val restored = coordinator(SharedPreferencesDoorUnlockStorage(preferences.prefs)) {
            error("observe invoked a runner")
        }
        assertEquals(
            UnlockSnapshot("1000-1", DoorStage.UNLOCKING, DoorOpenResult.Unconfirmed(24L), 1_000L, true),
            restored.observe("a")
        )
    }

    @Test
    fun `records written before status field still recover`() {
        val preferences = OperationPreferences().apply {
            records["a"] = """{"operationId":"700-1","lockKey":"a","stage":"IDENTITY","startedAtMillis":700}"""
            records["b"] = """{"operationId":"800-2","lockKey":"b","stage":"DONE","startedAtMillis":800,"terminalMarker":"OPENED"}"""
        }
        val restored = coordinator(SharedPreferencesDoorUnlockStorage(preferences.prefs)) {
            error("observe invoked a runner")
        }
        assertEquals(DoorOpenResult.Unconfirmed(300L), restored.observe("a")?.terminal)
        assertEquals(DoorOpenResult.Opened(0L), restored.observe("b")?.terminal)
        assertFalse(checkNotNull(restored.observe("b")).recoveredFromCrash)
    }

    @Test
    fun `home joins tile unlock and observes the same operation without recording a second attempt`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val result = DoorOpenResult.Opened(27L)
        val binding = entryBinding()
        val coordinator = coordinator { key ->
            assertEquals(binding.identity, key)
            runner { onStage ->
                check(calls.incrementAndGet() == 1) { "duplicate execution" }
                onStage(DoorStage.HANDSHAKE)
                started.complete(Unit)
                finish.await()
                result
            }
        }
        val tileResult = CompletableDeferred<DoorOpenResult?>()
        val tile = async { DoorUnlockService.submitUnlock(coordinator, binding) { tileResult.complete(it) } }
        select {
            started.onAwait { }
            tile.onAwait { error("tile finished before the runner started: $it") }
        }

        val home = DormDoorViewModel.submitUnlock(coordinator, binding) { _, _ ->
            error("the joined home request must not record an attempt")
        }
        val running = coordinator.observeChanges(binding.identity).first()
        assertEquals(UnlockTicket("1000-1", deduplicated = true), home)
        assertEquals(home.operationId, running?.operationId)
        assertEquals(DoorStage.HANDSHAKE, running?.stage)
        assertEquals(1, calls.get())
        finish.complete(Unit)
        assertEquals(UnlockTicket(home.operationId, deduplicated = false), tile.await())
        assertEquals(result, tileResult.await())
        assertEquals(result, coordinator.observeChanges(binding.identity).first()?.terminal)
        assertEquals(1, calls.get())
    }

    @Test
    fun `tile joins home unlock and waits for its receipt without running BLE again`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val result = DoorOpenResult.Unconfirmed(35L)
        val binding = entryBinding()
        val coordinator = coordinator { key ->
            assertEquals(binding.identity, key)
            runner { onStage ->
                check(calls.incrementAndGet() == 1) { "duplicate execution" }
                onStage(DoorStage.UNLOCKING)
                started.complete(Unit)
                finish.await()
                result
            }
        }
        val homeResult = CompletableDeferred<DoorOpenResult>()
        val home = async {
            DormDoorViewModel.submitUnlock(coordinator, binding) { _, opened -> homeResult.complete(opened) }
        }
        select {
            started.onAwait { }
            home.onAwait { error("home finished before the runner started: $it") }
        }
        val joined = CompletableDeferred<UnlockTicket>()
        val tileResult = CompletableDeferred<DoorOpenResult?>()
        val tile = async {
            DoorUnlockService.submitUnlock(coordinator, binding, onJoined = { joined.complete(it) }) {
                tileResult.complete(it)
            }
        }

        val ticket = select {
            joined.onAwait { it }
            tile.onAwait { error("tile finished without joining the active unlock: $it") }
        }
        assertEquals(UnlockTicket("1000-1", deduplicated = true), ticket)
        assertEquals(DoorStage.UNLOCKING, coordinator.observe(binding.identity)?.stage)
        assertFalse(tileResult.isCompleted)
        assertEquals(1, calls.get())
        finish.complete(Unit)
        assertEquals(UnlockTicket(ticket.operationId, deduplicated = false), home.await())
        assertEquals(ticket, tile.await())
        assertEquals(result, homeResult.await())
        assertEquals(result, tileResult.await())
        assertEquals(1, calls.get())
    }

    private fun entryBinding() = DoorLockBinding(
        serviceDeviceId = "service-id",
        identity = "a",
        authKey = "k".repeat(32),
        rand16Hex = "0".repeat(32)
    )

    private fun coordinator(
        storage: DoorUnlockStorage = InMemoryStorage(),
        runnerFactory: (String) -> UnlockRunner
    ): DoorUnlockCoordinator = DoorUnlockCoordinator(runnerFactory, now::get, storage)

    private fun runner(block: suspend ((DoorStage) -> Unit) -> DoorOpenResult): UnlockRunner =
        object : UnlockRunner {
            override suspend fun run(onStage: (DoorStage) -> Unit): DoorOpenResult = block(onStage)
        }

    private class InMemoryStorage : DoorUnlockStorage {
        private val records = ConcurrentHashMap<String, DoorUnlockRecord>()

        override fun readAll(): List<DoorUnlockRecord> = records.values.toList()

        override fun write(record: DoorUnlockRecord) {
            records[record.lockKey] = record
        }
    }

    private class OperationPreferences {
        val records = ConcurrentHashMap<String, String>()
        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getAll" -> records.toMap()
                "edit" -> editor()
                else -> error("unexpected SharedPreferences method: ${method.name}")
            }
        } as SharedPreferences

        private fun editor(): SharedPreferences.Editor {
            val changes = mutableMapOf<String, String>()
            return Proxy.newProxyInstance(
                SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)
            ) { proxy, method, args ->
                when (method.name) {
                    "putString" -> proxy.also { changes[args[0] as String] = args[1] as String }
                    "commit" -> true.also { records.putAll(changes) }
                    else -> error("unexpected Editor method: ${method.name}")
                }
            } as SharedPreferences.Editor
        }
    }
}
