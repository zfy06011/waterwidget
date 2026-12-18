package com.water.widget.flutter

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class HostModuleTest {
    private var selected: String? = "first"
    private var enabled = true
    private val calls = mutableListOf<String>()

    private fun host(plugin: ModulePlugin) = HostModule(
        plugin, { enabled },
        { HostSnapshot(selected?.let(::ModuleSession), mapOf("source" to plugin.id)) },
        { op, id -> calls.add("$op/$id") },
        Dispatchers.Unconfined,
    )

    private val runtime = ModuleRuntime(listOf(host(ModulePlugin.WATER), host(ModulePlugin.DOOR)))

    @Before fun loadPermissions() = runBlocking { runtime.refreshHostAccess() }

    @Test fun disablingHostPluginsDropsPublishedPrivateFieldsAndOwners() = runBlocking {
        assertEquals("water", runtime.hostSnapshot()["source"])
        enabled = false
        runtime.refreshHostAccess()
        val hidden = runtime.hostSnapshot()
        assertNull(hidden["source"])
        assertTrue((hidden["door"] as Map<*, *>).isEmpty())
        assertTrue((hidden["hostOwners"] as Map<*, *>).isEmpty())
        enabled = true
        runtime.refreshHostAccess()
        assertEquals("water", runtime.hostSnapshot()["source"])
    }

    private fun action(route: String, op: String, owner: String? = null, item: String? = null) =
        ModuleInput(ModuleAddress.parse(route), op, mapOf("owner" to owner, "item" to item))

    private suspend fun fails(code: String, operation: suspend () -> Unit) {
        val failure = runCatching { operation() }.exceptionOrNull()
        assertEquals(code, (failure as? BackendFailure)?.code)
    }

    @Test fun snapshotsAndFeatureReadsUseTheSameOwnerAndPartition() = runBlocking {
        val state = runtime.hostSnapshot()
        val owners = state["hostOwners"] as Map<*, *>
        assertEquals("water", state["source"])
        assertEquals("door", (state["door"] as Map<*, *>)["source"])
        assertNotEquals(owners["water"], owners["door"])
        for (route in listOf("water/start", "water/devices", "water/wallet", "water/tasks",
                "water/account", "door/open", "door/history")) {
            val plugin = route.substringBefore('/')
            val address = ModuleAddress.parse(route)
            val response = runtime.read(FeatureQuery(address, owner = owners[plugin] as String))
            assertEquals(plugin, response["source"])
            assertEquals(true, response["loggedIn"])
        }
    }

    @Test fun staleOwnerIsRejectedEvenBeforeTheNextPush() = runBlocking {
        val owners = runtime.hostSnapshot()["hostOwners"] as Map<*, *>
        val old = owners["door"] as String
        selected = "new"
        fails("backend_session") { runtime.action(action("door/open", "doorOpen", old)) }
        val current = runtime.hostSnapshot()["hostOwners"] as Map<*, *>
        fails("backend_session") { runtime.action(action("door/open", "doorOpen", old)) }
        runtime.action(action("door/open", "doorOpen", current["door"] as String))
        selected = "first"
        runtime.hostSnapshot()
        fails("backend_session") { runtime.action(action("door/open", "doorOpen", old)) }
        assertEquals(listOf("doorOpen/null"), calls)
    }

    @Test fun routeAndEnableChecksCoverBothOldAndNewEntryPoints() = runBlocking {
        runtime.hostSnapshot()
        fails("invalid_operation") { runtime.action(action("door/history", "doorOpen")) }
        fails("invalid_operation") { runtime.action(action("water/start", "doorOpen")) }
        fails("invalid_input") { runtime.action(action("water/devices", "selectDevice", item = " ")) }
        runtime.legacyAction("selectDevice", "d1")
        enabled = false
        fails("plugin_disabled") { runtime.legacyAction("doorBinding", null) }
        fails("plugin_disabled") { runtime.action(action("water/account", "login")) }
        assertEquals(listOf("selectDevice/d1"), calls)
    }

    @Test fun anActiveFlowCanStopEvenWhenLoggedOutAndDisabled() = runBlocking {
        selected = null
        runtime.hostSnapshot()
        runtime.action(action("water/account", "login"))
        runtime.action(action("door/history", "doorBinding"))
        fails("backend_session") { runtime.action(action("water/start", "startWater")) }
        enabled = false
        runtime.action(action("water/start", "stopWater"))
        runtime.legacyAction("stopWater", null)
        assertEquals(listOf("login/null", "doorBinding/null", "stopWater/null", "stopWater/null"), calls)
    }
}
