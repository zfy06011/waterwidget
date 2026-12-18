package com.water.widget.plugin.xiqueer.api

import com.water.widget.plugin.xiqueer.model.ApiError
import com.water.widget.plugin.xiqueer.model.ApiResult
import com.water.widget.plugin.xiqueer.model.CalendarMonth
import com.water.widget.plugin.xiqueer.model.CalendarWeek
import com.water.widget.plugin.xiqueer.model.FreeClassroom
import com.water.widget.plugin.xiqueer.model.LevelExamScore
import com.water.widget.plugin.xiqueer.model.PlanCourse
import com.water.widget.plugin.xiqueer.model.PlanSemester
import com.water.widget.plugin.xiqueer.model.SchoolCalendar
import com.water.widget.plugin.xiqueer.model.SectionSchedule
import com.water.widget.plugin.xiqueer.model.TrainingPlan
import org.json.JSONArray
import org.json.JSONObject

/**
 * jwApi 端点客户端。
 *
 * 背景
 * ----
 * 校历、作息时间、空闲教室、等级考试这些 H5 功能**不走** `wapController.jsp`，
 * 而是走 `wap/jwApi.jsp`，且请求格式完全不同：
 *
 * ```
 * head[us]      当前 userid
 * head[version] 1.0.0
 * head[ct]      3
 * head[time]    10 位时间戳
 * head[sign]    空
 * sign          param=...&param2=...&xxdm=...
 * action        jw_apply
 * type          功能名（xlcx / zxsj / kxjs / djkscj ...）
 * step          子步骤（xnxq / detail）
 * ```
 *
 * 两个坑：
 *   1. 缺 `head[*]` → `{"err":"-1","msg":"非掌上功能"}`
 *   2. `sign` 里必须带 `xxdm`，否则查不到学校
 *
 * 响应是**明文 JSON**，不加密（与 wapController 不同）。
 */
internal class JwApiClient(private val gateway: GatewayClient) {

    /**
     * @param sign 形如 `param=...&param2=...&xxdm=...`
     */
    suspend fun call(
        serviceUrl: String,
        sign: String,
        type: String,
        step: String,
        extra: Map<String, String> = emptyMap(),
        user: String = ""
    ): ApiResult<String> {
        if (sign.isBlank()) {
            return ApiResult.Error(ApiError.NOT_IMPLEMENTED, "缺少会话签名，需重新登录")
        }
        val form = LinkedHashMap<String, String>()
        form["head[us]"] = user
        form["head[version]"] = "1.0.0"
        form["head[ct]"] = "3"
        form["head[time]"] = (System.currentTimeMillis() / 1000).toString()
        form["head[sign]"] = ""
        form["sign"] = sign
        form["action"] = "jw_apply"
        form["type"] = type
        form["step"] = step
        form.putAll(extra)

        return when (val r = gateway.postForm(serviceUrl, JW_PATH, form)) {
            is ApiResult.Error -> r
            is ApiResult.Success -> {
                val text = r.data.trim()
                when {
                    text.isEmpty() -> ApiResult.Error(ApiError.PARSE_ERROR, "服务端未返回数据")
                    text == "{}" -> ApiResult.Error(ApiError.FEATURE_DISABLED, "该校未开通此功能")
                    text.contains("\"err\"") -> {
                        val o = runCatching { JSONObject(text) }.getOrNull()
                        val msg = o?.optString("msg").orEmpty()
                        ApiResult.Error(
                            ApiError.FEATURE_DISABLED,
                            msg.ifBlank { "该功能不可用" }
                        )
                    }
                    else -> ApiResult.Success(text)
                }
            }
        }
    }

    companion object {
        const val JW_PATH = "wap/jwApi.jsp"
    }
}

/**
 * jwApi 各类响应的解析器。
 *
 * 全部基于真实响应结构（山东女子学院实测）。
 */
internal object JwParsers {

