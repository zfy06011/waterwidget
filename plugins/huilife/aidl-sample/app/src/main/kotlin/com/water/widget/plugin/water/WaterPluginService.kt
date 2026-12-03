package com.water.widget.plugin.water

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.water.widget.plugin.IPluginService

class WaterPluginService : Service() {
    private val binder = object : IPluginService.Stub() {
        override fun protocolVersion(): Int = 1

        override fun fetchCards(requestJson: String?): String = WaterDemoData.fetchCards()
        override fun importSelectedFile(data: ByteArray?, mimeType: String?): String =
            throw UnsupportedOperationException("This v1 plugin does not accept files")
    }

    override fun onBind(intent: Intent): IBinder = binder
}
