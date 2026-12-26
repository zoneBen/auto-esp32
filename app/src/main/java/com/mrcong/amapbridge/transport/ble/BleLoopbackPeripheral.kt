package com.mrcong.amapbridge.transport.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import com.mrcong.amapbridge.log.EventLogStore
import com.mrcong.amapbridge.log.LogLevel
import com.mrcong.amapbridge.protocol.BleFramer
import com.mrcong.amapbridge.protocol.ProtocolV1
import java.util.UUID

/**
 * 开发者选项：让本机同时扮演 NUS GATT 外设（广播 + 写特征），用于没有 ESP32 时
 * 验证 BleGattTransport 的真实扫描/连接/MTU/分帧链路。收到并重组完整消息后写入日志。
 */
class BleLoopbackPeripheral(context: Context) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val reassembler = BleFramer.Reassembler()
    private val serviceUuid: UUID = UUID.fromString(ProtocolV1.BLE_SERVICE_UUID)
    private val writeCharUuid: UUID = UUID.fromString(ProtocolV1.BLE_WRITE_CHAR_UUID)
    private val notifyCharUuid: UUID = UUID.fromString(ProtocolV1.BLE_NOTIFY_CHAR_UUID)

    private var server: BluetoothGattServer? = null
    private var advertiserCallback: AdvertiseCallback? = null
    private var started = false

    @Volatile
    var receivedMessages: Long = 0L
        private set

    fun start() = main.post { startOnMain() }

    fun stop() = main.post { stopOnMain() }

    @SuppressLint("MissingPermission")
    private fun startOnMain() {
        if (started) return
        val mgr = appContext.getSystemService(BluetoothManager::class.java)
        val adapter = mgr?.adapter
        if (mgr == null || adapter == null || !adapter.isEnabled) {
            EventLogStore.appendNote(LogLevel.ERROR, "BLE 回环：蓝牙不可用或未开启")
            return
        }
        try {
            val srv = mgr.openGattServer(appContext, serverCallback)
                ?: throw IllegalStateException("openGattServer 返回 null")
            val service = BluetoothGattService(serviceUuid, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            val write = BluetoothGattCharacteristic(
                writeCharUuid,
                BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE,
            )
            val notify = BluetoothGattCharacteristic(
                notifyCharUuid,
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ,
            )
            service.addCharacteristic(write)
            service.addCharacteristic(notify)
            server = srv
            if (!srv.addService(service)) throw IllegalStateException("addService 失败")

            val advertiser = adapter.bluetoothLeAdvertiser ?: throw IllegalStateException("设备不支持 BLE 广播")
            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
                .setConnectable(true)
                .setTimeout(0)
                .build()
            val data = AdvertiseData.Builder()
                .addServiceUuid(ParcelUuid(serviceUuid))
                .setIncludeDeviceName(false)
                .build()
            val cb = object : AdvertiseCallback() {
                override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                    EventLogStore.appendNote(LogLevel.INFO, "BLE 回环外设已开始广播（NUS 服务）")
                }

                override fun onStartFailure(errorCode: Int) {
                    EventLogStore.appendNote(LogLevel.ERROR, "BLE 回环广播失败（错误码 $errorCode）")
                }
            }
            advertiserCallback = cb
            advertiser.startAdvertising(settings, data, cb)
            started = true
        } catch (t: Throwable) {
            EventLogStore.appendNote(LogLevel.ERROR, "BLE 回环启动失败: ${t.javaClass.simpleName} ${t.message}")
            cleanup()
        }
    }

    private fun stopOnMain() {
        if (!started && server == null) return
        cleanup()
        EventLogStore.appendNote(LogLevel.INFO, "BLE 回环外设已停止（累计收到 ${receivedMessages} 条完整消息）")
    }

    @SuppressLint("MissingPermission")
    private fun cleanup() {
        started = false
        val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter
        advertiserCallback?.let { cb -> runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(cb) } }
        advertiserCallback = null
        runCatching { server?.clearServices() }
        runCatching { server?.close() }
        server = null
    }

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice?,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic?,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            if (value != null) {
                val out = synchronized(reassembler) {
                    reassembler.onFrame(value, System.currentTimeMillis())
                }
                if (out != null) {
                    receivedMessages++
                    val text = String(out, Charsets.UTF_8)
                    EventLogStore.appendNote(LogLevel.INFO, "BLE 回环收到完整消息 ${out.size} B", payload = text.take(1800))
                }
            }
            if (responseNeeded) {
                runCatching { server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null) }
            }
        }
    }
}
