package com.mrcong.amapbridge.service

import com.mrcong.amapbridge.snapshot.NavSnapshot
import com.mrcong.amapbridge.transport.TransportKind
import com.mrcong.amapbridge.transport.TransportState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class Counters(
    val broadcasts: Long = 0,
    val snapshotsSent: Long = 0,
    val sendFailures: Long = 0,
    val testFramesSent: Long = 0,
)

data class SourceStatus(
    val lastBroadcastAt: Long = 0,
    val lastKeyType: Int = 0,
    val total: Long = 0,
)

/** 进程内共享状态：Service 写入，UI 只读。 */
object BridgeState {
    val running = MutableStateFlow(false)
    val counters = MutableStateFlow(Counters())
    val source = MutableStateFlow(SourceStatus())
    val transportKind = MutableStateFlow(TransportKind.UDP)
    val transportState = MutableStateFlow<TransportState>(TransportState.Disconnected)
    val transportDetail = MutableStateFlow("")
    val lastPayload = MutableStateFlow("")
    val lastPayloadAt = MutableStateFlow(0L)
    val lastSentAt = MutableStateFlow(0L)
    val lastError = MutableStateFlow<String?>(null)
    val latestSnapshot = MutableStateFlow(NavSnapshot())

    fun recordBroadcast(keyType: Int, ts: Long) {
        source.update {
            it.copy(
                lastBroadcastAt = maxOf(it.lastBroadcastAt, ts),
                lastKeyType = keyType,
                total = it.total + 1,
            )
        }
        counters.update { it.copy(broadcasts = it.broadcasts + 1) }
    }

    fun recordSnapshotSent(payload: String, ts: Long) {
        counters.update { it.copy(snapshotsSent = it.snapshotsSent + 1) }
        lastPayload.value = payload
        lastPayloadAt.value = ts
        lastSentAt.value = ts
        lastError.value = null
    }

    fun recordTestSent(payload: String, ts: Long) {
        counters.update { it.copy(testFramesSent = it.testFramesSent + 1) }
        lastPayload.value = payload
        lastPayloadAt.value = ts
    }

    fun recordSendFailure(message: String) {
        counters.update { it.copy(sendFailures = it.sendFailures + 1) }
        lastError.value = message
    }

    fun resetForNewRun() {
        counters.value = Counters()
        lastError.value = null
        lastPayload.value = ""
        lastPayloadAt.value = 0
        lastSentAt.value = 0
    }
}
