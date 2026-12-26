package com.mrcong.amapbridge.snapshot

/**
 * 高德 `NEW_ICON` / `ICON` 原始编号 → 语义枚举（参考 BYDMate 的映射表，M1 实测见 docs §13）。
 * 未列入的编号保留原始 icon，maneuver = "unknown"。
 */
object ManeuverIcons {
    fun maneuver(icon: Int?): String? = when (icon) {
        null -> null
        0 -> "none"
        2 -> "turn_left"
        3 -> "turn_right"
        4 -> "slight_left"
        5 -> "slight_right"
        6 -> "sharp_left"
        7 -> "sharp_right"
        8 -> "uturn_left"
        19 -> "uturn_right"
        9 -> "straight"
        10 -> "waypoint"
        11 -> "roundabout_enter"
        12 -> "roundabout_exit"
        13 -> "service_area"
        14 -> "tollgate"
        15 -> "destination"
        16 -> "tunnel"
        else -> "unknown"
    }

    /** UI 显示用的方向字形（未知返回 "？"）。 */
    fun glyph(icon: Int?): String = when (maneuver(icon)) {
        "turn_left" -> "↰"
        "turn_right" -> "↱"
        "slight_left" -> "↖"
        "slight_right" -> "↗"
        "sharp_left" -> "↺"
        "sharp_right" -> "↻"
        "uturn_left", "uturn_right" -> "↶"
        "straight" -> "↑"
        "roundabout_enter", "roundabout_exit" -> "↻"
        "destination" -> "⚑"
        "waypoint" -> "◇"
        "service_area" -> "⛽"
        "tollgate" -> "¥"
        "tunnel" -> "∩"
        "none" -> "•"
        else -> "？"
    }

    fun label(icon: Int?): String = when (maneuver(icon)) {
        "turn_left" -> "左转"
        "turn_right" -> "右转"
        "slight_left" -> "左前方"
        "slight_right" -> "右前方"
        "sharp_left" -> "左后方"
        "sharp_right" -> "右后方"
        "uturn_left", "uturn_right" -> "掉头"
        "straight" -> "直行"
        "waypoint" -> "途经点"
        "roundabout_enter" -> "进入环岛"
        "roundabout_exit" -> "驶出环岛"
        "service_area" -> "服务区"
        "tollgate" -> "收费站"
        "destination" -> "到达"
        "tunnel" -> "隧道"
        "none" -> "直行/巡航"
        null -> "—"
        else -> "未知($icon)"
    }
}
