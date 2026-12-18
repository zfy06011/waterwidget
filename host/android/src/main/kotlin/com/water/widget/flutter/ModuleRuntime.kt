package com.water.widget.flutter

import com.water.widget.network.PluginHttp
import java.util.UUID
import java.util.concurrent.atomic.AtomicLongArray
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal enum class ModulePlugin(val id: String) {
    WATER("water"),
    DOOR("door"),
    CAMPUS("weilai"),
    ACADEMIC("xiqueer"),
    DREAM("daomeng");

    companion object {
        private val byId = entries.associateBy(ModulePlugin::id)
        fun forId(id: String) = byId[id]
    }
}

internal data class ModuleAddress(val plugin: ModulePlugin, val feature: String) {
    val route: String get() = "${plugin.id}/$feature"

    companion object {
        fun parse(route: String, allowQueryOnly: Boolean = false): ModuleAddress {
            val plugin = ModulePlugin.forId(route.substringBefore('/'))
            val feature = route.substringAfter('/', "")
            val isQueryOnly = allowQueryOnly && route == "weilai/buildings"
            if (plugin == null || feature.isEmpty() ||
                (!isQueryOnly && BuiltinModuleRoutes.destination(route) != route)) {
                throw BackendFailure("invalid_module", "找不到模块")
            }
            return ModuleAddress(plugin, feature)
        }
    }
}

internal data class FeatureQuery(
    val address: ModuleAddress,
    val page: Int = 1,
    val week: Int = 0,
    val filter: String = "",
    val item: String = "",
    val selection: String = "",
    val fresh: Boolean = false,
    val owner: String? = null,
)

internal class ModuleInput(
    val address: ModuleAddress,
    val op: String,
    private val input: Map<*, *> = emptyMap<String, Any?>(),
) {
    val route: String get() = address.route
    fun text(key: String) = (input[key] as? String).orEmpty()
    fun number(key: String, default: Int): Int = (input[key] as? Number)?.toInt() ?: default
    fun need(key: String) =
        text(key).takeIf(String::isNotBlank) ?: throw BackendFailure("invalid_input", "缺少必要信息")

    fun at(vararg routes: String) {
        if (route !in routes) throw BackendFailure("invalid_operation", "当前功能不支持此操作")
    }
}

/** id remains available to the provider for durable, account-owned records. */
internal data class ModuleSession(val id: String, val instance: Long = 0)

internal interface ModuleBackend {
    val plugin: ModulePlugin
    fun ensureEnabled() = Unit
    fun session(): ModuleSession?
    suspend fun read(request: FeatureQuery): PageData
    suspend fun execute(input: ModuleInput, session: ModuleSession?): PageData
}

internal class BackendFailure(val code: String, message: String) : IllegalStateException(message)

