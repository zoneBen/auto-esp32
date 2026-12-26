package com.mrcong.amapbridge.transport

import com.mrcong.amapbridge.protocol.ProtocolV1
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class TransportConfig(
    val kind: TransportKind = TransportKind.UDP,
    // UDP
    val udpHost: String = "",
    val udpPort: Int = ProtocolV1.DEFAULT_UDP_PORT,
    val udpBroadcast: Boolean = false,
    // BLE
    val bleAddress: String = "",
    val bleName: String = "",
    // SPP
    val sppAddress: String = "",
    val sppName: String = "",
    // MQTT
    val mqttHost: String = ProtocolV1.DEFAULT_MQTT_HOST,
    val mqttPort: Int = ProtocolV1.DEFAULT_MQTT_PORT,
    val mqttTls: Boolean = false,
    val mqttUser: String = "",
    val mqttPassword: String = "",
    val mqttPrefix: String = "",
    val mqttDeviceId: String = "",
    val mqttQos: Int = 0,
    val mqttRetain: Boolean = true,
) {
    fun describe(): String = when (kind) {
        TransportKind.UDP -> "UDP → ${if (udpBroadcast) "255.255.255.255" else udpHost.ifBlank { "(未填)" }}:$udpPort"
        TransportKind.BLE -> "BLE → ${bleName.ifBlank { "(未选设备)" }} ${bleAddress}".trim()
        TransportKind.SPP -> "SPP → ${sppName.ifBlank { "(未选设备)" }} ${sppAddress}".trim()
        TransportKind.MQTT -> "MQTT → ${mqttHost.ifBlank { "(未填)" }}:$mqttPort${if (mqttTls) " TLS" else ""} · ${mqttPrefix.ifBlank { "(未确定主题)" }}"
    }
}

data class ConnectionStatus(
    val kind: TransportKind = TransportKind.UDP,
    val state: TransportState = TransportState.Disconnected,
)

/**
 * 管理当前生效的传输：指数退避重连（1/2/4/8/16/30 s）；未连接时只保留最新一条待发消息，
 * 连接成功后立刻补发。配置未变化时重复 [start] 为 no-op。
 *
 * 任何失败（连接异常/超时、发送失败/超时）都会关闭旧传输并重新进入重连循环，
 * 不依赖外部事件恢复，避免后台网络抖动后停留在失败状态。
 */
class TransportManager(
    private val scope: CoroutineScope,
    private val factory: (TransportConfig) -> Transport,
    private val backoffMs: List<Long> = listOf(1_000, 2_000, 4_000, 8_000, 16_000, 30_000),
) {
    private val _status = MutableStateFlow(ConnectionStatus())
    val status: StateFlow<ConnectionStatus> = _status.asStateFlow()

    private var config: TransportConfig? = null
    private var job: Job? = null

    @Volatile
    private var transport: Transport? = null

    @Volatile
    private var pending: Pair<ByteArray, Byte>? = null

    fun start(newConfig: TransportConfig) {
        if (config == newConfig && job?.isActive == true) return
        stopLoop()
        config = newConfig
        _status.value = ConnectionStatus(newConfig.kind, TransportState.Connecting(""))
        job = scope.launch { runLoop(newConfig) }
    }

    fun stop() {
        stopLoop()
        config = null
        pending = null
        _status.value = ConnectionStatus(_status.value.kind, TransportState.Disconnected)
    }

    fun currentConfig(): TransportConfig? = config

    fun isConnected(): Boolean = _status.value.state is TransportState.Connected

    private fun stopLoop() {
        job?.cancel()
        job = null
        transport?.let { runCatching { it.close() } }
        transport = null
    }

    private suspend fun runLoop(cfg: TransportConfig) {
        var attempt = 0
        while (currentCoroutineContext().isActive) {
            val t = factory(cfg)
            transport = t
            _status.value = ConnectionStatus(cfg.kind, TransportState.Connecting(""))
            try {
                val opened = withTimeoutOrNull(OPEN_TIMEOUT_MS) { t.open() }
                if (opened == null) throw IllegalStateException("连接超时（${OPEN_TIMEOUT_MS / 1000} s）")
                _status.value = ConnectionStatus(
                    cfg.kind,
                    (t.state.value as? TransportState.Connected) ?: TransportState.Connected(""),
                )
                attempt = 0
                flushPending(t)
                t.awaitClosed()
                if (_status.value.state !is TransportState.Failed) {
                    _status.value = ConnectionStatus(cfg.kind, TransportState.Disconnected)
                }
            } catch (e: TimeoutCancellationException) {
                _status.value = ConnectionStatus(cfg.kind, TransportState.Failed("操作超时"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _status.value = ConnectionStatus(cfg.kind, TransportState.Failed(e.message ?: e.javaClass.simpleName))
            } finally {
                runCatching { t.close() }
                if (transport === t) transport = null
            }
            if (!currentCoroutineContext().isActive) break
            val wait = backoffMs.getOrElse(attempt) { backoffMs.lastOrNull() ?: 30_000L }
            attempt++
            delay(wait)
        }
    }

    private suspend fun flushPending(t: Transport) {
        val p = pending ?: return
        pending = null
        try {
            t.send(p.first, p.second)
        } catch (e: TimeoutCancellationException) {
            failSend(t, p, "发送超时")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            failSend(t, p, e.message ?: "发送失败")
        }
    }

    private fun failSend(t: Transport, p: Pair<ByteArray, Byte>, message: String) {
        pending = p
        _status.value = ConnectionStatus(_status.value.kind, TransportState.Failed(message))
        runCatching { t.close() }
    }

    /**
     * 发送一条逻辑消息。未连接/失败返回 false，并只保留最新一条待重连后补发。
     */
    suspend fun send(payload: ByteArray, msgType: Byte): Boolean {
        val t = transport
        if (t == null || _status.value.state !is TransportState.Connected) {
            pending = payload to msgType
            return false
        }
        return try {
            t.send(payload, msgType)
            true
        } catch (e: TimeoutCancellationException) {
            failSend(t, payload to msgType, "发送超时")
            false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            failSend(t, payload to msgType, e.message ?: "发送失败")
            false
        }
    }

    companion object {
        private const val OPEN_TIMEOUT_MS = 25_000L
    }
}
