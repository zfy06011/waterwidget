package com.water.widget

import org.json.JSONObject

/**
 * 设备详情（`/ui/app/dev/home/1`）的解析结果。
 *
 * 只取本项目会用到的字段，其余原样保留在 [raw] 里。
 * 官方 `DeviceDetailData` 很大（含广告、ext 等），这里刻意不照抄。
 */
data class DeviceDetail(
    val id: String,
    val name: String,
    /** 网络态：0 离线 / 1 在线 */
    val online: Boolean,
    /** 业务态：0 关闭 1 开机 2 异常 10 运行中 20 冲水中 30 准备中 99 锁定待机 98 强制禁用 */
    val geneStatus: Int,
    /** 设备类型，来自 bm.dtype */
    val dtype: Int,
    /** gtype，用于区分饮水机/洗衣机等大类 */
    val gtype: Int,
    /** 当前模式（bm.parts 里被选中的那个） */
    val mode: Int,
    /** 可选模式列表（温水/热水/冷水等） */
    val modes: List<DeviceMode>,
    /** 可用支付方式（payItems[].type）：91 钱包 / 21 支付宝免密 / 41 银联 / 93 一卡通 / 52 农行 */
    val payTypes: List<Int>,
    /** 预付费模式 */
    val prepay: Boolean,
    /** 该商户钱包余额（wallet.total），无可读时为 null */
    val walletTotal: Double?,
    /** 是否已收藏（deviceShare != null） */
    val favorited: Boolean,
    val raw: JSONObject
) {
    /** 只有锁定/待机（99）才适合"立即使用"，避免在准备中重复提交 dev/start。 */
    val canStart: Boolean get() = geneStatus == 99

    /** 已在运行/启动中/冲水中，可以结束。 */
    val running: Boolean get() = geneStatus == 10 || geneStatus == 20 || geneStatus == 1 || geneStatus == 30

    val statusText: String
        get() = when {
            !online -> "离线"
            geneStatus == 98 -> "已禁用"
            geneStatus == 99 -> "待机"
            geneStatus == 0 -> "关闭"
            geneStatus == 1 -> "已开机"
            geneStatus == 10 -> "运行中"
            geneStatus == 20 -> "冲水中"
            geneStatus == 30 -> "准备中"
            geneStatus == 2 -> "异常"
            else -> "状态 $geneStatus"
        }

    companion object {
        fun from(json: JSONObject): DeviceDetail? {
            val data = json.optJSONObject("data") ?: return null
            if (json.optInt("code", -999) != 0) return null
            val device = data.optJSONObject("device") ?: return null
            val bm = device.optJSONObject("bm")
            val gene = device.optJSONObject("gene")

            // bm.parts 是模式表：每项含 mode/name/rate/maxT
            val parts = bm?.optJSONArray("parts")
            val modes = buildList {
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val p = parts.optJSONObject(i) ?: continue
                        val m = p.optInt("mode", -1)
                        if (m < 0) continue
                        add(
                            DeviceMode(
                                mode = m,
                                name = p.optString("name", "").ifBlank { "模式 $m" },
                                rate = if (p.has("rate")) p.optDouble("rate", 0.0) else null,
                                maxTemperature = p.optInt("maxT", 0)
                            )
                        )
                    }
                }
            }

            // 当前模式：gene.mode 优先，其次 parts 里 isSelect 的项
            val currentMode = gene?.optInt("mode", -1)?.takeIf { it >= 0 }
                ?: modes.firstOrNull()?.mode
                ?: 0

            val payItems = data.optJSONArray("payItems")
            val payTypes = buildList {
                if (payItems != null) {
                    for (i in 0 until payItems.length()) {
                        val t = payItems.optJSONObject(i)?.optInt("type", -1) ?: -1
                        if (t > 0) add(t)
                    }
                }
            }

            val wallet = data.optJSONObject("wallet")

            return DeviceDetail(
                id = device.optString("id", ""),
                name = device.optString("name", ""),
                online = device.optInt("status", 0) == 1,
                geneStatus = gene?.optInt("status", 0) ?: 0,
                dtype = bm?.optInt("dtype", 0) ?: 0,
                gtype = device.optInt("gtype", 0),
                mode = currentMode,
                modes = modes,
                payTypes = payTypes,
                prepay = data.optBoolean("prepay", false),
                walletTotal = wallet?.let { if (it.has("total")) it.optDouble("total", 0.0) else null },
                favorited = data.optJSONObject("deviceShare") != null,
                raw = data
            )
        }
    }
}

data class DeviceMode(
    val mode: Int,
    val name: String,
    val rate: Double?,
    val maxTemperature: Int
) {
    /** 例：温水 ¥0.05/秒 · 最高 45℃ */
    fun summary(): String {
        val parts = mutableListOf<String>()
        rate?.takeIf { it > 0 }?.let { parts.add("¥" + String.format(java.util.Locale.CHINA, "%.2f", it) + "/单位") }
        if (maxTemperature > 0) parts.add("最高 ${maxTemperature}℃")
        return parts.joinToString(" · ")
    }
}

/**
 * 设备状态快照（`/ui/app/dev/status`）的解析结果。
 *
 * 服务端返回的 `device` 是残缺对象：没有 `bm`、`name` 为空，
 * 所以这里只取状态位，绝不当作完整设备使用。
 */
data class DeviceStatusSnapshot(
    val id: String,
    val online: Boolean,
    val geneStatus: Int
) {
    companion object {
        fun from(json: JSONObject): DeviceStatusSnapshot? {
            if (json.optInt("code", -999) != 0) return null
            val device = json.optJSONObject("data")?.optJSONObject("device") ?: return null
            return DeviceStatusSnapshot(
                id = device.optString("id", ""),
                online = device.optInt("status", 0) == 1,
                geneStatus = device.optJSONObject("gene")?.optInt("status", 0) ?: 0
            )
        }
    }
}
