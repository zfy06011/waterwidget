package com.water.widget.plugin.weilai

import com.water.widget.plugin.weilai.util.PayUrlPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeilaiCheckoutPolicyTest {
    @Test
    fun onlyTrustedExactHostsCanOpenInsideWaterWidget() {
        assertTrue(PayUrlPolicy.isEmbedded("https://pay.lakala.com/checkout"))
        assertTrue(PayUrlPolicy.isEmbedded("https://cashier.alipay.com:443/pay"))
        val external = "https://checkout.example.com/pay"
        assertEquals("checkout.example.com", PayUrlPolicy.safeHost(external))
        assertFalse(PayUrlPolicy.isEmbedded(external))
        assertFalse(PayUrlPolicy.isEmbedded("https://pay.lakala.com.example.com/checkout"))
    }

    @Test
    fun rejectsLocalTargetsAndNonDefaultHttpsPorts() {
        listOf("https://localhost/pay", "https://checkout.local/pay", "https://127.0.0.1/pay",
            "https://[::1]/pay", "https://pay.lakala.com:8443/pay", "http://pay.lakala.com/pay").forEach {
            assertNull(PayUrlPolicy.safeHost(it))
        }
    }
}
