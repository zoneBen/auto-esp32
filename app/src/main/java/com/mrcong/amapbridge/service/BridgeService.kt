package com.mrcong.amapbridge.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.mrcong.amapbridge.amap.AmapActions
import com.mrcong.amapbridge.amap.AmapBroadcastReceiver
import com.mrcong.amapbridge.amap.AmapEvent
import com.mrcong.amapbridge.log.EventLogStore
import com.mrcong.amapbridge.log.LogLevel
import com.mrcong.amapbridge.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class BridgeService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var settingsStore: SettingsStore
    private var receiver: AmapBroadcastReceiver? = null
    private var settingsJob: Job? = null
    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore.get(this)
        EventLogStore.init(this)
        NotificationHelper.createChannel(this)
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
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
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
        EventLogStore.appendNote(LogLevel.INFO, "桥接服务已启动")
        settingsJob = serviceScope.launch {
            settingsStore.settings.collect { s ->
                EventLogStore.fileLoggingEnabled = s.fileLogging
                updateNotification(s.transportKind.label)
                // M2+: 传输层（TransportManager）、状态聚合与快照调度在此接入
            }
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

    private fun updateNotification(text: String) {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.notify(NotificationHelper.NOTIFICATION_ID, NotificationHelper.build(this, text))
        }
    }

    override fun onDestroy() {
        BridgeState.running.value = false
        settingsJob?.cancel()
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
