package com.water.widget.plugin.xiqueer

import android.content.Context
import com.water.widget.plugin.xiqueer.auth.SessionManager
import com.water.widget.plugin.xiqueer.model.CardIds
import com.water.widget.plugin.xiqueer.model.LoginState
import com.water.widget.plugin.xiqueer.storage.CacheStore
import com.water.widget.plugin.xiqueer.storage.SecureStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * 首页卡片生成器。
 *
 * 硬性约束：
 *   1. 运行在 Binder 线程，宿主有超时限制 → 只读本地缓存，绝不联网。
 *   2. 响应总长 ≤ 64KB，卡片数 ≤ 20。
 *   3. 宿主只解析 id / title / body，所以状态信息必须压缩进 body 文本。
 *
 * 设计取舍：
 *   未登录或会话失效时，卡片如实显示状态与下一步动作，
 *   而不是伪造「4 节课」这类看起来正常的假数据。
 */
internal class CardProvider(private val context: Context) {

    fun buildCards(): String {
        val cards = JSONArray()

        val session = SessionManager(SecureStore(context))
        val snapshot = session.currentSession()
        val state = session.currentState()

        when (state) {
            LoginState.LOGGED_OUT -> {
                cards.put(card(CardIds.ACCOUNT, "喜鹊儿", "未登录 · 点击进入选择学校并登录"))
                return wrap(cards)
            }

            LoginState.EXPIRED -> {
                cards.put(card(CardIds.ACCOUNT, "喜鹊儿", "会话已失效 · 需要重新登录"))
                return wrap(cards)
            }

            else -> {
                if (snapshot == null) {
                    cards.put(card(CardIds.ACCOUNT, "喜鹊儿", "会话数据缺失 · 请重新登录"))
                    return wrap(cards)
                }
                // 学校网关地址缺失时，后续业务请求无法构造，必须如实提示
                if (snapshot.serviceUrl.isNullOrBlank()) {
                    cards.put(
                        card(CardIds.ACCOUNT, "喜鹊儿",
                            "已登录 · 未获取到学校服务地址，业务暂不可用")
                    )
                    return wrap(cards)
                }
            }
        }

        // 已登录：读取缓存生成业务卡片
        val cache = CacheStore(context)

        cards.put(
            card(CardIds.ACCOUNT, "喜鹊儿", "已登录 · 账号设置")
        )

        cards.put(timetableCard(cache))
        cards.put(examCard(cache))
        cards.put(gradeCard(cache))

        val syncedAt = cache.lastSyncedAt()
        cards.put(
            card(
                CardIds.SYNC, "数据同步",
                if (syncedAt > 0) "上次同步 ${formatTime(syncedAt)}" else "尚未同步过数据"
            )
        )

        return wrap(cards)
    }

    private fun timetableCard(cache: CacheStore): JSONObject {
        val todayCount = cache.todayCourseCount()
        return if (todayCount < 0) {
            card(CardIds.TIMETABLE, "我的课表", "尚未同步 · 进入插件查看")
        } else if (todayCount == 0) {
            card(CardIds.TIMETABLE, "我的课表", "今天没有课")
        } else {
            card(CardIds.TIMETABLE, "我的课表", "今天 $todayCount 节")
        }
    }

    private fun examCard(cache: CacheStore): JSONObject {
        val upcoming = cache.upcomingExamCount()
        return if (upcoming < 0) {
            card(CardIds.EXAM, "考试安排", "尚未同步 · 进入插件查看")
        } else if (upcoming == 0) {
            card(CardIds.EXAM, "考试安排", "近期没有考试")
        } else {
            card(CardIds.EXAM, "考试安排", "近期 $upcoming 场")
        }
    }

    private fun gradeCard(cache: CacheStore): JSONObject {
        val summary = cache.gradeSummaryText()
        return card(CardIds.GRADES, "学业成绩", summary ?: "尚未同步 · 进入插件查看")
    }

    private fun card(id: String, title: String, body: String): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        // body 截断，避免触发宿主 64KB 上限
        put("body", body.take(200))
    }

    private fun wrap(cards: JSONArray): String =
        JSONObject().put("cards", cards).toString()

    private fun formatTime(millis: Long): String {
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
        return fmt.format(java.util.Date(millis))
    }
}
