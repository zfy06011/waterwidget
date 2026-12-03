package com.water.widget.ble

import kotlinx.coroutines.delay

/**
 * BLE 分包写入时序。抽成纯逻辑，好在 JVM 单测里验证回执处理的正确性。
 *
 * 这里修的是一个真实踩到的坑：早期实现用 CONFLATED 通道并在写之前 `trySend(false)`
 * 预置一个值，结果 `receive()` 立刻拿到自己预置的 `false`，首包被判失败，
 * 握手数据**根本没发出去**，界面显示「向门锁发送握手数据失败」。
 *
 * 正确做法是：每包之前清空回执队列，然后只等本次写入的回执。
 */
class DoorWriteSequencer(
    private val chunkSize: Int = DEFAULT_CHUNK_SIZE,
    private val ackTimeoutMillis: Long = DEFAULT_ACK_TIMEOUT,
    /**
     * 分片之间的最小间隔。
     *
     * 无应答写入不会回 `onCharacteristicWrite`，无法判断前一包何时真正发完。
     * 传 0 表示使用「按包长估算」的默认值，见 [perByteMicros]。
     */
    private val interChunkDelayMillis: Long = -1L,
    /** 每字节约占用的链路时间（微秒），用于估算分包间隔。 */
    private val perByteMicros: Long = DEFAULT_PER_BYTE_MICROS
) {

    /** 按上一包长度算出应该等多久。 */
    private fun delayFor(chunkBytes: Int): Long {
        if (interChunkDelayMillis >= 0) return interChunkDelayMillis
        // 20 字节 @ 1Mbps ≈ 160ms 的空中时间，留 25% 余量。
        val air = chunkBytes * perByteMicros / 1000
        return (air * 5 / 4).coerceIn(MIN_INTER_CHUNK_DELAY, MAX_INTER_CHUNK_DELAY)
    }

    /**
     * 把 [packet] 按 [chunkSize] 切开逐包发送。
     *
     * @param clearAcks 清空遗留回执。必须在每次发送**之前**调用。
     * @param sendChunk 发送一个分片，返回底层是否受理。
     * @param awaitAck 等待回执，返回 true=成功 / false=失败 / null=超时或无需回执。
     * @return 是否全部发出。任一包未被受理即返回 false。
     */
    suspend fun writeAll(
        packet: ByteArray,
        clearAcks: () -> Unit,
        sendChunk: suspend (ByteArray) -> Boolean,
        awaitAck: suspend (Long) -> Boolean?
    ): Boolean {
        if (packet.isEmpty()) return false
        var offset = 0
        var previousChunkSize = 0
        while (offset < packet.size) {
            val end = minOf(offset + chunkSize, packet.size)
            val chunk = packet.copyOfRange(offset, end)

            // 先清空，确保不会把上一包或预置值当成本次回执。
            clearAcks()

            // 等上一包真正发完，否则下一包会被系统直接拒绝。
            if (previousChunkSize > 0) {
                val wait = delayFor(previousChunkSize)
                if (wait > 0) delay(wait)
            }

            if (!sendChunk(chunk)) return false

            val ack = awaitAck(ackTimeoutMillis)
            if (ack == false) return false

            previousChunkSize = chunk.size
            offset = end
        }
        return true
    }

    /** 按当前分片大小计算分包数量，供日志与测试使用。 */
    fun chunkCount(packetSize: Int): Int {
        if (packetSize <= 0) return 0
        return (packetSize + chunkSize - 1) / chunkSize
    }

    companion object {
        /** 默认 MTU 23 下的安全净荷。 */
        const val DEFAULT_CHUNK_SIZE = 20
        const val DEFAULT_ACK_TIMEOUT = 4_000L

        /**
         * 每字节约占用的链路时间（微秒）。
         *
         * BLE 1Mbps PHY 下 1 字节 ≈ 8μs 空中时间，加上协议开销约 20μs。
         * 20 字节一包 ≈ 400μs，但真机实测需要更保守的值才不丢包。
         */
        const val DEFAULT_PER_BYTE_MICROS = 1_500L

        /** 分片间隔的下限，太短会被系统拒绝。 */
        const val MIN_INTER_CHUNK_DELAY = 25L

        /** 分片间隔的上限，避免异常情况下过度拖慢。 */
        const val MAX_INTER_CHUNK_DELAY = 200L
    }
}
