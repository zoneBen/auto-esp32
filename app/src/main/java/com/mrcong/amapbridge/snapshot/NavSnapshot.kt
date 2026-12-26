package com.mrcong.amapbridge.snapshot

enum class NavState(val wire: String) {
    IDLE("idle"),
    CRUISING("cruising"),
    NAVIGATING("navigating"),
}

/** 来自 10001 的引导信息（字段缺失为 null）。 */
data class Guidance(
    val mode: Int? = null,
    val icon: Int? = null,
    val maneuver: String? = null,
    val roundaboutExit: Int? = null,
    val roundaboutTotal: Int? = null,
    val segDis: Int? = null,
    val segDisText: String? = null,
    val nextRoad: String? = null,
    val nextNextRoad: String? = null,
    val nextNextIcon: Int? = null,
    val nextSegDis: Int? = null,
    val routeDis: Int? = null,
    val routeDisText: String? = null,
    val routeTime: Int? = null,
    val routeTimeText: String? = null,
    val routeAllDis: Int? = null,
    val etaText: String? = null,
    val remainLights: Int? = null,
    val endPoi: String? = null,
)

data class Car(
    val speed: Int? = null,
    val limit: Int? = null,
    val direction: Int? = null,
    val road: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
)

data class Camera(val dist: Int? = null, val type: Int? = null, val speed: Int? = null)

data class TrafficLight(
    val status: Int? = null,
    val color: String? = null,
    val countdown: Int? = null,
    val dir: Int? = null,
)

data class LaneItem(val number: Int? = null, val icon: Int? = null, val selected: Boolean = false)

data class Lanes(val enabled: Boolean? = null, val items: List<LaneItem> = emptyList())

data class ServiceArea(val name: String? = null, val dist: Int? = null, val distText: String? = null, val type: Int? = null)

data class IntervalSpeed(
    val startDist: Int? = null,
    val startDistText: String? = null,
    val avgSpeed: Int? = null,
    val endDistText: String? = null,
    val limit: Int? = null,
)

/** 不可变导航状态快照：聚合器产出，编码器消费。 */
data class NavSnapshot(
    val state: NavState = NavState.IDLE,
    val guidance: Guidance? = null,
    val car: Car? = null,
    val camera: Camera? = null,
    val trafficLight: TrafficLight? = null,
    val cruiseLights: List<TrafficLight> = emptyList(),
    val lanes: Lanes? = null,
    val serviceArea: ServiceArea? = null,
    val intervalSpeed: IntervalSpeed? = null,
    val dataAgeMs: Long = DATA_AGE_UNKNOWN,
    val stale: Boolean = true,
    val capturedAt: Long = 0L,
) {
    companion object {
        const val DATA_AGE_UNKNOWN = 9_999_999L
        const val STALE_AFTER_MS = 10_000L
    }
}
