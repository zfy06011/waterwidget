package com.water.widget.plugin.xiqueer.storage

import android.content.Context

/**
 * 业务数据缓存。
 *
 * 设计原则：
 *   - 缓存只服务「快速展示」与「离线可读」，绝不冒充实时数据；
 *   - 每次读取都带 [lastSyncedAt]，UI 必须展示数据时间；
 *   - 未同步过时返回 null / 负数哨兵值，让调用方区分「0 条」与「没同步过」；
 *   - 按账号隔离：不同账号不能读同一份缓存。
 */
class CacheStore(context: Context) {

    private val prefs = context.getSharedPreferences("xiqueer_cache", Context.MODE_PRIVATE)

    private fun key(accountId: String, name: String) = "$accountId:$name"

    private fun currentAccount(): String? =
        prefs.getString("active_account", null)

    /** 绑定当前账号，登录或切换账号时调用 */
    fun bindAccount(accountId: String) {
        prefs.edit().putString("active_account", accountId).apply()
    }

    fun lastSyncedAt(): Long {
        val acc = currentAccount() ?: return 0L
        return prefs.getLong(key(acc, "last_synced_at"), 0L)
    }

    fun markSynced(now: Long = System.currentTimeMillis()) {
        val acc = currentAccount() ?: return
        prefs.edit().putLong(key(acc, "last_synced_at"), now).apply()
    }

    /**
     * 今日课程数。
     * @return -1 表示尚未同步（区别于 0 节）
     */
    fun todayCourseCount(): Int {
        val acc = currentAccount() ?: return -1
        return prefs.getInt(key(acc, "today_course_count"), -1)
    }

    fun setTodayCourseCount(count: Int) {
        val acc = currentAccount() ?: return
        prefs.edit().putInt(key(acc, "today_course_count"), count).apply()
    }

    /**
     * 近期考试数。
     * @return -1 表示尚未同步
     */
    fun upcomingExamCount(): Int {
        val acc = currentAccount() ?: return -1
        return prefs.getInt(key(acc, "upcoming_exam_count"), -1)
    }

    fun setUpcomingExamCount(count: Int) {
        val acc = currentAccount() ?: return
        prefs.edit().putInt(key(acc, "upcoming_exam_count"), count).apply()
    }

    /** 成绩摘要文本，null 表示尚未同步 */
    fun gradeSummaryText(): String? {
        val acc = currentAccount() ?: return null
        return prefs.getString(key(acc, "grade_summary"), null)?.takeIf { it.isNotBlank() }
    }

    fun setGradeSummaryText(text: String) {
        val acc = currentAccount() ?: return
        prefs.edit().putString(key(acc, "grade_summary"), text.take(180)).apply()
    }

    /**
     * 作息时间缓存。
     *
     * 格式：`1|08:30|09:15;2|09:15|10:00;…`（节次|起|止）。
     * 课表渲染时用它将「第 1-2 节」显示为真实时刻。
     *
     * 存成字符串而不是 JSON，是因为它只在课表里读一次，
     * 不值得为它引一套序列化。
     */
    fun sectionTimes(): Map<Int, Pair<String, String>> {
        val acc = currentAccount() ?: return emptyMap()
        val raw = prefs.getString(key(acc, "section_times"), null) ?: return emptyMap()
        val out = HashMap<Int, Pair<String, String>>()
        for (item in raw.split(';')) {
            val p = item.split('|')
            if (p.size != 3) continue
            val n = p[0].toIntOrNull() ?: continue
            // 空时刻视为无效：宁可让 UI 只显示节次号，也不显示空白的「—」
            if (p[1].isBlank() || p[2].isBlank()) continue
            out[n] = p[1] to p[2]
        }
        return out
    }

    fun setSectionTimes(map: Map<Int, Pair<String, String>>) {
        val acc = currentAccount() ?: return
        if (map.isEmpty()) return
        val text = map.entries.sortedBy { it.key }
            .joinToString(";") { "${it.key}|${it.value.first}|${it.value.second}" }
        prefs.edit().putString(key(acc, "section_times"), text).apply()
    }

    /** 清除当前账号的全部缓存 */
    fun clearCurrent() {
        val acc = currentAccount() ?: return
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith("$acc:") }.forEach(editor::remove)
        editor.apply()
    }

    /** 清除所有账号缓存（设置页「清理缓存」） */
    fun clearAll() {
        prefs.edit().clear().apply()
    }
}
