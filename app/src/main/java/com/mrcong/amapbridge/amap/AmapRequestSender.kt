package com.mrcong.amapbridge.amap

import android.content.Context
import android.content.Intent

/** 可选：向高德发送“补发最后一次引导信息 / 昼夜状态”的请求广播（RECV 方向）。 */
object AmapRequestSender {
    fun sendRequest(context: Context): List<String> {
        val results = mutableListOf<String>()
        val requests = listOf(
            AmapActions.KEY_TYPE_REQ_LAST_GUIDANCE to "请求补发引导信息",
            AmapActions.KEY_TYPE_REQ_DAY_NIGHT to "请求昼夜状态",
        )
        for ((keyType, label) in requests) {
            try {
                val intent = Intent(AmapActions.ACTION_RECV).apply {
                    setPackage(AmapActions.AMAP_AUTO_PACKAGE)
                    putExtra(AmapActions.KEY, keyType)
                }
                context.sendBroadcast(intent)
                results += "$label($keyType): 已发送"
            } catch (t: Throwable) {
                results += "$label($keyType): 失败 ${t.javaClass.simpleName}"
            }
        }
        return results
    }
}
