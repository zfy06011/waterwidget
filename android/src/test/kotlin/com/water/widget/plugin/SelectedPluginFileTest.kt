package com.water.widget.plugin

import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SelectedPluginFileTest {
    @Test
    fun acceptsExactLimit() {
        val bytes = ByteArray(PluginContract.MAX_SELECTED_FILE_BYTES) { (it % 256).toByte() }
        assertArrayEquals(bytes, SelectedPluginFile.readBounded(ByteArrayInputStream(bytes)))
    }

    @Test(expected = PluginCallException::class)
    fun rejectsOneByteOverLimit() {
        SelectedPluginFile.readBounded(
            ByteArrayInputStream(ByteArray(PluginContract.MAX_SELECTED_FILE_BYTES + 1))
        )
    }

    @Test
    fun unsafeOrMissingMimeTypeFallsBackToBinary() {
        assertEquals("text/csv", SelectedPluginFile.safeMimeType("text/csv"))
        assertEquals("application/octet-stream", SelectedPluginFile.safeMimeType(null))
        assertEquals("application/octet-stream", SelectedPluginFile.safeMimeType("text/plain\ninvalid"))
    }
}
