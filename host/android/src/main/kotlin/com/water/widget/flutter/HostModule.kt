package com.water.widget.flutter

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class HostSnapshot(val owner: ModuleSession?, val data: PageData)

/** The native ViewModels own live state. Only immutable snapshots cross the dispatcher boundary. */
internal class HostModule(
    override val plugin: ModulePlugin,
    private val enabled: () -> Boolean,
    private val capture: () -> HostSnapshot,
    private val dispatch: (String, String?) -> Unit,
    private val main: CoroutineDispatcher = Dispatchers.Main.immediate,
) : ModuleBackend {
    @Volatile private var latest = HostSnapshot(null, emptyMap())
    @Volatile private var canPublish = false

    fun refreshAccess() {
        canPublish = enabled()
    }

    fun publish(): PageData {
        val snapshot = when {
            canPublish -> capture()
            plugin == ModulePlugin.WATER -> {
                val state = capture().data
                HostSnapshot(null, mapOf("session" to state["session"], "stopping" to state["stopping"]))
            }
            else -> HostSnapshot(null, emptyMap())
        }
        latest = snapshot
        return snapshot.data
    }

    override fun session() = latest.owner.takeIf { canPublish }

    override fun ensureEnabled() {
        if (!enabled()) throw BackendFailure("plugin_disabled", "请先启用对应的官方插件")
    }

    override suspend fun read(request: FeatureQuery): PageData = latest.data

    override suspend fun execute(input: ModuleInput, session: ModuleSession?): PageData = withContext(main) {
        if (session != null && capture().owner != session) {
            throw BackendFailure("backend_session", "账号或绑定已变更，请刷新后再操作")
        }
        dispatch(input.op, input.text("item").ifBlank { null })
        emptyMap()
    }

    companion object {
        private val routes = mapOf(
            "water/start" to setOf("startWater", "stopWater", "waterEstimate"),
            "water/devices" to setOf("addDevice", "deviceDetail", "selectDevice", "refresh"),
            "water/wallet" to setOf("wallet", "refresh"),
            "water/tasks" to setOf("tasks", "autoTasks", "records"),
            "water/account" to setOf("accounts", "selectAccount"),
            "door/open" to setOf("doorOpen", "doorBluetooth", "doorPermission", "doorBinding"),
            "door/history" to setOf("doorBinding"),
        )

        fun validate(input: ModuleInput) {
            val login = input.address.plugin == ModulePlugin.WATER && input.op == "login"
            if (!login && input.op !in routes[input.route].orEmpty()) {
                throw BackendFailure("invalid_operation", "当前功能不支持此操作")
            }
            if (input.op in setOf("selectDevice", "deviceDetail", "selectAccount")) input.need("item")
        }

        fun legacyRoute(op: String): ModuleAddress {
            val route = if (op == "login") "water/account" else routes.entries.firstOrNull { op in it.value }?.key
            return ModuleAddress.parse(route ?: throw BackendFailure("invalid_operation", "未知宿主操作"))
        }
    }
}
