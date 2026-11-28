package com.water.widget.plugin.door

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.water.widget.plugin.IPluginService

class DoorPluginService : Service() {
    private val binder = object : IPluginService.Stub() {
        override fun protocolVersion(): Int = 1

        override fun fetchCards(requestJson: String?): String = DoorPreview.fetchCards()
    }

    override fun onBind(intent: Intent): IBinder = binder
}
