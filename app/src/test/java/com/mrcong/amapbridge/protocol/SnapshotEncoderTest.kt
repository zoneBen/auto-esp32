package com.mrcong.amapbridge.protocol

import com.mrcong.amapbridge.snapshot.Camera
import com.mrcong.amapbridge.snapshot.Car
import com.mrcong.amapbridge.snapshot.Guidance
import com.mrcong.amapbridge.snapshot.IntervalSpeed
import com.mrcong.amapbridge.snapshot.LaneItem
import com.mrcong.amapbridge.snapshot.Lanes
import com.mrcong.amapbridge.snapshot.NavSnapshot
import com.mrcong.amapbridge.snapshot.NavState
import com.mrcong.amapbridge.snapshot.ServiceArea
import com.mrcong.amapbridge.snapshot.TrafficLight
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotEncoderTest {
    private fun fullSnapshot() = NavSnapshot(
        state = NavState.NAVIGATING,
        guidance = Guidance(
            mode = 0, icon = 4, maneuver = "slight_left", roundaboutExit = 2, roundaboutTotal = 4,
            segDis = 320, segDisText = "320米", nextRoad = "人民路", nextNextRoad = "解放路",
            nextNextIcon = 2, nextSegDis = 1500, routeDis = 12345, routeDisText = "12.3公里",
            routeTime = 1850, routeTimeText = "31分钟", routeAllDis = 15000,
            etaText = "预计14:32到达", remainLights = 7, endPoi = "杭州东站",
        ),
        car = Car(speed = 42, limit = 60, direction = 135, road = "中山路", lat = 30.2741, lon = 120.1551),
        camera = Camera(dist = 300, type = 1, speed = 60),
        trafficLight = TrafficLight(status = 2, color = "green", countdown = 12, dir = 4),
        lanes = Lanes(enabled = true, items = listOf(LaneItem(1, 1, true), LaneItem(2, 1, false))),
        serviceArea = ServiceArea("萧山服务区", 12000, "12公里", 0),
        intervalSpeed = IntervalSpeed(500, "500米", 88, "2公里", 100),
        dataAgeMs = 120,
        stale = false,
        capturedAt = 1_000,
    )

    @Test
    fun fullSchemaAtTrimLevelZero() {
        val json = SnapshotEncoder.build(fullSnapshot(), seq = 12345, ts = 1766721600123, includeLocation = true, level = 0)
        assertEquals(1, json.getInt("v"))
        assertEquals("snapshot", json.getString("type"))
        assertEquals(12345L, json.getLong("seq"))
        assertEquals(1766721600123L, json.getLong("ts"))
        assertEquals(120L, json.getLong("dataAgeMs"))
        assertFalse(json.getBoolean("stale"))

        val nav = json.getJSONObject("nav")
        assertEquals("navigating", nav.getString("state"))
        assertEquals(0, nav.getInt("mode"))
        assertEquals(4, nav.getInt("icon"))
        assertEquals("slight_left", nav.getString("maneuver"))
        assertEquals(2, nav.getInt("roundaboutExit"))
        assertEquals(4, nav.getInt("roundaboutTotal"))
        assertEquals(320, nav.getInt("segDis"))
        assertEquals("320米", nav.getString("segDisText"))
        assertEquals("人民路", nav.getString("nextRoad"))
        assertEquals("解放路", nav.getString("nextNextRoad"))
        assertEquals(2, nav.getInt("nextNextIcon"))
        assertEquals(1500, nav.getInt("nextSegDis"))
        assertEquals(12345, nav.getInt("routeDis"))
        assertEquals("12.3公里", nav.getString("routeDisText"))
        assertEquals(1850, nav.getInt("routeTime"))
        assertEquals("31分钟", nav.getString("routeTimeText"))
        assertEquals(15000, nav.getInt("routeAllDis"))
        assertEquals("预计14:32到达", nav.getString("etaText"))
        assertEquals(7, nav.getInt("remainLights"))
        assertEquals("杭州东站", nav.getString("endPoi"))

        val car = json.getJSONObject("car")
        assertEquals(42, car.getInt("speed"))
        assertEquals(60, car.getInt("limit"))
        assertEquals(135, car.getInt("direction"))
        assertEquals("中山路", car.getString("road"))
        assertEquals(30.2741, car.getDouble("lat"), 1e-9)
        assertEquals(120.1551, car.getDouble("lon"), 1e-9)

        assertEquals(300, json.getJSONObject("camera").getInt("dist"))
        val tl = json.getJSONObject("trafficLight")
        assertEquals(2, tl.getInt("status"))
        assertEquals("green", tl.getString("color"))
        assertEquals(12, tl.getInt("countdown"))
        assertEquals(4, tl.getInt("dir"))

        val lanes = json.getJSONObject("lanes")
        assertTrue(lanes.getBoolean("enabled"))
        assertEquals(2, lanes.getJSONArray("items").length())
        val lane0 = lanes.getJSONArray("items").getJSONObject(0)
        assertEquals(1, lane0.getInt("number"))
        assertEquals(1, lane0.getInt("icon"))
        assertTrue(lane0.getBoolean("selected"))

        val sa = json.getJSONObject("serviceArea")
        assertEquals("萧山服务区", sa.getString("name"))
        assertEquals(12000, sa.getInt("dist"))
        assertEquals("12公里", sa.getString("distText"))
        assertEquals(0, sa.getInt("type"))

        val iv = json.getJSONObject("intervalSpeed")
        assertEquals(500, iv.getInt("startDist"))
        assertEquals(88, iv.getInt("avgSpeed"))
        assertEquals(100, iv.getInt("limit"))
    }

    @Test
    fun encodeFullSnapshotFitsBudgetAndIsValidJson() {
        val bytes = SnapshotEncoder.encode(fullSnapshot(), seq = 7, ts = 1766721600123L, includeLocation = true)
        assertTrue("bytes=${bytes.size}", bytes.size <= ProtocolV1.MAX_SNAPSHOT_BYTES)
        val json = JSONObject(String(bytes, Charsets.UTF_8))
        assertEquals("snapshot", json.getString("type"))
        assertEquals(7L, json.getLong("seq"))
        assertEquals("navigating", json.getJSONObject("nav").getString("state"))
        assertEquals(42, json.getJSONObject("car").getInt("speed"))
    }

    @Test
    fun encodeHugeSnapshotStaysWithinBudget() {
        val huge = fullSnapshot().copy(
            guidance = fullSnapshot().guidance!!.copy(
                nextRoad = "很长的道路名称".repeat(20),
                nextNextRoad = "另一条很长的道路名称".repeat(20),
                routeDisText = "12345.6公里".repeat(10),
                routeTimeText = "12小时34分钟".repeat(10),
                etaText = "预计14:32到达".repeat(10),
                endPoi = "超长终点名称".repeat(30),
            ),
            car = Car(speed = 42, limit = 60, direction = 135, road = "很长的当前道路名称".repeat(20), lat = 30.2741, lon = 120.1551),
        )
        val bytes = SnapshotEncoder.encode(huge, seq = 99, ts = 123L, includeLocation = true)
        assertTrue("bytes=${bytes.size}", bytes.size <= ProtocolV1.MAX_SNAPSHOT_BYTES)
        val json = JSONObject(String(bytes, Charsets.UTF_8))
        assertEquals("navigating", json.getJSONObject("nav").getString("state"))
        assertEquals(42, json.getJSONObject("car").getInt("speed"))
        assertEquals(99L, json.getLong("seq"))
        assertTrue(json.has("dataAgeMs"))
        assertTrue(json.has("stale"))
    }

    @Test
    fun trimLevelsDropOptionalGroups() {
        val l1 = SnapshotEncoder.build(fullSnapshot(), 1, 1, true, 1)
        assertFalse(l1.has("intervalSpeed"))
        assertFalse(l1.getJSONObject("nav").has("nextNextRoad"))
        assertTrue(l1.has("lanes"))

        val l2 = SnapshotEncoder.build(fullSnapshot(), 1, 1, true, 2)
        assertFalse(l2.has("lanes"))
        assertFalse(l2.has("serviceArea"))
        assertTrue(l2.has("camera"))

        val l3 = SnapshotEncoder.build(fullSnapshot(), 1, 1, true, 3)
        assertFalse(l3.has("camera"))
        assertFalse(l3.getJSONObject("nav").has("etaText"))
        assertTrue("道路名保留（仅截断到 24 字符）", l3.getJSONObject("car").has("road"))

        val l4 = SnapshotEncoder.build(fullSnapshot(), 1, 1, true, 4)
        assertFalse(l4.getJSONObject("car").has("lat"))
        assertFalse(l4.getJSONObject("car").has("lon"))
    }

    @Test
    fun locationCanBeExcluded() {
        val json = SnapshotEncoder.build(fullSnapshot(), 1, 1, includeLocation = false, level = 0)
        val car = json.getJSONObject("car")
        assertFalse(car.has("lat"))
        assertFalse(car.has("lon"))
        assertEquals(42, car.getInt("speed"))
    }

    @Test
    fun idleSnapshotIsSmallAndMinimal() {
        val idle = NavSnapshot(state = NavState.IDLE, dataAgeMs = 4500, stale = false)
        val bytes = SnapshotEncoder.encode(idle, seq = 12380, ts = 1766721900000L)
        val json = JSONObject(String(bytes, Charsets.UTF_8))
        assertEquals("idle", json.getJSONObject("nav").getString("state"))
        assertEquals(1, json.getJSONObject("nav").length())
        assertFalse(json.has("car"))
        assertFalse(json.has("guidance"))
        assertFalse(json.has("lanes"))
        assertEquals(4500L, json.getLong("dataAgeMs"))
        assertFalse(json.getBoolean("stale"))
        assertTrue(bytes.size < 200)
    }

    @Test
    fun nullFieldsAreOmitted() {
        val snap = NavSnapshot(
            state = NavState.CRUISING,
            guidance = Guidance(icon = 0, maneuver = "none"),
        )
        val json = SnapshotEncoder.build(snap, 1, 1, true, 0)
        val nav = json.getJSONObject("nav")
        assertEquals("cruising", nav.getString("state"))
        assertEquals(0, nav.getInt("icon"))
        assertFalse(nav.has("nextRoad"))
        assertFalse(nav.has("segDis"))
        assertFalse(json.has("car"))
        assertFalse(json.has("trafficLight"))
    }

    @Test
    fun testFrameSchema() {
        val bytes = TestFrameFactory.build(seq = 1, ts = 1766721600000L)
        assertTrue(bytes.size <= ProtocolV1.MAX_SNAPSHOT_BYTES)
        val json = JSONObject(String(bytes, Charsets.UTF_8))
        assertEquals(1, json.getInt("v"))
        assertEquals("test", json.getString("type"))
        assertEquals(1L, json.getLong("seq"))
        assertEquals("navigating", json.getJSONObject("nav").getString("state"))
        assertEquals(3, json.getJSONObject("nav").getInt("icon"))
        assertEquals("测试路", json.getJSONObject("nav").getString("nextRoad"))
        assertEquals(8, json.getJSONObject("trafficLight").getInt("countdown"))
        assertEquals(2, json.getJSONObject("lanes").getJSONArray("items").length())
    }
}
