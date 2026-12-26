package com.mrcong.amapbridge.transport

import com.mrcong.amapbridge.protocol.ProtocolV1
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TransportManagerTest {
    private class FakeTransport(
        override val kind: TransportKind,
        private val onOpen: suspend (FakeTransport) -> Unit = {},
    ) : Transport {
        val mutableState = MutableStateFlow<TransportState>(TransportState.Disconnected)
        override val state: StateFlow<TransportState> = mutableState
        val closed = CompletableDeferred<Unit>()
        val sent = mutableListOf<Pair<ByteArray, Byte>>()
        var sendError: Throwable? = null
        var opens = 0

        override suspend fun open() {
            opens++
            onOpen(this)
        }

        override suspend fun awaitClosed() {
            closed.await()
        }

        override fun close() {
            closed.complete(Unit)
        }

        override suspend fun send(payload: ByteArray, msgType: Byte) {
            sendError?.let { throw it }
            sent += payload to msgType
        }
    }

    private fun configUdp(host: String = "127.0.0.1") = TransportConfig(kind = TransportKind.UDP, udpHost = host, udpPort = 4210)
    private fun configMqtt(host: String = "mqtt.mrcong.cn") =
        TransportConfig(kind = TransportKind.MQTT, mqttHost = host, mqttPrefix = "amapbridge/test")

    @Test
    fun connectsAndSendsWhenConnected() = runTest {
        val t = FakeTransport(TransportKind.UDP) { it.mutableState.value = TransportState.Connected("fake") }
        val mgr = TransportManager(this, factory = { t })
        mgr.start(configUdp())
        runCurrent()
        assertEquals(TransportKind.UDP, mgr.status.value.kind)
        assertTrue(mgr.status.value.state is TransportState.Connected)
        assertTrue(mgr.isConnected())
        assertTrue(mgr.send("hello".toByteArray(), ProtocolV1.MSG_TYPE_SNAPSHOT))
        assertEquals(1, t.sent.size)
        assertArrayEquals("hello".toByteArray(), t.sent[0].first)
        assertEquals(ProtocolV1.MSG_TYPE_SNAPSHOT, t.sent[0].second)
        mgr.stop()
    }

    @Test
    fun failedOpenBacksOffThenReconnects() = runTest {
        val t1 = FakeTransport(TransportKind.UDP) { throw IllegalStateException("boom") }
        val t2 = FakeTransport(TransportKind.UDP) { it.mutableState.value = TransportState.Connected("ok") }
        val created = mutableListOf<FakeTransport>()
        val mgr = TransportManager(
            this,
            factory = {
                val t = if (created.isEmpty()) t1 else t2
                created += t
                t
            },
            backoffMs = listOf(500L),
        )
        mgr.start(configUdp())
        runCurrent()
        assertEquals(1, created.size)
        val st = mgr.status.value.state
        assertTrue(st is TransportState.Failed && st.message == "boom")

        advanceTimeBy(500)
        runCurrent()
        assertEquals(2, created.size)
        assertTrue(mgr.status.value.state is TransportState.Connected)
        assertTrue(mgr.send(byteArrayOf(1), ProtocolV1.MSG_TYPE_SNAPSHOT))
        assertEquals(1, t2.sent.size)
        mgr.stop()
    }

    @Test
    fun pendingKeepsOnlyLatestAndFlushesAfterConnect() = runTest {
        val gate = CompletableDeferred<Unit>()
        val t = FakeTransport(TransportKind.MQTT) {
            gate.await()
            it.mutableState.value = TransportState.Connected("ok")
        }
        val mgr = TransportManager(this, factory = { t }, backoffMs = listOf(500L))
        mgr.start(configMqtt())
        runCurrent()
        assertFalse(mgr.send("first".toByteArray(), ProtocolV1.MSG_TYPE_SNAPSHOT))
        assertFalse(mgr.send("second".toByteArray(), ProtocolV1.MSG_TYPE_TEST))

        gate.complete(Unit)
        runCurrent()
        assertTrue(mgr.status.value.state is TransportState.Connected)
        assertEquals(1, t.sent.size)
        assertArrayEquals("second".toByteArray(), t.sent[0].first)
        assertEquals(ProtocolV1.MSG_TYPE_TEST, t.sent[0].second)
        mgr.stop()
    }

    @Test
    fun remoteCloseTriggersReconnectWithBackoff() = runTest {
        val t1 = FakeTransport(TransportKind.UDP) { it.mutableState.value = TransportState.Connected("ok") }
        val t2 = FakeTransport(TransportKind.UDP) { it.mutableState.value = TransportState.Connected("ok") }
        val created = mutableListOf<FakeTransport>()
        val mgr = TransportManager(
            this,
            factory = {
                val t = if (created.isEmpty()) t1 else t2
                created += t
                t
            },
            backoffMs = listOf(500L),
        )
        mgr.start(configUdp())
        runCurrent()
        assertTrue(mgr.isConnected())

        t1.closed.complete(Unit) // 远端断开
        runCurrent()
        assertTrue(mgr.status.value.state is TransportState.Disconnected)
        assertEquals(1, created.size)

        advanceTimeBy(500)
        runCurrent()
        assertEquals(2, created.size)
        assertTrue(mgr.isConnected())
        mgr.stop()
    }

    @Test
    fun sendFailureStoresPendingAndTriggersReconnect() = runTest {
        val t1 = FakeTransport(TransportKind.UDP) { it.mutableState.value = TransportState.Connected("ok") }
        t1.sendError = IllegalStateException("send failed")
        val t2 = FakeTransport(TransportKind.UDP) { it.mutableState.value = TransportState.Connected("ok") }
        val created = mutableListOf<FakeTransport>()
        val mgr = TransportManager(
            this,
            factory = {
                val t = if (created.isEmpty()) t1 else t2
                created += t
                t
            },
            backoffMs = listOf(500L),
        )
        mgr.start(configUdp())
        runCurrent()
        assertFalse(mgr.send("x".toByteArray(), ProtocolV1.MSG_TYPE_SNAPSHOT))
        runCurrent()
        assertTrue(mgr.status.value.state is TransportState.Failed)
        advanceTimeBy(500)
        runCurrent()
        assertEquals(2, created.size)
        assertTrue(mgr.isConnected())
        // 重连后补发最新一条
        assertEquals(1, t2.sent.size)
        assertArrayEquals("x".toByteArray(), t2.sent[0].first)
        mgr.stop()
    }

    @Test
    fun startWithSameConfigIsNoOpAndStopCancelsReconnect() = runTest {
        val created = mutableListOf<FakeTransport>()
        val mgr = TransportManager(
            this,
            factory = {
                val t = FakeTransport(TransportKind.UDP) { it.mutableState.value = TransportState.Connected("ok") }
                created += t
                t
            },
            backoffMs = listOf(500L),
        )
        mgr.start(configUdp())
        runCurrent()
        mgr.start(configUdp())
        runCurrent()
        assertEquals(1, created.size)

        mgr.start(configUdp("10.0.0.5"))
        runCurrent()
        assertEquals(2, created.size)
        assertTrue(mgr.isConnected())

        // 断开后立即 stop：不应再重连
        created.last().closed.complete(Unit)
        mgr.stop()
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(2, created.size)
        assertTrue(mgr.status.value.state is TransportState.Disconnected)
    }
}
