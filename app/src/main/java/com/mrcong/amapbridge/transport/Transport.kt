package com.mrcong.amapbridge.transport

import kotlinx.coroutines.flow.StateFlow

enum class TransportKind(val label: String) {
    UDP("UDP"),
    BLE("BLE"),
    SPP("经典蓝牙 SPP"),
    MQTT("MQTT"),
}

sealed interface TransportState {
    data object Disconnected : TransportState
    data class Connecting(val detail: String = "") : TransportState
    data class Connected(val detail: String = "") : TransportState
    data class Failed(val message: String) : TransportState
}

/**
 * 传输层统一抽象：只负责把一条逻辑消息的字节送到对端，不关心 JSON 内容。
 *
 * 约定：
 * - [open] 建立连接，就绪后返回（state = Connected）；失败或超时抛异常。
 * - [awaitClosed] 挂起直到连接断开；异常断开时抛异常，正常关闭时返回。
 * - [close] 立即释放资源，使 [awaitClosed] 返回。
 * - [send] 只在已连接时调用；失败抛异常并促使 [awaitClosed] 结束，由 TransportManager 负责重连退避。
 */
interface Transport {
    val kind: TransportKind
    val state: StateFlow<TransportState>

    suspend fun open()

    suspend fun awaitClosed()

    fun close()

    suspend fun send(payload: ByteArray, msgType: Byte)
}
