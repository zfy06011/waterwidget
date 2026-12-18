package com.water.widget.plugin.weilai.repository

import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.model.MessageItem
import com.water.widget.plugin.weilai.model.UnreadBucket
import org.json.JSONArray
import org.json.JSONObject

/**
 * 消息中心（文档 W12）。
 *
 * ## 实测 / 反编译确认的四个接口
 *
 * ```
 * POST /message/client/searchMessagesForClient  {msgType, pageNo, pageSize}
 *   → data: {records: [MessageContentModel], total, current, pages, size, searchCount}
 *
 * POST /message/client/searchCountForClient     {}
 *   → data: [ {message: {...}, msgType, unReadCount} ]   ← 按类型分条
 *
 * POST /message/client/read                     {id}
 * POST /message/client/readAllByUserId          {}
 * ```
 *
 * ## 三个必须记住的字段陷阱
 *
 * 1. 正文是 **`context`**，不是 `content`。
 * 2. 已读是 **`readStatus`**（int?），不是 `isRead`（bool）。
 * 3. 未读数接口返回的是**按类型分的数组**，不是一个总数；
 *    总未读要把每项 `unReadCount` 累加。
 *
 * ## 消息为空时的处理
 *
 * 实测该账号 `records` 为空。空列表不等于"接口坏了"，两者在
 * [WeilaiResult] 层面已经分开：Ok(空) 与 Err 是不同分支。
 */
class MessageRepository(
    private val client: WeilaiApiClient,
) {

    /** 一页消息。 */
    data class Page(
        val messages: List<MessageItem>,
        val total: Int,
        val page: Int,
        val pages: Int,
    )

    /** 未读汇总。 */
    data class Unread(
        val buckets: List<UnreadBucket>,
        val total: Int,
    )

    /**
     * 分页查消息。
     *
     * @param page 从 1 开始。
     * @param pageSize 每页条数。
     * @param msgType 类型筛选；null 表示不筛（服务端 `ReqMessageItemModel`
     *   的 `msgType` 是 int，原 App 传具体类型；这里不传则服务端按默认处理）。
     */
    suspend fun page(
        page: Int = 1,
        pageSize: Int = 20,
        msgType: Int? = null,
    ): WeilaiResult<Page> {
        val body = JSONObject()
            .put("pageNo", page.coerceAtLeast(1))
            .put("pageSize", pageSize.coerceIn(1, 100))
        if (msgType != null) body.put("msgType", msgType)

        return when (val result = client.post(WeilaiApi.MESSAGES, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> {
                val data = result.value.opt("data") as? JSONObject
                    ?: return WeilaiResult.Err(WeilaiError.Parse("消息响应里没有 data"))
                val records = data.optJSONArray("records") ?: JSONArray()
                val messages = ArrayList<MessageItem>(records.length())
                for (index in 0 until records.length()) {
                    val raw = records.optJSONObject(index) ?: continue
                    parseMessage(raw)?.let(messages::add)
                }
                WeilaiResult.Ok(
                    Page(
                        messages = messages,
                        total = data.optInt("total", messages.size),
                        page = data.optInt("current", page),
                        pages = data.optInt("pages", 1),
                    ),
                )
            }
        }
    }

    /**
     * 查未读数。
     *
     * 返回按类型分的桶 + 总未读。`data` 不是数组时返回总数为 0 的空结果
     * 而不是报错 —— 空数组本身就是合法响应（实测该账号即如此）。
     */
    suspend fun unread(): WeilaiResult<Unread> {
        return when (val result = client.post(WeilaiApi.MESSAGE_COUNT)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> {
                val data = result.value.opt("data")
                val buckets = ArrayList<UnreadBucket>()
                if (data is JSONArray) {
                    for (index in 0 until data.length()) {
                        val raw = data.optJSONObject(index) ?: continue
                        buckets.add(
                            UnreadBucket(
                                msgType = (raw.opt("msgType") as? Number)?.toInt(),
                                unreadCount = (raw.opt("unReadCount") as? Number)?.toInt() ?: 0,
                            ),
                        )
                    }
                }
                WeilaiResult.Ok(
                    Unread(
                        buckets = buckets,
                        // 总未读 = 各类型累加，**不是**取第一个。
                        total = buckets.sumOf { it.unreadCount.coerceAtLeast(0) },
                    ),
                )
            }
        }
    }

    /**
     * 标记单条已读。
     * @param id 消息主键。
     */
    suspend fun markRead(id: String): WeilaiResult<Unit> {
        if (id.isBlank()) return WeilaiResult.Err(WeilaiError.BadRequest("消息 id 为空"))
        val body = JSONObject().put("id", id)
        return when (val result = client.post(WeilaiApi.MESSAGE_READ, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> WeilaiResult.Ok(Unit)
        }
    }

    /** 全部标记已读。 */
    suspend fun markAllRead(): WeilaiResult<Unit> {
        return when (val result = client.post(WeilaiApi.MESSAGE_READ_ALL)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> WeilaiResult.Ok(Unit)
        }
    }

    /**
     * 解析一条消息。
     *
     * 字段名严格按 `MessageContentModel`：`context` / `readStatus` /
     * `createTime` / `createTimeDisplay` / `targetUrl` / `msgType` / `title` / `id`。
     *
     * 兼容处理：老版本或别处可能把正文放在 `content`，这里做兜底读取，
     * **但优先 `context`**，因为反编译确认的字段名是 `context`。
     *
     * @param raw 服务端单条消息。
     * @return 消息；缺主键时返回 null（无法定位的消息不展示）。
     */
    internal fun parseMessage(raw: JSONObject): MessageItem? {
        val id = raw.opt("id")?.toString().orEmpty()
        if (id.isBlank() || id == "null") return null

        val body = raw.optString("context").ifBlank { raw.optString("content") }
        return MessageItem(
            id = id,
            title = raw.optString("title").ifBlank { "无标题" },
            body = body,
            msgType = (raw.opt("msgType") as? Number)?.toInt(),
            readStatus = (raw.opt("readStatus") as? Number)?.toInt(),
            targetUrl = raw.optString("targetUrl").ifBlank { null },
            createTime = raw.optLong("createTime", 0L).takeIf { it > 0L },
            createTimeDisplay = raw.optString("createTimeDisplay").ifBlank { null },
        )
    }
}
