package com.water.widget.plugin.xiqueer.model

/**
 * 消息通知。
 *
 * 来源：`getPushMessageListNew`
 *   {"resultSet":[{"title":"[110907102]宏观经济学(090621-017)的停课信息",
 *                  "createtime":"2026-11-25 09:53:02","sublx":"third",...}]}
 */
data class Notice(
    val id: String,
    val title: String,
    /** 原始时间文本，如 "2026-11-25 09:53:02" */
    val time: String? = null,
    /** 分类：third / 系统 / 学校…，以服务端为准 */
    val category: String? = null,
    val content: String? = null,
    val isRead: Boolean = false,
    /** 用于排序的时间戳，解析失败为 0 */
    val timeMillis: Long = 0L
)
