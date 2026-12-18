package com.water.widget.plugin.xiqueer.model

/** 已保存的宿主卡片 ID，供旧书签与独立模块路由兼容。 */
object CardIds {

    /** 账号 / 登录态卡片 */
    const val ACCOUNT = "xiqueer.account"

    /** 课表卡片 */
    const val TIMETABLE = "xiqueer.timetable"

    /** 考试安排卡片 */
    const val EXAM = "xiqueer.exam"

    /** 学业成绩卡片 */
    const val GRADES = "xiqueer.grades"

    /** 数据同步卡片 */
    const val SYNC = "xiqueer.sync"

    /** 本插件可能产出的全部卡片 id */
    val ALL: Set<String> = setOf(ACCOUNT, TIMETABLE, EXAM, GRADES, SYNC)
}

/** 点击卡片后要打开的页面。 */
enum class CardRoute {
    TIMETABLE,
    EXAM,
    GRADES,
    SETTINGS,
    SYNC,
}

object CardRoutes {

    /**
     * 卡片 id → 目标页。
     *
     * 返回 null 表示这个 id 不属于本插件（或宿主传来的未知值），
     * 调用方应留在首页而不是崩掉。
     */
    fun routeFor(id: String?): CardRoute? = when (id) {
        CardIds.ACCOUNT -> CardRoute.SETTINGS
        CardIds.TIMETABLE -> CardRoute.TIMETABLE
        CardIds.EXAM -> CardRoute.EXAM
        CardIds.GRADES -> CardRoute.GRADES
        CardIds.SYNC -> CardRoute.SYNC
        else -> null
    }
}
