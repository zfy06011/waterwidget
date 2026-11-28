package com.water.widget.ble

import android.content.Context

/**
 * 门锁电量缓存，按 [DoorLockBinding.identity] 分条保存。
 *
 * ## 为什么单独存
 *
 * 电量是**运行时观测**，不是凭据。塞进 [DoorBindingStore] 会污染那张表的语义
 * （那张表的每次写入都要走 Keystore 加解密，而电量是高频、低敏感度的数据）。
 *
 * ## 数据来源
 *
 * 只来自 BLE `0x8001` 状态帧的 `Dp_data[3]`（官方小程序也是这么取的，
 * 见 `pages/doorLock/scanOpen/index.vue` 的 `case 8: y = h[0].Dp_data[3]`）。
 *
 * 也就是说：**只有靠近门锁开一次门才会刷新**。卡片上显示的是「上次开门时的电量」，
 * 不是实时值 —— 所以必须带上时间戳，让用户能判断这个数字有多旧。
 */
class DoorBatteryStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 一次电量观测。 */
    data class Reading(
        val identity: String,
        /** 0–100；异常值已在写入时丢弃，这里不会是越界数。 */
        val percent: Int,
        /** 观测时刻（毫秒）。 */
        val atMillis: Long
    ) {
        /** 距今多久，用于提示「3 天前」。 */
        fun ageMillis(now: Long = System.currentTimeMillis()): Long =
            (now - atMillis).coerceAtLeast(0L)
    }

    fun read(identity: String): Reading? {
        if (identity.isBlank()) return null
        val raw = prefs.getString(key(identity), null) ?: return null
        val parts = raw.split(SEP)
        if (parts.size != 2) return null
        val percent = parts[0].toIntOrNull() ?: return null
        val at = parts[1].toLongOrNull() ?: return null
        if (percent !in 0..100) return null
        return Reading(identity, percent, at)
    }

    /**
     * 记录一次观测。
     *
     * 越界值直接丢弃：协议上电量应是 0–100，收到 255 之类说明帧解析位置错了，
     * 与其把错误数字显示给用户，不如不更新。
     */
    fun record(identity: String, percent: Int, atMillis: Long = System.currentTimeMillis()) {
        if (identity.isBlank()) return
        if (percent !in 0..100) return
        prefs.edit().putString(key(identity), "$percent$SEP$atMillis").apply()
    }

    fun forget(identity: String) {
        if (identity.isBlank()) return
        prefs.edit().remove(key(identity)).apply()
    }

    private fun key(identity: String): String = "battery_${identity.lowercase()}"

    companion object {
        const val PREFS = "door_lock_battery"
        private const val SEP = ";"

        /**
         * 电量文案。
         *
         * 低于 [LOW_THRESHOLD] 时带一句提醒 —— 门锁没电就彻底开不了门，
         * 提前知道比站在门口发现打不开强。
         */
        const val LOW_THRESHOLD = 20

        fun describe(reading: Reading?, now: Long = System.currentTimeMillis()): String {
            if (reading == null) return ""
            val age = reading.ageMillis(now)
            val whenText = when {
                age < 60_000L -> "刚刚"
                age < 3_600_000L -> "${age / 60_000L} 分钟前"
                age < 86_400_000L -> "${age / 3_600_000L} 小时前"
                else -> "${age / 86_400_000L} 天前"
            }
            val warn = if (reading.percent <= LOW_THRESHOLD) " · 电量偏低，建议尽快换电池" else ""
            return "电量 ${reading.percent}%（$whenText）$warn"
        }
    }
}
