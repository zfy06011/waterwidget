package com.water.widget.plugin.weilai.repository

import android.content.Context
import com.water.widget.plugin.weilai.model.DeviceType
import com.water.widget.plugin.weilai.model.FavoriteDevice
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * 常用设备（文档 W07）的本地存储。
 *
 * ## 为什么只用本地
 *
 * 服务端 111 条接口里没有「收藏设备」相关路径。硬要造一个收藏接口
 * 只能失败，所以收藏做成**纯本地**：存设备编码 + 展示用快照。
 *
 * ## 为什么不存设备状态
 *
 * 收藏只解决「懒得每次翻列表找设备」。设备是否可用、价格多少，
 * **必须每次重新拉取**，绝不能用收藏时缓存的旧状态代替实时状态，
 * 否则用户会在设备已经坏掉时点进去看到「可用」。
 *
 * ## 存储形态
 *
 * SharedPreferences 里放一个 JSON 数组。这些数据不敏感（设备编码本身
 * 不是秘密），不需要 Keystore 加密 —— 与 token 的存储要求不同。
 * 上限 [MAX_FAVORITES] 条，避免无限增长。
 */
class FavoriteStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 读全部收藏，按收藏时间倒序（最近的在前）。
     *
     * 解析失败的条目**逐条丢弃**，不让一条坏记录废掉整个列表。
     * 键类型不对（历史脏数据把 key 存成别的类型）时返回空列表而不是抛异常。
     */
    fun list(): List<FavoriteDevice> = LOCK.withLock {
        val raw = runCatching { prefs.getString(KEY_ITEMS, null) }.getOrNull()
        if (raw == null) {
            emptyList()
        } else {
            val array = runCatching { JSONArray(raw) }.getOrNull()
            if (array == null) {
                emptyList()
            } else {
                val out = ArrayList<FavoriteDevice>(array.length())
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    // 设备码必须是字符串；数字/对象一律丢弃。
                    val code = item.opt("deviceCode")?.let { if (it is String) it else null }
                    if (code.isNullOrBlank()) continue
                    out.add(
                        FavoriteDevice(
                            deviceCode = code,
                            deviceType = item.optString("deviceType"),
                            location = item.optString("location").ifBlank { null },
                            savedAt = item.optLong("savedAt", 0L),
                        ),
                    )
                }
                out.sortedByDescending { it.savedAt }.take(MAX_FAVORITES)
            }
        }
    }

    /** 是否已收藏。 */
    fun contains(deviceCode: String): Boolean =
        deviceCode.isNotBlank() && list().any { it.deviceCode == deviceCode }
    /**
     * 收藏一台设备。已存在则更新快照与时间。
     *
     * @return 写入是否成功。
     */
    fun add(
        deviceCode: String,
        type: DeviceType,
        location: String?,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        if (deviceCode.isBlank()) return false
        return LOCK.withLock {
            val current = list().filterNot { it.deviceCode == deviceCode }.toMutableList()
            current.add(
                0,
                FavoriteDevice(
                    deviceCode = deviceCode,
                    deviceType = type.name,
                    location = location,
                    savedAt = now,
                ),
            )
            persist(current.take(MAX_FAVORITES))
        }
    }

    /**
     * 取消收藏。
     * @return 写入是否成功。
     */
    fun remove(deviceCode: String): Boolean = LOCK.withLock {
        persist(list().filterNot { it.deviceCode == deviceCode })
    }

    /** 清空（退出登录时调用，避免换账号后看到上一个人的收藏）。 */
    fun clear() {
        LOCK.withLock {
            prefs.edit().remove(KEY_ITEMS).commit()
        }
    }

    /**
     * 落盘。
     *
     * 用 `commit()` 而不是 `apply()`：收藏是用户明确点的动作，
     * 写完要立刻读到，不能因为异步落盘延迟导致「点了没反应」。
     */
    private fun persist(items: List<FavoriteDevice>): Boolean {
        val array = JSONArray()
        for (item in items) {
            array.put(
                JSONObject()
                    .put("deviceCode", item.deviceCode)
                    .put("deviceType", item.deviceType)
                    .put("location", item.location ?: "")
                    .put("savedAt", item.savedAt),
            )
        }
        return prefs.edit().putString(KEY_ITEMS, array.toString()).commit()
    }

    private companion object {
        const val PREFS = "weilai_favorites"
        const val KEY_ITEMS = "items"

        /** 收藏上限。 */
        const val MAX_FAVORITES = 30

        /**
         * 跨实例共享的互斥锁。
         *
         * 收藏是「读全量 → 改 → 写全量」的读改写。两个线程同时 `add` 会
         * 读到同一份旧列表并互相覆盖 → 丢数据；`clear()` 与在途写入交错
         * 还会让已清的收藏复活。锁必须 `static`（companion 里），
         * 因为 UI 层可能同时持有多个 `FavoriteStore` 实例。
         */
        val LOCK: ReentrantLock = ReentrantLock()
    }
}
