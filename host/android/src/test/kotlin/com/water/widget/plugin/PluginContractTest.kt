package com.water.widget.plugin

import org.junit.Assert.assertEquals
import org.junit.Test

class PluginContractTest {
    @Test
    fun binderDescriptorMatchesThePublishedWireProtocol() {
        assertEquals("com.water.widget.plugin.IPluginService", PluginContract.DESCRIPTOR)
    }
}
