package com.mrcong.amapbridge.transport.ble

import com.mrcong.amapbridge.protocol.ProtocolV1

/** BLE 扫描候选过滤（纯逻辑，便于单测）：广播含 NUS 服务 UUID，或名称以约定前缀开头。 */
object BleMatch {
    val NAME_PREFIXES = listOf("ESP32", "AmapBridge")
    val SERVICE_UUID: String = ProtocolV1.BLE_SERVICE_UUID

    fun isCandidate(name: String?, serviceUuids: List<String>?): Boolean {
        val n = name?.trim().orEmpty()
        if (n.isNotEmpty() && NAME_PREFIXES.any { n.startsWith(it, ignoreCase = true) }) return true
        if (serviceUuids != null && serviceUuids.any { it.equals(SERVICE_UUID, ignoreCase = true) }) return true
        return false
    }
}
