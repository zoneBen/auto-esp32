package com.mrcong.amapbridge.service

import com.mrcong.amapbridge.log.EventLogStore
import com.mrcong.amapbridge.log.LogLevel
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 开发者选项：在本机 127.0.0.1:<port> 收 UDP，用于没有 ESP32 时验证 UdpTransport 真实链路。 */
class UdpLoopbackReceiver(private val port: Int, private val scope: CoroutineScope) {
    private var job: Job? = null

    @Volatile
    private var socket: DatagramSocket? = null

    @Volatile
    var received: Long = 0L
        private set

    fun start() {
        if (job != null) return
        job = scope.launch(Dispatchers.IO) {
            val s = try {
                DatagramSocket(port, InetAddress.getByName("127.0.0.1"))
            } catch (t: Throwable) {
                EventLogStore.appendNote(LogLevel.ERROR, "UDP 回环接收端启动失败（端口 $port）: ${t.message}")
                return@launch
            }
            socket = s
            EventLogStore.appendNote(LogLevel.INFO, "UDP 回环接收端已启动: 127.0.0.1:$port")
            val buf = ByteArray(2048)
            try {
                while (isActive) {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    val text = String(p.data, p.offset, p.length, Charsets.UTF_8)
                    received++
                    EventLogStore.appendNote(LogLevel.INFO, "UDP 回环收到 ${p.length} B", payload = text.take(1800))
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { s.close() }
                socket = null
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        runCatching { socket?.close() }
        socket = null
    }
}
