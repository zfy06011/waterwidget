package com.water.widget.network

import okio.ForwardingSource
import okio.Source
import java.io.IOException

internal const val MAX_PLUGIN_TEXT_BYTES = 8L * 1024 * 1024

internal class ResponseTooLarge : IOException("服务返回的数据量超出上限")

internal fun Source.limitedTo(maxBytes: Long): Source = object : ForwardingSource(this) {
    private var remaining = maxBytes

    override fun read(sink: okio.Buffer, byteCount: Long): Long {
        if (byteCount == 0L) return 0L
        val bytes = super.read(sink, minOf(byteCount, remaining + 1))
        if (bytes == -1L) return -1L
        if (bytes > remaining) throw ResponseTooLarge()
        remaining -= bytes
        return bytes
    }
}
