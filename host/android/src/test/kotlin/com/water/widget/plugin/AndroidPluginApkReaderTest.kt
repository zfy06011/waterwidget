package com.water.widget.plugin

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidPluginApkReaderTest {
    @Test
    fun boundedCopyAcceptsFileAtLimit() {
        val output = ByteArrayOutputStream()
        val copied = AndroidPluginApkReader.copyBounded(
            ByteArrayInputStream(byteArrayOf(1, 2, 3)),
            output,
            maxBytes = 3
        )

        assertEquals(3L, copied)
        assertEquals(listOf<Byte>(1, 2, 3), output.toByteArray().toList())
    }

    @Test(expected = PluginImportException::class)
    fun boundedCopyRejectsFileOverLimit() {
        AndroidPluginApkReader.copyBounded(
            ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)),
            ByteArrayOutputStream(),
            maxBytes = 3
        )
    }
}
