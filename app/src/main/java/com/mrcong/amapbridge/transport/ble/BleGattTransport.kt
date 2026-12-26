package com.mrcong.amapbridge.transport.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import com.mrcong.amapbridge.protocol.BleFramer
import com.mrcong.amapbridge.protocol.ProtocolV1
import com.mrcong.amapbridge.transport.Transport
import com.mrcong.amapbridge.transport.TransportKind
import com.mrcong.amapbridge.transport.TransportState
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * BLE GATT Client（手机 Central → ESP32 Peripheral）：
 * 连接目标设备 → 发现 NUS 服务 → 协商 MTU（请求 517）→ 用 [BleFramer] 分片写 6E400002 特征。
 */
class BleGattTransport(
    context: Context,
    private val address: String,
    private val deviceName: String = "",
) : Transport {
    private val appContext = context.applicationContext

    override val kind: TransportKind = TransportKind.BLE

    private val _state = MutableStateFlow<TransportState>(TransportState.Disconnected)
    override val state: StateFlow<TransportState> = _state.asStateFlow()

    private val done = CompletableDeferred<Unit>()
    private val msgIdCounter = AtomicInteger(1)

    @Volatile
    private var gatt: BluetoothGatt? = null

    @Volatile
    private var writeChar: BluetoothGattCharacteristic? = null

    @Volatile
    private var maxChunk: Int = ProtocolV1.BLE_MIN_CHUNK

    @Volatile
    private var closed = false

    @Volatile
    private var connected = false

    @Volatile
    private var pendingConnect: CompletableDeferred<BluetoothGatt>? = null

    @Volatile
    private var pendingServices: CompletableDeferred<BluetoothGatt>? = null

    @Volatile
    private var pendingMtu: CompletableDeferred<Int>? = null

    @Volatile
    private var pendingWrite: CompletableDeferred<Boolean>? = null

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt?, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                pendingConnect?.complete(g ?: return)
                return
            }
            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val wasConnected = connected
                connected = false
                if (!wasConnected) {
                    val err = IllegalStateException("BLE 连接失败（status $status）")
                    pendingConnect?.completeExceptionally(err)
                    pendingServices?.completeExceptionally(err)
                    pendingMtu?.completeExceptionally(err)
                }
                if (!closed) {
                    if (wasConnected) done.complete(Unit)
                    else done.completeExceptionally(IllegalStateException("BLE 已断开（status $status）"))
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt?, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) pendingServices?.complete(g ?: return)
            else pendingServices?.completeExceptionally(IllegalStateException("BLE 服务发现失败（$status）"))
        }

        override fun onMtuChanged(g: BluetoothGatt?, mtu: Int, status: Int) {
            pendingMtu?.complete(mtu)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt?, characteristic: BluetoothGattCharacteristic?, status: Int) {
            pendingWrite?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun open() {
        val addr = address.trim().uppercase()
        if (addr.isEmpty()) throw IllegalStateException("未选择 BLE 设备（请在设置页扫描并选择）")
        val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter
            ?: throw IllegalStateException("蓝牙不可用")
        if (!adapter.isEnabled) throw IllegalStateException("蓝牙未开启")
        val device: BluetoothDevice = try {
            adapter.getRemoteDevice(addr)
        } catch (t: Throwable) {
            throw IllegalStateException("BLE 地址无效: $addr")
        }
        _state.value = TransportState.Connecting(if (deviceName.isBlank()) addr else "$deviceName $addr")

        val connect = CompletableDeferred<BluetoothGatt>()
        pendingConnect = connect
        val g = device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw IllegalStateException("connectGatt 失败")
        gatt = g
        try {
            withTimeoutOrNull(15_000) { connect.await() } ?: throw IllegalStateException("BLE 连接超时（15 s）")

            val services = CompletableDeferred<BluetoothGatt>()
            pendingServices = services
            if (!g.discoverServices()) throw IllegalStateException("discoverServices 失败")
            withTimeoutOrNull(10_000) { services.await() } ?: throw IllegalStateException("BLE 服务发现超时（10 s）")

            val nus = g.getService(UUID.fromString(ProtocolV1.BLE_SERVICE_UUID))
                ?: throw IllegalStateException("设备没有 NUS 服务（${ProtocolV1.BLE_SERVICE_UUID}）")
            val wc = nus.getCharacteristic(UUID.fromString(ProtocolV1.BLE_WRITE_CHAR_UUID))
                ?: throw IllegalStateException("设备没有 NUS 写特征")
            writeChar = wc

            val mtuDeferred = CompletableDeferred<Int>()
            pendingMtu = mtuDeferred
            g.requestMtu(ProtocolV1.BLE_REQUESTED_MTU)
            val mtu = withTimeoutOrNull(3_000) { mtuDeferred.await() } ?: 23
            maxChunk = BleFramer.maxChunkForMtu(mtu)

            connected = true
            _state.value = TransportState.Connected("${deviceName.ifBlank { addr }} · MTU $mtu")
        } catch (e: Throwable) {
            runCatching { g.disconnect(); g.close() }
            gatt = null
            writeChar = null
            throw e
        }
    }

    override suspend fun awaitClosed() {
        done.await()
    }

    @SuppressLint("MissingPermission")
    override fun close() {
        closed = true
        connected = false
        done.complete(Unit)
        val g = gatt
        gatt = null
        writeChar = null
        if (g != null) {
            runCatching { g.disconnect() }
            runCatching { g.close() }
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun send(payload: ByteArray, msgType: Byte) {
        val g = gatt ?: throw IllegalStateException("BLE 未连接")
        val ch = writeChar ?: throw IllegalStateException("BLE 未连接")
        val msgId = msgIdCounter.getAndIncrement() and 0xFFFF
        val frames = BleFramer.fragment(payload, msgId, msgType, maxChunk)
        val noResponse = (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        for (frame in frames) {
            var ok = false
            var lastError: Throwable? = null
            for (attempt in 0..1) {
                try {
                    if (noResponse) {
                        ok = writeNoResponse(g, ch, frame)
                        if (ok) {
                            delay(ProtocolV1.BLE_CHUNK_PACING_MS)
                            break
                        }
                    } else {
                        val d = CompletableDeferred<Boolean>()
                        pendingWrite = d
                        ok = writeDefault(g, ch, frame) && withTimeoutOrNull(1_500) { d.await() } == true
                        if (ok) break
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    lastError = e
                }
                delay(30)
            }
            if (!ok) {
                throw IllegalStateException("BLE 写入失败: ${lastError?.message ?: "写入返回 false"}")
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeNoResponse(g: BluetoothGatt, ch: BluetoothGattCharacteristic, data: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(ch, data, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                ch.value = data
                g.writeCharacteristic(ch)
            }
        }

    @SuppressLint("MissingPermission")
    private fun writeDefault(g: BluetoothGatt, ch: BluetoothGattCharacteristic, data: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(ch, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                ch.value = data
                g.writeCharacteristic(ch)
            }
        }
}
