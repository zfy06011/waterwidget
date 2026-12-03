package com.water.widget

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskMissionPlannerTest {
    @Test
    fun `合并双平台任务时保留任务来源 token`() {
        val main = JSONArray()
            .put(JSONObject().put("refId", "A").put("name", "支付宝任务").put("score", 10).put("limit", 1))
        val app = JSONArray()
            .put(JSONObject().put("refId", "B").put("name", "App任务").put("score", 20).put("limit", 1))

        val merged = TaskMissionPlanner.merge(main, app)

        assertEquals(2, merged.size)
        assertEquals(TaskPlatform.MAIN, merged[0].platform)
        assertEquals(TaskPlatform.APP, merged[1].platform)
    }

    @Test
    fun `生成可执行任务时过滤无积分借贷和已完成任务`() {
        val missions = listOf(
            PlannedMission("A", "观看广告", 10, 2, TaskPlatform.MAIN),
            PlannedMission("B", "免费权益领取", 20, 1, TaskPlatform.MAIN),
            PlannedMission("C", "无积分", 0, 1, TaskPlatform.APP),
            PlannedMission("D", "已完成", 30, 1, TaskPlatform.APP)
        )

        val work = TaskMissionPlanner.buildWork(missions, mapOf("A" to 1, "D" to 1))

        assertEquals(1, work.size)
        assertEquals("A", work[0].refId)
        assertEquals(1, work[0].total)
        assertEquals(TaskPlatform.MAIN, work[0].platform)
    }

    @Test
    fun `任务数量过多时限制本轮最多三十次`() {
        val missions = listOf(PlannedMission("A", "广告", 1, 50, TaskPlatform.MAIN))

        val work = TaskMissionPlanner.buildWork(missions, emptyMap())

        assertEquals(30, work.size)
        assertTrue(work.all { it.refId == "A" })
    }
    @Test
    fun serverLimitsTakePrecedenceOverMissionCntAndHandleCompletedSentinel() {
        val missions = TaskMissionPlanner.merge(JSONArray().put(JSONObject().put("refId", "a")
            .put("name", "广告").put("score", 10).put("limit", 5).put("cnt", 0)), null)
        for (count in listOf(5, -1)) {
            val data = JSONObject().put("accScoreRsp", JSONObject().put("totalScore", "100")
                .put("limits", JSONArray().put(JSONObject().put("refId", "a").put("limit", count))))
            assertTrue(TaskMissionPlanner.buildWork(missions, TaskMissionPlanner.progress(data).completed).isEmpty())
        }
    }

    @Test
    fun absentLimitsMeanNoPreviousCompletionsAsInOfficialClient() {
        val progress = TaskMissionPlanner.progress(JSONObject().put("accScoreRsp", JSONObject().put("totalScore", "100")))
        assertEquals(emptyMap<String, Int>(), progress.completed)
        assertEquals(100, progress.totalScore)
    }

    @Test(expected = IllegalArgumentException::class)
    fun malformedLimitsDoNotBecomeZeroCompletions() {
        TaskMissionPlanner.progress(JSONObject().put("accScoreRsp", JSONObject().put("limits", "invalid")))
    }

    @Test
    fun onlyVerifiedCumulativeIncreaseCountsAsPoints() {
        assertEquals(0, TaskMissionPlanner.verifiedIncrease(100, 100))
        assertEquals(15, TaskMissionPlanner.verifiedIncrease(100, 115))
        assertEquals(null, TaskMissionPlanner.verifiedIncrease(100, null))
        assertEquals(null, TaskMissionPlanner.verifiedIncrease(100, 99))
    }

    @Test
    fun staleWeekMaskFromPreviousWeekIsDiscarded() {
        // 2026-11-16 是周一；上一周的周日签到记录不能当成本周已签到（issue #33）
        val calendar = java.util.Calendar.getInstance()
        calendar.set(2026, java.util.Calendar.NOVEMBER, 16, 0, 5, 0)
        calendar.set(java.util.Calendar.MILLISECOND, 0)
        val mondayMorning = calendar.timeInMillis
        calendar.set(2026, java.util.Calendar.NOVEMBER, 15, 23, 50, 0)
        val sundayNight = calendar.timeInMillis

        assertEquals(0, TaskMissionPlanner.signWeekMask(0b1111111, sundayNight, mondayMorning))
        assertEquals(0b1111111, TaskMissionPlanner.signWeekMask(0b1111111, mondayMorning, mondayMorning))
        // 缺时间戳时不收紧，保持旧行为
        assertEquals(0b1111111, TaskMissionPlanner.signWeekMask(0b1111111, null, mondayMorning))
        assertEquals(0, TaskMissionPlanner.signWeekMask(0, mondayMorning, mondayMorning))
    }

    @Test
    fun weekStartIsMondayMidnight() {
        val calendar = java.util.Calendar.getInstance()
        calendar.set(2026, java.util.Calendar.NOVEMBER, 18, 15, 30, 0) // 周三
        val wednesday = calendar.timeInMillis
        val start = TaskMissionPlanner.weekStartMillis(wednesday)
        val check = java.util.Calendar.getInstance()
        check.timeInMillis = start
        assertEquals(java.util.Calendar.MONDAY, check.get(java.util.Calendar.DAY_OF_WEEK))
        assertEquals(0, check.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(0, check.get(java.util.Calendar.MINUTE))
        assertEquals(16, check.get(java.util.Calendar.DAY_OF_MONTH))
    }

    @Test
    fun progressExposesWeekMaskNormalizedForTheCurrentWeek() {
        // 不能用写死的日期：progress() 内部拿 System.currentTimeMillis() 判断归属周，
        // 硬编码「本周某天」在真实时间跨周后就会失效。改成相对当前时间构造，
        // 保证签名时刻确实落在本周内（周一 00:00 之后）。
        val signTime = System.currentTimeMillis() / 1000
        val data = JSONObject().put("accScoreRsp", JSONObject()
            .put("totalScore", "100")
            .put("daily", JSONObject().put("week", 0b1111111).put("ltime", signTime)))
        assertEquals(0b1111111, TaskMissionPlanner.progress(data).weekMask)
    }

}
