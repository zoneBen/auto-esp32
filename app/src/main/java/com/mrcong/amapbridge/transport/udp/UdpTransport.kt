package com.mrcong.amapbridge.transport.udp

import com.mrcong.amapbridge.protocol.ProtocolV1
import com.mrcong.amapbridge.transport.Transport
import com.mrcong.amapbridge.transport.TransportKind
import com.mrcong.amapbridge.transport.TransportState
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class UdpConfig(
    val host: String,
    val port: Int = ProtocolV1.DEFAULT_UDP_PORT,
    val broadcast: Boolean = false,
)

/** 一条消息 = 一个 UDP 数据报（载荷即紧凑 JSON 字节，无额外帧头）。 */
class UdpTransport(private val config: UdpConfig) : Transport {
    override val kind: TransportKind = TransportKind.UDP

    private val _state = MutableStateFlow<TransportState>(TransportState.Disconnected)
    override val state: StateFlow<TransportState> = _state.asStateFlow()

    private val done = CompletableDeferred<Unit>()

    @Volatile
    private var socket: DatagramSocket? = null

    @Volatile
    private var target: InetAddress? = null

    @Volatile
    private var closed = false

    override suspend fun open() {
        val host = config.host.trim()
        if (host.isEmpty()) throw IllegalStateException("未配置 UDP 目标地址")
        if (config.port !in 1..65535) throw IllegalStateException("UDP 端口无效: ${config.port}")
        _state.value = TransportState.Connecting("$host:${config.port}")
        val pair = withContext(Dispatchers.IO) {
            val addr = InetAddress.getByName(if (config.broadcast) "255.255.255.255" else host)
            val s = DatagramSocket()
            if (config.broadcast) s.broadcast = true
            s to addr
        }
        socket = pair.first
        target = pair.second
        _state.value = TransportState.Connected("$host:${config.port}")
    }

    override suspend fun awaitClosed() {
        done.await()
    }

    override fun close() {
        closed = true
        done.complete(Unit)
        runCatching { socket?.close() }
    }

    override suspend fun send(payload: ByteArray, msgType: Byte) {
        val s = socket ?: throw IllegalStateException("UDP 未连接")
        val addr = target ?: throw IllegalStateException("UDP 未连接")
        try {
            withContext(Dispatchers.IO) {
                s.send(DatagramPacket(payload, payload.size, addr, config.port))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!closed) _state.value = TransportState.Failed(e.message ?: e.javaClass.simpleName)
            done.completeExceptionally(e)
            runCatching { socket?.close() }
            throw e
        }
    }
}
