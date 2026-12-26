package com.mrcong.amapbridge.snapshot

import com.mrcong.amapbridge.amap.AmapActions
import com.mrcong.amapbridge.amap.AmapEvent
import com.mrcong.amapbridge.amap.ExtraMap

/**
 * 把高德广播事件聚合成不可变 NavSnapshot。
 *
 * 状态机（docs/02 §3.3）：
 * - idle → (10001 icon≠0) navigating；10001 icon=0 → cruising
 * - navigating 连续 6 s 只收到 icon=0 → cruising
 * - 10019 EXTRA_STATE=9（导航结束）→ idle；=25 且当前 cruising → idle
 * - 10 s 没有 10001 → 快照按 idle/stale 输出
 *
 * 单线程调用（桥接服务单线程调度器）。
 */
class NavStateAggregator(private val clock: () -> Long = System::currentTimeMillis) {
    private var state: NavState = NavState.IDLE
    private var guidance: Guidance? = null
    private var guidanceAt: Long = 0L
    private var lastGuidanceAt: Long = 0L
    private var lastNavigatingAt: Long = 0L

    private var car: Car? = null
    private var carAt: Long = 0L
    private var camera: Camera? = null
    private var cameraAt: Long = 0L
    private var trafficLight: TrafficLight? = null
    private var trafficLightAt: Long = 0L
    private var cruiseLights: List<TrafficLight> = emptyList()
    private var cruiseLightsAt: Long = 0L
    private var lanes: Lanes? = null
    private var lanesAt: Long = 0L
    private var serviceArea: ServiceArea? = null
    private var serviceAreaAt: Long = 0L
    private var intervalSpeed: IntervalSpeed? = null
    private var intervalSpeedAt: Long = 0L
    private var sourceForeground: Boolean? = null

    fun sourceForeground(): Boolean? = sourceForeground

    fun onEvent(event: AmapEvent): NavSnapshot {
        val now = event.ts
        val t = event.typed
        when (event.keyType) {
            AmapActions.KEY_TYPE_GUIDANCE -> onGuidance(t, now)
            AmapActions.KEY_TYPE_STATUS -> onStatus(t)
            AmapActions.KEY_TYPE_TRAFFIC_LIGHT -> onTrafficLight(t, now)
            AmapActions.KEY_TYPE_LANE -> onLane(t, now)
            AmapActions.KEY_TYPE_INTERVAL_SPEED -> onIntervalSpeed(t, now)
            AmapActions.KEY_TYPE_CRUISE -> onCruise(t, now)
            else -> {}
        }
        return snapshot(clock())
    }

    private fun onGuidance(t: ExtraMap, now: Long) {
        val g = GuidanceMapper.map(t)
        guidance = g
        guidanceAt = now
        lastGuidanceAt = now

        if (t.has("CUR_SPEED") || t.has("LIMITED_SPEED") || t.has("CAR_DIRECTION") || t.has("CUR_ROAD_NAME")) {
            val c = GuidanceMapper.mapCar(t)
            if (c != null) {
                car = c
                carAt = now
            }
        }
        if (t.has("CAMERA_DIST") || t.has("CAMERA_INDEX")) {
            camera = GuidanceMapper.mapCamera(t)
            cameraAt = now
        }
        if (t.has("SAPA_NAME") || t.has("SAPA_DIST") || t.has("SAPA_DIST_AUTO")) {
            serviceArea = GuidanceMapper.mapServiceArea(t)
            serviceAreaAt = now
        }

        val icon = g.icon ?: 0
        if (icon != 0) {
            state = NavState.NAVIGATING
            lastNavigatingAt = now
        } else {
            when (state) {
                NavState.NAVIGATING -> if (now - lastNavigatingAt >= NAV_TO_CRUISE_MS) state = NavState.CRUISING
                NavState.IDLE -> state = NavState.CRUISING
                NavState.CRUISING -> {}
            }
        }
    }

    private fun onStatus(t: ExtraMap) {
        when (t.int("EXTRA_STATE")) {
            3 -> sourceForeground = true
            4 -> sourceForeground = false
            EXTRA_STATE_NAV_ENDED -> endNavigation()
            EXTRA_STATE_CRUISE_ENDED -> if (state == NavState.CRUISING) endNavigation()
        }
    }

    private fun endNavigation() {
        state = NavState.IDLE
        guidance = null
        guidanceAt = 0L
        lastGuidanceAt = 0L
        lastNavigatingAt = 0L
        cruiseLights = emptyList()
        cruiseLightsAt = 0L
    }

