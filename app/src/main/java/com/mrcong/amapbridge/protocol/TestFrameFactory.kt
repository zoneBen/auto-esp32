package com.mrcong.amapbridge.protocol

import org.json.JSONArray
import org.json.JSONObject

/** 首页“发送测试帧”的固定内容（与 docs/04 §4 一致）。 */
object TestFrameFactory {
    fun build(seq: Long, ts: Long): ByteArray = buildJson(seq, ts).toString().toByteArray(Charsets.UTF_8)

    fun buildJson(seq: Long, ts: Long): JSONObject = JSONObject().apply {
        put("v", ProtocolV1.VERSION)
        put("type", ProtocolV1.TYPE_TEST)
        put("seq", seq)
        put("ts", ts)
        put("nav", JSONObject().apply {
            put("state", "navigating")
            put("mode", 0)
            put("icon", 3)
            put("maneuver", "turn_right")
            put("segDis", 123)
            put("segDisText", "123m")
            put("nextRoad", "测试路")
            put("routeDis", 1500)
            put("routeDisText", "1.5公里")
            put("routeTime", 120)
            put("routeTimeText", "2分钟")
        })
        put("car", JSONObject().apply {
            put("speed", 30)
            put("limit", 50)
            put("direction", 90)
            put("road", "调试大道")
        })
        put("trafficLight", JSONObject().apply {
            put("status", 2)
            put("color", "green")
            put("countdown", 8)
            put("dir", 4)
        })
        put("lanes", JSONObject().apply {
            put("enabled", true)
            put("items", JSONArray().apply {
                put(JSONObject().apply { put("number", 1); put("icon", 1); put("selected", false) })
                put(JSONObject().apply { put("number", 2); put("icon", 1); put("selected", true) })
            })
        })
        put("dataAgeMs", 0)
        put("stale", false)
    }
}
