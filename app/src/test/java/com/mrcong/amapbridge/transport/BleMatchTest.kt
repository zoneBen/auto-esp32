package com.mrcong.amapbridge.transport

import com.mrcong.amapbridge.protocol.ProtocolV1
import com.mrcong.amapbridge.transport.ble.BleMatch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleMatchTest {
    @Test
    fun matchesByNamePrefix() {
        assertTrue(BleMatch.isCandidate("ESP32-NAVI", null))
        assertTrue(BleMatch.isCandidate("esp32", emptyList()))
        assertTrue(BleMatch.isCandidate("AmapBridge-01", null))
        assertTrue(BleMatch.isCandidate("  amapbridge", null))
    }

    @Test
    fun matchesByNusServiceUuid() {
        val upper = ProtocolV1.BLE_SERVICE_UUID.uppercase()
        assertTrue(BleMatch.isCandidate(null, listOf(upper)))
        assertTrue(BleMatch.isCandidate("PLQ110", listOf("0000180f-0000-1000-8000-00805f9b34fb", ProtocolV1.BLE_SERVICE_UUID)))
        assertTrue(BleMatch.isCandidate("", listOf(ProtocolV1.BLE_SERVICE_UUID)))
    }

    @Test
    fun rejectsUnrelatedDevices() {
        assertFalse(BleMatch.isCandidate(null, null))
        assertFalse(BleMatch.isCandidate("", emptyList()))
        assertFalse(BleMatch.isCandidate("PLQ110", listOf("0000180f-0000-1000-8000-00805f9b34fb")))
        assertFalse(BleMatch.isCandidate("My-ESP32", null)) // 前缀必须是开头
        assertFalse(BleMatch.isCandidate("Mi Band 7", null))
    }
}
