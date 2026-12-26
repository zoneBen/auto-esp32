package com.mrcong.amapbridge.amap

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 监听高德广播的接收器；由 BridgeService 动态注册（RECEIVER_EXPORTED）。 */
class AmapBroadcastReceiver(
    private val onEvent: (AmapEvent) -> Unit,
) : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != AmapActions.ACTION_SEND && action !in AmapActions.DISCOVERY_ACTIONS) return
        val event = try {
            BroadcastParser.parse(intent)
        } catch (t: Throwable) {
            return
        }
        try {
            onEvent(event)
        } catch (_: Throwable) {
            // 接收器内绝不向系统抛异常
        }
    }
}
