package com.water.widget.flutter

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A refresh replaces the entry before I/O. A displaced loader cannot publish its result. */
internal class CampusReadCache<K, V : Any>(
    private val capacity: Int,
    private val ttlMillis: Long?,
    private val now: () -> Long,
) {
    private class Entry<V> {
        val gate = Mutex()
        var value: V? = null
        var expires = 0L
    }

    private val entries = LinkedHashMap<K, Entry<V>>(capacity, .75f, true)

    fun clear() = synchronized(entries) { entries.clear() }

    suspend fun get(key: K, refresh: Boolean, load: suspend () -> V): V {
        val entry = synchronized(entries) {
            if (refresh) entries.remove(key)
            entries.getOrPut(key) { Entry() }.also {
                if (entries.size > capacity) entries.remove(entries.keys.first())
            }
        }
        fun checkCurrent() {
            if (entries[key] !== entry) throw BackendFailure("feature_cancelled", "查询已更新，请重新加载")
        }
        return entry.gate.withLock {
            synchronized(entries) {
                checkCurrent()
                entry.value?.let { if (now() < entry.expires) return@withLock it }
            }
            val result = load()
            currentCoroutineContext().ensureActive()
            synchronized(entries) {
                checkCurrent()
                entry.expires = ttlMillis?.let { now() + it } ?: Long.MAX_VALUE
                entry.value = result
            }
            result
        }
    }
}

internal const val DEVICE_PAGE_SIZE = 30

/** The source is an immutable snapshot. Only the mapped display rows leave the module. */
internal fun <T> List<T>.devicePage(page: Int): List<T> {
    val start = ((page.coerceAtLeast(1) - 1L) * DEVICE_PAGE_SIZE).coerceAtMost(size.toLong())
    return subList(start.toInt(), minOf(start + DEVICE_PAGE_SIZE, size.toLong()).toInt())
}
