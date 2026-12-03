package com.water.widget.wplug

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WplugNetworkTest {
    @Test fun onlyExactHttpsHostOnDefaultPortIsAllowed() {
        val domains = setOf("api.example.org")
        assertEquals("api.example.org", WplugNetwork.destination("https://api.example.org/data", domains).host)
        listOf(
            "http://api.example.org/data",
            "https://api.example.org:8443/data",
            "https://api.example.org.other.org/data",
            "https://user@api.example.org/data"
        ).forEach { url ->
            assertThrows(IllegalArgumentException::class.java) { WplugNetwork.destination(url, domains) }
        }
    }

    @Test fun brokerRejectsLocalAndCarrierPrivateAddresses() {
        listOf("127.0.0.1", "10.1.2.3", "169.254.8.8", "100.64.1.1", "::1", "fc00::1", "fe80::1").forEach {
            assertFalse(it, WplugNetwork.publicAddress(InetAddress.getByName(it)))
        }
        assertTrue(WplugNetwork.publicAddress(InetAddress.getByName("8.8.8.8")))
    }
}
