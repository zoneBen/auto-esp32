package com.mrcong.amapbridge.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 开机自启（M5 实现：读取设置 autoStartOnBoot 后启动 BridgeService）。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // M5 补齐开机自启逻辑
    }
}
