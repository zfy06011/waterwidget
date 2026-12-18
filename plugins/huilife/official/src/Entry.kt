package com.water.widget.official.water

import android.content.Intent
import com.water.widget.*
import com.water.widget.ble.DoorFailure
import com.water.widget.flutter.*
import com.water.widget.wplug.WplugOfficial

internal class Entry : OfficialEntry {
    override fun create(activity: ConfigActivity, screens: ModuleSystemScreens): ModuleBackend =
        HostModule(ModulePlugin.WATER, { WplugOfficial.enabled(activity, WplugOfficial.WATER) },
            { activity.snapshot() }, { op, item -> activity.perform(op, item) })

    private fun ConfigActivity.snapshot(): HostSnapshot {
        val state = viewModel.uiState.value
        val summary = state.summary
        val session = WaterControlState.state.value
        val account = AccountStore.getCurrent(this)
        val active = LoginStatusStore.canUseWater(account)
        val owner = if (account != null && active) {
            val credential = java.util.UUID.nameUUIDFromBytes(account.appToken.toByteArray())
            ModuleSession("${account.phone}/$credential")
        } else null
        return HostSnapshot(owner, mapOf(
            "accountTitle" to summary.accountTitle, "accountSubtitle" to summary.accountSubtitle,
            "hasAccount" to summary.hasAccount,
            "hasAppToken" to active,
            "waterLoginExpired" to (account != null && account.hasAppToken() &&
                LoginStatusStore.status(account, true) == TokenValidity.EXPIRED),
            "accounts" to state.accounts.map { mapOf(
                "id" to it.phone, "title" to it.title, "subtitle" to it.subtitle,
                "detail" to it.tokenSummary, "selected" to it.isCurrent
            ) },
            "devices" to summary.devices.map { mapOf(
                "id" to it.id, "name" to it.name, "note" to it.note,
                "selected" to it.isControlCenterDevice
            ) },
            "deviceSyncing" to state.deviceSyncing, "refreshing" to state.homeRefreshing,
            "session" to session?.let { mapOf(
                "starting" to it.starting, "startedAt" to it.startedAtMillis,
                "device" to (summary.devices.firstOrNull { device -> device.id == it.deviceId }?.name ?: "正在使用的设备")
            ) },
            "stopping" to (state.stoppingDeviceId != null), "stopMessage" to state.deviceStopMessage,
            "todayWater" to summary.usage.todayWaterText.takeIf { summary.usage.showWaterEstimate },
            "walletBalance" to state.walletBalance, "walletMessage" to state.walletMessage,
            "bills" to recentBills.takeIf { account?.phone == recentBillOwner }.orEmpty(),
            "billsMessage" to recentBillsMessage.takeIf { account?.phone == recentBillOwner },
            "pendingRecharge" to (PendingRechargeOrders.read(this, account?.phone.orEmpty()) != null),
            "points" to state.points,
            "tasks" to mapOf("running" to state.tasks.running, "canRun" to state.tasks.canRun,
                "summary" to state.tasks.summary, "logs" to state.tasks.logs.takeLast(12)),
        ))
    }

    private fun ConfigActivity.perform(action: String, id: String?) {
        check(!isDestroyed && !isFinishing) { "当前页面已关闭" }
        when (action) {
            "refresh" -> refreshHome()
            "login" -> openWaterLogin()
            "accounts" -> startActivity(Intent(this, AccountsActivity::class.java))
            "selectAccount" -> switchAccount(requireNotNull(id))
            "addDevice" -> openAddDevice()
            "deviceDetail" -> startActivity(DeviceDetailActivity.intent(this, requireNotNull(id)))
            "selectDevice" -> selectControlCenterDevice(requireNotNull(id))
            "startWater" -> {
                val device = viewModel.uiState.value.summary.devices.firstOrNull { it.isControlCenterDevice }
                if (LoginStatusStore.canUseWater(AccountStore.getCurrent(this))) {
                    runWithNotificationPermission { startDevice(device?.id.orEmpty()) }
                } else openWaterLogin()
            }
            "stopWater" -> WaterControlState.state.value?.let { viewModel.stopDevice(it.deviceId) }
            "wallet" -> if (LoginStatusStore.canUseWater(AccountStore.getCurrent(this))) {
                startActivity(Intent(this, WalletActivity::class.java))
            } else openWaterLogin()
            "records" -> startActivity(Intent(this, ScoreActivity::class.java))
            "waterEstimate", "autoTasks" -> showStarSetting(action)
            "tasks" -> {
                if (TaskRiskConsent.isConfirmed(this)) runWithNotificationPermission(this::runTasksInHome)
                else showStarSetting("taskRisk")
            }
            else -> error("当前版本没有此入口")
        }
    }
}
