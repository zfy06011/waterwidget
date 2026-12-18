package com.water.widget.plugin.daomeng.repository

import com.water.widget.plugin.daomeng.api.ApiClient
import com.water.widget.plugin.daomeng.api.ApiOutcome
import com.water.widget.plugin.daomeng.api.ContractStatus
import com.water.widget.plugin.daomeng.api.EndpointRegistry
import com.water.widget.plugin.daomeng.model.School
import org.json.JSONObject

/**
 * 学校列表仓库（DM-001 学校列表 / DM-002 学校搜索）。
 *
 * 这是**唯一一个匿名就能拿到真实业务数据**的接口，已实测：
 *
 * ```
 * POST https://apph5.5idream.net/apih5/school
 * Content-Type: application/x-www-form-urlencoded
 * （空 body）
 *
 * → {"code":"100","msg":null,"data":{"schoolList":[
 *      {"key":1,"value":"北京科技大学","openflag":"1","provincename":"北京市"}, ...]}}
 * ```
 *
 * 实测 3120 所、35 个省份；`openflag=="1"` 表示该校已开放（1497 所）。
 *
 * **注意**：该接口**忽略所有搜索参数**（试过 keyword / schoolName / title / key /
 * provincename，都返回全量），所以搜索（DM-002）必须在前端做子串过滤 ——
 * 这与 apph5 自己的实现一致（它也是 `list.filter(s => s.indexOf(kw) > -1)`）。
 */
class SchoolRepository(
    private val client: ApiClient = ApiClient()
) {

    @Volatile
    private var cache: List<School>? = null

    /** 拉取全量学校；成功后缓存。 */
    fun load(): ApiOutcome<List<School>> {
        cache?.let { return ApiOutcome.Ok(it) }

        val ep = EndpointRegistry.apph5School
        check(ep.status == ContractStatus.OBSERVED) {
            "学校列表接口尚未实测确认，禁止调用"
        }

        val outcome = client.call(
            com.water.widget.plugin.daomeng.api.ApiRequest(
                endpoint = ep,
                form = emptyMap()
            )
        )
        return when (outcome) {
            is ApiOutcome.Ok -> {
                val parsed = parse(outcome.value.rawBody)
                if (parsed == null) {
                    ApiOutcome.Malformed("schoolList 结构不符", outcome.value.rawBody.take(256))
                } else {
                    cache = parsed
                    ApiOutcome.Ok(parsed)
                }
            }
            is ApiOutcome.SessionExpired -> outcome
            is ApiOutcome.RiskControlled -> outcome
            is ApiOutcome.Transport -> outcome
            is ApiOutcome.Malformed -> outcome
            is ApiOutcome.Biz -> outcome
        }
    }

    /** 清缓存，用于手动刷新。 */
    fun invalidate() {
        cache = null
    }

    /**
     * 学校搜索（DM-002）：对已加载的全量列表做子串匹配。
     *
     * 与 apph5 前端同语义 —— 支持"清华"命中"清华大学"，也支持输入省份名。
     * 空关键词返回全部。
     */
    fun search(keyword: String?, source: List<School> = cache.orEmpty()): List<School> {
        val kw = keyword?.trim().orEmpty()
        if (kw.isEmpty()) return source
        return source.filter { school ->
            school.name.contains(kw, ignoreCase = true) ||
                (school.province?.contains(kw, ignoreCase = true) == true)
        }
    }

    /** 只保留已开放的学校（`openflag == "1"`）。 */
    fun openOnly(source: List<School> = cache.orEmpty()): List<School> =
        source.filter { it.open }

    companion object {
        /** 解析 `data.schoolList`。字段缺失时返回 null，不猜。 */
        fun parse(body: String): List<School>? {
            val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
            // code 可能是字符串或数字，统一比较
            val code = root.opt("code")?.toString()
            if (code != null && code != "100" && code != "0") return null

            val list = root.optJSONObject("data")?.optJSONArray("schoolList") ?: return null
            val out = ArrayList<School>(list.length())
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val id = item.optString("key", "")
                val name = item.optString("value", "")
                if (id.isBlank() || name.isBlank()) continue
                out += School(
                    id = id,
                    name = name,
                    province = item.optString("provincename", "").ifBlank { null },
                    // 实测 openflag 取值为 "1"（开放）与 "2"（未开放）
                    open = item.optString("openflag", "") == "1",
                    raw = mapOf(
                        "key" to id,
                        "value" to name,
                        "openflag" to item.optString("openflag", ""),
                        "provincename" to item.optString("provincename", "")
                    )
                )
            }
            return out
        }
    }
}
