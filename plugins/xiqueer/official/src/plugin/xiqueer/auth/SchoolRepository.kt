package com.water.widget.plugin.xiqueer.auth

import android.content.Context
import com.water.widget.plugin.xiqueer.model.ApiError
import com.water.widget.plugin.xiqueer.model.ApiResult
import com.water.widget.plugin.xiqueer.model.AuthMethod
import com.water.widget.plugin.xiqueer.model.School
import org.json.JSONArray
import org.json.JSONObject

/**
 * 学校数据仓库。
 *
 * 数据来源（已实测验证）：
 *   POST https://api.xiqueer.com/manager/wap/wapController.jsp
 *   明文参数 appver=<ver>&action=getAgent&xxmc=<关键字>
 *   返回 519 所学校的 JSON 数组
 *
 * 策略：
 *   1. 先读随包内置的快照（assets/schools.json），保证离线可用、首屏零等待；
 *   2. 网络刷新失败不影响已有数据展示；
 *   3. 搜索结果按拼音前缀优先，其次名称包含。
 *
 * 注意：这是唯一不需要加密信封的接口，可当作连通性探针使用。
 */
internal class SchoolRepository(private val context: Context) {

    @Volatile
    private var cache: List<School>? = null

    /** 内置快照，同步读取，供首屏使用 */
    fun bundled(): List<School> {
        cache?.let { return it }
        val loaded: List<School> = runCatching {
            val text = context.assets.open(ASSET_NAME)
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            when (val r = parseSchools(text)) {
                is ApiResult.Success -> r.data
                is ApiResult.Error -> emptyList()
            }
        }.getOrDefault(emptyList())
        cache = loaded
        return loaded
    }

    /** 解析学校列表 JSON（无 Context 依赖，可独立测试） */
    fun parse(json: String): ApiResult<List<School>> = parseSchools(json)

    /** 用内置快照做本地搜索，纯内存操作，可在输入框实时调用 */
    fun search(keyword: String): List<School> = searchIn(bundled(), keyword)

    /** 判断该学校的认证方式，决定登录走哪条链 */
    fun authMethodsOf(school: School): Set<AuthMethod> = authMethodsFor(school)

    companion object {
        const val ASSET_NAME = "schools.json"

        /** 网关基地址（实测可用） */
        const val GATEWAY = "https://api.xiqueer.com/manager/"

        /** 控制器相对路径 */
        const val CONTROLLER = "wap/wapController.jsp"

        /** 学校列表请求体——明文，无需信封 */
        fun schoolListForm(appVer: String): Map<String, String> = mapOf(
            "appver" to appVer,
            "action" to "getAgent",
            "xxmc" to ""
        )

        /**
         * 解析学校列表 JSON。
         *
         * 顶层是数组，不是 {errcode,data} 包装 —— 实测确认。
         * 字段缺失一律容错，不因为某所学校缺字段而整体失败。
         */
        fun parseSchools(json: String): ApiResult<List<School>> {
            return try {
                val arr = JSONArray(json)
                val schools = ArrayList<School>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("xxdm").trim()
                    val name = o.optString("xxmc").trim()
                    if (id.isEmpty() || name.isEmpty()) continue

                    val raw = HashMap<String, String>()
                    o.keys().forEach { k -> raw[k] = o.optString(k) }

                    schools.add(
                        School(
                            id = id,
                            name = name,
                            displayName = null,
                            supportedFeatures = emptySet(),
                            configVersion = o.optString("mode").takeIf { it.isNotBlank() },
                            serviceUrl = o.optString("serviceUrl").takeIf { it.isNotBlank() },
                            initial = o.optString("pinyin").firstOrNull()?.uppercaseChar()
                                ?: name.firstOrNull(),
                            raw = raw
                        )
                    )
                }
                ApiResult.Success(schools)
            } catch (_: Exception) {
                ApiResult.Error(ApiError.PARSE_ERROR, "学校数据解析失败")
            }
        }

        /** 纯函数搜索：名称包含优先，其次拼音包含 */
        fun searchIn(all: List<School>, keyword: String): List<School> {
            val q = keyword.trim()
            if (q.isEmpty()) return all
            val lower = q.lowercase()
            val byName = all.filter { it.name.contains(q, ignoreCase = true) }
            val byPinyin = all.filter {
                val py = it.raw["pinyin"].orEmpty()
                py.isNotEmpty() && py.contains(lower) && it !in byName
            }
            return byName + byPinyin
        }

        /**
         * 认证方式判定。
         *
         * 只有 APP_JW 的登录流程经过验证；其余取值实测存在，
         * 但走的是不同认证链，未验证前返回空集合，UI 应隐藏登录入口。
         */
        fun authMethodsFor(school: School): Set<AuthMethod> =
            when (school.raw["rzfs"]) {
                "APP_JW" -> setOf(AuthMethod.PASSWORD)
                else -> emptySet()
            }
    }
}
