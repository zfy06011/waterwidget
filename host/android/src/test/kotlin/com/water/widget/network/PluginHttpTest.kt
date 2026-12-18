package com.water.widget.network

import com.sun.net.httpserver.HttpServer
import com.water.widget.network.PluginHttp.boundedText
import com.water.widget.plugin.xiqueer.api.GatewayClient
import com.water.widget.plugin.xiqueer.model.ApiResult
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginHttpTest {
    @Test
    fun schoolGatewayKeepsTheFormAndResponseContract() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val seen = AtomicReference<Pair<String, String>>()
        server.createContext("/test") { exchange ->
            exchange.use {
                seen.set(it.requestHeaders.getFirst("Content-Type") to it.requestBody.bufferedReader().readText())
                val body = "accepted".toByteArray()
                it.sendResponseHeaders(200, body.size.toLong())
                it.responseBody.write(body)
            }
        }
        server.start()
        try {
            val result = GatewayClient().postForm(
                "http://127.0.0.1:${server.address.port}", "test", mapOf("term" to "A B+"),
            )
            assertEquals(ApiResult.Success("accepted"), result)
            assertEquals("application/x-www-form-urlencoded" to "term=A+B%2B", seen.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun aCampusRedirectDoesNotForwardTheRequestAcrossOrigins() = runBlocking {
        val origin = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val destination = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val forwarded = CountDownLatch(1)
        origin.createContext("/") { exchange ->
            exchange.use {
                it.responseHeaders.set("Location", "http://127.0.0.1:${destination.address.port}/")
                it.sendResponseHeaders(302, -1)
            }
        }
        destination.createContext("/") { exchange ->
            exchange.use {
                forwarded.countDown()
                it.sendResponseHeaders(200, -1)
            }
        }
        origin.start()
        destination.start()
        try {
            val request = Request.Builder().url("http://127.0.0.1:${origin.address.port}/").build()
            val call = PluginHttp.client(3_000, 3_000, 5_000, followRedirects = true).newCall(request)
            val failure = runCatching { PluginHttp.await(call) { it.code } }.exceptionOrNull()
            assertTrue(failure is IOException)
            assertEquals(1L, forwarded.count)
        } finally {
            origin.stop(0)
            destination.stop(0)
        }
    }

    @Test
    fun cancellationStopsALegacyBlockingReadBeforeItsSocketDeadline() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val reading = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.createContext("/") { exchange ->
            exchange.use {
                it.sendResponseHeaders(200, 0)
                it.responseBody.write("partial".toByteArray())
                it.responseBody.flush()
                reading.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        server.start()
        try {
            val request = Request.Builder().url("http://127.0.0.1:${server.address.port}/").build()
            val call = PluginHttp.client(3_000, 30_000, 35_000).newCall(request)
            val running = launch(Dispatchers.IO) {
                PluginHttp.withRequest { PluginHttp.execute(call) { it.boundedText() } }
            }
            assertTrue(withContext(Dispatchers.IO) { reading.await(5, TimeUnit.SECONDS) })
            withTimeout(2_500) { running.cancelAndJoin() }
            assertTrue(call.isCanceled())
        } finally {
            release.countDown()
            server.stop(0)
        }
    }
}
