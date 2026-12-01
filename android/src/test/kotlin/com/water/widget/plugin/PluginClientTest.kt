package com.water.widget.plugin

import android.os.IBinder
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginClientTest {
    private val coreReady = CompletableDeferred(Unit)

    @Test
    fun incompatibleProtocolSkipsFetch() = runBlocking {
        val plugin = fakePlugin(version = { 99 }) { error("fetch must not run") }

        assertFailure(PluginFailure.PROTOCOL_INCOMPATIBLE, client(plugin).fetchCards(PACKAGE))
    }

    @Test
    fun protocolV2StillSupportsOrdinaryCards() = runBlocking {
        assertTrue(client(fakePlugin(version = { 2 }) { EMPTY }).fetchCards(PACKAGE) is PluginResult.Success)
    }

    @Test
    fun selectedFileIsDeliveredOnlyAfterAuthorizationAndVersionCheck() = runBlocking {
        val received = mutableListOf<ByteArray>()
        val plugin = fakePlugin(version = { 2 }, importFile = { bytes, mime ->
            assertEquals("text/plain", mime)
            received.add(bytes)
            TWO_CARDS
        }) { error("ordinary fetch must not run") }
        val client = client(plugin)
        val bytes = byteArrayOf(1, 2, 3)
        assertFailure(PluginFailure.PERMISSION_DENIED,
            client.importSelectedFile(PACKAGE, bytes, "text/plain") { false })
        assertTrue(received.isEmpty())
        assertTrue(client.importSelectedFile(PACKAGE, bytes, "text/plain") { true } is PluginResult.Success)
        assertEquals(bytes.toList(), received.single().toList())
    }

    @Test
    fun legacyPluginNeverReceivesSelectedFile() = runBlocking {
        val plugin = fakePlugin(importFile = { _, _ -> error("file must not be sent") }) {
            error("fetch must not run")
        }
        assertFailure(PluginFailure.PROTOCOL_INCOMPATIBLE,
            client(plugin).importSelectedFile(PACKAGE, byteArrayOf(1), "text/plain") { true })
    }

    @Test
    fun oversizeFileNeverConnectsToPlugin() = runBlocking {
        val client = PluginClient(PluginTransport { _, _ -> error("must not connect") })
        assertFailure(PluginFailure.FILE_TOO_LARGE, client.importSelectedFile(
            PACKAGE, ByteArray(PluginContract.MAX_SELECTED_FILE_BYTES + 1), "text/plain"
        ) { true })
    }

    @Test
    fun fetchTimeoutReturnsWhileBinderIsStillBlocked() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val plugin = fakePlugin {
            started.complete(Unit)
            release.await()
            EMPTY
        }
        val packageName = "blocked.fetch"
        val client = client(plugin, packageName, responseTimeoutMillis = 100)

        try {
            val pending = async { client.fetchCards(packageName) }
            withTimeout(WATCHDOG) {
                started.await()
                assertFailure(PluginFailure.TIMEOUT, pending.await())
            }
            assertEquals(1L, release.count)
        } finally {
            release.countDown()
        }
    }

    @Test
    fun versionCheckAlsoHasResponseTimeout() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val plugin = fakePlugin(version = {
            started.complete(Unit)
            release.await()
            1
        }) { error("fetch must not run") }
        val packageName = "blocked.version"

        try {
            val pending = async { client(plugin, packageName, responseTimeoutMillis = 100).fetchCards(packageName) }
            withTimeout(WATCHDOG) {
                started.await()
                assertFailure(PluginFailure.TIMEOUT, pending.await())
            }
            assertEquals(1L, release.count)
        } finally {
            release.countDown()
        }
    }

    @Test
    fun totalBudgetIncludesBindingAndClosesPendingConnection() = runBlocking {
        val waiting = CompletableDeferred<Unit>()
        val neverConnected = CompletableDeferred<PluginBinder>()
        var closed = false
        val client = PluginClient(
            transport = PluginTransport { _, _ ->
                object : PluginConnection {
                    override suspend fun awaitBinder(): PluginBinder {
                        waiting.complete(Unit)
                        return neverConnected.await()
                    }

                    override fun close() {
                        closed = true
                    }
                }
            },
            responseTimeoutMillis = 2_000,
            totalTimeoutMillis = 100
        )

        val pending = async { client.fetchCards("pending.bind") }
        withTimeout(WATCHDOG) {
            waiting.await()
            assertFailure(PluginFailure.TIMEOUT, pending.await())
        }
        assertTrue(closed)
    }

    @Test
    fun oversizedInvalidResponseIsRejectedBeforeParsing() = runBlocking {
        val plugin = fakePlugin { "x".repeat(128 * 1024) }

        assertFailure(PluginFailure.RESPONSE_TOO_LARGE, client(plugin).fetchCards(PACKAGE))
    }

    @Test
    fun responseLimitCountsUtf8Bytes() = runBlocking {
        val plugin = fakePlugin { cardResponse("水".repeat(22_000)) }

        assertFailure(PluginFailure.RESPONSE_TOO_LARGE, client(plugin).fetchCards(PACKAGE))
    }

    @Test
    fun fiftyCardsAreRejected() = runBlocking {
        val cards = (1..50).joinToString(",") { """{"id":"$it","title":"T","body":"B"}""" }
        val plugin = fakePlugin { """{"cards":[$cards]}""" }

        assertFailure(PluginFailure.TOO_MANY_COMPONENTS, client(plugin).fetchCards(PACKAGE))
    }

    @Test
    fun malformedJsonIsRejected() = runBlocking {
        for (response in listOf("{", "{'cards':[]}", """{"cards":[]} trailing""", """{"cards":[null]}""")) {
            assertFailure(PluginFailure.MALFORMED, client(fakePlugin { response }).fetchCards(PACKAGE))
        }
    }

    @Test
    fun sixLevelsOfJsonAreRejected() = runBlocking {
        val plugin = fakePlugin { """{"cards":[],"extra":[[[[[0]]]]]}""" }

        assertFailure(PluginFailure.MALFORMED, client(plugin).fetchCards(PACKAGE))
    }

    @Test
    fun exactResponseCardCountAndDepthLimitsAreAccepted() = runBlocking {
        val cards = (1..20).joinToString(",") { """{"id":"$it","title":"T","body":"B"}""" }
        val prefix = """{"cards":[$cards],"extra":[[[""""
        val suffix = """"]]]}"""
        val plugin = fakePlugin { prefix + "x".repeat(64 * 1024 - prefix.length - suffix.length) + suffix }

        val result = client(plugin).fetchCards(PACKAGE) as PluginResult.Success
        assertEquals(20, result.cards.size)
    }

    @Test
    fun binderDeathWhileFetchingReturnsPluginDied() = runBlocking {
        val binder = FakeBinder()
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val plugin = fakePlugin(binder) {
            started.complete(Unit)
            release.await()
            EMPTY
        }
        val packageName = "dies.fetching"

        try {
            val pending = async { client(plugin, packageName).fetchCards(packageName) }
            withTimeout(WATCHDOG) {
                started.await()
                binder.die()
                assertFailure(PluginFailure.PLUGIN_DIED, pending.await())
            }
            assertEquals(1L, release.count)
        } finally {
            release.countDown()
        }
    }

    @Test
    fun binderDeathAfterSuccessInvalidatesAllCardsForThatPackage() = runBlocking {
        val binder = FakeBinder()
        val plugin = fakePlugin(binder) { TWO_CARDS }
        val registry = registry(mapOf(PACKAGE to plugin))
        val updates = mutableListOf<PluginCardUpdate>()

        withTimeout(WATCHDOG) {
            registry.observeEnabledCards(coreReady).collect { update ->
                updates += update
                if (update.result is PluginResult.Success) binder.die()
            }
        }
        assertEquals(listOf(PACKAGE, PACKAGE), updates.map { it.packageName })
        assertEquals(2, (updates.first().result as PluginResult.Success).cards.size)
        assertFailure(PluginFailure.PLUGIN_DIED, updates.last().result)
    }

    @Test
    fun missingPackageIsReported() = runBlocking {
        val client = PluginClient(transport(emptyMap()))

        assertFailure(PluginFailure.NOT_INSTALLED, client.fetchCards("missing.package"))
    }

    @Test
    fun twoCardsAreParsedAndRequestIsForwardedOffCallerThread() = runBlocking {
        val caller = Thread.currentThread()
        val request = """{"view":"home"}"""
        val observed = AtomicReference<Pair<Thread, String>>()
        val plugin = fakePlugin { json ->
            observed.set(Thread.currentThread() to json)
            TWO_CARDS
        }

        assertEquals(
            PluginResult.Success(listOf(PluginCard("a", "水", "first [card]"), PluginCard("b", "B", "line\n2"))),
            client(plugin).fetchCards(PACKAGE, request)
        )
        assertEquals(request, observed.get().second)
        assertNotEquals(caller, observed.get().first)
    }

    @Test
    fun registryDeliversHealthyCardsWhileOtherPluginIsBlocked() = runBlocking {
        val release = CountDownLatch(1)
        val fetchStarted = CompletableDeferred<Unit>()
        val registry = registry(
            mapOf(
                "blocked" to fakePlugin {
                    fetchStarted.complete(Unit)
                    release.await()
                    EMPTY
                },
                "crashed" to fakePlugin { error("unexpected plugin exception") },
                "healthy" to fakePlugin { TWO_CARDS }
            )
        )

        try {
            val updates = withTimeout(WATCHDOG) {
                registry.observeEnabledCards(coreReady).take(3).toList()
            }
            assertTrue(fetchStarted.isCompleted)
            val results = updates.associate { it.packageName to it.result }
            assertEquals(1, results.values.count { it is PluginResult.Success })
            assertFailure(PluginFailure.UNKNOWN, results.getValue("crashed"))
            assertFailure(PluginFailure.TIMEOUT, results.getValue("blocked"))
            assertTrue(
                updates.indexOfFirst { it.packageName == "healthy" } <
                    updates.indexOfFirst { it.packageName == "blocked" }
            )
            assertEquals(1L, release.count)
        } finally {
            release.countDown()
        }
    }

    @Test
    fun registryWaitsForCoreContentBeforeFetchingPlugins() = runBlocking {
        val coreRendered = CompletableDeferred<Unit>()
        val requested = CompletableDeferred<Unit>()
        val plugin = fakePlugin {
            requested.complete(Unit)
            TWO_CARDS
        }
        val registry = registry(mapOf(PACKAGE to plugin))

        val update = async(start = CoroutineStart.UNDISPATCHED) {
            registry.observeEnabledCards(coreRendered).first()
        }
        yield()
        assertFalse(requested.isCompleted)
        assertFalse(update.isCompleted)

        coreRendered.complete(Unit)
        assertTrue(withTimeout(WATCHDOG) { update.await() }.result is PluginResult.Success)
        assertTrue(requested.isCompleted)
    }

    @Test
    fun registryListsInstalledAndOnlyObservesEnabledPackages() = runBlocking {
        val plugins = mapOf(PACKAGE to fakePlugin { TWO_CARDS }, "disabled" to fakePlugin { EMPTY })
        val registry = registry(plugins)
        registry.setEnabled("disabled", false)

        assertEquals(setOf(PACKAGE), registry.enabledPackages())
        assertEquals(
            listOf(RegisteredPlugin("disabled", false, trusted = true), RegisteredPlugin(PACKAGE, true, trusted = true)),
            registry.installedPlugins()
        )
        val update = withTimeout(WATCHDOG) { registry.observeEnabledCards(coreReady).first() }
        assertEquals(PACKAGE, update.packageName)
        assertTrue(update.result is PluginResult.Success)
    }

    private fun assertFailure(expected: PluginFailure, result: PluginResult) {
        assertEquals(PluginResult.Failure(expected), result)
    }

    private fun registry(plugins: Map<String, PluginBinder>) = PluginRegistry(
        PluginClient(transport(plugins), responseTimeoutMillis = 500),
        object : PluginPreferences {
            private val enabled = plugins.keys.toMutableSet()
            private val imported = mutableSetOf<String>()
            override fun enabledPackages(): Set<String> = enabled.toSet()
            override fun setEnabled(packageName: String, enabled: Boolean) {
                if (enabled) this.enabled.add(packageName) else this.enabled.remove(packageName)
            }
            override fun importedPackages(): Set<String> = imported.toSet()
            override fun addImportedPackage(packageName: String) {
                imported.add(packageName)
            }
        },
        discoverPackages = { plugins.keys },
        isInstalledTrusted = { it in plugins }
    )

    private fun client(
        plugin: PluginBinder,
        packageName: String = PACKAGE,
        responseTimeoutMillis: Long = 2_000
    ) = PluginClient(
        transport(mapOf(packageName to plugin)),
        responseTimeoutMillis = responseTimeoutMillis
    )

    private fun transport(plugins: Map<String, PluginBinder>) = PluginTransport { packageName, _ ->
        val plugin = plugins[packageName] ?: throw PluginCallException(PluginFailure.NOT_INSTALLED)
        object : PluginConnection {
            override suspend fun awaitBinder(): PluginBinder = plugin
            override fun close() = Unit
        }
    }

    private fun fakePlugin(
        binder: FakeBinder = FakeBinder(),
        version: () -> Int = { 1 },
        importFile: (ByteArray, String) -> String = { _, _ -> error("unexpected file") },
        fetch: (String) -> String
    ): PluginBinder = object : PluginBinder(binder.handle) {
        override fun protocolVersion(): Int = version()
        override fun fetchCards(requestJson: String): String = fetch(requestJson)
        override fun importSelectedFile(bytes: ByteArray, mimeType: String): String = importFile(bytes, mimeType)
    }

    private class FakeBinder {
        private val recipient = AtomicReference<IBinder.DeathRecipient>()
        val handle = Proxy.newProxyInstance(
            IBinder::class.java.classLoader,
            arrayOf(IBinder::class.java)
        ) { _, method, args ->
            when (method.name) {
                "linkToDeath" -> recipient.set(args[0] as IBinder.DeathRecipient)
                "unlinkToDeath" -> recipient.compareAndSet(args[0] as IBinder.DeathRecipient, null)
                else -> error("Unexpected Binder call: ${method.name}")
            }
        } as IBinder

        fun die() {
            checkNotNull(recipient.getAndSet(null)).binderDied()
        }
    }

    private fun cardResponse(body: String) = """{"cards":[{"id":"a","title":"A","body":"$body"}]}"""

    private companion object {
        const val PACKAGE = "test.plugin"
        const val WATCHDOG = 5_000L
        const val EMPTY = """{"cards":[]}"""
        const val TWO_CARDS =
            """{"cards":[{"id":"a","title":"水","body":"first [card]"},{"id":"b","title":"B","body":"line\n2"}]}"""
    }
}
