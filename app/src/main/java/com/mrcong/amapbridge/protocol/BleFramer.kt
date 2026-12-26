package com.mrcong.amapbridge.protocol

/**
 * BLE 应用层分帧（docs/04 §5.3）。帧头 8 字节：
 *
 * ```
 * 0: 0xAB magic1   1: 0xCD magic2   2: 0x01 帧版本   3: msgType
 * 4..5: msgId (uint16 BE)   6: chunkIndex(0起)   7: chunkCount   8..: JSON 字节片段
 * ```
 */
object BleFramer {
    const val MAGIC1 = 0xAB
    const val MAGIC2 = 0xCD
    const val FRAME_VERSION = 1
    const val HEADER_SIZE = 8

    data class Header(
        val version: Int,
        val msgType: Byte,
        val msgId: Int,
        val chunkIndex: Int,
        val chunkCount: Int,
    )

    /** 单次写入载荷上限：ATT 开销 3 字节，最小 20，最大 514（MTU 517）。 */
    fun maxChunkForMtu(mtu: Int): Int = (mtu - 3).coerceIn(20, 514)

    fun chunkCount(payloadSize: Int, maxChunk: Int): Int =
        if (payloadSize <= 0) 1 else (payloadSize + maxChunk - 1) / maxChunk

    fun fragment(payload: ByteArray, msgId: Int, msgType: Byte, maxChunk: Int): List<ByteArray> {
        require(payload.size <= ProtocolV1.MAX_BLE_MESSAGE_BYTES) { "payload too large: ${payload.size}" }
        require(maxChunk >= 1) { "maxChunk must be >= 1" }
        val count = chunkCount(payload.size, maxChunk)
        require(count <= 255) { "too many chunks: $count" }
        val id = msgId and 0xFFFF
        val out = ArrayList<ByteArray>(count)
        for (idx in 0 until count) {
            val from = idx * maxChunk
            val to = minOf(payload.size, from + maxChunk)
            val frame = ByteArray(HEADER_SIZE + (to - from))
            frame[0] = MAGIC1.toByte()
            frame[1] = MAGIC2.toByte()
            frame[2] = FRAME_VERSION.toByte()
            frame[3] = msgType
            frame[4] = ((id ushr 8) and 0xFF).toByte()
            frame[5] = (id and 0xFF).toByte()
            frame[6] = idx.toByte()
            frame[7] = count.toByte()
            if (to > from) System.arraycopy(payload, from, frame, HEADER_SIZE, to - from)
            out.add(frame)
        }
        return out
    }

    fun parseHeader(frame: ByteArray): Header? {
        if (frame.size < HEADER_SIZE) return null
        if ((frame[0].toInt() and 0xFF) != MAGIC1 || (frame[1].toInt() and 0xFF) != MAGIC2) return null
        return Header(
            version = frame[2].toInt() and 0xFF,
            msgType = frame[3],
            msgId = ((frame[4].toInt() and 0xFF) shl 8) or (frame[5].toInt() and 0xFF),
            chunkIndex = frame[6].toInt() and 0xFF,
            chunkCount = frame[7].toInt() and 0xFF,
        )
    }

    /** 与 ESP32 固件规则一致的重组器（单测 / 本机回环用）。 */
    class Reassembler(private val timeoutMs: Long = 2_000L) {
        private class Partial(val msgId: Int, val count: Int, val chunks: Array<ByteArray?>, var received: Int, var updatedAt: Long)

        private val slots = HashMap<Int, Partial>()
        var discarded: Int = 0
            private set
        var completed: Int = 0
            private set

        fun onFrame(frame: ByteArray, nowMs: Long): ByteArray? {
            val h = parseHeader(frame)
            if (h == null || h.version != FRAME_VERSION || h.chunkCount == 0 || h.chunkIndex >= h.chunkCount) {
                discarded++
                return null
            }
            expire(nowMs)
            var p = slots[h.msgId]
            if (p == null || p.count != h.chunkCount) {
                p = Partial(h.msgId, h.chunkCount, arrayOfNulls(h.chunkCount), 0, nowMs)
                slots[h.msgId] = p
            }
            if (p.chunks[h.chunkIndex] == null) {
                p.chunks[h.chunkIndex] = frame.copyOfRange(HEADER_SIZE, frame.size)
                p.received++
            } else {
                discarded++
            }
            p.updatedAt = nowMs
            if (p.received < p.count) return null
            slots.remove(h.msgId)
            val total = p.chunks.sumOf { it?.size ?: 0 }
            if (total > ProtocolV1.MAX_BLE_MESSAGE_BYTES) {
                discarded++
                return null
            }
            val out = ByteArray(total)
            var off = 0
            for (c in p.chunks) {
                val cc = c ?: return null
                System.arraycopy(cc, 0, out, off, cc.size)
                off += cc.size
            }
            completed++
            return out
        }

        fun expire(nowMs: Long) {
            val it = slots.entries.iterator()
            while (it.hasNext()) {
                if (nowMs - it.next().value.updatedAt > timeoutMs) {
                    it.remove()
                    discarded++
                }
            }
        }

        fun pendingCount(): Int = slots.size
    }
}
