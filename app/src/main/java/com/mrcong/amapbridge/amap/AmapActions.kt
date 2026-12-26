package com.mrcong.amapbridge.amap

object AmapActions {
    const val ACTION_SEND = "AUTONAVI_STANDARD_BROADCAST_SEND"
    const val ACTION_RECV = "AUTONAVI_STANDARD_BROADCAST_RECV"

    const val KEY = "KEY_TYPE"
    const val KEY_TYPE_GUIDANCE = 10001
    const val KEY_TYPE_STATUS = 10019
    const val KEY_TYPE_LANE = 13012
    const val KEY_TYPE_TRAFFIC_LIGHT = 60073
    const val KEY_TYPE_INTERVAL_SPEED = 12110
    const val KEY_TYPE_TMC = 13011
    const val KEY_TYPE_CRUISE = 60021
    const val KEY_TYPE_REQ_LAST_GUIDANCE = 10062
    const val KEY_TYPE_REQ_DAY_NIGHT = 13030

    const val AMAP_AUTO_PACKAGE = "com.autonavi.amapauto"
    const val AMAP_PACKAGE = "com.autonavi.minimap"

    /** 除标准广播外，M1 顺带观察高德车机版的小部件/内部广播（只记日志，不进快照）。 */
    val DISCOVERY_ACTIONS: List<String> = listOf(
        "AUTO_GUIDE_INFO_FOR_INTERNAL_WIDGET",
        "AUTO_STATUS_FOR_INTERNAL_WIDGET",
        "com.autonavi.amapauto.AUTO_WIDGET_UPDATE_ROAD_NAME_INFO",
        "com.autonavi.amapauto.AUTO_WIDGET_UPDATE_SILENCE_ROADNAME_INFO",
        "com.autonavi.amapauto.AUTO_WIDGET_UPDATE_GPS_INFO",
        "com.autonavi.amapauto.AUTO_WIDGET_UPDATE_CAR_DIRECTION",
        "com.autonavi.amapauto.AUTO_WIDGET_UPDATE_CAMERA_INFO",
        "com.autonavi.amapauto.AUTO_WIDGET_UPDATE_TRAFFIC_LIGHT_INFO",
        "com.autonavi.amapauto.AUTO_WIDGET_UPDATE_CRUISE_TRAFFIC_LIGHT_INFO",
    )

    val WATCHED_ACTIONS: List<String> = listOf(ACTION_SEND) + DISCOVERY_ACTIONS

    fun keyTypeLabel(keyType: Int): String = when (keyType) {
        KEY_TYPE_GUIDANCE -> "引导信息"
        KEY_TYPE_STATUS -> "状态"
        KEY_TYPE_LANE -> "车道线"
        KEY_TYPE_TRAFFIC_LIGHT -> "红绿灯"
        KEY_TYPE_INTERVAL_SPEED -> "区间测速"
        KEY_TYPE_TMC -> "TMC 路况"
        KEY_TYPE_CRUISE -> "巡航"
        else -> "其它"
    }
}
