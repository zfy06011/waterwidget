package com.water.widget.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PluginDescriptorTest {
    @Test
    fun displayTextStripsControlAndBidiFormatting() {
        assertEquals("AB", PluginDescriptor.displayText(" A\u202EB\n ", 80))
    }

    @Test
    fun displayTextRejectsBlankAndBoundsLength() {
        assertNull(PluginDescriptor.displayText(" \t ", 80))
        assertEquals("abc", PluginDescriptor.displayText("abcdef", 3))
    }

    @Test
    fun categoriesAreOptionalAndAllowlisted() {
        assertEquals("campus", PluginDescriptor.category("campus"))
        assertNull(PluginDescriptor.category("unknown"))
        assertNull(PluginDescriptor.category(null))
    }
}
