package com.water.widget.plugin.daomeng.model

/**
 * 数据模型。
 *
 * 设计原则（文档 8 节末）：**所有模型保留原始字段**，避免学校自定义字段丢失。
 * 因此每个模型都带 `raw: Map<String, String?>`，把服务端未识别的键原样留住。
 *
 * ⚠ 当前没有任何模型的字段名经过真实样本验证。`raw` 的存在正是为了让
 *    第一次拿到真实响应时，可以不改模型就把未知字段捞出来。
 */

/**
 * 学校。字段来自实测的 `/apih5/school` 响应：
 * `{"key":1,"value":"北京科技大学","openflag":"1","provincename":"北京市"}`。
 */
data class School(
    /** 学校 ID，对应响应里的 `key`（登录/报名时作 schoolId 用） */
    val id: String,
    /** 学校名称，对应 `value` */
    val name: String,
    /** 省份，对应 `provincename` */
    val province: String? = null,
    /** 是否开放，对应 `openflag == "1"`（实测还有取值 "2"） */
    val open: Boolean = true,
    /** 拼音，服务端未下发；保留供本地索引使用 */
    val pinyin: String? = null,
    val raw: Map<String, String?> = emptyMap()
)

data class StudentProfile(
    val userId: String?,
    val schoolId: String?,
    val studentNumber: String?,
    val name: String?,
    val college: String?,
    val major: String?,
    val className: String?,
    val avatar: String?,
    /** 服务端下发的统计字段，一律原样透传，不在客户端重算。 */
    val creditText: String? = null,
    val hourText: String? = null,
    val workHourText: String? = null,
    val raw: Map<String, String?> = emptyMap()
)

data class Activity(
    val id: String,
    val title: String,
    val cover: String? = null,
    val organizer: String? = null,
    val category: String? = null,
    val level: String? = null,
    val status: ActivityStatus = ActivityStatus.UNKNOWN,
    val signupStart: Long? = null,
    val signupEnd: Long? = null,
    val activityStart: Long? = null,
    val activityEnd: Long? = null,
    val location: String? = null,
    val signupMode: SignupMode = SignupMode.UNKNOWN,
    val raw: Map<String, String?> = emptyMap()
)

data class Registration(
    val activityId: String,
    val userId: String?,
    val registrationTime: Long? = null,
    val status: RegistrationStatus = RegistrationStatus.UNKNOWN,
    val attendanceStatus: AttendanceStatus = AttendanceStatus.UNKNOWN,
    val raw: Map<String, String?> = emptyMap()
)

data class Attendance(
    val activityId: String,
    val status: AttendanceStatus = AttendanceStatus.UNKNOWN,
    val signedAt: Long? = null,
    val signedOutAt: Long? = null,
    val message: String? = null,
    val raw: Map<String, String?> = emptyMap()
)

data class GrowthRecord(
    val id: String,
    val title: String,
    val category: String? = null,
    val description: String? = null,
    val eventTime: Long? = null,
    val creditValue: String? = null,
    val hourValue: String? = null,
    val awardName: String? = null,
    val status: String? = null,
    val raw: Map<String, String?> = emptyMap()
)

data class CreditSummary(
    val total: String? = null,
    val earned: String? = null,
    val byCategory: Map<String, String> = emptyMap(),
    val raw: Map<String, String?> = emptyMap()
)

data class Award(
    val id: String,
    val name: String,
    val activityName: String? = null,
    val level: String? = null,
    val awardedAt: Long? = null,
    val issueState: String? = null,
    val raw: Map<String, String?> = emptyMap()
)

data class Transcript(
    val id: String,
    val type: String? = null,
    val status: String? = null,
    val createdAt: Long? = null,
    val fileUrl: String? = null,
    val remark: String? = null,
    val raw: Map<String, String?> = emptyMap()
)

data class Message(
    val id: String,
    val title: String? = null,
    val body: String? = null,
    val createdAt: Long? = null,
    val read: Boolean? = null,
    val type: String? = null,
    val raw: Map<String, String?> = emptyMap()
)

data class Todo(
    val id: String,
    val title: String? = null,
    val category: String? = null,
    val status: String? = null,
    val raw: Map<String, String?> = emptyMap()
)

/**
 * 公开活动（`/public/activity/…`，匿名可达）。
 *
 * 与 [Activity] 分开建模的原因：这条链路的字段是**实测到的**，而 [Activity] 的字段
 * （组织者、级别、报名方式、地点……）一个都没有样本。硬塞进同一个模型，
 * 会让"没有的字段"和"有但没填的字段"混在一起，等于变相造假。
 *
 * 实测字段来源：
 * - 列表 `/public/activity/list` → `id`、`activityName`、`startDateStr`、`endDateStr`
 * - 详情 `/public/activity/detail` → 上面四个 + `activityCover`、`description`(HTML)、
 *   `activityAbstract`，部分活动另有 `activityType`
 *
 * 「部分活动有」的字段（当前只有 `activityType`）一律保留 null，不做补齐。
 */
data class PublicActivity(
    val id: String,
    val title: String,
    val cover: String? = null,
    /** 活动摘要（纯文本），详情接口才有 */
    val summary: String? = null,
    /** 活动说明（**HTML 原文**，未清洗；展示前由调用方决定怎么处理） */
    val descriptionHtml: String? = null,
    /** 服务端原样下发的时间字符串，如 `2026-11-23 00:00:00` */
    val startText: String? = null,
    val endText: String? = null,
    /** 由 [startText] 解析出的毫秒时间戳；解析不出就是 null，不做估算 */
    val startAt: Long? = null,
    val endAt: Long? = null,
    /** 实测只有部分活动下发（取值见过的有 `"1"`），取值域未知 */
    val type: String? = null,
    val raw: Map<String, String?> = emptyMap()
) {
    /**
     * 时间区间的展示文案。
     *
     * 直接拼服务端给的原始字符串，**不做时区换算、不重新格式化** ——
     * 这两个字段是服务端本地时间，本地按另一个时区重新渲染只会造出偏差。
     */
    val timeRange: String?
        get() = when {
            startText != null && endText != null -> "$startText  ~  $endText"
            startText != null -> "$startText 起"
            endText != null -> "至 $endText"
            else -> null
        }
}

/**
 * 一页公开活动。
 *
 * 分页语义来自实测的响应体：`page` 从 1 开始，`records` 是总条数，
 * `total` 是总页数（注意不是总条数）。
 */
data class PublicActivityPage(
    val items: List<PublicActivity>,
    val page: Int,
    val totalPages: Int,
    val totalRecords: Int,
    val pageSize: Int
) {
    val hasPrevious: Boolean get() = page > 1
    val hasNext: Boolean get() = page < totalPages
}
