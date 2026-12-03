package com.water.widget.wplug.runtime

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import androidx.annotation.Keep

internal class WplugSandboxService : Service() {
    private val executing = AtomicBoolean()
    private val main = Handler(Looper.getMainLooper())
    private val watchdog = Runnable { Process.killProcess(Process.myPid()) }
    private var worker: HandlerThread? = null
    private var messenger: Messenger? = null

    override fun onBind(intent: Intent): IBinder? {
        if (!Process.isIsolated()) return null
        return messenger?.binder ?: run {
            val thread = HandlerThread("wplug-evaluation").also { it.start() }
            worker = thread
            Messenger(Handler(thread.looper, ::receive)).also { messenger = it }.binder
        }
    }

    private fun receive(message: Message): Boolean {
        if (message.what != SandboxProtocol.EVALUATE) return false
        val reply = message.replyTo ?: return true
        val source = message.data.getByteArray(SandboxProtocol.SOURCE)
        val event = message.data.getByteArray(SandboxProtocol.EVENT)
        if (source == null || source.size !in 1..SandboxProtocol.SOURCE_LIMIT ||
            event == null || event.size !in 1..SandboxProtocol.MESSAGE_LIMIT
        ) {
            respond(reply, error = "插件输入超出大小限制")
            return true
        }

        executing.set(true)
        val async = message.data.getBoolean(SandboxProtocol.ASYNC)
        main.postDelayed(watchdog, if (async) SandboxProtocol.WORKER_TIMEOUT_MS + 1000 else SandboxProtocol.SERVICE_TIMEOUT_MS)
        try {
            val result = if (async) QuickJsNative.evaluateAsync(source, event, V2SandboxBridge(reply))
            else QuickJsNative.evaluate(source, event)
            respond(reply, result = result)
        } catch (e: IllegalStateException) {
            val reason = when (e.message) {
                "evaluation deadline exceeded" -> "插件运行超时"
                "result too large" -> "插件结果超出大小限制"
                "onEvent is missing" -> "插件缺少 onEvent 入口"
                else -> "插件脚本运行失败"
            }
            respond(reply, error = reason)
        } catch (_: LinkageError) {
            respond(reply, error = "插件运行环境无法启动")
        } finally {
            executing.set(false)
            main.removeCallbacks(watchdog)
        }
        return true
    }

    private fun respond(to: Messenger, result: ByteArray? = null, error: String? = null) {
        val response = Message.obtain(null, SandboxProtocol.RESULT).apply {
            data = Bundle().apply {
                putByteArray(SandboxProtocol.RESPONSE, result)
                putString(SandboxProtocol.ERROR, error)
            }
        }
        try {
            to.send(response)
        } catch (_: RemoteException) {
            // The host can disappear while this single evaluation is active.
        }
    }

    override fun onDestroy() {
        worker?.quit()
        if (executing.get() && Process.isIsolated()) watchdog.run()
        super.onDestroy()
    }
}

internal object QuickJsNative {
    init {
        System.loadLibrary("wplug_quickjs")
    }

    external fun evaluate(source: ByteArray, event: ByteArray): ByteArray
    external fun evaluateAsync(source: ByteArray, event: ByteArray, host: V2SandboxBridge): ByteArray
}

/** Called from the isolated evaluation thread. The app handles each request asynchronously. */
internal class V2SandboxBridge(private val host: Messenger) {
    @Keep
    fun invoke(input: ByteArray): ByteArray {
        val pending = ArrayBlockingQueue<ByteArray>(1)
        val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
            if (message.what != SandboxProtocol.CAPABILITY_RESULT) return@Handler false
            pending.offer(message.data.getByteArray(SandboxProtocol.RESPONSE) ?: byteArrayOf())
            true
        })
        host.send(Message.obtain(null, SandboxProtocol.CAPABILITY).apply {
            replyTo = reply
            data = Bundle().apply { putByteArray(SandboxProtocol.EVENT, input) }
        })
        return pending.poll(36, TimeUnit.SECONDS) ?: error("host capability timeout")
    }
}
