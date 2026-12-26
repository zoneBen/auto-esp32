package com.mrcong.amapbridge.snapshot

import com.mrcong.amapbridge.amap.ExtraMap
import org.json.JSONArray
import org.json.JSONObject

// 高德实测把空字符串值写成字面量 "null"（见 docs/03 §13.2），解析时统一当缺失处理。
internal fun ExtraMap.cleanString(key: String): String? =
    string(key)?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

internal fun ExtraMap.validInt(key: String): Int? = int(key)?.takeIf { it >= 0 }

internal fun ExtraMap.validIcon(key: String): Int? = int(key)?.takeIf { it >= 0 }

object GuidanceMapper {
    fun map(t: ExtraMap): Guidance {
        val icon = t.validIcon("NEW_ICON") ?: t.validIcon("ICON")
        val roundaboutExit = t.validInt("ROUNG_ABOUT_NUM")?.takeIf { it > 0 }
        val roundaboutTotal = t.validInt("ROUND_ALL_NUM")?.takeIf { it > 0 }
        val routeTimeText = t.cleanString("ROUTE_REMAIN_TIME_AUTO") ?: t.cleanString("ROUTE_REMAIN_TIME_STRING")
        return Guidance(
            mode = t.validInt("TYPE"),
            icon = icon,
            maneuver = ManeuverIcons.maneuver(icon),
            roundaboutExit = roundaboutExit,
            roundaboutTotal = roundaboutTotal,
            segDis = t.validInt("SEG_REMAIN_DIS"),
            segDisText = t.cleanString("SEG_REMAIN_DIS_AUTO"),
            nextRoad = t.cleanString("NEXT_ROAD_NAME"),
            nextNextRoad = t.cleanString("NEXT_NEXT_ROAD_NAME"),
            nextNextIcon = t.validIcon("NEXT_NEXT_TURN_ICON"),
            nextSegDis = t.validInt("NEXT_SEG_REMAIN_DIS"),
            routeDis = t.validInt("ROUTE_REMAIN_DIS"),
            routeDisText = t.cleanString("ROUTE_REMAIN_DIS_AUTO"),
            routeTime = t.validInt("ROUTE_REMAIN_TIME"),
            routeTimeText = routeTimeText,
            routeAllDis = t.validInt("ROUTE_ALL_DIS"),
            etaText = t.cleanString("ETA_TEXT"),
            remainLights = t.validInt("routeRemainTrafficLightNum") ?: t.validInt("TRAFFIC_LIGHT_NUM"),
            endPoi = t.cleanString("endPOIName"),
        )
    }

    fun mapCar(t: ExtraMap): Car? {
        val speed = t.validInt("CUR_SPEED")
        val limit = t.validInt("LIMITED_SPEED")
        val direction = t.int("CAR_DIRECTION")?.takeIf { it in 0..360 }
        val road = t.cleanString("CUR_ROAD_NAME")
        val lat = t.double("CAR_LATITUDE")?.takeIf { it in -90.0..90.0 && it != 0.0 }
        val lon = t.double("CAR_LONGITUDE")?.takeIf { it in -180.0..180.0 && it != 0.0 }
        val hasLocation = lat != null && lon != null
        if (speed == null && limit == null && direction == null && road == null && !hasLocation) return null
        return Car(
            speed = speed,
            limit = limit,
            direction = direction,
            road = road,
            lat = if (hasLocation) lat else null,
            lon = if (hasLocation) lon else null,
        )
    }

    fun mapCamera(t: ExtraMap): Camera? {
        val index = t.int("CAMERA_INDEX")
        if (index != null && index < 0) return null
        val dist = t.validInt("CAMERA_DIST")
        val type = t.int("CAMERA_TYPE")?.takeIf { it > 0 }
        val speed = t.validInt("CAMERA_SPEED")
        if (dist == null && type == null) return null
        return Camera(dist = dist, type = type, speed = speed)
    }

