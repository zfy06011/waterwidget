package com.water.widget.plugin.weilai

import com.water.widget.plugin.weilai.repository.AccountRepository
import com.water.widget.plugin.weilai.repository.DeviceRepository
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 楼栋 / 楼层 / 设备名称解析测试。
 *
 * ## 这些断言来自真机截图暴露的问题
 *
 * 楼栋筛选项可能显示成类似以下合成示例的 `1000000000000101`、`1000000000000102` 这种雪花 ID。
 * 根因是 `parseNamed` 按 `buildingName → floorName → name → label` 找名称，
 * 四个字段服务端都不返回，于是回落到 `id`。
 *
 * 反编译 `BuildForClientModal` / `FloorForClientModel` 确认：
 * **两个模型的业务字段只有 `areaName`**。
 */
class NamingTest {

    private fun account() = AccountRepository(
        com.water.widget.plugin.weilai.api.WeilaiApiClient(tokenProvider = { "t" }),
    )

    // ---- 楼栋 / 楼层 ----

    @Test
    fun `楼栋名称读 areaName 而不是回落到 id`() {
        val response = JSONObject().put(
            "data",
            JSONArray().put(
                JSONObject()
                    .put("id", "1000000000000101")
                    .put("areaName", "1号楼")
                    .put("areaLvl", 1)
                    .put("schoolId", 3),
            ),
        )
        val items = account().parseNamed(response)
        assertEquals(1, items.size)
        assertEquals("1号楼", items[0].name)
        assertEquals("1000000000000101", items[0].id)
        assertEquals(1, items[0].level)
    }

    @Test
    fun `多个楼栋都不出现雪花 id`() {
        val data = JSONArray()
        data.put(JSONObject().put("id", "1000000000000101").put("areaName", "1号楼"))
        data.put(JSONObject().put("id", "1000000000000102").put("areaName", "2号楼"))
        data.put(JSONObject().put("id", "1000000000000103").put("areaName", "3号楼"))
        val items = account().parseNamed(JSONObject().put("data", data))

        assertEquals(3, items.size)
        assertEquals(listOf("1号楼", "2号楼", "3号楼"), items.map { it.name })
        // 关键：不能有任何一项的名字还等于它自己的 id。
        items.forEach { assertTrue("名称不该回落到 id：${it.name}", it.name != it.id) }
    }

    @Test
    fun `楼层同样读 areaName`() {
        val response = JSONObject().put(
            "data",
            JSONArray().put(
                JSONObject().put("id", "7001").put("areaName", "3楼").put("areaLvl", 2),
            ),
        )
        val items = account().parseNamed(response)
        assertEquals("3楼", items[0].name)
        assertEquals(2, items[0].level)
    }

    @Test
    fun `areaName 为字面 null 时不采用`() {
        val response = JSONObject().put(
            "data",
            JSONArray().put(
                JSONObject().put("id", "7002").put("areaName", JSONObject.NULL),
            ),
        )
        val items = account().parseNamed(response)
        // 没有可用名称时才回落到 id，且不能是字符串 "null"。
        assertTrue(items[0].name != "null")
    }

    @Test
    fun `旧字段名仍然兼容`() {
        // 防御性兼容：万一服务端换命名，也不至于又显示成一串 ID。
        val response = JSONObject().put(
            "data",
            JSONArray().put(JSONObject().put("id", "1").put("buildingName", "A栋")),
        )
        assertEquals("A栋", account().parseNamed(response)[0].name)
    }

    // ---- 设备位置 ----

    private fun deviceRepo() = DeviceRepository(
        com.water.widget.plugin.weilai.api.WeilaiApiClient(tokenProvider = { "t" }),
    )

    @Test
    fun `设备位置优先用 addressDetailed`() {
        val raw = JSONObject()
            .put("id", "1")
            .put("deviceCode", "DEMO4001")
            .put("catCode", "C0001")
            .put("buildingName", "1号楼")
            .put("floorName", "3楼")
            .put("addressDetailed", "1号楼 · 3楼 · 洗衣房")
            .put("isOnline", 1)
            .put("isWorking", 0)
            .put("isAlarm", 0)
        val device = deviceRepo().parseDevice(raw)
        assertNotNull(device)
        assertEquals("1号楼 · 3楼 · 洗衣房", device!!.location)
        // 位置比自拼的更详细，主标题应能显示它。
        assertEquals("1号楼 · 3楼 · 洗衣房", device.name)
    }

    @Test
    fun `addressDetailed 缺失时退回自拼位置`() {
        val raw = JSONObject()
            .put("id", "2")
            .put("deviceCode", "DEMO4002")
            .put("catCode", "C0001")
            .put("buildingName", "1号楼")
            .put("floorName", "3楼")
            .put("isOnline", 1)
            .put("isWorking", 0)
            .put("isAlarm", 0)
        val device = deviceRepo().parseDevice(raw, roomName = "洗衣房")
        assertEquals("1号楼 · 3楼 · 洗衣房", device!!.location)
    }

    @Test
    fun `设备完全没有位置信息时 name 才退回编码`() {
        val raw = JSONObject()
            .put("id", "3")
            .put("deviceCode", "DEMO4003")
            .put("catCode", "C0001")
            .put("isOnline", 1)
            .put("isWorking", 0)
            .put("isAlarm", 0)
        val device = deviceRepo().parseDevice(raw)
        assertEquals("DEMO4003", device!!.name)
    }
}
