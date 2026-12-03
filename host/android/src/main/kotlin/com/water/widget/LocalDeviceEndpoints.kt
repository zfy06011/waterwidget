package com.water.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import com.water.widget.ble.BleDoorTransport
import com.water.widget.ble.DoorBindingStore
import com.water.widget.ble.DoorLockBinding
import com.water.widget.ble.DoorOpenResult
import com.water.widget.ble.DoorUnlockCoordinator
import com.water.widget.campus.OfficialLoginActivity
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject

internal enum class LocalDeviceType(val capability: String, val title: String) {
    FLOW("local.flow", "已配置的出水设备"),
    LOCK("local.lock", "已绑定的蓝牙门锁");

    fun allows(command: String) = when (this) {
        FLOW -> command == "start" || command == "stop"
        LOCK -> command == "unlock"
    }

    companion object {
        fun parse(value: String): LocalDeviceType = when (value) {
            "flow" -> FLOW
            "lock" -> LOCK
            else -> error("未知设备种类")
        }
    }
}

internal interface PreparedDeviceAction {
    val title: String
    val description: String
    suspend fun run(): String
}

private fun prepared(heading: String, message: String, execute: suspend () -> String) = object : PreparedDeviceAction {
    override val title = heading
    override val description = message
    override suspend fun run(): String = execute()
}

/**
 * Adapter over the already provisioned host endpoints. Requests use device kinds and
 * fixed verbs. Resolution of a selected device, reservation, or paired lock stays here.
 */
internal class LocalDeviceEndpoints(private val context: Context) {
    private data class FlowSelection(val account: String, val device: String, val label: String)

    fun state(type: LocalDeviceType): JSONObject = when (type) {
        LocalDeviceType.FLOW -> {
            val session = WaterControlState.state.value
            val stopping = session != null && WaterControlState.stopping.value == session.reservationId
            JSONObject().put("ready", flowSelection() != null)
                .put("state", when {
                    stopping -> "stopping"
                    session?.starting == true -> "starting"
                    session != null -> "running"
                    else -> "idle"
                })
        }
        LocalDeviceType.LOCK -> {
            val binding = pairedLock()
            val nearby = BleDoorTransport(context)
            val permission = nearby.hasPermissions()
            val bluetooth = permission && nearby.isBluetoothEnabled()
            val receipt = binding?.identity?.let { DoorUnlockCoordinator.get(context).observe(it) }
            JSONObject().put("ready", binding != null && bluetooth)
                .put("bound", binding != null).put("permission", permission).put("bluetooth", bluetooth)
                .put("receipt", when (receipt?.terminal) {
                    is DoorOpenResult.Opened -> "confirmed"
                    is DoorOpenResult.Failed -> "failed"
                    is DoorOpenResult.Unconfirmed -> "unconfirmed"
                    null -> if (receipt == null) "idle" else "busy"
                })
        }
    }

    fun setupIntent(type: LocalDeviceType): Intent = when (type) {
        LocalDeviceType.FLOW -> if (LoginStatusStore.canUseWater(AccountStore.getCurrent(context))) {
            Intent(context, DeviceAddActivity::class.java)
        } else {
            Intent(context, AccountsActivity::class.java)
        }
        LocalDeviceType.LOCK -> OfficialLoginActivity.intent(context)
    }

    fun prepare(type: LocalDeviceType, command: String): PreparedDeviceAction {
        require(type.allows(command)) { "未知设备操作" }
        return when (type) {
            LocalDeviceType.FLOW -> if (command == "start") prepareStart() else prepareStop()
            LocalDeviceType.LOCK -> prepareUnlock()
        }
    }

    private fun flowSelection(): FlowSelection? {
        val account = AccountStore.getCurrent(context) ?: return null
        if (!LoginStatusStore.canUseWater(account)) return null
        val key = account.phone?.takeIf(String::isNotBlank) ?: account.uid?.takeIf(String::isNotBlank) ?: return null
        val device = account.selectedDeviceId()?.takeIf(String::isNotBlank) ?: return null
        return FlowSelection(key, device, safeDisplayLabel(account.deviceDisplayName(device), LocalDeviceType.FLOW.title))
    }

    private fun prepareStart(): PreparedDeviceAction {
        val selection = requireNotNull(flowSelection()) { "请先完成设备设置" }
        return prepared("确认启动出水", selection.label) {
            if (selection != flowSelection()) "changed"
            else when (WaterService.start(context, selection.device, AppWidgetManager.INVALID_APPWIDGET_ID)) {
                WaterService.StartResult.STARTED -> "submitted"
                WaterService.StartResult.ALREADY_RUNNING -> "busy"
                WaterService.StartResult.FAILED -> "failed"
            }
        }
    }

    private fun prepareStop(): PreparedDeviceAction {
        val current = requireNotNull(WaterControlState.state.value) { "当前没有取水会话" }
        return prepared("确认停止出水", "将停止当前正在使用的出水设备。") {
            suspendCancellableCoroutine { continuation ->
                val denied = WaterSessionStop.submit(context, current) { error ->
                    if (continuation.isActive) continuation.resume(if (error == null) "submitted" else "unconfirmed")
                }
                if (denied != null && continuation.isActive) continuation.resume("notReady")
            }
        }
    }

    private fun pairedLock(): DoorLockBinding? {
        val store = DoorBindingStore(context)
        val key = store.currentIdentity()
        // A selected binding is authoritative. A missing selection may use a single existing binding.
        return if (key.isNotBlank()) store.read(key) else store.readAll().singleOrNull()
    }

    private fun prepareUnlock(): PreparedDeviceAction {
        val bound = requireNotNull(pairedLock()) { "请先绑定门锁" }
        val nearby = BleDoorTransport(context)
        check(nearby.hasPermissions() && nearby.isBluetoothEnabled()) { "请检查附近设备权限和蓝牙" }
        return prepared("确认打开门锁", safeDisplayLabel(bound.label, LocalDeviceType.LOCK.title)) {
            if (pairedLock() != bound || !nearby.hasPermissions() || !nearby.isBluetoothEnabled()) {
                "changed"
            } else {
                var status = "unconfirmed"
                DoorUnlockCoordinator.get(context).requestUnlock(bound.identity) { _, completion ->
                    status = when (completion.await()) {
                        is DoorOpenResult.Opened -> "confirmed"
                        is DoorOpenResult.Failed -> "failed"
                        is DoorOpenResult.Unconfirmed, null -> "unconfirmed"
                    }
                }
                status
            }
        }
    }

    private fun safeDisplayLabel(value: String?, fallback: String): String =
        value.orEmpty().filterNot { it.isISOControl() }.trim().take(80).ifBlank { fallback }
}