    fun mapServiceArea(t: ExtraMap): ServiceArea? {
        val name = t.cleanString("SAPA_NAME")
        val dist = t.validInt("SAPA_DIST")
        val distText = t.cleanString("SAPA_DIST_AUTO")
        val type = t.int("SAPA_TYPE")?.takeIf { it >= 0 }
        if (name == null && dist == null && distText == null) return null
        return ServiceArea(name = name, dist = dist, distText = distText, type = type)
    }
}

object TrafficLightMapper {
    fun isTrafficLight(t: ExtraMap): Boolean = t.has("trafficLightStatus")

    fun map(t: ExtraMap): TrafficLight? {
        val status = t.int("trafficLightStatus") ?: return null
        return TrafficLight(
            status = status,
            color = colorFor(status),
            countdown = t.validInt("redLightCountDownSeconds"),
            dir = t.int("dir"),
        )
    }

    /** 实测：1 为绿灯相倒计时、4 为红灯相（docs/03 §13.3）；其余按参考实现暂定。 */
    fun colorFor(status: Int?): String = when (status) {
        1, 2 -> "green"
        3 -> "yellow"
        4 -> "red"
        else -> "unknown"
    }

    /** 巡航多灯组（60073 的 lightsData / 改版高德才会发）；结构未定，按候选字段名宽松解析。 */
    fun parseCruiseLights(json: String?): List<TrafficLight> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val status = optIntAny(o, "trafficLightStatus", "status", "lightStatus")
                val countdown = optIntAny(o, "redLightCountDownSeconds", "countdown", "countDown", "cd")
                val dir = optIntAny(o, "dir", "direction")
                if (status == null && countdown == null) null
                else TrafficLight(status = status, color = colorFor(status), countdown = countdown, dir = dir)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}

object LaneMapper {
    fun map(json: String?): Lanes? {
        if (json.isNullOrBlank()) return null
        return try {
            val root = JSONObject(json)
            val enabled = if (root.has("drive_way_enabled")) root.optBoolean("drive_way_enabled", true) else null
            val arr = root.optJSONArray("drive_way_info")
            val items = ArrayList<LaneItem>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    items.add(
                        LaneItem(
                            number = optIntAny(o, "drive_way_number", "number"),
                            icon = optIntAny(o, "drive_way_lane_Back_icon", "icon", "lane_icon"),
                            selected = optBoolAny(o, "selected", "is_selected", "drive_way_selected"),
                        )
                    )
                }
            }
            Lanes(enabled = enabled, items = items)
        } catch (_: Exception) {
            null
        }
    }
}

object IntervalSpeedMapper {
    fun map(t: ExtraMap): IntervalSpeed? {
        val startDist = t.validInt("START_DISTANCE")
        val startDistText = t.cleanString("START_DISTANCE_TEXT")
        val avgSpeed = t.validInt("AVERAGE_SPEED")
        val endDistText = t.cleanString("END_DISTANCE_TEXT")
        val limit = t.validInt("LIMITED_SPEED")
        if (startDist == null && startDistText == null && avgSpeed == null && endDistText == null) return null
        return IntervalSpeed(
            startDist = startDist,
            startDistText = startDistText,
            avgSpeed = avgSpeed,
            endDistText = endDistText,
            limit = limit,
        )
    }
}

internal fun optIntAny(o: JSONObject, vararg keys: String): Int? {
    for (k in keys) {
        if (!o.has(k) || o.isNull(k)) continue
        when (val v = o.opt(k)) {
            is Number -> return v.toInt()
            is String -> v.trim().toIntOrNull()?.let { return it }
        }
    }
    return null
}

internal fun optBoolAny(o: JSONObject, vararg keys: String): Boolean {
    for (k in keys) {
        if (!o.has(k) || o.isNull(k)) continue
        when (val v = o.opt(k)) {
            is Boolean -> return v
            is Number -> return v.toInt() != 0
            is String -> if (v.equals("true", true) || v == "1") return true
        }
    }
    return false
}
