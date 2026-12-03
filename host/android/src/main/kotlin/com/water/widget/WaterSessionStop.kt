package com.water.widget

import android.content.Context

/** One stop submission for the current in-process reservation, shared by native entry points. */
internal object WaterSessionStop {
    fun submit(context: Context, session: WaterControlSession, onComplete: (String?) -> Unit): String? {
        if (WaterControlState.state.value?.reservationId != session.reservationId) return "取水会话已变化"
        val account = AccountStore.list(context).firstOrNull {
            (it.phone?.takeIf(String::isNotBlank) ?: it.uid) == session.accountKey
        } ?: return "请先完成设备登录"
        if (!account.hasAppToken()) return "请先完成设备登录"
        if (session.deviceId.isBlank()) return "请先选择设备"
        if (WaterService.isStarting()) return "设备正在启动，请稍后再停止"
        if (!WaterControlState.beginStopping(session.reservationId)) return "设备停止请求已处理或正在处理"
        try {
            IlifeApi.devEndWithToken(account.appToken, account.uid, session.deviceId) { _, error ->
                val accepted = error == null && runCatching {
                    WaterService.queryAfterManualStop(context, session.reservationId)
                }.isSuccess
                if (!accepted) WaterControlState.finishStopping(session.reservationId)
                onComplete(if (accepted) null else error ?: "停止结果待核对")
            }
        } catch (_: RuntimeException) {
            WaterControlState.finishStopping(session.reservationId)
            return "停止请求结果待核对"
        }
        return null
    }
}
