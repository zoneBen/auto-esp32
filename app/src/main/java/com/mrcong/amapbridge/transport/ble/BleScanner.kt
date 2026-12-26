package com.mrcong.amapbridge.transport.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BleScanItem(val name: String, val address: String, val rssi: Int)

/** BLE 扫描器：过滤出 NUS 外设或 ESP32/AmapBridge 前缀设备，按信号强度排序。调用方负责权限。 */
class BleScanner(context: Context) {
    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? by lazy {
        appContext.getSystemService(BluetoothManager::class.java)?.adapter
    }

    private val _results = MutableStateFlow<List<BleScanItem>>(emptyList())
    val results: StateFlow<List<BleScanItem>> = _results.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    /** 最近一次启动失败的原因（蓝牙关闭/无权限等），供 UI 显示。 */
    @Volatile
    var lastError: String? = null
        private set

    private var callback: ScanCallback? = null

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (_scanning.value) return true
        lastError = null
        val a = adapter
        if (a == null) {
            lastError = "此设备不支持蓝牙"
            return false
        }
        if (!a.isEnabled) {
            lastError = "蓝牙未开启"
            return false
        }
        val scanner = a.bluetoothLeScanner
        if (scanner == null) {
            lastError = "无法获取 BLE 扫描器"
            return false
        }
        _results.value = emptyList()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = handle(result)

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { handle(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                _scanning.value = false
                callback = null
                lastError = "扫描失败（错误码 $errorCode）"
            }
        }
        callback = cb
        return try {
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner.startScan(null, settings, cb)
            _scanning.value = true
            true
        } catch (t: Throwable) {
            callback = null
            _scanning.value = false
            lastError = "扫描启动失败: ${t.javaClass.simpleName}"
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun handle(result: ScanResult) {
        val device = result.device ?: return
        val record = result.scanRecord
        val serviceUuids = record?.serviceUuids?.mapNotNull { it.uuid?.toString() } ?: emptyList()
        val name = record?.deviceName ?: runCatching { device.name }.getOrNull()
        if (!BleMatch.isCandidate(name, serviceUuids)) return
        val item = BleScanItem(name = name ?: "(未命名)", address = device.address, rssi = result.rssi)
        val current = _results.value.filterNot { it.address == device.address } + item
        _results.value = current.sortedByDescending { it.rssi }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        val cb = callback
        callback = null
        _scanning.value = false
        if (cb != null) runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
    }
}
