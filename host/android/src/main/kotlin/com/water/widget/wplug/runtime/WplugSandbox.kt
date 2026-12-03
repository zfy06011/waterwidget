package com.water.widget.wplug.runtime

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal object SandboxProtocol {
    const val EVALUATE = 1
    const val RESULT = 2
    const val CAPABILITY = 3
    const val CAPABILITY_RESULT = 4
    const val ASYNC = "async"
    const val SOURCE = "source"
    const val EVENT = "event"
    const val RESPONSE = "response"
    const val ERROR = "error"
    const val SOURCE_LIMIT = 128 * 1024
    const val MESSAGE_LIMIT = 64 * 1024
    const val SERVICE_TIMEOUT_MS = 1_800L
    const val CALL_TIMEOUT_MS = 5_000L
    const val WORKER_TIMEOUT_MS = 40_000L
}

internal class WplugSandbox(context: Context) {
    private val app = context.applicationContext

    suspend fun evaluate(
        pluginId: String, source: String, eventJson: String,
        capability: (suspend (String) -> String)? = null
    ): String {
        require(pluginId.isNotBlank())
        val script = source.encodeToByteArray()
        val event = eventJson.encodeToByteArray()
        require(script.size in 1..SandboxProtocol.SOURCE_LIMIT) { "插件脚本超出大小限制" }
        require(event.size in 1..SandboxProtocol.MESSAGE_LIMIT) { "插件输入超出大小限制" }
        return activeCalls.withPermit {
            withContext(Dispatchers.Main.immediate) { evaluateInService(pluginId, script, event, capability) }
        }
    }

    private suspend fun evaluateInService(
        pluginId: String, script: ByteArray, event: ByteArray, capability: (suspend (String) -> String)?
    ): String {
        val target = Intent(app, WplugSandboxService::class.java)
        val pluginTag = pluginId.hashCode().toUInt().toString(16)
        val instance = "wplug_" + pluginTag + "_" + UUID.randomUUID().toString().replace("-", "")
        var connected: ServiceConnection? = null
        var request: Job? = null
        var calls = 0
        val scope = CoroutineScope(kotlin.coroutines.coroutineContext)
        try {
            return withTimeoutOrNull(if (capability == null) SandboxProtocol.CALL_TIMEOUT_MS else SandboxProtocol.WORKER_TIMEOUT_MS) {
                suspendCancellableCoroutine<String> { continuation ->
                    val finished = AtomicBoolean()
                    fun complete(result: Result<String>) {
                        if (finished.compareAndSet(false, true)) continuation.resumeWith(result)
                    }
                    fun fail(message: String) = complete(Result.failure(IllegalStateException(message)))

                    val response = Messenger(Handler(Looper.getMainLooper()) { message ->
                        if (message.what == SandboxProtocol.CAPABILITY && capability != null) {
                            val channel = message.replyTo ?: return@Handler false
                            val input = message.data.getByteArray(SandboxProtocol.EVENT) ?: return@Handler false
                            if (!continuation.isActive || request?.isActive == true ||
                                input.size !in 1..SandboxProtocol.MESSAGE_LIMIT || ++calls > 8) {
                                fail("插件能力请求次数或大小超限")
                                return@Handler true
                            }
                            request = scope.launch {
                                val reply = try {
                                    capability(input.decodeToString()).encodeToByteArray()
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                  catch (_: Exception) {
                                    """{"ok":false,"error":"宿主拒绝了请求"}""".encodeToByteArray()
                                }
                                val packet = Message.obtain(null, SandboxProtocol.CAPABILITY_RESULT).apply {
                                    data = Bundle().apply {
                                        putByteArray(SandboxProtocol.RESPONSE, reply.takeIf { it.size <= SandboxProtocol.MESSAGE_LIMIT })
                                    }
                                }
                                try { channel.send(packet) }
                                catch (_: android.os.RemoteException) { fail("插件隔离进程已退出") }
                            }
                            return@Handler true
                        }
                        if (message.what != SandboxProtocol.RESULT) return@Handler false
                        val bytes = message.data.getByteArray(SandboxProtocol.RESPONSE)
                        if (bytes != null && bytes.size in 1..SandboxProtocol.MESSAGE_LIMIT) {
                            complete(Result.success(bytes.decodeToString()))
                        } else {
                            fail(message.data.getString(SandboxProtocol.ERROR) ?: "插件返回了无效结果")
                        }
                        true
                    })

                    val connection = object : ServiceConnection {
                        override fun onServiceConnected(name: ComponentName, service: IBinder) {
                            if (!continuation.isActive) return
                            val message = Message.obtain(null, SandboxProtocol.EVALUATE).apply {
                                data = Bundle().apply {
                                    putByteArray(SandboxProtocol.SOURCE, script)
                                    putByteArray(SandboxProtocol.EVENT, event)
                                    putBoolean(SandboxProtocol.ASYNC, capability != null)
                                }
                                replyTo = response
                            }
                            try {
                                Messenger(service).send(message)
                            } catch (_: android.os.RemoteException) {
                                fail("插件隔离进程已退出")
                            }
                        }

                        override fun onServiceDisconnected(name: ComponentName) = fail("插件隔离进程已退出")
                        override fun onBindingDied(name: ComponentName) = fail("插件隔离进程已退出")
                        override fun onNullBinding(name: ComponentName) = fail("无法启动插件隔离进程")
                    }

                    connected = connection
                    if (!app.bindIsolatedService(
                            target,
                            Context.BIND_AUTO_CREATE,
                            instance,
                            app.mainExecutor,
                            connection
                        )
                    ) {
                        fail("无法启动插件隔离进程")
                    }
                }
            } ?: error("插件运行超时")
        } finally {
            request?.cancel()
            connected?.let { connection ->
                try {
                    app.unbindService(connection)
                } catch (_: IllegalArgumentException) {
                    // The bind may have failed before Android registered the connection.
                }
            }
        }
    }

    private companion object {
        val activeCalls = Semaphore(3)
    }
}