    private fun onTrafficLight(t: ExtraMap, now: Long) {
        val tl = TrafficLightMapper.map(t)
        if (tl != null) {
            trafficLight = tl
            trafficLightAt = now
        }
        val lights = TrafficLightMapper.parseCruiseLights(t.string("lightsData"))
        if (lights.isNotEmpty()) {
            cruiseLights = lights
            cruiseLightsAt = now
        }
    }

    private fun onLane(t: ExtraMap, now: Long) {
        val raw = t.string("EXTRA_DRIVE_WAY") ?: return
        lanes = LaneMapper.map(raw)
        lanesAt = now
    }

    private fun onIntervalSpeed(t: ExtraMap, now: Long) {
        val info = IntervalSpeedMapper.map(t)
        intervalSpeed = info
        intervalSpeedAt = now
    }

    private fun onCruise(t: ExtraMap, now: Long) {
        if (state == NavState.IDLE) state = NavState.CRUISING
        // 60021 也算数据源存活（部分车机版巡航时只发它）
        lastGuidanceAt = now
        val speed = t.validInt("CUR_SPEED") ?: t.validInt("SPEED")
        val limit = t.validInt("LIMITED_SPEED")
        val road = t.cleanString("ROAD_NAME") ?: t.cleanString("EXTRA_ROAD_NAME") ?: t.cleanString("CURRENT_ROAD_NAME")
        if (speed != null || limit != null || road != null) {
            val prev = car ?: Car()
            car = prev.copy(
                speed = speed ?: prev.speed,
                limit = limit ?: prev.limit,
                road = road ?: prev.road,
            )
            carAt = now
        }
    }

    fun snapshot(now: Long = clock()): NavSnapshot {
        val age = if (lastGuidanceAt == 0L) NavSnapshot.DATA_AGE_UNKNOWN
        else (now - lastGuidanceAt).coerceIn(0L, NavSnapshot.DATA_AGE_UNKNOWN)
        val stale = age > NavSnapshot.STALE_AFTER_MS

        var effectiveState = state
        if (effectiveState != NavState.IDLE && stale) effectiveState = NavState.IDLE
        if (effectiveState == NavState.NAVIGATING && guidance?.icon == 0 && now - lastNavigatingAt >= NAV_TO_CRUISE_MS) {
            effectiveState = NavState.CRUISING
        }

        val guidanceOut = if (effectiveState == NavState.IDLE) null
        else guidance?.takeIf { guidanceAt > 0 && now - guidanceAt <= NavSnapshot.STALE_AFTER_MS }

        val carOut = car?.takeIf { now - carAt <= CAR_TTL_MS }
        val cameraOut = camera?.takeIf { now - cameraAt <= CAMERA_TTL_MS }
        val trafficLightOut = trafficLight?.takeIf { now - trafficLightAt <= TRAFFIC_LIGHT_TTL_MS }
        val cruiseLightsOut = if (now - cruiseLightsAt <= TRAFFIC_LIGHT_TTL_MS) cruiseLights else emptyList()
        val lanesOut = lanes?.takeIf { now - lanesAt <= LANES_TTL_MS }
        val serviceAreaOut = serviceArea?.takeIf { now - serviceAreaAt <= SERVICE_AREA_TTL_MS }
        val intervalSpeedOut = intervalSpeed?.takeIf { now - intervalSpeedAt <= INTERVAL_SPEED_TTL_MS }

        return NavSnapshot(
            state = effectiveState,
            guidance = guidanceOut,
            car = carOut,
            camera = cameraOut,
            trafficLight = trafficLightOut,
            cruiseLights = cruiseLightsOut,
            lanes = lanesOut,
            serviceArea = serviceAreaOut,
            intervalSpeed = intervalSpeedOut,
            dataAgeMs = age,
            stale = stale,
            capturedAt = now,
        )
    }

    companion object {
        const val NAV_TO_CRUISE_MS = 6_000L
        const val CAR_TTL_MS = 15_000L
        const val CAMERA_TTL_MS = 15_000L
        const val TRAFFIC_LIGHT_TTL_MS = 8_000L
        const val LANES_TTL_MS = 10_000L
        const val SERVICE_AREA_TTL_MS = 15_000L
        const val INTERVAL_SPEED_TTL_MS = 30_000L

        const val EXTRA_STATE_NAV_ENDED = 9
        const val EXTRA_STATE_CRUISE_ENDED = 25
        const val EXTRA_STATE_FOREGROUND = 3
        const val EXTRA_STATE_BACKGROUND = 4
    }
}
