package com.mrcong.amapbridge.snapshot

import com.mrcong.amapbridge.amap.ExtraMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MappersTest {
    private fun map(vararg pairs: Pair<String, Any?>) = ExtraMap(mapOf(*pairs))

    @Test
    fun guidanceMapperHandlesRealCaptureFieldShapes() {
        // 形态来自 2026-12-26 真机抓包（docs/03 §13）
        val g = GuidanceMapper.map(
            map(
                "TYPE" to 0, "NEW_ICON" to 3, "ICON" to 3, "ROUNG_ABOUT_NUM" to 0, "ROUND_ALL_NUM" to 0,
                "SEG_REMAIN_DIS" to 36, "SEG_REMAIN_DIS_AUTO" to "36米",
                "NEXT_ROAD_NAME" to "无名道路", "NEXT_NEXT_ROAD_NAME" to "无名道路", "NEXT_NEXT_TURN_ICON" to 3,
                "NEXT_SEG_REMAIN_DIS" to 174, "NEXT_SEG_REMAIN_DIS_AUTO" to "",
                "ROUTE_REMAIN_DIS" to 42944, "ROUTE_REMAIN_DIS_AUTO" to "42公里",
                "ROUTE_REMAIN_TIME" to 2949, "ROUTE_REMAIN_TIME_AUTO" to "49分钟",
                "ROUTE_ALL_DIS" to 43006, "ETA_TEXT" to "预计13:33到达",
                "TRAFFIC_LIGHT_NUM" to 0, "routeRemainTrafficLightNum" to 23,
                "endPOIName" to "某研发中心", "LIMITED_SPEED" to -1,
            ),
        )
        assertEquals(0, g.mode)
        assertEquals(3, g.icon)
        assertEquals("turn_right", g.maneuver)
        assertNull("非环岛时 0 视为缺失", g.roundaboutExit)
        assertNull(g.roundaboutTotal)
        assertEquals(36, g.segDis)
        assertEquals("36米", g.segDisText)
        assertEquals("无名道路", g.nextRoad)
        assertEquals("无名道路", g.nextNextRoad)
        assertEquals(3, g.nextNextIcon)
        assertEquals(174, g.nextSegDis)
        assertEquals(42944, g.routeDis)
        assertEquals("42公里", g.routeDisText)
        assertEquals(2949, g.routeTime)
        assertEquals("49分钟", g.routeTimeText)
        assertEquals(43006, g.routeAllDis)
        assertEquals("预计13:33到达", g.etaText)
        assertEquals(23, g.remainLights)
        assertEquals("某研发中心", g.endPoi)
    }

    @Test
    fun guidanceMapperFallsBackToIconAndRouteTimeString() {
        val g = GuidanceMapper.map(
            map(
                "ICON" to 9, "ROUTE_REMAIN_TIME_STRING" to "1小时5分",
                "NEXT_SEG_REMAIN_DIS_AUTO" to "1.2公里",
            ),
        )
        assertEquals(9, g.icon)
        assertEquals("straight", g.maneuver)
        assertEquals("1小时5分", g.routeTimeText)
    }

    @Test
    fun guidanceMapperTreatsManyNullLiteralsAsMissing() {
        val g = GuidanceMapper.map(
            map(
                "NEW_ICON" to 0, "SAPA_NAME" to "null", "SAPA_DIST_AUTO" to "null", "NEXT_SAPA_NAME" to "null",
                "EXIT_NAME_INFO" to "null", "EXIT_DIRECTION_INFO" to "null", "NEXT_SEG_REMAIN_DIS_AUTO" to "",
            ),
        )
        assertEquals("none", g.maneuver)
        assertNull(g.nextRoad)
        assertNull(g.nextSegDis)
        assertNull(GuidanceMapper.mapServiceArea(map("SAPA_NAME" to "null", "SAPA_DIST" to -1, "SAPA_DIST_AUTO" to "null", "SAPA_TYPE" to -1)))
    }

    @Test
    fun carMapperValidatesSpeedLimitDirectionAndLocation() {
        val c = GuidanceMapper.mapCar(
            map(
                "CUR_SPEED" to 0, "LIMITED_SPEED" to -1, "CAR_DIRECTION" to 269, "CUR_ROAD_NAME" to "中山路",
                "CAR_LATITUDE" to 0.0, "CAR_LONGITUDE" to 0.0,
            ),
        )!!
        assertEquals(0, c.speed)
        assertNull(c.limit)
        assertEquals(269, c.direction)
        assertEquals("中山路", c.road)
        assertNull("0,0 视为无坐标", c.lat)
        assertNull(c.lon)

        val withLoc = GuidanceMapper.mapCar(map("CAR_LATITUDE" to 30.2741, "CAR_LONGITUDE" to 120.1551, "CUR_SPEED" to 42))!!
        assertEquals(30.2741, withLoc.lat!!, 1e-9)
        assertEquals(120.1551, withLoc.lon!!, 1e-9)
        assertNull(GuidanceMapper.mapCar(map("CUR_ROAD_NAME" to "null")))
    }

    @Test
    fun cameraMapper() {
        val cam = GuidanceMapper.mapCamera(map("CAMERA_DIST" to 406, "CAMERA_TYPE" to 19, "CAMERA_SPEED" to 0, "CAMERA_INDEX" to 0))!!
        assertEquals(406, cam.dist)
        assertEquals(19, cam.type)
        assertEquals(0, cam.speed)
        assertNull("CAMERA_INDEX=-1 表示无电子眼", GuidanceMapper.mapCamera(map("CAMERA_DIST" to 100, "CAMERA_INDEX" to -1)))
        assertNull(GuidanceMapper.mapCamera(map("CAMERA_DIST" to -1, "CAMERA_TYPE" to 0, "CAMERA_SPEED" to 0)))
    }

    @Test
    fun serviceAreaMapper() {
        val sa = GuidanceMapper.mapServiceArea(map("SAPA_NAME" to "萧山服务区", "SAPA_DIST" to 12000, "SAPA_DIST_AUTO" to "12公里", "SAPA_TYPE" to 0))!!
        assertEquals("萧山服务区", sa.name)
        assertEquals(12000, sa.dist)
        assertEquals("12公里", sa.distText)
        assertEquals(0, sa.type)
    }

    @Test
    fun trafficLightMapperAndColorTable() {
        val tl = TrafficLightMapper.map(map("trafficLightStatus" to 1, "redLightCountDownSeconds" to 19, "dir" to 4, "greenLightLastSecond" to 0, "waitRound" to 0))!!
        assertEquals(1, tl.status)
        assertEquals("green", tl.color)
        assertEquals(19, tl.countdown)
        assertEquals(4, tl.dir)
        assertEquals("green", TrafficLightMapper.colorFor(2))
        assertEquals("yellow", TrafficLightMapper.colorFor(3))
        assertEquals("red", TrafficLightMapper.colorFor(4))
        assertEquals("unknown", TrafficLightMapper.colorFor(9))
        assertNull(TrafficLightMapper.map(map("dir" to 4)))
    }

    @Test
    fun cruiseLightsParseLeniently() {
        val lights = TrafficLightMapper.parseCruiseLights(
            """[{"trafficLightStatus":2,"redLightCountDownSeconds":12,"dir":1},{"status":4,"countDown":30,"direction":4},{"foo":1}]""",
        )
        assertEquals(2, lights.size)
        assertEquals("green", lights[0].color)
        assertEquals(12, lights[0].countdown)
        assertEquals(1, lights[0].dir)
        assertEquals("red", lights[1].color)
        assertEquals(30, lights[1].countdown)
        assertEquals(4, lights[1].dir)
        assertTrue(TrafficLightMapper.parseCruiseLights("not json").isEmpty())
        assertTrue(TrafficLightMapper.parseCruiseLights("").isEmpty())
    }

    @Test
    fun laneMapperParsesDriveWayJson() {
        val lanes = LaneMapper.map(
            """{"drive_way_enabled":true,"drive_way_size":3,"drive_way_info":[
                {"drive_way_number":1,"drive_way_lane_Back_icon":1},
                {"drive_way_number":2,"drive_way_lane_Back_icon":1,"selected":true},
                {"drive_way_number":3,"drive_way_lane_Back_icon":2}]}""",
        )!!
        assertEquals(true, lanes.enabled)
        assertEquals(3, lanes.items.size)
        assertEquals(LaneItem(1, 1, false), lanes.items[0])
        assertEquals(LaneItem(2, 1, true), lanes.items[1])
        assertEquals(LaneItem(3, 2, false), lanes.items[2])
        assertNull(LaneMapper.map("not json"))
        assertNull(LaneMapper.map(null))
        assertEquals(Lanes(enabled = null, items = emptyList()), LaneMapper.map("{}"))
    }

    @Test
    fun intervalSpeedMapper() {
        val iv = IntervalSpeedMapper.map(
            map(
                "START_DISTANCE" to 500, "START_DISTANCE_TEXT" to "500m", "AVERAGE_SPEED" to 88,
                "END_DISTANCE_TEXT" to "2km", "LIMITED_SPEED" to 100,
            ),
        )!!
        assertEquals(500, iv.startDist)
        assertEquals("500m", iv.startDistText)
        assertEquals(88, iv.avgSpeed)
        assertEquals("2km", iv.endDistText)
        assertEquals(100, iv.limit)
        assertNull(IntervalSpeedMapper.map(map("OTHER" to 1)))
    }

    @Test
    fun maneuverIcons() {
        assertEquals("turn_right", ManeuverIcons.maneuver(3))
        assertEquals("roundabout_enter", ManeuverIcons.maneuver(11))
        assertEquals("unknown", ManeuverIcons.maneuver(99))
        assertNull(ManeuverIcons.maneuver(null))
        assertNotNull(ManeuverIcons.glyph(3))
        assertEquals("右转", ManeuverIcons.label(3))
        assertEquals("—", ManeuverIcons.label(null))
    }
}
