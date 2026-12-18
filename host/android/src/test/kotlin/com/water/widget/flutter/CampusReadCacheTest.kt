package com.water.widget.flutter

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureNanoTime

class CampusReadCacheTest {
    @Test
    fun duplicateReadsShareSuccessButRefreshWinsAgainstOlderResponses() = runBlocking {
        val cache = CampusReadCache<String, String>(4, 45) { 0L }
        val release = CompletableDeferred<Unit>()
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            runCatching { cache.get("a", false) { release.await(); "old" } }
        }
        val duplicate = async(start = CoroutineStart.UNDISPATCHED) {
            runCatching { cache.get("a", false) { error("duplicate") } }
        }
        assertEquals("new", cache.get("a", true) { "new" })
        release.complete(Unit)
        for (outcome in listOf(first.await(), duplicate.await())) {
            assertEquals("feature_cancelled", (outcome.exceptionOrNull() as BackendFailure).code)
        }
        assertEquals("new", cache.get("a", false) { error("overwritten") })
    }

    @Test
    fun cancelledLoaderAllowsWaitingReaderToLoadAndTtlStartsOnCompletion() = runBlocking {
        var clock = 1L
        val cache = CampusReadCache<String, String>(2, 45) { clock }
        val release = CompletableDeferred<Unit>()
        val loader = async(start = CoroutineStart.UNDISPATCHED) {
            cache.get("a", false) { release.await(); "old" }
        }
        val waiter = async(start = CoroutineStart.UNDISPATCHED) {
            cache.get("a", false) { clock = 100; "new" }
        }
        loader.cancelAndJoin()
        assertEquals("new", waiter.await())
        clock = 144
        assertEquals("new", cache.get("a", false) { error("early expiry") })
        clock++
        assertEquals("refreshed", cache.get("a", false) { "refreshed" })
        cache.clear()
        assertEquals("new owner", cache.get("a", false) { "new owner" })
    }

    @Test
    fun concurrentReadersWaitForOneFetchAndOtherKeysStayIndependent() = runBlocking {
        val cache = CampusReadCache<String, String>(2, 45) { 0 }
        val release = CompletableDeferred<Unit>()
        val readers = List(3) { index ->
            async(start = CoroutineStart.UNDISPATCHED) {
                cache.get("a", false) { release.await(); "from $index" }
            }
        }
        assertEquals("other", cache.get("b", false) { "other" })
        release.complete(Unit)
        readers.forEach { assertEquals("from 0", it.await()) }
        assertEquals("third", cache.get("c", false) { "third" })
        assertEquals("reloaded", cache.get("b", false) { "reloaded" })
    }

    @Test
    fun allPageBoundariesMatchTheFormerImplementation() {
        for (size in listOf(0, 1, 29, 30, 31, 279, 3000, 15000)) {
            val data = List(size) { it }
            for (page in 1..(size / 30 + 2)) {
                assertEquals(data.drop((page - 1) * 30).take(30), data.devicePage(page))
            }
            assertTrue(data.devicePage(Int.MAX_VALUE).isEmpty())
            assertEquals(data.take(30), data.devicePage(0))
        }
    }

    @Test
    fun measurePageSelection() {
        if (System.getenv("WW_MEASURE_DEVICE_PAGE") != "1") return
        for (size in listOf(30, 279, 3000, 15000)) {
            val data = List(size) { "device-$it" }
            val pages = (size + 29) / 30
            val loops = 3000
            fun sample(old: Boolean): Long {
                var checksum = 0
                val ns = measureNanoTime {
                    repeat(loops) { i ->
                        val page = i % pages + 1
                        val rows = if (old) data.drop((page - 1) * 30).take(30) else data.devicePage(page)
                        checksum += rows.size + rows.first().length + rows.last().length
                    }
                }
                assertTrue(checksum > 0)
                return ns / loops
            }
            repeat(3) { sample(true); sample(false) }
            val old = mutableListOf<Long>()
            val new = mutableListOf<Long>()
            repeat(7) {
                if (it % 2 == 0) { old += sample(true); new += sample(false) }
                else { new += sample(false); old += sample(true) }
            }
            println("page-slice size=$size ns per operation old=$old new=$new")
        }
    }
}
