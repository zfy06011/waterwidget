package com.water.widget.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardTabTest {
    @Test fun `dashboard has four tabs in pager and bottom navigation order`() {
        assertEquals(4, DashboardTab.entries.size)
        assertEquals(listOf("控制", "任务", "插件", "我的"), DashboardTab.entries.map { it.label })
        assertEquals(2, DashboardTab.PLUGIN.ordinal)
        assertEquals(3, DashboardTab.MINE.ordinal)
    }
}
