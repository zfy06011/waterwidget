package com.water.widget.plugin.weilai

import org.junit.Assert.assertEquals
import org.junit.Test

class WeilaiTabTest {
    @Test
    fun `host cards open the matching tab`() {
        assertEquals(WeilaiTab.DEVICES, WeilaiTab.forCard("weilai.scan"))
        assertEquals(WeilaiTab.DEVICES, WeilaiTab.forCard("weilai.devices"))
        assertEquals(WeilaiTab.ORDERS, WeilaiTab.forCard("weilai.orders"))
        assertEquals(WeilaiTab.MINE, WeilaiTab.forCard("weilai.wallet"))
        assertEquals(WeilaiTab.MINE, WeilaiTab.forCard("weilai.login"))
        assertEquals(WeilaiTab.MINE, WeilaiTab.forCard("weilai.recharge"))
    }

    @Test
    fun `launcher and unknown cards open the overview`() {
        assertEquals(WeilaiTab.OVERVIEW, WeilaiTab.forCard(null))
        assertEquals(WeilaiTab.OVERVIEW, WeilaiTab.forCard("unknown"))
    }
}
