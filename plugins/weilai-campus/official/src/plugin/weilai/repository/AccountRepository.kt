package com.water.widget.plugin.weilai.repository

import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.model.DeviceType
import com.water.widget.plugin.weilai.model.DeviceType.Companion.toCategoryCode
import com.water.widget.plugin.weilai.model.CampusProfile
import com.water.widget.plugin.weilai.model.Wallet
import com.water.widget.plugin.weilai.util.Money
import org.json.JSONArray
import org.json.JSONObject

/**
 * 账号与校园。
 *
 * ## 实测确认的三件事
 *
 * 1. **校园不是"选择"出来的**，而是账号绑定：`/user/user/getByToken`
 *    返回 `bindSchoolId`（本账号是 `3`）与 `bindSchoolName`（山东女子学院）。
 *    服务端按账号归属返回设备，没有切换校园的接口。
 * 2. **余额也在用户信息里**：`walletBalance`、`walletCoin`、`walletBean`
 *    三个字段直接给出，不需要单独调钱包接口。
 *    `/user/wallet/getYktBalance` 需要校区 id，实测传什么参数都返回空串，
 *    对没有一卡通账户的学校无意义 —— 因此本插件用 `walletBalance`。
 * 3. **楼栋接口的参数名是 `categoryCode`**，不是 `catCode`。
 */
class AccountRepository(
    private val client: WeilaiApiClient,
) {

    /**
     * 拉取当前账号档案。
     *
     * @return 用户信息、绑定校园与钱包余额。
     */
    suspend fun profile(): WeilaiResult<CampusProfile> {
        return when (val result = client.post(WeilaiApi.CURRENT_USER)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> {
                val data = result.value.opt("data") as? JSONObject
                    ?: return WeilaiResult.Err(WeilaiError.Parse("用户信息为空"))
                WeilaiResult.Ok(parseProfile(data))
            }
        }
    }

    /**
     * 解析用户信息。
     *
     * 只取插件需要的字段；`deviceToken`、`authorizationCode` 等敏感字段
     * **不进入模型**，避免被误写进日志或缓存。
     *
     * @param data 服务端 `data` 对象。
     */
    internal fun parseProfile(data: JSONObject): CampusProfile {
        val balance = Money.yuanToMinor(data.opt("walletBalance"))
        return CampusProfile(
            userId = data.optString("originalUserId").ifBlank { data.optString("id") },
            nickname = data.optString("userNick"),
            phone = data.optString("phone"),
            schoolId = data.optString("bindSchoolId"),
            schoolName = data.optString("bindSchoolName"),
            isBound = data.optInt("isBindSchool", 0) == 1,
            wallet = Wallet(
                accountId = data.optString("id"),
                balanceMinor = balance,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    /**
     * 楼栋列表。
     * @param schoolId 学校 id，取自 [CampusProfile.schoolId]。
     * @param type 设备类型，用于推导 `categoryCode`。
     */
    suspend fun buildings(schoolId: String, type: DeviceType): WeilaiResult<List<NamedItem>> {
        if (schoolId.isBlank()) {
            return WeilaiResult.Err(WeilaiError.BadRequest("尚未绑定校园"))
        }
        val body = JSONObject()
            .put("schoolId", schoolId)
            .put("categoryCode", type.toCategoryCode())
        return when (val result = client.post(WeilaiApi.LIST_BUILD, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> WeilaiResult.Ok(parseNamed(result.value))
        }
    }

    /**
     * 楼层列表。
     * @param schoolId 学校 id。
     * @param buildingId 楼栋 id。
     * @param type 设备类型。
     */
    /**
     * 楼层列表。
     *
     * ## 参数名是 `parentId`，不是 `buildingId`
     *
     * 反编译 `ReqListFloorForClientModel` 确认楼层请求的字段是：
     * `parentId / schoolId / categoryCode / userReduceAmountRecordId`
     * —— 楼栋 id 通过 **`parentId`** 传，字段名里没有 `buildingId`。
     *
     * 早先传的是 `buildingId`，服务端拿不到 parentId，楼层列表一直为空，
     * 于是界面只能把楼栋和楼层平铺在一起，也就没法做「先楼栋、再楼层」的下钻。
     *
     * 来源：`wlxy/app/model/shareDevice/device/ReqDeviceModel.dart`。
     *
     * @param schoolId 学校 id。
     * @param buildingId 楼栋 id，作为 `parentId` 提交。
     * @param type 设备类型。
     */
    suspend fun floors(
        schoolId: String,
        buildingId: String,
        type: DeviceType,
    ): WeilaiResult<List<NamedItem>> {
        if (schoolId.isBlank() || buildingId.isBlank()) {
            return WeilaiResult.Err(WeilaiError.BadRequest("缺少学校或楼栋"))
        }
        val body = JSONObject()
            .put("schoolId", schoolId)
            .put("categoryCode", type.toCategoryCode())
            .put("parentId", buildingId)
        return when (val result = client.post(WeilaiApi.LIST_FLOOR, body)) {
            is WeilaiResult.Err -> result
            is WeilaiResult.Ok -> WeilaiResult.Ok(parseNamed(result.value))
        }
    }

    /**
     * 解析楼栋/楼层的区域结构。
     *
     * ## 真实字段名是 `areaName`（反编译确认）
     *
     * 原 App 的 `BuildForClientModal` / `FloorForClientModel` 两个模型
     * **都只有一个业务字段 `areaName`**，来自：
     * ```
     * wlxy/app/model/shareDevice/device/BuildForClientModal.dart
     * wlxy/app/model/shareDevice/device/FloorForClientModel.dart
     * ```
     * `fromJson` 读取的 key 是 `areaLvl / areaName / id / parentId / schoolId /
     * sortNum / status / remark / createBy / createTime / ...` —— **没有**
     * `buildingName`、`floorName`、`name`、`label`。
     *
     * 早先按 `buildingName → floorName → name → label` 的顺序找，四个全落空，
     * 于是回落到 `id`，界面上就可能出现类似 `1000000000000101` 的示例雪花 ID。
     * 现在把 `areaName` 提到最前面，旧字段保留作兼容。
     *
     * `areaLvl` 是层级（1 = 楼栋区、2 = 楼层），一并带出来供上层判断。
     *
     * @param response 完整响应。
     */
    internal fun parseNamed(response: JSONObject): List<NamedItem> {
        val array: JSONArray = response.opt("data") as? JSONArray ?: return emptyList()
        val out = ArrayList<NamedItem>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.opt("id")?.toString().orEmpty()
            if (id.isBlank()) continue
            val name = NAME_KEYS
                .map { item.optString(it) }
                .firstOrNull { it.isNotBlank() && it != "null" }
                .orEmpty()
            val level = (item.opt("areaLvl") as? Int)
                ?: item.optString("areaLvl").toIntOrNull()
            out.add(NamedItem(id = id, name = name.ifBlank { id }, level = level))
        }
        return out
    }

    /** 楼栋或楼层。 */
    data class NamedItem(
        val id: String,
        val name: String,
        /** `areaLvl`：1 = 楼栋区，2 = 楼层；null 表示服务端未给。 */
        val level: Int? = null,
    )

    private companion object {
        /**
         * 名称字段的候选顺序。
         *
         * `areaName` 放第一位是反编译确认的真实字段；后面三个是防御性兼容，
         * 万一服务端换了命名也不至于又显示成一串 ID。
         */
        val NAME_KEYS = listOf("areaName", "buildingName", "floorName", "name", "label")
    }
}
