package com.water.widget.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Response
import okio.buffer

/** Shared connection pool, deadlines and cancellation for the hosted campus services. */
internal object PluginHttp {
    private val base = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    fun client(connectMs: Long, readMs: Long, callMs: Long, followRedirects: Boolean = false): OkHttpClient {
        val builder = base.newBuilder()
            .connectTimeout(connectMs, TimeUnit.MILLISECONDS)
            .readTimeout(readMs, TimeUnit.MILLISECONDS)
            .callTimeout(callMs, TimeUnit.MILLISECONDS)
            .followRedirects(followRedirects)
        if (followRedirects) {
            builder.addNetworkInterceptor { chain ->
                val original = chain.call().request().url
                val next = chain.request().url
                if (next.host != original.host || next.port != original.port || next.scheme != original.scheme) {
                    throw IOException("插件服务返回了跨站跳转")
                }
                chain.proceed(chain.request())
            }
        }
        return builder.build()
    }

    fun Response.boundedText(limit: Long = MAX_PLUGIN_TEXT_BYTES): String =
        body?.source()?.limitedTo(limit)?.buffer()?.use { it.readUtf8() }.orEmpty()

    suspend fun <T> await(call: Call, consume: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        Result.success(response.use {
                            if (!continuation.isActive) return
                            consume(it)
                        })
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                    continuation.resumeWith(result)
                }
            })
        }

    private val requests = ThreadLocal<BlockingRequests?>()

    /**
     * Legacy synchronous methods run on the host's IO dispatcher. This scope lets cancellation
     * close their sockets while they are blocked waiting for a response.
     */
    suspend fun <T> withRequest(block: suspend () -> T): T = coroutineScope {
        val pending = BlockingRequests()
        suspendCancellableCoroutine { continuation ->
            val worker = launch(requests.asContextElement(pending), start = CoroutineStart.LAZY) {
                try {
                    continuation.resume(block())
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                }
            }
            continuation.invokeOnCancellation {
                pending.cancel()
                worker.cancel()
            }
            worker.start()
        }
    }

    fun <T> execute(call: Call, consume: (Response) -> T): T {
        val pending = requests.get()
        pending?.register(call)
        try {
            return call.execute().use(consume)
        } catch (e: IOException) {
            pending?.checkActive()
            throw e
        } finally {
            pending?.remove(call)
        }
    }

    private class BlockingRequests {
        private val calls = mutableSetOf<Call>()
        private var cancelled = false

        @Synchronized
        fun checkActive() {
            if (cancelled) throw CancellationException("插件请求已取消")
        }

        @Synchronized
        fun register(call: Call) {
            checkActive()
            calls.add(call)
        }

        @Synchronized
        fun remove(call: Call) {
            calls.remove(call)
        }

        fun cancel() {
            val outstanding = synchronized(this) {
                cancelled = true
                calls.toList().also { calls.clear() }
            }
            outstanding.forEach(Call::cancel)
        }
    }
}
