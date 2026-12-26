package com.mrcong.amapbridge.protocol

/** 通信协议 v1 常量（docs/04-ESP32通信协议.md）。 */
object ProtocolV1 {
    const val VERSION = 1

    const val TYPE_SNAPSHOT = "snapshot"
    const val TYPE_TEST = "test"
    const val TYPE_STATUS = "status"
    const val TYPE_ACK = "ack"
    const val TYPE_RAW = "raw"

    const val MSG_TYPE_SNAPSHOT: Byte = 0x01
    const val MSG_TYPE_TEST: Byte = 0x02
    const val MSG_TYPE_STATUS: Byte = 0x03
    const val MSG_TYPE_RAW: Byte = 0x04
    const val MSG_TYPE_ACK: Byte = 0x10

    const val MAX_SNAPSHOT_BYTES = 1200
    const val MAX_BLE_MESSAGE_BYTES = 4096

    const val DEFAULT_UDP_PORT = 4210
    const val DEFAULT_MQTT_PORT = 1883
    const val DEFAULT_MQTT_TLS_PORT = 8883
    const val DEFAULT_MQTT_HOST = "mqtt.mrcong.cn"
    const val MQTT_KEEPALIVE_SECONDS = 30

    // BLE：Nordic UART Service
    const val BLE_SERVICE_UUID = "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
    const val BLE_WRITE_CHAR_UUID = "6e400002-b5a3-f393-e0a9-e50e24dcca9e"
    const val BLE_NOTIFY_CHAR_UUID = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"
    const val BLE_REQUESTED_MTU = 517
    const val BLE_MIN_CHUNK = 20
    const val BLE_CHUNK_PACING_MS = 15L

    // 经典蓝牙 SPP
    const val SPP_UUID = "00001101-0000-1000-8000-00805f9b34fb"
}
