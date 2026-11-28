package com.water.widget.plugin

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Parcel
import android.os.TransactionTooLargeException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

class PluginClient internal constructor(
    private val transport: PluginTransport,
    private val responseTimeoutMillis: Long = 2_000,
    private val totalTimeoutMillis: Long = 5_000
) {
    constructor(context: Context) : this(AndroidPluginTransport(context.applicationContext))

    suspend fun fetchCards(packageName: String, requestJson: String = "{}"): PluginResult =
        watchCards(packageName, requestJson).first()

    // The registry keeps collecting after success so a later binder death replaces the cards.
    internal fun watchCards(
        packageName: String,
        requestJson: String,
        started: TimeMark = TimeSource.Monotonic.markNow()
    ): Flow<PluginResult> = flow {
        val died = CompletableDeferred<Unit>()
        val diedResult = PluginResult.Failure(PluginFailure.PLUGIN_DIED)
        var connection: PluginConnection? = null
        var deathLink: DeathLink? = null
        try {
            val remainingMillis = (totalTimeoutMillis.milliseconds - started.elapsedNow()).inWholeMilliseconds
            val initial = withTimeoutOrNull(remainingMillis) {
                coroutineScope {
                    val load = async {
                        try {
                            val binding = transport.connect(packageName) { died.complete(Unit) }
                            connection = binding
                            val remote = binding.awaitBinder()
                            val link = DeathLink(remote.binder) { died.complete(Unit) }
                            deathLink = link
                            val version = call(packageName) {
                                link.register()
                                remote.protocolVersion()
                            }
                            if (version != PluginContract.VERSION) {
                                PluginResult.Failure(PluginFailure.PROTOCOL_INCOMPATIBLE)
                            } else {
                                call(packageName) { PluginContract.parseCards(remote.fetchCards(requestJson)) }
                            }
                        } catch (error: Throwable) {
                            currentCoroutineContext().ensureActive()
                            error.asPluginFailure()
                        }
                    }
                    try {
                        select<PluginResult> {
                            died.onAwait { diedResult }
                            load.onAwait { it }
                        }
                    } finally {
                        load.cancel()
                    }
                }
            } ?: PluginResult.Failure(PluginFailure.TIMEOUT)

            val result = if (died.isCompleted) diedResult else initial
            emit(result)
            if (result is PluginResult.Success) {
                died.await()
                emit(diedResult)
            }
        } finally {
            deathLink?.close()
            connection?.close()
        }
    }

    private suspend fun <T : Any> call(packageName: String, operation: () -> T): T =
        withTimeoutOrNull(responseTimeoutMillis) {
            PluginCalls.run(packageName, operation)
        } ?: throw PluginCallException(PluginFailure.TIMEOUT)
}

/**
 * Kotlin client surface for IPluginService. The proxy follows the AIDL declaration's
 * descriptor, transaction order and Parcel layout, and works with a generated plugin Stub.
 */
abstract class PluginBinder(val binder: IBinder) {
    abstract fun protocolVersion(): Int
    abstract fun fetchCards(requestJson: String): String
}

internal fun interface PluginTransport {
    fun connect(packageName: String, onDeath: () -> Unit): PluginConnection
}

internal interface PluginConnection {
    suspend fun awaitBinder(): PluginBinder
    fun close()
}

internal class PluginCallException(val reason: PluginFailure, val detail: String = "") : Exception()

private fun Throwable.asPluginFailure(): PluginResult.Failure = when (this) {
    is PluginCallException -> PluginResult.Failure(reason, detail)
    is PackageManager.NameNotFoundException -> PluginResult.Failure(PluginFailure.NOT_INSTALLED)
    is DeadObjectException -> PluginResult.Failure(PluginFailure.PLUGIN_DIED)
    is TransactionTooLargeException -> PluginResult.Failure(PluginFailure.RESPONSE_TOO_LARGE)
    else -> PluginResult.Failure(PluginFailure.UNKNOWN)
}

// Synchronous Binder transactions cannot be cancelled. Do not join them on timeout.
private object PluginCalls {
    private val running = ConcurrentHashMap.newKeySet<String>()
    private val executor = ThreadPoolExecutor(
        8, 8, 30, TimeUnit.SECONDS, ArrayBlockingQueue(64),
        { task -> Thread(task, "plugin-rpc").apply { isDaemon = true } }
    ).apply { allowCoreThreadTimeOut(true) }

    suspend fun <T> run(packageName: String, operation: () -> T): T =
        suspendCancellableCoroutine { continuation ->
            if (!running.add(packageName)) {
                continuation.resumeWithException(PluginCallException(PluginFailure.TIMEOUT))
                return@suspendCancellableCoroutine
            }
            val task = Runnable {
                val result = try {
                    if (continuation.isActive) runCatching(operation) else null
                } finally {
                    running.remove(packageName)
                }
                result?.let(continuation::resumeWith)
            }
            try {
                executor.execute(task)
                continuation.invokeOnCancellation {
                    if (executor.remove(task)) running.remove(packageName)
                }
            } catch (_: RejectedExecutionException) {
                running.remove(packageName)
                continuation.resumeWithException(PluginCallException(PluginFailure.TIMEOUT))
            }
        }
}

