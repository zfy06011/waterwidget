package com.water.widget.wplug

import android.content.ComponentName
import android.content.pm.ServiceInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.water.widget.wplug.runtime.WplugSandbox
import com.water.widget.wplug.runtime.WplugSandboxService
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WplugSandboxTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val sandbox = WplugSandbox(app)

    @Suppress("DEPRECATION")
    @Test
    fun serviceIsPrivateAndUsesAnIsolatedUid() {
        val definition = app.packageManager.getServiceInfo(ComponentName(app, WplugSandboxService::class.java), 0)
        assertFalse(definition.exported)
        assertTrue(definition.flags and ServiceInfo.FLAG_ISOLATED_PROCESS != 0)
    }

    @Test
    fun roundTripAcceptsUnicodeAndDoesNotExposeHostObjects() = runBlocking {
        val result = sandbox.evaluate(
            "test.runtime",
            """
                function onEvent(event) {
                    return {
                        echo: event.input,
                        exposed: [typeof fetch, typeof std, typeof os, typeof process].join(",")
                    };
                }
            """.trimIndent(),
            JSONObject().put("input", "校园活动 🛰️").toString()
        )
        val json = JSONObject(result)
        assertEquals("校园活动 🛰️", json.getString("echo"))
        assertEquals("undefined,undefined,undefined,undefined", json.getString("exposed"))
    }

    @Test
    fun interruptsBusyCodeAndRecoversForTheNextEvent() = runBlocking {
        try {
            sandbox.evaluate("test.runtime", "function onEvent() { while (true) {} }", "{}")
            fail("An endless script returned successfully")
        } catch (e: IllegalStateException) {
            assertTrue(e.message == "插件运行超时" || e.message == "插件隔离进程已退出")
        }
        assertEquals("""{"ok":true}""", sandbox.evaluate("test.runtime", "function onEvent() { return {ok: true}; }", "{}"))
    }

    @Test
    fun enforcesMemoryAndResultBounds() = runBlocking {
        for (script in listOf(
            "function onEvent() { return new ArrayBuffer(64 * 1024 * 1024); }",
            "function onEvent() { return {text: 'a'.repeat(128 * 1024)}; }"
        )) {
            try {
                sandbox.evaluate("test.runtime", script, "{}")
                fail("A script exceeded resource limits and returned successfully")
            } catch (_: IllegalStateException) {
                // The isolated process may reject or terminate the evaluation.
            }
        }
    }

    @Test
    fun v2RetainsWorkerStateAcrossTwoAsyncHostCalls() = runBlocking {
        val calls = mutableListOf<String>()
        val result = sandbox.evaluate("org.example.v2", """
            async function onEvent() {
              const first = await ww.invoke("first");
              const next = await ww.invoke("second", {n:first.n+1});
              return {n:next.n+1};
            }
        """.trimIndent(), "{}") { input ->
            val request = JSONObject(input)
            calls += request.getString("method")
            val number = if (calls.size == 1) 8 else request.getJSONObject("params").getInt("n")
            JSONObject().put("ok", true).put("result", JSONObject().put("n", number)).toString()
        }
        assertEquals(listOf("first", "second"), calls)
        assertEquals(10, JSONObject(result).getInt("n"))
    }
}
