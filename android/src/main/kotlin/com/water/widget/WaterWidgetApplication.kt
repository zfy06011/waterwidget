package com.water.widget

import android.app.Application

class WaterWidgetApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        LoginStatusStore.initialize(this)
    }
}
