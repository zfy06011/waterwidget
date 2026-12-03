package com.water.widget.wplug

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class V2WirePolicyTest {
    @Test fun aCredentialCannotBeSuppliedAsAnOrdinaryQueryField() {
        val wire = JSONObject("""{"queryKeys":["session"],"credentialQuery":"session","sessionObject":"data"}""")
        assertThrows(WplugException::class.java) { V2WirePolicy.read(wire, "GET", "attach", "100") }
    }

    @Test fun verificationCannotMoveTheCapturedCredentialToAnotherDomain() {
        fun proposed(domain: String) = JSONObject("""
            {
              "ui":"ui/index.html",
              "operations":{
                "acquire":{"domain":"a.example.org","path":"/poll","method":"GET","session":"capture",
                  "tokenPath":["value"],"wire":{"verifyWith":"check"}},
                "check":{"domain":"$domain","path":"/profile","method":"GET","session":"attach",
                  "successCode":"100","wire":{"credentialQuery":"session","sessionObject":"data"}}
              }
            }
        """.trimIndent())
        val files = mapOf("ui/index.html" to byteArrayOf(), WplugV2.WORKER to byteArrayOf())
        assertThrows(WplugException::class.java) { WplugV2.read(proposed("b.example.org"), files) }
        val runtime = WplugV2.read(proposed("a.example.org"), files)
        assertEquals("check", runtime.operations.getValue("acquire").wire.verifyWith)
    }

    @Test fun jsonpUsesTheExactDeclaredCallbackAndAllowsPlainJson() {
        val payload = """{"code":100,"result":{}}"""
        assertEquals(payload, WplugNetwork.unwrapJsonp("exampleCallback($payload);", "exampleCallback"))
        assertEquals(payload, WplugNetwork.unwrapJsonp(payload, "exampleCallback"))
        assertEquals("", WplugNetwork.unwrapJsonp("different($payload);", "exampleCallback"))
        assertEquals("", WplugNetwork.unwrapJsonp("exampleCallback($payload); unexpected", "exampleCallback"))
    }
}
