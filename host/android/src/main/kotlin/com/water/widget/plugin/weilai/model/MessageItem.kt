package com.water.widget.plugin.weilai.model

/**
 * 消息类型。
 *
 * ## 来源
 *
 * 反编译 `wlxy/app/enums/MessageEnum.dart`：枚举有 4 个成员，服务端用
 * 整数 `msgType` 标识，原 App 用 `MessageEnum.parse(int)` 转成枚举再取
 * 名称展示。**具体数值与名称的对应关系在 AOT 快照里已被内联，取不到
 * 可读的字符串常量**，因此这里不编造中文名，只保留原始数字与
 * 「未知」兜底。
 *
 * 界面上直接显示服务端返回的 `msgType`，不做猜测性翻译。
 */
enum class MessageType(val label: String) {
    /** 服务端未返回 msgType。 */
    UNSPECIFIED("未分类");

    companion object {
        /**
         * 从服务端整数转成类型。
         *
         * 目前只有 [UNSPECIFIED] 一个确定值；服务端给了数字时界面直接
         * 显示数字，不用枚举硬套 —— 这是「不猜」原则的落地。
         *
         * @param raw 服务端 `msgType`。
         */
        fun fromServer(raw: Int?): MessageType = UNSPECIFIED

        /**
         * 展示用名称。
         *
         * @param raw 服务端 `msgType`；null 或负数返回「未分类」。
         */
        fun labelOf(raw: Int?): String =
            if (raw == null || raw < 0) UNSPECIFIED.label else "类型 $raw"
    }
}

/**
 * 一条站内消息（文档 W12）。
 *
 * ## 字段来源（反编译 `MessageContentModel`）
 *
 * ```
 * context、createTime、createTimeDisplay、id、msgType、
 * readStatus、targetUrl、title
 * ```
 *
 * 注意三点，都是容易猜错的地方：
 *
 * 1. **正文叫 `context`，不是 `content`**（服务端拼写如此）。
 * 2. **已读状态叫 `readStatus`，不是 `isRead`**，且类型是 `int?`。
 * 3. **时间有 `createTime`（时间戳）与 `createTimeDisplay`（展示串）两个字段**，
 *    展示优先用后者，避免自己做时区转换出错。
 *
 * @param id 消息主键。
 * @param title 标题。
 * @param body 正文（服务端字段名 `context`）。
 * @param msgType 服务端消息类型整数，null 表示未返回。
 * @param readStatus 服务端已读状态整数，null 表示未返回。
 * @param targetUrl 点击跳转地址（本插件**不跟随**，仅展示与记录）。
 * @param createTime 创建时间戳。
 * @param createTimeDisplay 服务端给的展示时间串。
 */
data class MessageItem(
    val id: String,
    val title: String,
    val body: String,
    val msgType: Int?,
    val readStatus: Int?,
    val targetUrl: String?,
    val createTime: Long?,
    val createTimeDisplay: String?,
) {
    /**
     * 是否已读。
     *
     * `readStatus` 为 `null` 时**返回 null 而不是 false** —— 「不知道读没读」
     * 和「明确未读」是两件事，界面上不该给未知状态加未读红点。
     */
    val read: Boolean? get() = readStatus?.let { it != 0 }

    /** 类型展示名。 */
    val typeLabel: String get() = MessageType.labelOf(msgType)

    /** 时间展示：优先服务端串，其次时间戳换算，都没有就空。 */
    val timeText: String
        get() = createTimeDisplay?.takeIf { it.isNotBlank() }
            ?: createTime?.let { com.water.widget.plugin.weilai.util.TimeText.format(it) }
            ?: ""
}

/**
 * 按消息类型聚合的未读数。
 *
 * ## 来源
 *
 * `/message/client/searchCountForClient` 返回 `List<MessageModel>`，
 * 每项是 `{message: {...}, msgType: <int>, unReadCount: <int>}`。
 * 也就是说**未读数是按类型分条返回的，不是单个总数**。
 *
 * @param msgType 消息类型。
 * @param unreadCount 该类型未读数。
 */
data class UnreadBucket(
    val msgType: Int?,
    val unreadCount: Int,
)
