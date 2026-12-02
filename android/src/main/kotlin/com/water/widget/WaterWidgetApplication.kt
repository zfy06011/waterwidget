package com.water.widget

import android.app.Application

class WaterWidgetApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (!android.os.Process.isIsolated()) LoginStatusStore.initialize(this)
    }
}