private val bindingExecutor = Executors.newFixedThreadPool(4) { task ->
    Thread(task, "plugin-binding").apply { isDaemon = true }
}

private class DeathLink(private val binder: IBinder, onDeath: () -> Unit) {
    private enum class State { NEW, LINKED, CLOSED }

    private val state = AtomicReference(State.NEW)
    private val recipient = IBinder.DeathRecipient { onDeath() }

    fun register() {
        binder.linkToDeath(recipient, 0)
        if (!state.compareAndSet(State.NEW, State.LINKED)) unlink()
    }

    fun close() {
        if (state.getAndSet(State.CLOSED) == State.LINKED) bindingExecutor.execute(::unlink)
    }

    private fun unlink() {
        runCatching { binder.unlinkToDeath(recipient, 0) }
    }
}

internal class AndroidPluginTransport(private val context: Context) : PluginTransport {
    override fun connect(packageName: String, onDeath: () -> Unit): PluginConnection =
        AndroidPluginConnection(context, packageName, onDeath)

    companion object {
        fun services(context: Context, packageName: String? = null): List<ComponentName> {
            val intent = Intent(PluginContract.BIND_ACTION).setPackage(packageName)
            return context.packageManager
                .queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0))
                .mapNotNull { it.serviceInfo }
                .filter { it.exported && it.packageName != context.packageName }
                .map { ComponentName(it.packageName, it.name) }
                .distinct()
        }
    }
}

private class AndroidPluginConnection(
    private val context: Context,
    packageName: String,
    private val onDeath: () -> Unit
) : PluginConnection, ServiceConnection {
    private val remote = CompletableDeferred<PluginBinder>()
    private val closed = AtomicBoolean(false)
    private val needsUnbind = AtomicBoolean(false)

    init {
        bindingExecutor.execute {
            if (closed.get()) return@execute
            try {
                val services = AndroidPluginTransport.services(context, packageName)
                if (services.isEmpty()) {
                    context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
                    throw PluginCallException(PluginFailure.UNKNOWN, "Plugin service unavailable")
                }
                val service = services.singleOrNull()
                    ?: throw PluginCallException(PluginFailure.UNKNOWN, "Multiple plugin services")
                if (closed.get()) return@execute
                val intent = Intent(PluginContract.BIND_ACTION).setComponent(service)
                try {
                    if (!context.bindService(intent, Context.BIND_AUTO_CREATE, bindingExecutor, this)) {
                        throw PluginCallException(PluginFailure.UNKNOWN, "Plugin bind rejected")
                    }
                } finally {
                    needsUnbind.set(true)
                    if (closed.get()) unbind()
                }
            } catch (error: Exception) {
                remote.completeExceptionally(error)
            }
        }
    }

    override suspend fun awaitBinder(): PluginBinder = remote.await()

    override fun close() {
        closed.set(true)
        remote.cancel()
        if (needsUnbind.get()) bindingExecutor.execute(::unbind)
    }

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        remote.complete(ParcelPluginBinder(binder))
    }

    override fun onServiceDisconnected(name: ComponentName) = onDeath()

    override fun onBindingDied(name: ComponentName) = onDeath()

    override fun onNullBinding(name: ComponentName) {
        remote.completeExceptionally(PluginCallException(PluginFailure.UNKNOWN, "Null plugin binding"))
    }

    private fun unbind() {
        if (needsUnbind.compareAndSet(true, false)) runCatching { context.unbindService(this) }
    }
}

private class ParcelPluginBinder(binder: IBinder) : PluginBinder(binder) {
    override fun protocolVersion(): Int =
        transact(IBinder.FIRST_CALL_TRANSACTION, read = Parcel::readInt)

    override fun fetchCards(requestJson: String): String =
        transact(IBinder.FIRST_CALL_TRANSACTION + 1, write = { it.writeString(requestJson) }) {
            it.readString() ?: throw PluginCallException(PluginFailure.MALFORMED)
        }

    private inline fun <T> transact(
        code: Int,
        write: (Parcel) -> Unit = {},
        read: (Parcel) -> T
    ): T {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(PluginContract.DESCRIPTOR)
            write(data)
            if (!binder.transact(code, data, reply, 0)) {
                throw PluginCallException(PluginFailure.PROTOCOL_INCOMPATIBLE)
            }
            reply.readException()
            return read(reply)
        } finally {
            reply.recycle()
            data.recycle()
        }
    }
}
