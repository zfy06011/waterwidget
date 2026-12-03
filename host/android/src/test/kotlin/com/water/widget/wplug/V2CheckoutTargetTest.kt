package com.water.widget.wplug

import java.net.URLEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class V2CheckoutTargetTest {
    private val validOrder = "app_id=test&method=alipay.trade.app.pay&biz_content=%7B%7D&sign=test%2Bsign"

    @Test fun checkoutUsesAnExactDeclaredHttpsHost() {
        assertEquals("https://cashier.example.org/pay", V2CheckoutTarget.https(
            "https://cashier.example.org/pay", setOf("cashier.example.org")))
        for (bad in listOf("http://cashier.example.org", "https://cashier.example.org.attacker.invalid/",
            "https://attacker.invalid@cashier.example.org/", "https://cashier.example.org:8888/pay")) {
            assertNull(V2CheckoutTarget.https(bad, setOf("cashier.example.org")))
        }
    }

    @Test fun alipayLaunchRetainsOnlyAnOrderForTheFixedProvider() {
        val encoded = URLEncoder.encode(validOrder, Charsets.UTF_8.name())
        assertEquals(validOrder, V2CheckoutTarget.alipayOrder(validOrder))
        assertEquals(validOrder, V2CheckoutTarget.alipayOrder(
            "alipays://platformapi/startapp?appId=60000157&sign_params=$encoded"))
        assertNull(V2CheckoutTarget.alipayOrder(
            "alipays://platformapi/startapp?appId=20000067&sign_params=$encoded"))
        assertNull(V2CheckoutTarget.alipayOrder(
            "alipays://external/startapp?appId=60000157&sign_params=$encoded"))
        assertNull(V2CheckoutTarget.alipayOrder(validOrder.replace("alipay.trade.app.pay", "example.method")))
    }
}
