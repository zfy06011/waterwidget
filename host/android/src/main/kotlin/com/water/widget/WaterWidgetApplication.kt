package com.water.widget

import android.app.Application
import com.water.widget.wplug.V2WidgetRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class WaterWidgetApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (android.os.Process.isIsolated()) return
        LoginStatusStore.initialize(this)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            combine(WaterControlState.state, WaterControlState.stopping) { session, stopping -> session to stopping }.collect {
                try { V2WidgetRenderer(this@WaterWidgetApplication).refresh() }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: RuntimeException) { /* Launcher or plugin may be unavailable. */ }
            }
        }
    }
}
