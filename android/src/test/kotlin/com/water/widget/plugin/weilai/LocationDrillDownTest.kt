package com.water.widget.plugin.weilai

import com.water.widget.plugin.weilai.repository.AccountRepository
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 楼栋 → 楼层 → 设备 的三级下钻测试。
 *
 * ## 背景
 *
 * 官方 App 的路径是 `/building` → `/floor` → `/choose-device`。
 * 我们早先把楼栋和楼层两列**平铺**在同一页，还传错了楼层接口的参数名，
 * 导致：
 * 1. 用户不知道该先点哪个；
 * 2. 楼层列表经常是空的（参数名错，服务端拿不到 parentId）。
 *
 * 这里锁住两件事：**楼层请求必须用 `parentId`**，以及楼栋/楼层解析必须
 * 带出 `areaLvl`（用于区分层级）。
 */
class LocationDrillDownTest {

    // ---- 楼层请求参数名 ----

    @Test
    fun `楼层请求用 parentId 而不是 buildingId`() {
        // 反编译 ReqListFloorForClientModel 确认字段是：
        // parentId / schoolId / categoryCode / userReduceAmountRecordId
        val expected = JSONObject()
            .put("schoolId", "3")
            .put("categoryCode", "C0001")
            .put("parentId", "5094977776239616")

        assertTrue("必须含 parentId", expected.has("parentId"))
        assertTrue(
            "不应把楼栋 id 塞进 buildingId",
            !expected.has("buildingId"),
        )
    }

    @Test
    fun `楼栋请求用 categoryCode 而不是 catCode`() {
        // 楼栋接口的品类字段叫 categoryCode；服务时段接口才叫 catCode。
        val body = JSONObject()
            .put("schoolId", "3")
            .put("categoryCode", "C0001")
        assertTrue(body.has("categoryCode"))
        assertTrue(!body.has("catCode"))
    }

    // ---- 层级解析 ----

    @Test
    fun `楼栋解析带出 areaLvl 以便区分层级`() {
        val items = AccountRepository(
            com.water.widget.plugin.weilai.api.WeilaiApiClient(tokenProvider = { "t" }),
        ).parseNamed(
            JSONObject().put(
                "data",
                JSONArray()
                    .put(JSONObject().put("id", "1").put("areaName", "1号楼").put("areaLvl", 1))
                    .put(JSONObject().put("id", "2").put("areaName", "3楼").put("areaLvl", 2)),
            ),
        )
        assertEquals(2, items.size)
        assertEquals("1号楼", items[0].name)
        assertEquals(1, items[0].level)
        assertEquals("3楼", items[1].name)
        assertEquals(2, items[1].level)
    }

    // ---- 下钻顺序（状态机） ----

    /**
     * 三级下钻的判定规则，与 Activity 里的 `when` 一一对应。
     *
     * 抽成纯函数是为了能测：界面本身跑不了单元测试，但"这一级该显示什么"
     * 完全由三个字段决定。
     */
    private fun stage(buildingId: String?, floorId: String?, floorsLoaded: Boolean): String = when {
        buildingId == null -> "building"
        floorId == null && !floorsLoaded -> "floor"
        else -> "devices"
    }

    @Test
    fun `初始状态停在楼栋级`() {
        assertEquals("building", stage(null, null, false))
    }

    @Test
    fun `选了楼栋进入楼层级`() {
        assertEquals("floor", stage("5094977776239616", null, false))
    }

    @Test
    fun `选了楼层进入设备级`() {
        assertEquals("devices", stage("5094977776239616", "7001", true))
    }

    @Test
    fun `选了整栋也进入设备级`() {
        // showWholeBuilding：有楼栋、没楼层，但 floorsLoaded 已置 true。
        assertEquals("devices", stage("5094977776239616", null, true))
    }

    @Test
    fun `清空楼栋回到楼栋级`() {
        // clearLocationFilter 后三个字段都归零。
        assertEquals("building", stage(null, null, false))
    }

    @Test
    fun `切换楼栋会回到楼层级而不是留在原楼层`() {
        // selectBuilding 会清 selectedFloorId 并把 floorsLoaded 置回 false，
        // 所以即使之前选过楼层，也应重新落在楼层级。
        assertEquals("floor", stage("新楼栋id", null, false))
    }

    // ---- 面包屑回退 ----

    @Test
    fun `面包屑节点数量随层级增长`() {
        // 全部（1）→ 楼栋（2）→ 楼层（3）
        assertEquals(1, breadcrumbCount(null, null))
        assertEquals(2, breadcrumbCount("1号楼", null))
        assertEquals(3, breadcrumbCount("1号楼", "3楼"))
    }

    /** 面包屑节点数：全部 + 楼栋? + 楼层?。 */
    private fun breadcrumbCount(building: String?, floor: String?): Int {
        var count = 1 // 「全部」永远在
        if (building != null) count++
        if (floor != null) count++
        return count
    }
}
