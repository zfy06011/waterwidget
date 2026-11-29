package com.water.widget.plugin

import org.junit.Assert.assertEquals
import org.junit.Test

class PluginContractTest {
    @Test
    fun binderDescriptorComesFromSharedAidlInterface() {
        assertEquals(IPluginService::class.java.name, PluginContract.DESCRIPTOR)
    }
}
