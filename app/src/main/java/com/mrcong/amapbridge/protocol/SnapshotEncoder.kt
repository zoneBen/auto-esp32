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
import org.json.JSONArray
import org.json.JSONObject

/**
 * NavSnapshot → protocol v1 紧凑 JSON。
 *
 * 预算：[ProtocolV1.MAX_SNAPSHOT_BYTES] = 1200 字节。超出时按 trimLevel 逐级精简：
 * 1 去 intervalSpeed + nextNext*；2 去 serviceArea/lanes/cruiseLights；3 去 camera + 所有 *Text + endPoi；
 * 4 去经纬度 + 字符串截断到 24 字符。
 */
object SnapshotEncoder {
    private const val MAX_TRIM_LEVEL = 4

    fun encode(
        snapshot: NavSnapshot,
        seq: Long,
        ts: Long,
        includeLocation: Boolean = true,
    ): ByteArray {
        var best: ByteArray? = null
        for (level in 0..MAX_TRIM_LEVEL) {
            val bytes = build(snapshot, seq, ts, includeLocation, level).toString().toByteArray(Charsets.UTF_8)
            best = bytes
            if (bytes.size <= ProtocolV1.MAX_SNAPSHOT_BYTES) return bytes
        }
        return best ?: ByteArray(0)
    }

    fun build(snapshot: NavSnapshot, seq: Long, ts: Long, includeLocation: Boolean, level: Int): JSONObject {
        val root = JSONObject()
        root.put("v", ProtocolV1.VERSION)
        root.put("type", ProtocolV1.TYPE_SNAPSHOT)
        root.put("seq", seq)
        root.put("ts", ts)

        val nav = JSONObject()
        nav.put("state", snapshot.state.wire)
        val g = snapshot.guidance
        if (snapshot.state != NavState.IDLE && g != null) putGuidance(nav, g, level)
        root.put("nav", nav)

        snapshot.car?.let { c ->
            putCar(root, c, includeLocation, level)
        }
        if (level < 3) snapshot.camera?.let { c -> putCamera(root, c) }
        snapshot.trafficLight?.let { tl -> root.put("trafficLight", trafficLightJson(tl)) }
        if (level < 2 && snapshot.cruiseLights.isNotEmpty()) {
            root.put("cruiseLights", JSONArray().apply { snapshot.cruiseLights.forEach { put(trafficLightJson(it)) } })
        }
        if (level < 2) snapshot.lanes?.let { l -> putLanes(root, l, level) }
        if (level < 2) snapshot.serviceArea?.let { sa -> putServiceArea(root, sa, level) }
        if (level < 1) snapshot.intervalSpeed?.let { iv -> putIntervalSpeed(root, iv, level) }

        root.put("dataAgeMs", snapshot.dataAgeMs)
        root.put("stale", snapshot.stale)
        return root
    }

    private fun putGuidance(nav: JSONObject, g: Guidance, level: Int) {
        g.mode?.let { nav.put("mode", it) }
        g.icon?.let { nav.put("icon", it) }
        g.maneuver?.let { nav.put("maneuver", it) }
        g.roundaboutExit?.let { nav.put("roundaboutExit", it) }
        g.roundaboutTotal?.let { nav.put("roundaboutTotal", it) }
        g.segDis?.let { nav.put("segDis", it) }
        if (level < 3) g.segDisText?.let { nav.put("segDisText", trim(it, level)) }
        g.nextRoad?.let { nav.put("nextRoad", trim(it, level)) }
        if (level < 1) {
            g.nextNextRoad?.let { nav.put("nextNextRoad", trim(it, level)) }
            g.nextNextIcon?.let { nav.put("nextNextIcon", it) }
            g.nextSegDis?.let { nav.put("nextSegDis", it) }
        }
        g.routeDis?.let { nav.put("routeDis", it) }
        if (level < 3) g.routeDisText?.let { nav.put("routeDisText", trim(it, level)) }
        g.routeTime?.let { nav.put("routeTime", it) }
        if (level < 3) g.routeTimeText?.let { nav.put("routeTimeText", trim(it, level)) }
        g.routeAllDis?.let { nav.put("routeAllDis", it) }
        if (level < 3) {
            g.etaText?.let { nav.put("etaText", trim(it, level)) }
            g.endPoi?.let { nav.put("endPoi", trim(it, level)) }
        }
        g.remainLights?.let { nav.put("remainLights", it) }
    }

    private fun putCar(root: JSONObject, c: Car, includeLocation: Boolean, level: Int) {
        val o = JSONObject()
        c.speed?.let { o.put("speed", it) }
        c.limit?.let { o.put("limit", it) }
        c.direction?.let { o.put("direction", it) }
        c.road?.let { o.put("road", trim(it, level)) }
        if (includeLocation && level < 4) {
            c.lat?.let { o.put("lat", round5(it)) }
            c.lon?.let { o.put("lon", round5(it)) }
        }
        if (o.length() > 0) root.put("car", o)
    }

    private fun putCamera(root: JSONObject, c: Camera) {
        val o = JSONObject()
        c.dist?.let { o.put("dist", it) }
        c.type?.let { o.put("type", it) }
        c.speed?.let { o.put("speed", it) }
        if (o.length() > 0) root.put("camera", o)
    }

    private fun putLanes(root: JSONObject, l: Lanes, level: Int) {
        val o = JSONObject()
        l.enabled?.let { o.put("enabled", it) }
        val arr = JSONArray()
        l.items.forEach { item -> arr.put(laneItemJson(item, level)) }
        o.put("items", arr)
        root.put("lanes", o)
    }

    private fun laneItemJson(item: LaneItem, level: Int): JSONObject {
        val o = JSONObject()
        item.number?.let { o.put("number", it) }
        item.icon?.let { o.put("icon", it) }
        o.put("selected", item.selected)
        return o
    }

    private fun putServiceArea(root: JSONObject, sa: ServiceArea, level: Int) {
        val o = JSONObject()
        sa.name?.let { o.put("name", trim(it, level)) }
        sa.dist?.let { o.put("dist", it) }
        if (level < 3) sa.distText?.let { o.put("distText", trim(it, level)) }
        sa.type?.let { o.put("type", it) }
        if (o.length() > 0) root.put("serviceArea", o)
    }

    private fun putIntervalSpeed(root: JSONObject, iv: IntervalSpeed, level: Int) {
        val o = JSONObject()
        iv.startDist?.let { o.put("startDist", it) }
        if (level < 3) iv.startDistText?.let { o.put("startDistText", trim(it, level)) }
        iv.avgSpeed?.let { o.put("avgSpeed", it) }
        if (level < 3) iv.endDistText?.let { o.put("endDistText", trim(it, level)) }
        iv.limit?.let { o.put("limit", it) }
        if (o.length() > 0) root.put("intervalSpeed", o)
    }

    private fun trafficLightJson(tl: TrafficLight): JSONObject {
        val o = JSONObject()
        tl.status?.let { o.put("status", it) }
        tl.color?.let { o.put("color", it) }
        tl.countdown?.let { o.put("countdown", it) }
        tl.dir?.let { o.put("dir", it) }
        return o
    }

    private fun trim(s: String, level: Int): String = if (level >= 4 && s.length > 24) s.take(24) else s

    private fun round5(d: Double): Double = Math.round(d * 100000.0) / 100000.0
}
