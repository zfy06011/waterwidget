package com.water.widget.plugin

import java.io.ByteArrayOutputStream
import java.io.InputStream

internal object SelectedPluginFile {
    const val CAPABILITY = "host.storage.selected.read"

    /** No URI, path, or persistent filesystem permission is sent to the plugin. */
    fun readBounded(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var size = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            size += count
            if (size > PluginContract.MAX_SELECTED_FILE_BYTES) {
                throw PluginCallException(PluginFailure.FILE_TOO_LARGE)
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    // Treat the MIME type as advisory, not as proof of file contents.
    fun safeMimeType(value: String?): String =
        value?.takeIf { it.length <= 127 && MIME.matches(it) } ?: "application/octet-stream"

    private val MIME = Regex("^[a-zA-Z0-9!#$&^_.+-]+/[a-zA-Z0-9!#$&^_.+-]+$")
}

internal data class SelectedFileTarget(
    val packageName: String,
    val signerIdentity: String,
    val versionCode: Long,
    val installTime: Long,
    val updateTime: Long
)
