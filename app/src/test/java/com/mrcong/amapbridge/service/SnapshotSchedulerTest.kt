package com.mrcong.amapbridge.service

import com.mrcong.amapbridge.snapshot.NavSnapshot
import com.mrcong.amapbridge.snapshot.NavState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SnapshotSchedulerTest {
    private fun nav(id: Int) = NavSnapshot(state = NavState.NAVIGATING, capturedAt = id.toLong())
    private fun idle() = NavSnapshot(state = NavState.IDLE)

    @Test
    fun coalescesChangesAndSendsHeartbeat() = runTest {
        val emitted = mutableListOf<Pair<NavSnapshot, SnapshotScheduler.EndBurst>>()
        val scheduler = SnapshotScheduler(
            scope = this,
            clock = { 10_000L + testScheduler.currentTime },
            emit = { s, b -> emitted += s to b },
        )
        scheduler.heartbeatMs = 1_000
        scheduler.coalesceMs = 150
        scheduler.start()
        // 初始心跳（clock 起点 10s，距 lastEmitAt=0 已超过心跳间隔）；首个 tick 在 50 ms
        advanceTimeBy(60)
        runCurrent()
        assertEquals(1, emitted.size)
        assertEquals(NavState.IDLE, emitted[0].first.state)

        // 150 ms 内的多次变化合并为一条
        scheduler.onSnapshot(nav(1))
        scheduler.onSnapshot(nav(2))
        scheduler.onSnapshot(nav(3))
        advanceTimeBy(100)
        runCurrent()
        assertEquals("聚合窗口未到，不应发送", 1, emitted.size)
        advanceTimeBy(100)
        runCurrent()
        assertEquals(2, emitted.size)
        assertEquals(3L, emitted[1].first.capturedAt)

        // 无新变化时，1 s 心跳重发当前快照
        advanceTimeBy(900)
        runCurrent()
        assertEquals(2, emitted.size)
        advanceTimeBy(150)
        runCurrent()
        assertTrue("心跳应触发", emitted.size >= 3)
        assertEquals(NavState.NAVIGATING, emitted.last().first.state)
        assertEquals(SnapshotScheduler.EndBurst.NO, emitted.last().second)
        scheduler.stop()
    }

    @Test
    fun enteringIdleEmitsThreeSnapshotBurst() = runTest {
        val emitted = mutableListOf<Pair<NavSnapshot, SnapshotScheduler.EndBurst>>()
        val scheduler = SnapshotScheduler(
            scope = this,
            clock = { 10_000L + testScheduler.currentTime },
            emit = { s, b -> emitted += s to b },
        )
        scheduler.start()
        scheduler.onSnapshot(nav(1))
        advanceTimeBy(260)
        runCurrent()
        emitted.clear()

        scheduler.onSnapshot(idle())
        advanceTimeBy(60)
        runCurrent()
        assertEquals(1, emitted.size)
        assertEquals(SnapshotScheduler.EndBurst.END_FIRST, emitted[0].second)
        assertEquals(NavState.IDLE, emitted[0].first.state)

        advanceTimeBy(300)
        runCurrent()
        assertEquals(2, emitted.size)
        assertEquals(SnapshotScheduler.EndBurst.END_EXTRA, emitted[1].second)

        advanceTimeBy(300)
        runCurrent()
        assertEquals(3, emitted.size)
        assertEquals(SnapshotScheduler.EndBurst.END_EXTRA, emitted[2].second)

        // 连发结束后回到正常心跳（不再有 END_*）
        advanceTimeBy(1_100)
        runCurrent()
        assertTrue(emitted.size >= 4)
        assertEquals(SnapshotScheduler.EndBurst.NO, emitted.last().second)
        scheduler.stop()
    }

    @Test
    fun stopStopsEmitting() = runTest {
        val emitted = mutableListOf<NavSnapshot>()
        val scheduler = SnapshotScheduler(
            scope = this,
            clock = { 10_000L + testScheduler.currentTime },
            emit = { s, _ -> emitted += s },
        )
        scheduler.start()
        runCurrent()
        val before = emitted.size
        scheduler.stop()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(before, emitted.size)
    }
}
