package com.mrcong.amapbridge.service

import com.mrcong.amapbridge.snapshot.NavSnapshot
import com.mrcong.amapbridge.snapshot.NavState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 快照推送节拍（docs/02 §3.2）：
 * - 变化聚合 [coalesceMs] 后推一条（期间多次变化合并）
 * - 心跳：距上次发送 ≥ [heartbeatMs] 重发当前快照
 * - 进入 idle（结束导航）时连发 3 条（0 / 300 / 600 ms）
 *
 * 内部 50 ms 轮询，所有状态由 [mutex] 保护；emit 在锁外串行执行（由调用方保证 scope 单线程或自身串行）。
 */
class SnapshotScheduler(
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val emit: suspend (NavSnapshot, EndBurst) -> Unit,
) {
    enum class EndBurst { NO, END_FIRST, END_EXTRA }

    @Volatile var heartbeatMs: Long = 1_000L
    @Volatile var coalesceMs: Long = 150L

    private val mutex = Mutex()
    private var latest = NavSnapshot()
    private var lastState: NavState = NavState.IDLE
    private var dirty = false
    private var dirtyAt = 0L
    private var lastEmitAt = 0L
    private var endBurstRemaining = 0
    private var endBurstAt = 0L
    private var job: Job? = null
    private var emitInProgress = false

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                tick()
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    suspend fun onSnapshot(s: NavSnapshot) {
        val now = clock()
        mutex.withLock {
            val prev = lastState
            latest = s
            lastState = s.state
            dirty = true
            dirtyAt = now
            if (prev != NavState.IDLE && s.state == NavState.IDLE) {
                endBurstRemaining = 3
                endBurstAt = now
            }
        }
    }

    suspend fun tick() {
        val now = clock()
        var out: Pair<NavSnapshot, EndBurst>? = null
        mutex.withLock {
            if (emitInProgress) return
            val heartbeat = heartbeatMs.coerceAtLeast(100)
            val coalesce = coalesceMs.coerceAtLeast(0)
            when {
                endBurstRemaining > 0 && now >= endBurstAt -> {
                    val kind = if (endBurstRemaining == 3) EndBurst.END_FIRST else EndBurst.END_EXTRA
                    endBurstRemaining--
                    endBurstAt = now + END_BURST_INTERVAL_MS
                    dirty = false
                    lastEmitAt = now
                    out = latest to kind
                }
                dirty && now - dirtyAt >= coalesce -> {
                    dirty = false
                    lastEmitAt = now
                    out = latest to EndBurst.NO
                }
                now - lastEmitAt >= heartbeat -> {
                    lastEmitAt = now
                    out = latest to EndBurst.NO
                }
            }
            if (out != null) emitInProgress = true
        }
        val toEmit = out ?: return
        try {
            emit(toEmit.first, toEmit.second)
        } finally {
            mutex.withLock { emitInProgress = false }
        }
    }

    companion object {
        const val TICK_MS = 50L
        const val END_BURST_INTERVAL_MS = 300L
    }
}
