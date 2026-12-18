package com.water.widget.official.door

import android.content.Intent
import com.water.widget.*
import com.water.widget.ble.DoorFailure
import com.water.widget.flutter.*
import com.water.widget.wplug.WplugOfficial

internal class Entry : OfficialEntry {
    override fun create(activity: ConfigActivity, screens: ModuleSystemScreens): ModuleBackend =
        HostModule(ModulePlugin.DOOR, { WplugOfficial.enabled(activity, WplugOfficial.DOOR) },
            { activity.snapshot() }, { op, item -> activity.perform(op, item) })

    private fun ConfigActivity.snapshot(): HostSnapshot {
        val door = dormDoorViewModel.state.value
        val owner = dormDoorViewModel.displayedBinding?.let(::ModuleSession)
        return HostSnapshot(owner, mapOf(
                "bound" to door.hasBinding, "label" to door.label, "battery" to door.batteryText,
                "needsPermission" to door.needsPermission, "needsBluetooth" to door.needsBluetooth,
                "action" to door.action.name, "message" to door.message,
                "receipts" to door.stats.attempts.asReversed().map {
                    mapOf("status" to when {
                        it.opened -> "已确认"
                        it.failure == DoorFailure.UNCONFIRMED -> "未确认"
                        else -> "失败"
                    }, "elapsedMillis" to it.elapsedMillis)
                }
        ))
    }

    private fun ConfigActivity.perform(action: String, id: String?) {
        check(!isDestroyed && !isFinishing) { "当前页面已关闭" }
        when (action) {
            "doorBinding" -> startActivity(com.water.widget.campus.OfficialLoginActivity.intent(this))
            "doorPermission" -> requestDoorPermissions()
            "doorBluetooth" -> requestEnableBluetooth()
            "doorOpen" -> {
                if (missingDoorPermissions().isNotEmpty()) requestDoorPermissions()
                else showStarSetting("doorConfirm")
            }
            else -> error("当前版本没有此入口")
        }
    }
}
