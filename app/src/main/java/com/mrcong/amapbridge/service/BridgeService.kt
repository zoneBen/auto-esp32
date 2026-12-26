package com.mrcong.amapbridge.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.mrcong.amapbridge.amap.AmapActions
import com.mrcong.amapbridge.amap.AmapBroadcastReceiver
import com.mrcong.amapbridge.amap.AmapEvent
import com.mrcong.amapbridge.amap.AmapRequestSender
import com.mrcong.amapbridge.log.EventLogStore
import com.mrcong.amapbridge.log.LogLevel
import com.mrcong.amapbridge.protocol.ProtocolV1
import com.mrcong.amapbridge.protocol.SnapshotEncoder
import com.mrcong.amapbridge.protocol.TestFrameFactory
import com.mrcong.amapbridge.settings.AppSettings
import com.mrcong.amapbridge.settings.DeviceIdentity
import com.mrcong.amapbridge.settings.SettingsStore
import com.mrcong.amapbridge.snapshot.NavSnapshot
import com.mrcong.amapbridge.snapshot.NavStateAggregator
import com.mrcong.amapbridge.transport.ConnectionStatus
import com.mrcong.amapbridge.transport.Transport
import com.mrcong.amapbridge.transport.TransportConfig
import com.mrcong.amapbridge.transport.TransportKind
import com.mrcong.amapbridge.transport.TransportManager
import com.mrcong.amapbridge.transport.TransportState
import com.mrcong.amapbridge.transport.ble.BleGattTransport
import com.mrcong.amapbridge.transport.ble.BleLoopbackPeripheral
import com.mrcong.amapbridge.transport.mqtt.MqttConfig
import com.mrcong.amapbridge.transport.mqtt.MqttTopics
import com.mrcong.amapbridge.transport.mqtt.MqttTransport
import com.mrcong.amapbridge.transport.udp.UdpConfig
import com.mrcong.amapbridge.transport.udp.UdpTransport
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class BridgeService : Service() {
    private val exceptionHandler = CoroutineExceptionHandler { _, t ->
        EventLogStore.appendNote(LogLevel.ERROR, "协程异常: ${t.javaClass.simpleName} ${t.message}")
    }

    // 单线程调度器：保证广播事件、调度器、设置变更按顺序执行
    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default.limitedParallelism(1) + exceptionHandler,
    )

    private lateinit var settingsStore: SettingsStore
    private lateinit var androidIdShort: String

    private val aggregator = NavStateAggregator()
    private val seq = AtomicLong(0)
    private val scheduler = SnapshotScheduler(
        scope = serviceScope,
        emit = { snapshot, _ -> emitSnapshot(snapshot) },
    )
    private lateinit var transportManager: TransportManager

    private var udpLoopback: UdpLoopbackReceiver? = null
    private var loopbackPort: Int = 0
    private var bleLoopback: BleLoopbackPeripheral? = null
    private var receiver: AmapBroadcastReceiver? = null
    private var settingsJob: Job? = null
    private var foregroundStarted = false
    private var currentSettings: AppSettings? = null
    private var lastConfig: TransportConfig? = null
    private var requestsSent = false
    private var lastSendOk = true
    private var lastLoggedTransportError: String? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastTransportState: TransportState? = null

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore.get(this)
        androidIdShort = DeviceIdentity.androidIdShort(this)
        EventLogStore.init(this)
        NotificationHelper.createChannel(this)
        transportManager = TransportManager(serviceScope, factory = { cfg -> createTransport(cfg) })
        serviceScope.launch {
            transportManager.status.collect { st -> applyTransportStatus(st) }
        }
        registerAmapReceiver()
    }

    private fun registerAmapReceiver() {
        if (receiver != null) return
        val r = AmapBroadcastReceiver { event -> onAmapEvent(event) }
        val filter = IntentFilter().apply { AmapActions.WATCHED_ACTIONS.forEach { addAction(it) } }
        ContextCompat.registerReceiver(this, r, filter, ContextCompat.RECEIVER_EXPORTED)
        receiver = r
    }

    private fun unregisterAmapReceiver() {
        receiver?.let { runCatching { unregisterReceiver(it) } }
        receiver = null
    }

    private fun onAmapEvent(event: AmapEvent) {
        EventLogStore.appendBroadcast(event)
        BridgeState.recordBroadcast(event.keyType, event.ts)
        serviceScope.launch {
            val snap = aggregator.onEvent(event)
            BridgeState.latestSnapshot.value = snap
            scheduler.onSnapshot(snap)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SEND_TEST -> {
                if (!promoteToForeground()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!BridgeState.running.value) startBridge()
                serviceScope.launch { sendTestFrame() }
                return START_STICKY
            }
            else -> {}
        }
        if (!promoteToForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!BridgeState.running.value) startBridge()
        return START_STICKY
    }

    private fun startBridge() {
        BridgeState.running.value = true
        BridgeState.resetForNewRun()
        acquireKeepAliveLocks()
        EventLogStore.appendNote(LogLevel.INFO, "桥接服务已启动")
        scheduler.start()
        settingsJob = serviceScope.launch {
            settingsStore.settings.collect { s -> applySettings(s) }
        }
    }

    private suspend fun applySettings(s: AppSettings) {
        currentSettings = s
        EventLogStore.fileLoggingEnabled = s.fileLogging
        scheduler.heartbeatMs = s.heartbeatMs.coerceIn(200, 10_000).toLong()
        scheduler.coalesceMs = s.coalesceMs.coerceIn(0, 5_000).toLong()
        updateNotification()

        val cfg = buildTransportConfig(s)
        if (cfg != lastConfig) {
            lastConfig = cfg
            lastLoggedTransportError = null
            EventLogStore.appendNote(LogLevel.INFO, "传输配置: ${cfg.describe()}")
            applyLoopbacks(s)
            transportManager.start(cfg)
        }

        if (s.requestOnStart && !requestsSent) {
            requestsSent = true
            val results = AmapRequestSender.sendRequest(this)
            EventLogStore.appendNote(LogLevel.INFO, "启动时向高德发送请求: ${results.joinToString("; ")}")
        }
    }

    private fun buildTransportConfig(s: AppSettings): TransportConfig {
        val mqttPrefix = MqttTopics.resolvePrefix(s.mqttTopicPrefix, s.mqttDeviceId, androidIdShort)
        val mqttDeviceId = MqttTopics.normalizeDeviceId(s.mqttDeviceId, androidIdShort)
        return TransportConfig(
            kind = s.transportKind,
            udpHost = s.udpHost.trim(),
            udpPort = s.udpPort.coerceIn(1, 65535),
            udpBroadcast = s.udpBroadcast,
            bleAddress = s.bleDeviceAddress,
            bleName = s.bleDeviceName,
            sppAddress = s.sppDeviceAddress,
            sppName = s.sppDeviceName,
            mqttHost = s.mqttHost.trim(),
            mqttPort = s.mqttPort.coerceIn(1, 65535),
            mqttTls = s.mqttTls,
            mqttUser = s.mqttUser,
            mqttPassword = s.mqttPassword,
            mqttPrefix = mqttPrefix,
            mqttDeviceId = mqttDeviceId,
            mqttQos = s.mqttQos,
            mqttRetain = s.mqttRetain,
        )
    }

    private fun createTransport(cfg: TransportConfig): Transport = when (cfg.kind) {
        TransportKind.UDP -> UdpTransport(
            UdpConfig(host = cfg.udpHost, port = cfg.udpPort, broadcast = cfg.udpBroadcast),
        )
        TransportKind.MQTT -> MqttTransport(
            MqttConfig(
                host = cfg.mqttHost,
                port = cfg.mqttPort,
                tls = cfg.mqttTls,
                user = cfg.mqttUser,
                password = cfg.mqttPassword,
                prefix = cfg.mqttPrefix,
                deviceId = cfg.mqttDeviceId,
                qos = cfg.mqttQos,
                retain = cfg.mqttRetain,
            ),
        )
        TransportKind.BLE -> BleGattTransport(this, cfg.bleAddress, cfg.bleName)
        TransportKind.SPP -> throw IllegalStateException("经典蓝牙 SPP 传输将在 M4 接入")
    }

    private fun applyLoopbacks(s: AppSettings) {
        val port = s.udpPort.coerceIn(1, 65535)
        if (s.udpLoopback) {
            if (udpLoopback == null || loopbackPort != port) {
                udpLoopback?.stop()
                loopbackPort = port
                udpLoopback = UdpLoopbackReceiver(port, serviceScope).also { it.start() }
            }
        } else if (udpLoopback != null) {
            udpLoopback?.stop()
            udpLoopback = null
        }

        if (s.bleLoopback) {
            if (bleLoopback == null) {
                bleLoopback = BleLoopbackPeripheral(this).also { it.start() }
            }
        } else if (bleLoopback != null) {
            bleLoopback?.stop()
            bleLoopback = null
        }
    }

    private fun applyTransportStatus(st: ConnectionStatus) {
        val prev = lastTransportState
        if (st.state is TransportState.Connected && prev !is TransportState.Connected) {
            val detail = (st.state as TransportState.Connected).detail
            EventLogStore.appendNote(LogLevel.INFO, "传输已连接: ${st.kind.label}${if (detail.isNotBlank()) " · $detail" else ""}")
        } else if (prev is TransportState.Connected && st.state !is TransportState.Connected) {
            EventLogStore.appendNote(LogLevel.WARN, "传输断开/重连中: ${st.kind.label}")
        }
        lastTransportState = st.state
        BridgeState.transportKind.value = st.kind
        BridgeState.transportState.value = st.state
        if (st.state is TransportState.Connected) BridgeState.lastError.value = null
        BridgeState.transportDetail.value = when (val s = st.state) {
            is TransportState.Connected -> s.detail
            is TransportState.Connecting -> "连接中…"
            is TransportState.Failed -> s.message
            TransportState.Disconnected -> "未连接"
        }
        if (st.state is TransportState.Failed) {
            val msg = "${st.kind.label}: ${st.state.message}"
            if (msg != lastLoggedTransportError) {
                lastLoggedTransportError = msg
                EventLogStore.appendNote(LogLevel.WARN, "传输异常 $msg")
            }
        }
    }

    private suspend fun emitSnapshot(snapshot: NavSnapshot) {
        val s = currentSettings ?: return
        val ts = System.currentTimeMillis()
        val seqValue = seq.incrementAndGet()
        val bytes = SnapshotEncoder.encode(snapshot, seqValue, ts, includeLocation = s.includeLocation)
        val json = String(bytes, Charsets.UTF_8)
        val ok = transportManager.send(bytes, ProtocolV1.MSG_TYPE_SNAPSHOT)
        if (ok) {
            BridgeState.recordSnapshotSent(json, ts)
            lastSendOk = true
        } else {
            if (lastSendOk) {
                EventLogStore.appendNote(LogLevel.WARN, "快照未发送：目标未连接（保留最新一条，重连后补发）")
            }
            lastSendOk = false
            BridgeState.recordSendFailure("未连接或发送失败（等待重连）")
        }
        if (bytes.size > ProtocolV1.MAX_SNAPSHOT_BYTES) {
            EventLogStore.appendNote(LogLevel.WARN, "快照超过 ${ProtocolV1.MAX_SNAPSHOT_BYTES} 字节: ${bytes.size}")
        }
    }

    private suspend fun sendTestFrame() {
        val ts = System.currentTimeMillis()
        val payload = TestFrameFactory.build(seq.incrementAndGet(), ts)
        val json = String(payload, Charsets.UTF_8)
        val ok = transportManager.send(payload, ProtocolV1.MSG_TYPE_TEST)
        BridgeState.recordTestSent(json, ts)
        if (ok) {
            EventLogStore.appendNote(LogLevel.INFO, "测试帧已发送 (${payload.size} B)", payload = json)
        } else {
            EventLogStore.appendNote(LogLevel.WARN, "测试帧未发送：目标未连接（保留，重连后补发）")
        }
    }

    private fun promoteToForeground(): Boolean {
        if (foregroundStarted) return true
        return try {
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            ServiceCompat.startForeground(
                this,
                NotificationHelper.NOTIFICATION_ID,
                NotificationHelper.build(this, "正在监听高德广播"),
                type,
            )
            foregroundStarted = true
            true
        } catch (t: Throwable) {
            EventLogStore.appendNote(LogLevel.ERROR, "前台服务启动失败: ${t.javaClass.simpleName} ${t.message}")
            false
        }
    }

    private fun updateNotification() {
        val s = currentSettings ?: return
        val cfg = lastConfig
        val text = buildString {
            append("${cfg?.kind?.label ?: s.transportKind.label} · ")
            append(when (val st = BridgeState.transportState.value) {
                is TransportState.Connected -> "已连接"
                is TransportState.Connecting -> "连接中…"
                is TransportState.Failed -> "连接失败"
                TransportState.Disconnected -> "未连接"
            })
            if (cfg != null) append(" · ").append(cfg.describe().substringAfter("→ "))
        }
        runCatching {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.notify(NotificationHelper.NOTIFICATION_ID, NotificationHelper.build(this, text))
        }
    }

    private fun acquireKeepAliveLocks() {
        if (wakeLock == null) {
            runCatching {
                val pm = getSystemService(PowerManager::class.java)
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AmapBridge:bridge")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
        if (wifiLock == null) {
            runCatching {
                val wm = applicationContext.getSystemService(WifiManager::class.java)
                val mode = if (Build.VERSION.SDK_INT >= 29) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "AmapBridge:wifi")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
        EventLogStore.appendNote(
            LogLevel.INFO,
            "已启用后台保活: PARTIAL_WAKE_LOCK=${wakeLock?.isHeld == true}, WifiLock=${wifiLock?.isHeld == true}",
        )
    }

    private fun releaseKeepAliveLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wifiLock = null
    }

    override fun onDestroy() {
        BridgeState.running.value = false
        settingsJob?.cancel()
        scheduler.stop()
        transportManager.stop()
        releaseKeepAliveLocks()
        udpLoopback?.stop()
        udpLoopback = null
        bleLoopback?.stop()
        bleLoopback = null
        serviceScope.cancel()
        unregisterAmapReceiver()
        EventLogStore.appendNote(LogLevel.INFO, "桥接服务已停止")
        foregroundStarted = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.mrcong.amapbridge.action.START"
        const val ACTION_STOP = "com.mrcong.amapbridge.action.STOP"
        const val ACTION_SEND_TEST = "com.mrcong.amapbridge.action.SEND_TEST"

        fun start(context: Context) {
            val i = Intent(context, BridgeService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, i)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BridgeService::class.java))
        }

        fun sendTest(context: Context) {
            context.startService(Intent(context, BridgeService::class.java).setAction(ACTION_SEND_TEST))
        }
    }
}
