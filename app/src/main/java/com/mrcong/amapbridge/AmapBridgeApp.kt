package com.mrcong.amapbridge

import android.app.Application
import com.mrcong.amapbridge.log.EventLogStore

class AmapBridgeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        EventLogStore.init(this)
    }
}
