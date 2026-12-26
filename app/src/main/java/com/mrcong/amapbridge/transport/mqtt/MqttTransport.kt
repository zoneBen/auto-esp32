package com.mrcong.amapbridge.transport.mqtt

import com.mrcong.amapbridge.protocol.ProtocolV1
import com.mrcong.amapbridge.transport.Transport
import com.mrcong.amapbridge.transport.TransportKind
import com.mrcong.amapbridge.transport.TransportState
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.eclipse.paho.client.mqttv3.IMqttActionListener
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.IMqttToken
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage

data class MqttConfig(
    val host: String,
    val port: Int = ProtocolV1.DEFAULT_MQTT_PORT,
    val tls: Boolean = false,
    val user: String = "",
    val password: String = "",
    val prefix: String = "amapbridge/00000000",
    val deviceId: String = "00000000",
    val qos: Int = 0,
    val retain: Boolean = true,
)

/**
 * MQTT 3.1.1 Publisher（Paho mqttv3，纯 Java）。
 * 连接成功 → 发 `<prefix>/status` online（retain，QoS1）并注册遗嘱 offline；
 * snapshot → `<prefix>/snapshot`（retain 可配）；test → `<prefix>/test`（QoS1，不 retain）；raw → `<prefix>/raw`。
 */
class MqttTransport(
    private val config: MqttConfig,
    private val clientIdSuffix: String = MqttTopics.randomSuffix(),
) : Transport {
    override val kind: TransportKind = TransportKind.MQTT

    private val _state = MutableStateFlow<TransportState>(TransportState.Disconnected)
    override val state: StateFlow<TransportState> = _state.asStateFlow()

    private val done = CompletableDeferred<Unit>()

    @Volatile
    private var client: MqttAsyncClient? = null

    @Volatile
    private var closed = false

    override suspend fun open() {
        val host = config.host.trim()
        if (host.isEmpty()) throw IllegalStateException("未配置 MQTT Broker 地址")
        if (config.port !in 1..65535) throw IllegalStateException("MQTT 端口无效: ${config.port}")
        val scheme = if (config.tls) "ssl" else "tcp"
        _state.value = TransportState.Connecting("$host:${config.port}")

        val c = MqttAsyncClient(
            "$scheme://$host:${config.port}",
            MqttTopics.clientId(config.prefix, clientIdSuffix),
            MemoryPersistence(),
        )
        client = c
        c.setCallback(object : MqttCallback {
            override fun connectionLost(cause: Throwable?) {
                if (!closed) done.completeExceptionally(cause ?: IllegalStateException("MQTT 连接断开"))
            }

            override fun messageArrived(topic: String?, message: MqttMessage?) = Unit
            override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
        })
        val options = MqttConnectOptions().apply {
            isCleanSession = true
            keepAliveInterval = ProtocolV1.MQTT_KEEPALIVE_SECONDS
            isAutomaticReconnect = false
            connectionTimeout = 10
            if (config.user.isNotEmpty()) {
                userName = config.user
                password = config.password.toCharArray()
            }
            if (config.tls) {
                socketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
            }
            setWill(MqttTopics.statusTopic(config.prefix), MqttTopics.STATUS_OFFLINE_PAYLOAD, 1, true)
        }
        try {
            withTimeoutOrNull(15_000) { connectAndAwait(c, options) }
                ?: throw IllegalStateException("MQTT 连接超时（15 s）")
            _state.value = TransportState.Connected("$host:${config.port} · ${config.prefix}")
            // 上线状态尽力而为，最多等 5 s，不阻塞连接建立
            withTimeoutOrNull(5_000) {
                runCatching {
                    publishInternal(c, MqttTopics.statusTopic(config.prefix), MqttTopics.statusOnlinePayload(System.currentTimeMillis()), 1, true)
                }
            }
        } catch (e: Throwable) {
            runCatching { c.close() }
            client = null
            if (_state.value is TransportState.Connecting) {
                _state.value = TransportState.Failed(e.message ?: e.javaClass.simpleName)
            }
            throw e
        }
    }

    override suspend fun awaitClosed() {
        done.await()
    }

    override fun close() {
        closed = true
        done.complete(Unit)
        client?.let { c ->
            runCatching { c.disconnectForcibly(500, 500) }
            runCatching { c.close() }
        }
        client = null
    }

    override suspend fun send(payload: ByteArray, msgType: Byte) {
        val c = client ?: throw IllegalStateException("MQTT 未连接")
        val topic: String
        val qos: Int
        val retain: Boolean
        when (msgType) {
            ProtocolV1.MSG_TYPE_TEST -> {
                topic = MqttTopics.testTopic(config.prefix); qos = 1; retain = false
            }
            ProtocolV1.MSG_TYPE_RAW -> {
                topic = MqttTopics.rawTopic(config.prefix); qos = config.qos.coerceIn(0, 1); retain = false
            }
            else -> {
                topic = MqttTopics.snapshotTopic(config.prefix); qos = config.qos.coerceIn(0, 1); retain = config.retain
            }
        }
        try {
            withTimeout(8_000) { publishInternal(c, topic, payload, qos, retain) }
        } catch (e: TimeoutCancellationException) {
            val err = IllegalStateException("MQTT 发布超时")
            fail(err)
            throw err
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            fail(e)
            throw e
        }
    }

    private fun fail(e: Throwable) {
        if (!closed) _state.value = TransportState.Failed(e.message ?: "MQTT 发布失败")
        done.completeExceptionally(e)
    }

    private suspend fun connectAndAwait(c: MqttAsyncClient, options: MqttConnectOptions) {
        val result = CompletableDeferred<Unit>()
        c.connect(options, null, object : IMqttActionListener {
            override fun onSuccess(token: IMqttToken?) { result.complete(Unit) }
            override fun onFailure(token: IMqttToken?, e: Throwable?) {
                result.completeExceptionally(e ?: IllegalStateException("MQTT 连接失败"))
            }
        })
        result.await()
    }

    private suspend fun publishInternal(c: MqttAsyncClient, topic: String, payload: ByteArray, qos: Int, retain: Boolean) {
        val result = CompletableDeferred<Unit>()
        val msg = MqttMessage(payload).apply {
            this.qos = qos.coerceIn(0, 1)
            this.isRetained = retain
        }
        c.publish(topic, msg, null, object : IMqttActionListener {
            override fun onSuccess(token: IMqttToken?) { result.complete(Unit) }
            override fun onFailure(token: IMqttToken?, e: Throwable?) {
                result.completeExceptionally(e ?: IllegalStateException("MQTT 发布失败"))
            }
        })
        result.await()
    }
}
