package com.water.widget.flutter

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleRuntimeTest {
    @Test
    fun packageRemovalBlocksLoginReadsAndOldOwnersIndependently() = runBlocking {
        val academic = Stub(ModulePlugin.ACADEMIC)
        val dream = Stub(ModulePlugin.DREAM)
        val runtime = ModuleRuntime(listOf(academic, dream))
        for (backend in listOf(academic, dream)) {
            val other = if (backend === academic) dream else academic
            val id = backend.plugin.id
            assertEquals(backend.plugin, ModulePlugin.forId(id))
            val route = ModuleAddress.parse("$id/account")
            val old = owner(runtime, id)
            val untouched = owner(runtime, other.plugin.id)
            backend.enabled = false
            runtime.bind(backend.plugin, null)
            assertEquals(false, runtime.sessions()[id])
            expectCode("plugin_disabled") { runtime.action(ModuleInput(route, "login")) }
            expectCode("plugin_disabled") { runtime.read(FeatureQuery(route)) }
            backend.enabled = true
            runtime.bind(backend.plugin, backend)
            expectCode("backend_session") { runtime.read(FeatureQuery(route, owner = old)) }
            assertEquals(true, runtime.read(FeatureQuery(route, owner = owner(runtime, id)))["loggedIn"])
            assertEquals(untouched, owner(runtime, other.plugin.id))
        }
    }

    @Test
    fun fastReenableCannotDeliverAnOldResponse() = runBlocking {
        val dream = Stub(ModulePlugin.DREAM)
        val runtime = ModuleRuntime(listOf(dream))
        dream.load = {
            runtime.bind(dream.plugin, null)
            runtime.bind(dream.plugin, dream)
            mapOf("result" to "stale")
        }
        expectCode("backend_session") { runtime.read(FeatureQuery(ModuleAddress.parse("daomeng/my"))) }
    }

    @Test
    fun anOldOwnerCannotReadOrWriteAfterSameAccountSignsInAgain() = runBlocking {
        val backend = Stub(ModulePlugin.CAMPUS)
        val runtime = ModuleRuntime(listOf(backend))
        val route = ModuleAddress.parse("weilai/devices")
        val old = owner(runtime, "weilai")
        runtime.action(ModuleInput(route, "login"))
        val renewed = owner(runtime, "weilai")

        assertNotEquals(old, renewed)
        expectCode("backend_session") { runtime.read(FeatureQuery(route, owner = old)) }
        expectCode("backend_session") { runtime.action(ModuleInput(route, "favorite", mapOf("owner" to old))) }
        assertEquals(true, runtime.read(FeatureQuery(route, owner = renewed))["loggedIn"])
    }

    @Test
    fun lateResultIsRejectedAfterSwitchingAccount() = runBlocking {
        val backend = Stub(ModulePlugin.DREAM)
        val runtime = ModuleRuntime(listOf(backend))
        val started = CompletableDeferred<Unit>()
        val complete = CompletableDeferred<Unit>()
        backend.load = {
            started.complete(Unit)
            complete.await()
            mapOf("private" to "old account")
        }
        val task = async {
            runCatching { runtime.read(FeatureQuery(ModuleAddress.parse("daomeng/my"))) }
        }
        started.await()
        backend.account = ModuleSession("switched")
        complete.complete(Unit)
        assertEquals("backend_session", (task.await().exceptionOrNull() as BackendFailure).code)
    }

    @Test
    fun disablingAPluginRejectsAReadThatFinishesLater() = runBlocking {
        val backend = Stub(ModulePlugin.CAMPUS)
        val runtime = ModuleRuntime(listOf(backend))
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val route = ModuleAddress.parse("weilai/devices")
        val owner = owner(runtime, "weilai")
        backend.load = {
            started.complete(Unit)
            finish.await()
            mapOf("result" to "stale")
        }
        val request = async { expectCode("plugin_disabled") { runtime.read(FeatureQuery(route, owner = owner)) } }
        started.await()
        backend.enabled = false
        finish.complete(Unit)
        request.await()
    }

    @Test
    fun concurrentWritesAreRejectedOnlyForTheirOwnPlugin() = runBlocking {
        val campus = Stub(ModulePlugin.CAMPUS)
        val dream = Stub(ModulePlugin.DREAM)
        val runtime = ModuleRuntime(listOf(campus, dream))
        val started = CompletableDeferred<Unit>()
        val complete = CompletableDeferred<Unit>()
        campus.perform = {
            started.complete(Unit)
            complete.await()
            mapOf("completed" to true)
        }
        val campusRoute = ModuleAddress.parse("weilai/recharge")
        val campusOwner = owner(runtime, "weilai")
        val pay = ModuleInput(campusRoute, "pay", mapOf("owner" to campusOwner))
        val task = async { runtime.action(pay) }
        started.await()
        try {
            expectCode("backend_busy") { runtime.action(pay) }
            val dreamRoute = ModuleAddress.parse("daomeng/events")
            val dreamOwner = owner(runtime, "daomeng")
            assertEquals("signup",
                runtime.action(ModuleInput(dreamRoute, "signup", mapOf("owner" to dreamOwner)))["operation"])
            expectCode("invalid_operation") { runtime.action(ModuleInput(dreamRoute, "pay")) }
        } finally {
            complete.complete(Unit)
        }
        assertEquals(true, task.await()["completed"])
    }

    @Test
    fun buildingLookupCanOnlyBeUsedAsAQuery() = runBlocking {
        expectCode("invalid_module") { ModuleAddress.parse("weilai/buildings") }
        assertEquals("buildings", ModuleAddress.parse("weilai/buildings", allowQueryOnly = true).feature)
        expectCode("invalid_module") { ModuleAddress.parse("xiqueer/buildings", allowQueryOnly = true) }
    }

    private suspend fun owner(runtime: ModuleRuntime, plugin: String) =
        (runtime.sessions()["owners"] as Map<*, *>)[plugin] as String

    private suspend fun expectCode(code: String, action: suspend () -> Any?) {
        val error = runCatching { action() }.exceptionOrNull()
        assertTrue("Expected $code, got $error", error is BackendFailure)
        assertEquals(code, (error as BackendFailure).code)
    }

    private class Stub(override val plugin: ModulePlugin) : ModuleBackend {
        @Volatile var account = ModuleSession("original")
        @Volatile var enabled = true
        var load: suspend () -> PageData = { emptyMap() }
        var perform: suspend (ModuleInput) -> PageData = { mapOf("operation" to it.op) }
        override fun session() = account
        override fun ensureEnabled() {
            if (!enabled) throw BackendFailure("plugin_disabled", "Disabled")
        }
        override suspend fun read(request: FeatureQuery) = load()
        override suspend fun execute(input: ModuleInput, session: ModuleSession?) = perform(input)
    }
}
