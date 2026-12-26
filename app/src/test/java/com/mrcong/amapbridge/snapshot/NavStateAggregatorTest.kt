package com.mrcong.amapbridge.snapshot

import com.mrcong.amapbridge.amap.AmapActions
import com.mrcong.amapbridge.amap.AmapEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavStateAggregatorTest {
    private var now = 1_000L
    private val agg = NavStateAggregator { now }

    private fun event(keyType: Int, ts: Long, vararg pairs: Pair<String, Any?>): AmapEvent =
        AmapEvent(
            ts = ts,
            action = AmapActions.ACTION_SEND,
            keyType = keyType,
            extras = mapOf<String, Any?>("KEY_TYPE" to keyType) + pairs.toMap(),
        )

    private fun guidance(ts: Long, icon: Int, vararg extra: Pair<String, Any?>): AmapEvent =
        event(
            AmapActions.KEY_TYPE_GUIDANCE, ts,
            "NEW_ICON" to icon, "ICON" to icon, "TYPE" to 0,
            "NEXT_ROAD_NAME" to "人民路", "SEG_REMAIN_DIS" to 36, "SEG_REMAIN_DIS_AUTO" to "36米",
            "CUR_SPEED" to 40, "LIMITED_SPEED" to 60, "CAR_DIRECTION" to 135, "CUR_ROAD_NAME" to "中山路",
            *extra,
        )

    @Test
    fun navigatingThenCruisingThenNavigatingAgain() {
        now = 1_000
        var s = agg.onEvent(guidance(1_000, 3))
        assertEquals(NavState.NAVIGATING, s.state)
        assertEquals("turn_right", s.guidance!!.maneuver)
        assertEquals(0L, s.dataAgeMs)
        assertFalse(s.stale)
        assertEquals(40, s.car!!.speed)

        // icon=0 但距上次导航不足 6 s：仍为导航
        now = 5_000
        s = agg.onEvent(guidance(5_000, 0))
        assertEquals(NavState.NAVIGATING, s.state)

        // 连续 6 s icon=0 → 巡航
        now = 11_000
        s = agg.onEvent(guidance(11_000, 0))
        assertEquals(NavState.CRUISING, s.state)

        // 再次出现转向图标 → 导航
        now = 12_000
        s = agg.onEvent(guidance(12_000, 4, "NEW_ICON" to 4))
        assertEquals(NavState.NAVIGATING, s.state)
        assertEquals("slight_left", s.guidance!!.maneuver)
    }

    @Test
    fun cruiseStatusEndsOnlyWhenCruising() {
        now = 1_000
        agg.onEvent(guidance(1_000, 0))
        assertEquals(NavState.CRUISING, agg.snapshot(1_000).state)

        now = 2_000
        var s = agg.onEvent(event(AmapActions.KEY_TYPE_STATUS, 2_000, "EXTRA_STATE" to 25))
        assertEquals(NavState.IDLE, s.state)
        assertNull(s.guidance)

        // 导航中收到 EXTRA_STATE=25 不结束
        now = 3_000
        agg.onEvent(guidance(3_000, 6))
        now = 4_000
        s = agg.onEvent(event(AmapActions.KEY_TYPE_STATUS, 4_000, "EXTRA_STATE" to 25))
        assertEquals(NavState.NAVIGATING, s.state)
    }

    @Test
    fun extraStateNineEndsNavigation() {
        now = 1_000
        agg.onEvent(guidance(1_000, 2))
        now = 2_000
        val s = agg.onEvent(event(AmapActions.KEY_TYPE_STATUS, 2_000, "EXTRA_STATE" to 9))
        assertEquals(NavState.IDLE, s.state)
        assertNull(s.guidance)
        // 10019 的其他实测值（40）不改变状态、不崩溃
        val s2 = agg.onEvent(event(AmapActions.KEY_TYPE_STATUS, 2_100, "EXTRA_STATE" to 40, "EXTRA_STATUS_DETAILS" to -1))
        assertEquals(NavState.IDLE, s2.state)
    }

    @Test
    fun tenSecondsWithoutGuidanceBecomesStaleIdle() {
        now = 1_000
        agg.onEvent(guidance(1_000, 2))
        var s = agg.snapshot(10_000)
        assertEquals(NavState.NAVIGATING, s.state)
        assertFalse(s.stale)
        assertEquals(9_000L, s.dataAgeMs)

        s = agg.snapshot(11_001)
        assertEquals(NavState.IDLE, s.state)
        assertNull(s.guidance)
        assertTrue(s.stale)
        assertEquals(10_001L, s.dataAgeMs)

        // 新快照到达后恢复
        now = 12_000
        s = agg.onEvent(guidance(12_000, 3))
        assertEquals(NavState.NAVIGATING, s.state)
        assertFalse(s.stale)
    }

    @Test
    fun emptyAggregatorIsStaleIdle() {
        val s = agg.snapshot(5_000)
        assertEquals(NavState.IDLE, s.state)
        assertTrue(s.stale)
        assertEquals(NavSnapshot.DATA_AGE_UNKNOWN, s.dataAgeMs)
        assertNull(s.guidance)
        assertNull(s.car)
    }

    @Test
    fun trafficLightExpiresAfterEightSeconds() {
        now = 1_000
        agg.onEvent(guidance(1_000, 2))
        agg.onEvent(event(AmapActions.KEY_TYPE_TRAFFIC_LIGHT, 1_500, "trafficLightStatus" to 4, "redLightCountDownSeconds" to 26, "dir" to 4))
        var s = agg.snapshot(2_000)
        assertEquals("red", s.trafficLight!!.color)
        assertEquals(26, s.trafficLight!!.countdown)

        s = agg.snapshot(9_400)
        assertNotNull(s.trafficLight)
        s = agg.snapshot(9_600)
        assertNull(s.trafficLight)
    }

    @Test
    fun lanesAndServiceAreaAndIntervalSpeed() {
        now = 1_000
        agg.onEvent(guidance(1_000, 2))
        agg.onEvent(
            event(
                AmapActions.KEY_TYPE_LANE, 1_200,
                "EXTRA_DRIVE_WAY" to """{"drive_way_enabled":true,"drive_way_info":[{"drive_way_number":1,"drive_way_lane_Back_icon":1}]}""",
            ),
        )
        agg.onEvent(event(AmapActions.KEY_TYPE_INTERVAL_SPEED, 1_300, "START_DISTANCE" to 500, "START_DISTANCE_TEXT" to "500m", "AVERAGE_SPEED" to 88, "LIMITED_SPEED" to 100))
        var s = agg.snapshot(2_000)
        assertEquals(1, s.lanes!!.items.size)
        assertEquals(88, s.intervalSpeed!!.avgSpeed)

        // lanes TTL 10 s
        s = agg.snapshot(11_300)
        assertNull(s.lanes)
        // intervalSpeed TTL 30 s（此时 guidance 已过期 → idle，但 intervalSpeed 仍在窗口内）
        assertEquals(88, s.intervalSpeed!!.avgSpeed)
        s = agg.snapshot(31_400)
        assertNull(s.intervalSpeed)
    }

    @Test
    fun cruiseBroadcastUpdatesCarAndState() {
        now = 1_000
        val s = agg.onEvent(event(AmapActions.KEY_TYPE_CRUISE, 1_000, "ROAD_NAME" to "中山路", "CUR_SPEED" to 42, "LIMITED_SPEED" to 60))
        assertEquals(NavState.CRUISING, s.state)
        assertEquals(42, s.car!!.speed)
        assertEquals(60, s.car!!.limit)
        assertEquals("中山路", s.car!!.road)
    }

    @Test
    fun sourceForegroundTracking() {
        agg.onEvent(event(AmapActions.KEY_TYPE_STATUS, 1_000, "EXTRA_STATE" to 3))
        assertEquals(true, agg.sourceForeground())
        agg.onEvent(event(AmapActions.KEY_TYPE_STATUS, 1_100, "EXTRA_STATE" to 4))
        assertEquals(false, agg.sourceForeground())
    }
}
