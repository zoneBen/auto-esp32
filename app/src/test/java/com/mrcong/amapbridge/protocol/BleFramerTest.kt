package com.mrcong.amapbridge.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BleFramerTest {
    private fun payload(size: Int): ByteArray = ByteArray(size) { (it % 251).toByte() }

    @Test
    fun fragmentWith20ByteChunksAndReassembleInOrder() {
        val data = payload(50)
        val frames = BleFramer.fragment(data, msgId = 0x1234, msgType = ProtocolV1.MSG_TYPE_SNAPSHOT, maxChunk = 20)
        assertEquals(3, frames.size)
        assertEquals(20 + 8, frames[0].size)
        assertEquals(10 + 8, frames[2].size)

        val h = BleFramer.parseHeader(frames[0])!!
        assertEquals(BleFramer.FRAME_VERSION, h.version)
        assertEquals(ProtocolV1.MSG_TYPE_SNAPSHOT, h.msgType)
        assertEquals(0x1234, h.msgId)
        assertEquals(0, h.chunkIndex)
        assertEquals(3, h.chunkCount)

        val r = BleFramer.Reassembler()
        assertNull(r.onFrame(frames[0], 0))
        assertNull(r.onFrame(frames[1], 10))
        val out = r.onFrame(frames[2], 20)
        assertNotNull(out)
        assertArrayEquals(data, out)
        assertEquals(1, r.completed)
        assertEquals(0, r.pendingCount())
    }

    @Test
    fun reassembleOutOfOrderWith514ByteChunks() {
        val data = payload(1200)
        val frames = BleFramer.fragment(data, msgId = 7, msgType = ProtocolV1.MSG_TYPE_SNAPSHOT, maxChunk = BleFramer.maxChunkForMtu(517))
        assertEquals(514, BleFramer.maxChunkForMtu(517))
        assertEquals(3, frames.size)
        val r = BleFramer.Reassembler()
        assertNull(r.onFrame(frames[2], 0))
        assertNull(r.onFrame(frames[0], 5))
        val out = r.onFrame(frames[1], 10)
        assertArrayEquals(data, out)
    }

    @Test
    fun maxChunkForMtuClamps() {
        assertEquals(20, BleFramer.maxChunkForMtu(23))
        assertEquals(20, BleFramer.maxChunkForMtu(10))
        assertEquals(514, BleFramer.maxChunkForMtu(517))
        assertEquals(514, BleFramer.maxChunkForMtu(1000))
    }

    @Test
    fun duplicateChunksAreIgnored() {
        val data = payload(30)
        val frames = BleFramer.fragment(data, 5, ProtocolV1.MSG_TYPE_TEST, 20)
        val r = BleFramer.Reassembler()
        assertNull(r.onFrame(frames[0], 0))
        assertNull(r.onFrame(frames[0], 1)) // duplicate
        val out = r.onFrame(frames[1], 2)
        assertArrayEquals(data, out)
        assertNull("完成后再次收到重复片开启新残帧，不返回消息", r.onFrame(frames[1], 3))
        assertEquals(1, r.completed)
        assertTrue(r.discarded >= 1)
    }

    @Test
    fun missingChunkExpiresAfterTimeout() {
        val frames = BleFramer.fragment(payload(60), 9, ProtocolV1.MSG_TYPE_SNAPSHOT, 20)
        val r = BleFramer.Reassembler(timeoutMs = 2000)
        assertNull(r.onFrame(frames[0], 1_000))
        assertNull(r.onFrame(frames[1], 1_100))
        assertEquals(1, r.pendingCount())
        assertNull(r.onFrame(frames[0], 1_000 + 2_001)) // 已过期，frame[0] 开启新槽
        r.expire(1_000 + 2_001 + 1)
        // frames[0] 已开启新槽，再过期
        r.expire(1_000 + 2_001 + 2_500)
        assertEquals(0, r.pendingCount())
        assertTrue(r.discarded >= 1)
    }

    @Test
    fun interleavedMessagesByMsgId() {
        val a = payload(45)
        val b = payload(35)
        val fa = BleFramer.fragment(a, 1, ProtocolV1.MSG_TYPE_SNAPSHOT, 20)
        val fb = BleFramer.fragment(b, 2, ProtocolV1.MSG_TYPE_TEST, 20)
        val r = BleFramer.Reassembler()
        assertNull(r.onFrame(fa[0], 0))
        assertNull(r.onFrame(fb[0], 1))
        assertNull(r.onFrame(fa[1], 2))
        assertArrayEquals(b, r.onFrame(fb[1], 3))
        assertArrayEquals(a, r.onFrame(fa[2], 4))
        assertEquals(2, r.completed)
    }

    @Test
    fun badFramesAreDiscarded() {
        val r = BleFramer.Reassembler()
        val short = ByteArray(5)
        assertNull(BleFramer.parseHeader(short))
        assertNull(r.onFrame(short, 0))
        val badMagic = ByteArray(10).also { it[0] = 0x11; it[1] = 0x22 }
        assertNull(r.onFrame(badMagic, 1))
        assertTrue(r.discarded >= 2)

        val frames = BleFramer.fragment(payload(10), 3, ProtocolV1.MSG_TYPE_SNAPSHOT, 20)
        val wrongVersion = frames[0].copyOf()
        wrongVersion[2] = 9
        assertNull(r.onFrame(wrongVersion, 2))
        assertEquals(0, r.pendingCount())
    }

    @Test
    fun msgIdWrapsTo16Bits() {
        val frames = BleFramer.fragment(payload(5), msgId = 0x1_0001, ProtocolV1.MSG_TYPE_SNAPSHOT, 20)
        assertEquals(1, BleFramer.parseHeader(frames[0])!!.msgId)
    }

    @Test(expected = IllegalArgumentException::class)
    fun oversizedPayloadRejected() {
        BleFramer.fragment(payload(4097), 1, ProtocolV1.MSG_TYPE_SNAPSHOT, 20)
    }

    @Test(expected = IllegalArgumentException::class)
    fun tooManyChunksRejected() {
        // 4096 字节 / 16 = 256 片 > 255
        BleFramer.fragment(payload(4096), 1, ProtocolV1.MSG_TYPE_SNAPSHOT, 16)
    }

    @Test
    fun emptyPayloadProducesSingleHeaderFrame() {
        val frames = BleFramer.fragment(ByteArray(0), 4, ProtocolV1.MSG_TYPE_SNAPSHOT, 20)
        assertEquals(1, frames.size)
        assertEquals(8, frames[0].size)
        val r = BleFramer.Reassembler()
        assertArrayEquals(ByteArray(0), r.onFrame(frames[0], 0))
    }
}
