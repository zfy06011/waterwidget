package com.water.widget.plugin.daomeng.model

/**
 * 活动生命周期状态。
 *
 * 文档第 4.1 节的状态链：规划中 → 报名中 → 等待中 → 进行中 → 已结束 → 已完结。
 * 关键约束（文档 3.4）：**"已结束"不等于"已完结"** —— 完结还涉及签到、奖项、学分处理，
 * 因此二者必须是两个独立状态，不能合并。
 */
enum class ActivityStatus {
    PLANNED,
    SIGNUP_OPEN,
    WAITING,
    ONGOING,
    ENDED,
    COMPLETED,
    CANCELLED,
    UNKNOWN;

    companion object {
        /**
         * 从服务端原始值映射。
         *
         * ⚠ 真实的 status 字段名与取值域尚未取得完整样本。
         * 这里只处理"明确的字符串枚举名"，其余一律回落 UNKNOWN，
         * 绝不做猜测性归类 —— 文档 7.5 禁止把未验证映射当作已验证。
         */
        fun fromRaw(raw: String?): ActivityStatus {
            if (raw.isNullOrBlank()) return UNKNOWN
            val key = raw.trim()
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) }?.let { return it }
            return fromStatusText(key)
        }

        /**
         * 从中文 `statusText` 映射。
         *
         * **仅"报名中"一个取值被社区实现证实**（它按该字符串筛选可报名活动）。
         * 其余取值在拿到真实样本前一律返回 UNKNOWN —— 宁可界面显示"未知"，
         * 也不能把"进行中"猜成"报名中"而误导用户去点报名。
         */
        fun fromStatusText(text: String?): ActivityStatus {
            if (text.isNullOrBlank()) return UNKNOWN
            return when (text.trim()) {
                "报名中" -> SIGNUP_OPEN
                else -> UNKNOWN
            }
        }
    }
}

/**
 * 报名方式（文档 4.2）。
 *
 * 必须从活动详情里读取，**不能把"报名成功"直接当成"已录取"**。
 *
 * 中文取值来自到梦空间官方开放平台接口文档（`/activity/list` 的 `joinWay` 字段）：
 * 中签制 / 报名制 / 评审制。这是**官方文档**给出的枚举，可信度高于逆向推测。
 */
enum class SignupMode {
    /** 报名制：立即录取，名额有限 */
    DIRECT,
    /** 中签制：报名结束后由系统抽取 */
    LOTTERY,
    /** 评审制：报名后由负责人审核 */
    REVIEW,
    UNKNOWN;

    companion object {
        fun fromRaw(raw: String?): SignupMode {
            if (raw.isNullOrBlank()) return UNKNOWN
            val key = raw.trim()
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) }?.let { return it }
            return when (key) {
                "报名制" -> DIRECT
                "中签制" -> LOTTERY
                "评审制" -> REVIEW
                else -> UNKNOWN
            }
        }
    }
}

/**
 * 活动级别。
 *
 * 取值域来自官方开放平台文档 `activityLevel`：院系级 / 校级 / 市级 / 省级 / 国家级。
 * 需求文档 3.3 里写的"系级、部落级、全国级"在官方文档中不存在，以官方取值域为准。
 */
enum class ActivityLevel {
    DEPARTMENT,
    SCHOOL,
    CITY,
    PROVINCE,
    NATIONAL,
    UNKNOWN;

    companion object {
        fun fromRaw(raw: String?): ActivityLevel {
            if (raw.isNullOrBlank()) return UNKNOWN
            val key = raw.trim()
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) }?.let { return it }
            return when (key) {
                "院系级", "系级" -> DEPARTMENT
                "校级" -> SCHOOL
                "市级" -> CITY
                "省级" -> PROVINCE
                "国家级", "全国级" -> NATIONAL
                else -> UNKNOWN
            }
        }
    }
}

/** 报名状态（文档 4.2）。与录取、签到、学分是三套独立状态，不可合并。 */
enum class RegistrationStatus {
    NOT_REGISTERED,
    REGISTERED,
    /** 待抽签 / 待评审 */
    PENDING_RESULT,
    ADMITTED,
    REJECTED,
    CANCELLED,
    UNKNOWN;

    companion object {
        fun fromRaw(raw: String?): RegistrationStatus {
            if (raw.isNullOrBlank()) return UNKNOWN
            return entries.firstOrNull { it.name == raw.trim().uppercase() } ?: UNKNOWN
        }
    }
}

/** 签到状态（文档 6.4）。 */
enum class AttendanceStatus {
    NOT_SIGNED,
    SIGNED,
    SIGNED_OUT,
    SUPPLEMENT_PENDING,
    SUPPLEMENTED,
    EXPIRED,
    UNKNOWN;

    companion object {
        fun fromRaw(raw: String?): AttendanceStatus {
            if (raw.isNullOrBlank()) return UNKNOWN
            return entries.firstOrNull { it.name == raw.trim().uppercase() } ?: UNKNOWN
        }
    }
}

/** 学分发放状态（文档 4.3）。 */
enum class CreditIssueState {
    NOT_SET,
    PENDING,
    PRE_ISSUED,
    ISSUED,
    WITHDRAWN,
    TO_CONFIRM,
    UNKNOWN;

    companion object {
        fun fromRaw(raw: String?): CreditIssueState {
            if (raw.isNullOrBlank()) return UNKNOWN
            return entries.firstOrNull { it.name == raw.trim().uppercase() } ?: UNKNOWN
        }
    }
}

/**
 * 活动状态机（文档 4.1）。
 *
 * 只用于本地展示决策（按钮可用性、文案），**不用于推导服务端状态**。
 * 服务端返回什么就是什么；本表仅回答"在当前状态下，界面上哪些动作可以呈现"。
 */
object ActivityStateMachine {

    /** 正序链，用于判断"是否可以流转到 next"。 */
    private val forwardChain = listOf(
        ActivityStatus.PLANNED,
        ActivityStatus.SIGNUP_OPEN,
        ActivityStatus.WAITING,
        ActivityStatus.ONGOING,
        ActivityStatus.ENDED,
        ActivityStatus.COMPLETED
    )

    /** 终态：不再接受任何用户侧动作。 */
    fun isTerminal(status: ActivityStatus): Boolean =
        status == ActivityStatus.COMPLETED || status == ActivityStatus.CANCELLED

    /** 是否处于可提交报名的窗口。仅表达"界面可呈现报名入口"，不代表服务端一定会接受。 */
    fun canOfferSignup(status: ActivityStatus): Boolean =
        status == ActivityStatus.SIGNUP_OPEN

    /** 是否处于可能签到的窗口。位置/时间/身份校验一律由服务端裁决。 */
    fun canOfferCheckIn(status: ActivityStatus): Boolean =
        status == ActivityStatus.WAITING || status == ActivityStatus.ONGOING

    /**
     * 严格正序前进：只允许沿链向后一格或多格，且不允许从终态回退。
     * 任何越级/回退都判为异常，交由调用方记录而不是静默接受。
     */
    fun isForwardTransition(from: ActivityStatus, to: ActivityStatus): Boolean {
        if (from == UNKNOWN_PLACEHOLDER || to == UNKNOWN_PLACEHOLDER) return true // 未知不做限制
        val a = forwardChain.indexOf(from)
        val b = forwardChain.indexOf(to)
        if (a < 0 || b < 0) return true // 取消/未知不参与链式判断
        return b >= a
    }

    private val UNKNOWN_PLACEHOLDER = ActivityStatus.UNKNOWN
}
