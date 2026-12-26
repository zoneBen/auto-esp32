package com.mrcong.amapbridge.settings

import com.mrcong.amapbridge.transport.TransportKind

data class AppSettings(
    val transportKind: TransportKind = TransportKind.UDP,
    // UDP
    val udpHost: String = "",
    val udpPort: Int = 4210,
    val udpBroadcast: Boolean = false,
    // BLE
    val bleDeviceAddress: String = "",
    val bleDeviceName: String = "",
    // SPP
    val sppDeviceAddress: String = "",
    val sppDeviceName: String = "",
    // MQTT
    val mqttHost: String = "mqtt.mrcong.cn",
    val mqttPort: Int = 1883,
    val mqttTls: Boolean = false,
    val mqttUser: String = "",
    val mqttPassword: String = "",
    val mqttTopicPrefix: String = "",
    val mqttDeviceId: String = "",
    val mqttQos: Int = 0,
    val mqttRetain: Boolean = true,
    // 节拍与隐私
    val heartbeatMs: Int = 1000,
    val coalesceMs: Int = 150,
    val includeLocation: Boolean = true,
    // 日志与服务
    val fileLogging: Boolean = true,
    val autoStartOnBoot: Boolean = false,
    val requestOnStart: Boolean = true,
    val rawPassthrough: Boolean = false,
    // 开发者选项：本机回环自测（无 ESP32 硬件时验证链路）
    val udpLoopback: Boolean = false,
    val bleLoopback: Boolean = false,
    val sppLoopback: Boolean = false,
)