/** The host can publish its current state without initializing network clients on the UI thread. */
internal class ModuleRuntime(
    backends: List<ModuleBackend> = emptyList(),
) {
    @Volatile private var installed = backends.associateBy(ModuleBackend::plugin).also {
        require(it.size == backends.size)
    }
    private val local get() = installed.values.filterIsInstance<HostModule>()

    @Synchronized
    fun bind(plugin: ModulePlugin, backend: ModuleBackend?) {
        require(backend == null || backend.plugin == plugin)
        installed = if (backend == null) installed - plugin else installed + (plugin to backend)
        revisions.incrementAndGet(plugin.ordinal)
    }

    suspend fun <T> change(id: String, block: suspend () -> T): T {
        val plugin = if (id.startsWith("builtin.")) ModulePlugin.forId(id.removePrefix("builtin.")) else null
        val gate = plugin?.let { writes.getValue(it) } ?: return block()
        if (!gate.tryLock()) throw BackendFailure("backend_busy", "请等待当前操作完成后再管理插件")
        try { return block() } finally { gate.unlock() }
    }
    private val writes = ModulePlugin.entries.associateWith { Mutex() }
    private val reads = ModulePlugin.entries.associateWith { Semaphore(3) }
    private val io = Dispatchers.IO.limitedParallelism(9)
    private val revisions = AtomicLongArray(ModulePlugin.entries.size)
    private val salt = UUID.randomUUID().toString()

    private data class SessionView(val session: ModuleSession, val revision: Long)

    private fun provider(plugin: ModulePlugin): ModuleBackend =
        installed[plugin] ?: throw BackendFailure("plugin_disabled", "请先安装并启用插件")

    private fun current(backend: ModuleBackend): SessionView? {
        val epoch = revisions.get(backend.plugin.ordinal)
        val session = backend.session() ?: return null
        return SessionView(session, epoch)
    }

    private fun tag(plugin: ModulePlugin, session: SessionView): String =
        UUID.nameUUIDFromBytes(
            "$salt/${plugin.id}/${session.session.id}/${session.session.instance}/${session.revision}"
                .toByteArray(Charsets.UTF_8),
        ).toString()

    suspend fun refreshHostAccess() = withContext(io) {
        local.forEach(HostModule::refreshAccess)
    }

    fun hostSnapshot(): PageData {
        val owners = mutableMapOf<String, String>()
        val snapshot = mutableMapOf<String, Any?>()
        for (backend in local) {
            val plugin = backend.plugin
            val before = backend.session()
            val data = backend.publish()
            if (before != backend.session()) revisions.incrementAndGet(plugin.ordinal)
            if (plugin == ModulePlugin.DOOR) snapshot["door"] = data else snapshot.putAll(data)
            current(backend)?.let { owners[plugin.id] = tag(plugin, it) }
        }
        snapshot["hostOwners"] = owners
        return snapshot
    }

    suspend fun legacyAction(op: String, id: String?): PageData {
        val route = HostModule.legacyRoute(op)
        val backend = provider(route.plugin)
        val owner = current(backend)?.let { tag(route.plugin, it) }
        return action(ModuleInput(route, op, mapOf("item" to id, "owner" to owner)))
    }

    suspend fun sessions(): PageData = withContext(io) {
        val owners = installed.map { (plugin, backend) ->
            val view = try {
                backend.ensureEnabled()
                current(backend)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            plugin.id to view?.let { tag(plugin, it) }
        }.toMap()
        ModulePlugin.entries.associate { it.id to (owners[it.id] != null) } + ("owners" to owners)
    }

    suspend fun read(request: FeatureQuery): PageData = withContext(io) {
        val backend = provider(request.address.plugin)
        backend.ensureEnabled()
        val initial = current(backend) ?: return@withContext mapOf("loggedIn" to false)
        val timeout = if (request.address.route == "weilai/devices") 75_000L else 38_000L
        if (request.owner != null && request.owner != tag(backend.plugin, initial)) sessionChanged()
        readChecked(backend, initial, timeout) { backend.read(request) } + ("loggedIn" to true)
    }

    suspend fun action(request: ModuleInput): PageData {
        val plugin = request.address.plugin
        if (plugin == ModulePlugin.WATER || plugin == ModulePlugin.DOOR) {
            HostModule.validate(request)
            // Do not queue an active flow's stop behind network traffic or another write.
            if (request.op == "stopWater") return provider(plugin).execute(request, null)
        } else if (request.op !in operations.getValue(plugin)) {
            throw BackendFailure("invalid_operation", "当前插件不支持此操作")
        }
        return withContext(io) { dispatch(provider(plugin), request) }
    }

    private suspend fun dispatch(backend: ModuleBackend, request: ModuleInput): PageData {
        val plugin = backend.plugin
        if (request.op in readOperations) {
            backend.ensureEnabled()
            val before = authorize(backend, request)
            return readChecked(backend, before, 38_000L) {
                backend.execute(request, before?.session)
            }
        }

        val gate = writes.getValue(plugin)
        if (!gate.tryLock()) throw BackendFailure("backend_busy", "当前操作还在处理，请稍候")
        try {
            if (installed[plugin] !== backend) sessionChanged()
            backend.ensureEnabled()
            val before = authorize(backend, request)
            // A user-approved write runs once. System camera and checkout retain their own lifecycle.
            val result = if (backend is HostModule) backend.execute(request, before?.session)
                else PluginHttp.withRequest { backend.execute(request, before?.session) }
            if (backend !is HostModule && request.op in authTransitions) {
                revisions.incrementAndGet(plugin.ordinal)
            } else if (request.op != "selectAccount" && before != null && current(backend) != before) {
                sessionChanged()
            }
            return result
        } finally {
            gate.unlock()
        }
    }

    private suspend fun readChecked(
        backend: ModuleBackend, before: SessionView?, timeout: Long, operation: suspend () -> PageData,
    ): PageData = withTimeoutOrNull(timeout) {
        reads.getValue(backend.plugin).withPermit {
            checkReadAccess(backend, before)
            val result = PluginHttp.withRequest { operation() }
            currentCoroutineContext().ensureActive()
            checkReadAccess(backend, before)
            result
        }
    } ?: throw BackendFailure("feature_timeout", "读取超时，请稍后重试")

    private fun checkReadAccess(backend: ModuleBackend, before: SessionView?) {
        backend.ensureEnabled()
        if (installed[backend.plugin] !== backend ||
            (before != null && current(backend) != before)) sessionChanged()
    }

    private fun authorize(backend: ModuleBackend, request: ModuleInput): SessionView? {
        if (request.op in anonymous) return null
        val before = current(backend) ?: sessionChanged()
        if (tag(backend.plugin, before) != request.text("owner")) sessionChanged()
        return before
    }

    private fun sessionChanged(): Nothing =
        throw BackendFailure("backend_session", "账号已变更或已退出，请重新打开此页")

    private companion object {
        val anonymous = setOf("schools", "sendCode", "login", "doorBinding")
        val authTransitions = setOf("login", "logout", "verifyAccount")
        val readOperations = setOf("schools", "device", "order", "campusList", "campusEvent", "myRecord", "course", "pending", "signupResult", "verify")
        val operations = mapOf(
            ModulePlugin.CAMPUS to setOf("login", "logout", "sendCode", "scan", "device", "favorite",
                "quote", "commit", "pending", "cashier", "pay", "payStatus", "order", "pause", "finish", "cancelOrder"),
            ModulePlugin.ACADEMIC to setOf("login", "logout", "schools", "sync", "renew", "course", "verify", "checkin"),
            ModulePlugin.DREAM to setOf("login", "logout", "verifyAccount", "restoreWeb", "authorizeActivities", "qrBegin", "qrPoll", "myRecord",
                "campusList", "campusEvent", "signup", "cancelSignup", "signupResult"),
        )
    }
}