    /** 校历：`{"xqmb":[…],"resultSet":[{"ny":"2026年09月","data":[{"zc":"1","rq":[…]}]}]}` */
    fun calendar(text: String): ApiResult<SchoolCalendar> {
        val o = runCatching { JSONObject(text) }.getOrNull()
            ?: return ApiResult.Error(ApiError.PARSE_ERROR, "校历数据无法解析")

        val labels = ArrayList<String>()
        o.optJSONArray("xqmb")?.let { arr ->
            for (i in 0 until arr.length()) labels.add(arr.optString(i))
        }

        val months = ArrayList<CalendarMonth>()
        o.optJSONArray("resultSet")?.let { arr ->
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val weeks = ArrayList<CalendarWeek>()
                m.optJSONArray("data")?.let { ws ->
                    for (j in 0 until ws.length()) {
                        val w = ws.optJSONObject(j) ?: continue
                        val days = ArrayList<String>()
                        w.optJSONArray("rq")?.let { ds ->
                            for (k in 0 until ds.length()) days.add(ds.optString(k))
                        }
                        weeks.add(
                            CalendarWeek(
                                weekNo = w.optString("zc").toIntOrNull() ?: 0,
                                days = days
                            )
                        )
                    }
                }
                months.add(CalendarMonth(m.optString("ny"), weeks))
            }
        }
        return ApiResult.Success(SchoolCalendar(labels, months))
    }

    /** 作息：`{"zxsj":[{"dm":"01","lx":"第1节","sj":"08:30--09:15","bz":""}]}` */
    fun sectionTimes(text: String): ApiResult<List<SectionSchedule>> {
        val o = runCatching { JSONObject(text) }.getOrNull()
            ?: return ApiResult.Error(ApiError.PARSE_ERROR, "作息数据无法解析")
        val arr = o.optJSONArray("zxsj")
            ?: return ApiResult.Success(emptyList())

        val out = ArrayList<SectionSchedule>(arr.length())
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val raw = e.optString("sj")
            val range = SectionSchedule.parseRange(raw)
            out.add(
                SectionSchedule(
                    code = e.optString("dm"),
                    label = e.optString("lx"),
                    raw = raw,
                    start = range.first,
                    end = range.second,
                    note = e.optString("bz").takeIf { it.isNotBlank() }
                )
            )
        }
        return ApiResult.Success(out)
    }

    /** 空闲教室：`{"resultSet":[{"xq":"长清","jxl":"求实楼","js":"…","rl":"61","fjbh":"…"}]}` */
    fun freeClassrooms(text: String): ApiResult<List<FreeClassroom>> {
        val o = runCatching { JSONObject(text) }.getOrNull()
            ?: return ApiResult.Error(ApiError.PARSE_ERROR, "教室数据无法解析")
        val arr = o.optJSONArray("resultSet")
            ?: return ApiResult.Success(emptyList())

        val out = ArrayList<FreeClassroom>(arr.length())
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val name = e.optString("js")
            if (name.isBlank()) continue
            out.add(
                FreeClassroom(
                    campus = e.optString("xq").takeIf { it.isNotBlank() },
                    building = e.optString("jxl").takeIf { it.isNotBlank() },
                    name = name,
                    capacity = e.optString("rl").toIntOrNull(),
                    roomCode = e.optString("fjbh").takeIf { it.isNotBlank() }
                )
            )
        }
        return ApiResult.Success(out)
    }

    /** 等级考试：`{"resultSet":[{"lbmc":"大学英语","djmc":"CET-4","ksny":"2017年12月","zhcj":"366.00"}]}` */
    fun levelExamScores(text: String): ApiResult<List<LevelExamScore>> {
        val o = runCatching { JSONObject(text) }.getOrNull()
            ?: return ApiResult.Error(ApiError.PARSE_ERROR, "等级考试成绩无法解析")
        val arr = o.optJSONArray("resultSet")
            ?: return ApiResult.Success(emptyList())

        val out = ArrayList<LevelExamScore>(arr.length())
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val name = e.optString("djmc")
            if (name.isBlank()) continue
            out.add(
                LevelExamScore(
                    category = e.optString("lbmc").takeIf { it.isNotBlank() },
                    examName = name,
                    examMonth = e.optString("ksny").takeIf { it.isNotBlank() },
                    writtenScore = e.optString("llcj").takeIf { it.isNotBlank() },
                    practicalScore = e.optString("czcj").takeIf { it.isNotBlank() },
                    totalScore = e.optString("zhcj").takeIf { it.isNotBlank() }
                )
            )
        }
        return ApiResult.Success(out)
    }

    /**
     * 培养方案：`type=pyfa&step=list`
     *
     * ```json
     * {"resultSet":{"llkc":[{"xq":"2025-2026学年第一学期","kc":[{…}]}],
     *               "sjhj":[{"xq":"…","kc":[{…}]}]}}
     * ```
     *
     * 两个坑：
     *
     * 1. **`resultSet` 是对象不是数组**。校历/空闲教室/等级考试的 `resultSet`
     *    都是数组，照抄它们的解析器会安静地拿到空列表 —— 不报错，只是页面全空。
     *
     * 2. **`llkc`（理论课）与 `sjhj`（实践环节）字段名完全不同**：
     *
     *    | 含义 | 理论课 | 实践环节 |
     *    |---|---|---|
     *    | 名称 | `kcmc` | `hjmc` |
     *    | 类别 | `kclb` | `hjlb` |
     *    | 总学时 | `zxs`  | `zhs`  |
     *
     *    只有 `xf`（学分）、`khfs`（考核方式）、`fxbj` 是共用的。
     *    用同一套字段名去读 `sjhj`，结果是一条都解析不出来 —— 实践环节整块消失，
     *    而页面看起来「正常」（只是少了实践），最难发现的那种错。
     */
    fun trainingPlan(text: String): ApiResult<TrainingPlan> {
        val o = runCatching { JSONObject(text) }.getOrNull()
            ?: return ApiResult.Error(ApiError.PARSE_ERROR, "培养方案数据无法解析")

        val rs = o.optJSONObject("resultSet")
            ?: return ApiResult.Error(ApiError.PARSE_ERROR, "培养方案缺少 resultSet")

        return ApiResult.Success(
            TrainingPlan(
                semesters = parsePlanGroups(rs.optJSONArray("llkc"), practice = false),
                practices = parsePlanGroups(rs.optJSONArray("sjhj"), practice = true)
            )
        )
    }

    /**
     * `[{"xq":"学期名","kc":[…]}…]` → [PlanSemester]
     *
     * @param practice true 时按实践环节的字段名读（`hjmc`/`hjlb`/`zhs`）
     */
    private fun parsePlanGroups(arr: JSONArray?, practice: Boolean): List<PlanSemester> {
        if (arr == null || arr.length() == 0) return emptyList()
        val out = ArrayList<PlanSemester>(arr.length())
        for (i in 0 until arr.length()) {
            val g = arr.optJSONObject(i) ?: continue
            val name = g.optString("xq").ifBlank { "未标注学期" }
            val list = ArrayList<PlanCourse>()
            g.optJSONArray("kc")?.let { kc ->
                for (j in 0 until kc.length()) {
                    val c = kc.optJSONObject(j) ?: continue
                    val courseName = if (practice) {
                        c.optString("hjmc")
                    } else {
                        c.optString("kcmc")
                    }
                    // 没有名字的行是脏数据，跳过而不是塞一个空壳进列表
                    if (courseName.isBlank()) continue
                    list.add(
                        PlanCourse(
                            name = courseName,
                            credits = c.optString("xf").toDoubleOrNull(),
                            category = (if (practice) c.optString("hjlb") else c.optString("kclb"))
                                .takeIf { it.isNotBlank() },
                            assessMethod = c.optString("khfs").takeIf { it.isNotBlank() },
                            // 理论课是 zxs，实践环节是 zhs
                            totalHours = (if (practice) c.optString("zhs") else c.optString("zxs"))
                                .toIntOrNull(),
                            // 周学时与学时分解只有理论课才有
                            weeklyHours = if (practice) null else c.optString("zhxs").toIntOrNull(),
                            lectureHours = if (practice) null else c.optString("js").toIntOrNull(),
                            labHours = if (practice) null else c.optString("sy").toIntOrNull(),
                            computerHours = if (practice) null else c.optString("sj").toIntOrNull(),
                            otherHours = if (practice) null else c.optString("qt").toIntOrNull()
                        )
                    )
                }
            }
            // 空学期不展示：服务端会给没有课的学期回一个空 kc 数组
            if (list.isNotEmpty()) out.add(PlanSemester(name, list))
        }
        return out
    }
}
