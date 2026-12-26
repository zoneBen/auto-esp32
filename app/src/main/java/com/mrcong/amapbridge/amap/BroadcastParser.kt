package com.mrcong.amapbridge.amap

import android.content.Intent
import android.os.Bundle

object BroadcastParser {
    fun parse(intent: Intent, ts: Long = System.currentTimeMillis()): AmapEvent =
        parseExtras(
            action = intent.action.orEmpty(),
            extras = intent.extras?.toMap() ?: emptyMap(),
            ts = ts,
        )

    fun parseExtras(action: String, extras: Map<String, Any?>, ts: Long): AmapEvent {
        val keyType = ExtraMap(extras).int(AmapActions.KEY) ?: 0
        return AmapEvent(ts = ts, action = action, keyType = keyType, extras = extras)
    }

    private fun Bundle.toMap(): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>(size())
        for (key in keySet()) {
            map[key] = try {
                get(key)
            } catch (t: Throwable) {
                "读取失败: ${t.javaClass.simpleName}"
            }
        }
        return map
    }
}
