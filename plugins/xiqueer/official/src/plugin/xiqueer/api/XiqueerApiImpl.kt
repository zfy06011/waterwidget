package com.water.widget.plugin.xiqueer.api

import com.water.widget.BuildConfig
import com.water.widget.plugin.xiqueer.model.ApiError
import com.water.widget.plugin.xiqueer.model.ApiResult
import com.water.widget.plugin.xiqueer.model.AuthMethod
import com.water.widget.plugin.xiqueer.model.Course
import com.water.widget.plugin.xiqueer.model.Exam
import com.water.widget.plugin.xiqueer.model.ExamStatus
import com.water.widget.plugin.xiqueer.model.Grade
import com.water.widget.plugin.xiqueer.model.PassStatus
import com.water.widget.plugin.xiqueer.model.School
import com.water.widget.plugin.xiqueer.model.Semester
import com.water.widget.plugin.xiqueer.model.StudentProfile
import com.water.widget.plugin.xiqueer.model.WeekParser
import com.water.widget.plugin.xiqueer.model.AttendanceRecord
import com.water.widget.plugin.xiqueer.model.CheckinState
import com.water.widget.plugin.xiqueer.model.CheckinSubmitResult
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 喜鹊儿协议的真实实现。
 *
 * 所有 action 名、参数顺序、响应结构都经过**真实账号验证**：
 * 学校 山东女子学院（xxdm=51799），2026-11-30。
 * 详见 docs/api/已打通接口.md。
 *
 * 安全边界：
 *   - 只做「读」，不实现任何写操作（选课、退课、评教等）
 *   - 不保存明文密码，密码仅在 login() 调用瞬间存在于内存
 *   - 日志不含 token / 密码 / 响应正文
 */
internal class XiqueerApiImpl(
    private val gateway: GatewayClient,
    private val session: SessionHolder
) {

    /** 当前会话（登录后由外部注入） */
    interface SessionHolder {
        fun token(): String
        fun userId(): String
        fun uuid(): String
        fun userType(): String
        fun serviceUrl(): String?
        fun save(
            token: String, userId: String, uuid: String,
            userType: String, serviceUrl: String?
        )
    }

    // ---------- 学校列表（唯一免加密的接口）----------

    suspend fun getSchools(): ApiResult<List<School>> {
        val url = DEFAULT_SERVICE.trimEnd('/') + "/" + CONTROLLER
        val text = gateway.postForm(
            DEFAULT_SERVICE, CONTROLLER,
            mapOf(
                "appver" to EnvelopeEncoder.APP_VER,
                "action" to "getAgent",
                "xxmc" to ""
            )
        )
        return when (text) {
            is ApiResult.Success -> SchoolRepositorySupport.parse(text.data)
            is ApiResult.Error -> text
        }
    }

    // ---------- 登录 ----------

    suspend fun login(
        schoolId: String,
        loginId: String,
        password: CharArray,
        deviceModel: String = "Android",
        osVersion: String = "11",
        expectedUserId: String? = null
    ): ApiResult<LoginOutcome> {
        val pwd = String(password)
        val payload = listOf(
            "loginId=$loginId",
            "xxdm=$schoolId",
            "pwd=${EnvelopeEncoder.urlEscape(pwd)}",
            "pwdsfzm=1",
            "action=getLoginInfoNew",
            "zddl=1",
            "isky=1",
            "sjbz=",
            "sswl=",
            "sjxh=$deviceModel",
            "os=android",
            "xtbb=$osVersion",
            "loginmode=0",
            "appver=${EnvelopeEncoder.APP_VER}"
        ).joinToString("&")
        return callAt(DEFAULT_SERVICE, payload, token = "00000").let { r ->
            when (r) {
                is ApiResult.Error -> r
                is ApiResult.Success -> parseLogin(r.data, schoolId, expectedUserId)
            }
        }
    }

    internal fun parseLogin(
        text: String,
        requestedSchoolId: String,
        expectedUserId: String?
    ): ApiResult<LoginOutcome> {
        val o = jsonOf(text) ?: return ApiResult.Error(
            ApiError.PARSE_ERROR, "登录响应无法解析"
        )
        val flag = o.optString("flag")
        if (flag != "0") {
            return ApiResult.Error(
                ApiError.ACCESS_DENIED,
                loginMessage(flag, o.optString("msg"))
            )
        }
        val token = o.optString("token")
        if (token.isBlank() || token == "null") {
            return ApiResult.Error(ApiError.PARSE_ERROR, "服务端未返回 token")
        }
        val serviceUrl = o.optString("serviceurl").takeIf { it.isNotBlank() && it != "null" }
        val userId = o.optString("userid")
        if (userId.isBlank() || userId == "null") {
            return ApiResult.Error(ApiError.PARSE_ERROR, "登录响应缺少账号标识")
        }
        if (expectedUserId != null && userId != expectedUserId) {
            return ApiResult.Error(ApiError.ACCESS_DENIED, "自动续期账号与当前账号不一致，请重新登录")
        }
        session.save(
            token = token,
            userId = userId,
            uuid = o.optString("uuid"),
            userType = o.optString("usertype").ifBlank { "STU" },
            serviceUrl = serviceUrl
        )
        // 缓存姓名/学校名，供首页直接展示（重启插件后仍有效）
        cacheLoginJson(o)
        return ApiResult.Success(
            LoginOutcome(
                token = token,
                userId = userId,
                uuid = o.optString("uuid"),
                userType = o.optString("usertype").ifBlank { "STU" },
                schoolId = o.optString("xxdm").ifBlank { requestedSchoolId },
                serviceUrl = serviceUrl,
                raw = o.toStringMap()
            )
        )
    }

    /** 登录响应里的 flag 语义（社区 + 实测） */
    private fun loginMessage(flag: String, msg: String): String = when (flag) {
        "1" -> "用户名或密码错误"
        "-99" -> "签名或版本校验未通过"
        "2" -> "服务器异常"
        "3" -> "账号已锁定"
        else -> msg.ifBlank { "登录失败（flag=$flag）" }
    }

    // ---------- 个人信息 ----------

    /**
     * 个人信息。
     *
     * 优先用登录响应里缓存的那份；插件重启后就没了，
     * 此时回落到会话里保存的 userId / userType，
     * 并标出 schoolName 为 null（UI 会省略该行）。
     *
     * 不为了姓名再去打一次网络请求 —— 首页应该秒开。
     */
    fun getProfile(): ApiResult<StudentProfile> {
        val o = lastLoginJson
        if (o != null) {
            return ApiResult.Success(
                StudentProfile(
                    userId = o.optString("userid"),
                    studentNo = o.optString("xqdlzh").takeIf { it.isNotBlank() },
                    name = o.optString("xm").takeIf { it.isNotBlank() },
                    schoolId = o.optString("xxdm"),
                    schoolName = o.optString("xxmc").takeIf { it.isNotBlank() },
                    userType = o.optString("usertype").takeIf { it.isNotBlank() },
                    raw = o.toStringMap()
                )
            )
        }
        val uid = session.userId()
        if (uid.isBlank()) {
            return ApiResult.Error(ApiError.AUTH_EXPIRED, "尚未登录，请重新登录")
        }
        return ApiResult.Success(
            StudentProfile(
                userId = uid,
                studentNo = uid.substringAfter('_', "").takeIf { it.isNotBlank() },
                name = null,
                schoolId = uid.substringBefore('_', ""),
                schoolName = null,
                userType = session.userType(),
                raw = emptyMap()
            )
        )
    }

    /** 从登录响应里把身份写进会话，供 getProfile 兜底 */
    fun cacheLoginJson(o: JSONObject?) {
        lastLoginJson = o
    }

    // ---------- 学期 ----------

    internal fun semesterRequest(): String = "action=getXtgn&step=xnxq".withIdentity()

    suspend fun getSemesters(): ApiResult<List<Semester>> {
        val r = call(semesterRequest())
        return when (r) {
            is ApiResult.Error -> r
            is ApiResult.Success -> parseSemesters(r.data)
        }
    }

    private fun JSONObject.field(key: String) = optString(key).trim().takeUnless { it.isBlank() || it == "null" }

    internal fun parseSemesters(text: String): ApiResult<List<Semester>> {
        val root = jsonOf(text) ?: return errParse()
        val arr = root.optJSONArray("xnxq") ?: root.optJSONObject("data")?.optJSONArray("xnxq")
            ?: return ApiResult.Success(emptyList())
        val terms = linkedMapOf<String, Semester>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.field("dm")?.takeIf { it.length <= 64 && it.none { c -> c in "&=?#" || c.isISOControl() } } ?: continue
            val current = item.field("dqxq") in setOf("1","true") || root.field("dqxq") == id
            if (current || id !in terms) terms[id] = Semester(id, item.field("mc") ?: id,
                termIndex=id.lastOrNull()?.digitToIntOrNull(), isCurrent=current)
        }
        return ApiResult.Success(terms.values.toList())
    }

    // ---------- 课表 ----------

    /**
     * 课表响应里的周次元信息。
     *
     * ⚠️ 两个字段的语义都是**实测校正过的**，与直觉不同：
     *
     * ```
     * week=0  → zc="00"  qssj="2026-09-07"
     * week=1  → zc="01"  qssj="2026-09-14"   ← 每周的周一，不是学期首日
     * week=12 → zc="12"  qssj="2026-11-30"
     * ```
     *
     * - `zc` **不是「当前周」**，而是「本次请求的周次」补零。
     *   之前把它当当前周显示，直接导致「本周」跳到第 0 周。
     * - `qssj` 是**该周周一**，不是学期起始日。
     *   想算当前周要用 `week=1` 那次的 `qssj`。
     *
     * 所以 `currentWeek` 必须由调用方传入请求的周次，
     * 或者用 `week=1` 的 `qssj` 与今天算出，不能读 `zc`。
     */
    data class TimetableMeta(
        /** 本次请求的周次（来自请求参数，不是 zc 字段） */
        val currentWeek: Int?,
        val maxWeek: Int?,
        /** 该周周一，形如 2026-11-30 */
        val weekStart: String? = null,
    )

    /** One immutable result: courses and metadata are produced by the same response. */
    data class TimetableSnapshot(
        val courses: List<Course>,
        val meta: TimetableMeta,
        val isCurrentWeek: Boolean,
    )

    /** Compatibility only; never use this shared value to label a specific request. */
    @Volatile
    var lastTimetableMeta: TimetableMeta? = null
        private set

    /**
     * 学期起始日（第 1 周周一）缓存。
     *
     * 三个必须处理的问题：
     *
     * 1. **只缓存成功结果**。之前把失败也写进缓存（值为 null），
     *    之后 `containsKey` 命中就永远回落到第 1 周，即使登录已恢复。
     * 2. **并发保护**。卡片后台刷新与课表页会并行进来，
     *    裸 HashMap 在 IO 线程上读写不安全，还会重复探测。
     * 3. **跨校复用**。键里带学校代码，否则换校后两校学期 id 相同时
     *    会拿到前一所学校的起日。
     */
    private val semesterStartCache = HashMap<String, String>()
    private val startMutex = Mutex()

    /**
     * 取某一周课表。
     *
     * `week = 0` 表示「自动探测当前周」：
     *   1. 拉 `week=1` 拿 `qssj`（第 1 周周一）
     *   2. `week = (今天 - qssj).days / 7 + 1`
     *   3. 再用算出的周次拉一次
     *
     * 不做任何 `skzs` 过滤 —— 实测 17 条里 11 条与计划串不一致，
     * 例如「Python数据分析」计划串写 `4周`，实际从第 5 周上到第 15 周。
     * 服务端下发的就是这一周真实要上的课，照单全收即可。
     */
    suspend fun getTimetable(semesterId: String, week: Int = 0): ApiResult<List<Course>> =
        when (val result = getTimetableSnapshot(semesterId, week)) {
            is ApiResult.Error -> result
            is ApiResult.Success -> ApiResult.Success(result.data.courses)
        }

    suspend fun getTimetableSnapshot(semesterId: String, week: Int = 0): ApiResult<TimetableSnapshot> {
        var target = week
        var detectedStart: String? = null
        if (target <= 0) {
            detectedStart = fetchSemesterStart(semesterId)
            target = detectedStart?.let { currentWeekFrom(it) } ?: 1
        }
        val raw = callTimetable(semesterId, target)
        return when (raw) {
            is ApiResult.Error -> raw
            is ApiResult.Success -> parseTimetable(raw.data, semesterId, target, detectedStart)
        }
    }

    /** 拉指定周的原始响应 */
    private suspend fun callTimetable(semesterId: String, week: Int): ApiResult<String> {
        val payload = listOf(
            "jsdm=",
            "week=$week",
            "xnxq=$semesterId",
            "channel=jrkb",
            "usertype=${session.userType()}",
            "action=getKb",
            "step=kbdetail_bz",
            "userId=${session.userId()}",
            "bjdm=",
            "sfid=${session.userId()}",
            "uuid=${session.uuid()}"
        ).joinToString("&")
        return call(payload)
    }

    /**
     * 取学期起始日（第 1 周周一）。
     *
     * 失败**不缓存** —— 让下次调用还能重新探测（自动续期后即可恢复）。
     * 日期格式不合法也不缓存，避免把脏值钉死。
     */
    private suspend fun fetchSemesterStart(semesterId: String): String? {
        // 键带学校代码：userId 形如 "51799_学号"，前缀即学校代码
        val key = "${session.userId().substringBefore('_')}|$semesterId"
        // All reads and writes of the mutable cache use the same mutex.
        return startMutex.withLock {
            // 双检：等锁期间别的协程可能已经填好
            semesterStartCache[key]?.let { return@withLock it }

            val start = when (val r = callTimetable(semesterId, 1)) {
                is ApiResult.Error -> null
                is ApiResult.Success -> jsonOf(r.data)?.optString("qssj")
                    ?.trim()
                    ?.takeIf { it.length >= 10 && isIsoDate(it.take(10)) }
                    ?.take(10)
            }
            if (start != null) semesterStartCache[key] = start
            start
        }
    }

    private fun isIsoDate(s: String): Boolean = runCatching {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        fmt.isLenient = false
        fmt.parse(s) != null
    }.getOrDefault(false)

    /** `2026-09-14` + 今天 → 第几周（下限 1） */
    private fun currentWeekFrom(weekStart: String): Int {
        return runCatching {
            val start = java.time.LocalDate.parse(weekStart.trim().take(10))
            val days = java.time.temporal.ChronoUnit.DAYS.between(start, java.time.LocalDate.now())
            (days / 7 + 1).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        }.getOrDefault(1)
    }

    /** qssj is this response's Monday. Unknown or out-of-range dates cannot update today's cache. */
    private fun isCurrentWeek(meta: TimetableMeta, detectedStart: String?): Boolean {
        val responseStart = meta.weekStart?.let { raw ->
            runCatching { java.time.LocalDate.parse(raw.trim().take(10)) }.getOrNull()
        }
        val start = responseStart ?: detectedStart?.let { raw ->
            runCatching {
                java.time.LocalDate.parse(raw.trim().take(10)).plusWeeks(((meta.currentWeek ?: 1) - 1).toLong())
            }.getOrNull()
        } ?: return false
        val today = java.time.LocalDate.now()
        return !today.isBefore(start) && today.isBefore(start.plusDays(7))
    }

    /**
     * 课表响应是 `week1`..`week7` 七个数组。
     *
     * ⚠️ 命名陷阱：`week1..week7` **不是「第 1..7 周」**，
     * 而是「周一..周日」。误当作周次会把一周的课摊成七周。
     *
     * 同一门课若一周上多次会出现多条记录。
     */
    private fun parseTimetable(
        text: String,
        semesterId: String,
        requestedWeek: Int,
        detectedStart: String?,
    ): ApiResult<TimetableSnapshot> {
        val o = jsonOf(text) ?: return errParse()
        val meta = TimetableMeta(
            // 用请求的周次，不用 zc（zc 是请求周次的补零，语义重复且易误导）
            currentWeek = requestedWeek,
            maxWeek = o.optString("maxzc").toIntOrNull(),
            weekStart = o.optString("qssj").takeIf { it.isNotBlank() },
        )
        val out = ArrayList<Course>()
        for (day in 1..7) {
            val arr = o.optJSONArray("week$day") ?: continue
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val name = e.optString("kcmc")
                if (name.isBlank()) continue

                // 节次 "1-2" / "3-4"；签到接口要用原串，所以两个都存
                val jcxx = e.optString("jcxx")
                val (startSec, endSec) = parseSections(jcxx)
                if (startSec <= 0) continue

                val rawWeeks = e.optString("skzs")
                out.add(
                    Course(
                        id = "${e.optString("kcdm")}-$day-$jcxx-${e.optString("skbj")}",
                        courseId = e.optString("kcdm").takeIf { it.isNotBlank() },
                        name = name,
                        teacher = e.optString("rkjs").takeIf { it.isNotBlank() },
                        classroom = cleanClassroom(e.optString("skdd")),
                        weekday = day,
                        startSection = startSec,
                        endSection = endSec,
                        // 服务端已按实际排课下发，这个集合只用于展示「上到第几周」
                        weeks = WeekParser.parse(rawWeeks) ?: emptySet(),
                        semesterId = semesterId,
                        rawWeeks = rawWeeks.takeIf { it.isNotBlank() },
                        // 签到必需：教学班代码 + 节次原串
                        classId = e.optString("skbj").takeIf { it.isNotBlank() },
                        sectionText = jcxx.takeIf { it.isNotBlank() },
                    )
                )
            }
        }
        lastTimetableMeta = meta
        return ApiResult.Success(TimetableSnapshot(out.toList(), meta, isCurrentWeek(meta, detectedStart)))
    }

    /**
     * 节次串 → (起, 止)。
     *
     * 只接受两种已确认的形态：
     *   "3"    → (3,3)
     *   "3-4"  → (3,4)
     *
     * 之前用 `split('-', '，', ',')` 太宽松，实测会凭空造出错误的节次：
     *   "1,3,5" → 被切成 ["1","3","5"]，取前两段得 (1,3)，**补出第 2 节、丢掉第 5 节**
     *   "3-?"   → 第二段解析失败，回落成 (3,3)
     *
     * 这两种都会让课表显示出不存在的课、或者把课放进错误的格子。
     * 现在改成严格匹配，无法识别时返回 (0,0)，由调用方跳过该条。
     */
    private fun parseSections(jcxx: String): Pair<Int, Int> {
        val s = jcxx.trim()
        if (s.isEmpty()) return 0 to 0
        val m = SECTION_RE.matchEntire(s) ?: return 0 to 0
        val a = m.groupValues[1].toIntOrNull() ?: return 0 to 0
        val b = m.groupValues[2].toIntOrNull() ?: a
        return if (a in 1..20 && b in a..20) a to b else 0 to 0
    }

    /** "博学楼[博学楼202]" → "博学楼202" */
    private fun cleanClassroom(raw: String): String? {
        if (raw.isBlank()) return null
        val m = Regex("\\[([^]]+)]").find(raw)
        return m?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: raw
    }

    // ---------- 考试 ----------

    /**
     * 考试需要两段式调用：
     *   1. step=list   → 拿到轮次码 lcdm
     *   2. step=detail + kslc=<lcdm> → 拿到具体安排
     */
    suspend fun getExams(semesterId: String): ApiResult<List<Exam>> {
        val listPayload = "action=oriKsap&step=list&xnxq=$semesterId".withIdentity()
        val listResult = call(listPayload)
        if (listResult is ApiResult.Error) return listResult

        val listText = (listResult as ApiResult.Success).data
        val rounds = parseExamRounds(listText)
        if (rounds.isEmpty()) {
            // 没有轮次说明本学期无考试安排，不是错误
            return ApiResult.Success(emptyList())
        }

        val exams = ArrayList<Exam>()
        for (round in rounds) {
            val p = "action=oriKsap&step=detail&xnxq=$semesterId&kslc=$round".withIdentity()
            val r = call(p)
            if (r is ApiResult.Success) {
                exams.addAll(parseExamDetail(r.data, semesterId))
            }
        }
        return ApiResult.Success(exams)
    }

    private fun parseExamRounds(text: String): List<String> {
        val o = jsonOf(text) ?: return emptyList()
        val arr = o.optJSONArray("xnxq") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val kslc = e.optJSONArray("kslc") ?: continue
            for (j in 0 until kslc.length()) {
                val r = kslc.optJSONObject(j) ?: continue
                val dm = r.optString("lcdm")
                if (dm.isNotBlank()) out.add(dm)
            }
        }
        return out
    }

    private fun parseExamDetail(text: String, semesterId: String): List<Exam> {
        val o = jsonOf(text) ?: return emptyList()
        val arr = o.optJSONArray("ksap") ?: return emptyList()
        val out = ArrayList<Exam>(arr.length())
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val kcmc = e.optString("kcmc")
            if (kcmc.isBlank()) continue
            val kssj = e.optString("kssj")   // "2026-10-09(4周 星期五)09:00-11:00"
            val (date, start, end) = parseExamTime(kssj)
            val seat = e.optString("zwh").takeIf { it.isNotBlank() }
            val room = e.optString("ksdd").takeIf { it.isNotBlank() }
            out.add(
                Exam(
                    id = "$kcmc-$kssj",
                    courseName = kcmc,
                    examDate = date,
                    startTime = start,
                    endTime = end,
                    classroom = room,
                    seatNumber = seat,
                    semesterId = semesterId,
                    status = statusOf(date, start),
                    startAtMillis = null
                )
            )
        }
        return out
    }

    /** "2026-10-09(4周 星期五)09:00-11:00" → ("2026-10-09","09:00","11:00") */
    private fun parseExamTime(raw: String): Triple<String?, String?, String?> {
        if (raw.isBlank()) return Triple(null, null, null)
        val date = Regex("(\\d{4}-\\d{2}-\\d{2})").find(raw)?.groupValues?.get(1)
        val times = Regex("(\\d{2}:\\d{2})-(\\d{2}:\\d{2})").find(raw)
        return Triple(date, times?.groupValues?.get(1), times?.groupValues?.get(2))
    }

    private fun statusOf(date: String?, time: String?): ExamStatus {
        if (date == null) return ExamStatus.PENDING_INFO
        return runCatching {
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA)
            val start = fmt.parse("$date ${time ?: "00:00"}")!!.time
            val now = System.currentTimeMillis()
            when {
                now < start -> ExamStatus.UPCOMING
                now < start + 2 * 60 * 60 * 1000 -> ExamStatus.ONGOING
                else -> ExamStatus.FINISHED
            }
        }.getOrDefault(ExamStatus.UNKNOWN)
    }

    // ---------- 成绩 ----------

    suspend fun getGrades(semesterId: String): ApiResult<List<Grade>> {
        val payload = listOf(
            "flag=0",
            "xnxq=$semesterId",
            "action=getStucj",
            "usertype=${session.userType()}",
            "step=detail",
            "userId=${session.userId()}",
            "sfid=${session.userId()}",
            "uuid=${session.uuid()}"
        ).joinToString("&")

        return when (val r = call(payload)) {
            is ApiResult.Error -> r
            is ApiResult.Success -> parseGrades(r.data, semesterId)
        }
    }

    internal fun parseGrades(text: String, semesterId: String): ApiResult<List<Grade>> {
        val o = jsonOf(text.trimStart('\uFEFF')) ?: return ApiResult.Error(ApiError.PARSE_ERROR,"成绩响应无法解析")
        val code = o.field("errcode")
        if (code == "-1" && isAuthExpired(text, true)) return ApiResult.Error(ApiError.AUTH_EXPIRED, "登录已过期，请重新登录")
        if (code != null && code != "0") {
            val safe = code.takeIf { it.matches(Regex("-?[0-9]{1,6}")) }
            return ApiResult.Error(ApiError.SERVER_ERROR, "教务未返回成绩" + (safe?.let { "（错误码 $it）" } ?: ""))
        }
        val payload = if (o.has("xscj")) o else o.optJSONObject("data") ?: o
        val arr = when (val rows = payload.opt("xscj")) {
            is JSONArray -> rows
            is String -> runCatching { JSONArray(rows) }.getOrNull()
            else -> null
        } ?: return ApiResult.Error(ApiError.PARSE_ERROR, "教务响应缺少有效的成绩列表，请稍后重试")
        val out = ArrayList<Grade>(arr.length())
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val kcmc = e.field("kcmc") ?: continue
            val score = e.field("kscj")
            val bz = e.optString("bz")
            val xdxz = e.optString("xdxz")
            out.add(
                Grade(
                    id = "${e.optString("kcdm")}-$kcmc",
                    courseName = kcmc,
                    courseType = e.optString("kclb").takeIf { it.isNotBlank() },
                    credit = e.field("xf")?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 },
                    score = score,
                    gradePoint = e.field("jd")?.toDoubleOrNull()?.takeIf { it.isFinite() },
                    semesterId = semesterId,
                    examType = e.optString("khfs").takeIf { it.isNotBlank() },
                    passStatus = passStatusOf(e.optString("kscj"), bz),
                    isRetake = xdxz.contains("重修"),
                    isMakeup = xdxz.contains("补考")
                )
            )
        }
        if (arr.length() > 0 && out.isEmpty()) return ApiResult.Error(ApiError.PARSE_ERROR, "未识别到有效的成绩课程")
        return ApiResult.Success(out)
    }

    /**
     * 判断是否通过。
     * 注意：`bz` 为「缺考」「作弊」等时不能当作未通过之外的状态处理，
     * 这里统一按 FAILED，但在 UI 上应展示 bz。
     */
    private fun passStatusOf(score: String, remark: String): PassStatus {
        if (remark.isNotBlank() && remark != "正常") {
            if (remark.contains("缺考") || remark.contains("作弊") ||
                remark.contains("违纪") || remark.contains("取消")
            ) return PassStatus.FAILED
        }
        val n = score.trim().toDoubleOrNull() ?: return PassStatus.UNKNOWN
        return if (n >= 60.0) PassStatus.PASSED else PassStatus.FAILED
    }

    // ---------- 消息 ----------

    /**
     * 消息列表。
     *
     * 实测响应：`{"resultSet":[{"title":"...","createtime":"...","sublx":"third"}]}`
     */
    suspend fun getMessages(): ApiResult<List<com.water.widget.plugin.xiqueer.model.Notice>> {
        val payload = "action=getPushMessageListNew".withIdentity()
        return when (val r = call(payload)) {
            is ApiResult.Error -> r
            is ApiResult.Success -> parseMessages(r.data)
        }
    }

    private fun parseMessages(
        text: String
    ): ApiResult<List<com.water.widget.plugin.xiqueer.model.Notice>> {
        val o = jsonOf(text) ?: return errParse()
        val arr = o.optJSONArray("resultSet") ?: return ApiResult.Success(emptyList())
        val out = ArrayList<com.water.widget.plugin.xiqueer.model.Notice>(arr.length())
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val title = e.optString("title")
            if (title.isBlank()) continue
            val time = e.optString("createtime").takeIf { it.isNotBlank() }
            out.add(
                com.water.widget.plugin.xiqueer.model.Notice(
                    id = "${time ?: i}-$title",
                    title = title,
                    time = time,
                    category = e.optString("sublx").takeIf { it.isNotBlank() },
                    content = e.optString("content").takeIf { it.isNotBlank() },
                    timeMillis = parseTimeMillis(time)
                )
            )
        }
        // 新的在前
        return ApiResult.Success(out.sortedByDescending { it.timeMillis })
    }

    /** "2026-11-25 09:53:02" → 毫秒；解析失败返回 0 */
    private fun parseTimeMillis(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        return runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA)
                .parse(text)?.time ?: 0L
        }.getOrDefault(0L)
    }

    // ---------- 签到 ----------

    /**
     * 查签到状态。
     *
     * `action=oriSkqd&step=stu_jwd`
     *
     * **`section` 必须是区间串**（课表的 `jcxx`，如 "3-4"）。
     * 传单节数字 "3" 会一直返回「老师还未发起签到」—— 不报错、只是空，
     * 最容易排查错方向的地方。
     */
    suspend fun getCheckinState(
        semesterId: String,
        courseId: String,
        classId: String,
        section: String,
    ): ApiResult<CheckinState> {
        // 注意括号：必须 (A + B + C).withIdentity()。
        // 写成 A +\n B +\n C\n.withIdentity() 时，.withIdentity()
        // 只会绑定到最后一个字符串字面量，前面的拼接全部丢掉。
        val payload = (
            "action=oriSkqd&step=stu_jwd" +
                "&xnxq=$semesterId" +
                "&skbjdm=${EnvelopeEncoder.urlEscape(classId)}" +
                "&kcdm=${EnvelopeEncoder.urlEscape(courseId)}" +
                "&qdjc=${EnvelopeEncoder.urlEscape(section)}"
            ).withIdentity()
        return when (val r = call(payload)) {
            is ApiResult.Error -> r
            is ApiResult.Success -> {
                val s = CheckinParsers.parseState(r.data)
                if (s == null) errParse() else ApiResult.Success(s)
            }
        }
    }

    /**
     * 提交签到。
     *
     * `action=oriSkqd&step=stu_yjqd`
     *
     * 注意：这里**不判断落库**，只返回受理结果。
     * 调用方必须再用 [getAttendance] 回查。
     */
    suspend fun submitCheckin(
        semesterId: String,
        courseId: String,
        classId: String,
        section: String,
        date: String,
        method: String,
        gesture: String,
        point: String,
        meters: String,
    ): ApiResult<CheckinSubmitResult> {
        val payload = (
            "action=oriSkqd&step=stu_yjqd" +
                "&xnxq=$semesterId" +
                "&skbjdm=${EnvelopeEncoder.urlEscape(classId)}" +
                "&kcdm=${EnvelopeEncoder.urlEscape(courseId)}" +
                "&qdrq=${EnvelopeEncoder.urlEscape(date)}" +
                "&qdjc=${EnvelopeEncoder.urlEscape(section)}" +
                "&qdfs=${EnvelopeEncoder.urlEscape(method)}" +
                "&qdssm=${EnvelopeEncoder.urlEscape(gesture)}" +
                "&qdjwd=${EnvelopeEncoder.urlEscape(point)}" +
                "&qdjl=${EnvelopeEncoder.urlEscape(meters)}" +
                "&errorflag="
            ).withIdentity()
        return when (val r = call(payload)) {
            is ApiResult.Error -> r
            is ApiResult.Success -> ApiResult.Success(
                CheckinParsers.parseSubmit(r.data)
            )
        }
    }

    /**
     * 查考勤记录。
     *
     * `action=oriSkqd&step=stu_home`
     *
     * 用于回查签到是否真的落库。落库有延迟，调用方应带重试。
     */
    suspend fun getAttendance(
        semesterId: String,
        classId: String,
    ): ApiResult<List<AttendanceRecord>> {
        val payload = (
            "action=oriSkqd&step=stu_home" +
                "&xnxq=$semesterId" +
                "&skbjdm=${EnvelopeEncoder.urlEscape(classId)}"
            ).withIdentity()
        return when (val r = call(payload)) {
            is ApiResult.Error -> r
            is ApiResult.Success -> ApiResult.Success(
                CheckinParsers.parseAttendance(r.data)
            )
        }
    }

    // ---------- 内部 ----------

    private fun String.withIdentity(): String = listOf(
        this,
        "usertype=${session.userType()}",
        "userId=${session.userId()}",
        "sfid=${session.userId()}",
        "uuid=${session.uuid()}"
    ).joinToString("&")

    private suspend fun call(payload: String): ApiResult<String> =
        callAt(session.serviceUrl() ?: DEFAULT_SERVICE, payload, session.token())

    private suspend fun callAt(
        service: String,
        payload: String,
        token: String
    ): ApiResult<String> {
        val encryptedSecret = BuildConfig.XQ_ENCRYPTED_SECRET
        if (BuildConfig.XQ_ENVELOPE_KEY.isBlank() || encryptedSecret.isBlank() || !ResponseDecoder.configured) {
            return ApiResult.Error(ApiError.FEATURE_DISABLED, "此构建尚未配置喜鹊儿服务参数")
        }

        val body = EnvelopeEncoder.buildBody(
            payload = payload,
            token = token,
            timestamp = System.currentTimeMillis() / 1000,
            echo = randomEcho()
        ) + mapOf(
            "encrptSecretKey" to encryptedSecret,
            "appsjxh" to "Android"
        )
        val r = gateway.postForm(service, CONTROLLER, body)
        return when (r) {
            is ApiResult.Error -> r
            is ApiResult.Success -> {
                val text = ResponseDecoder.decode(r.data)
                // 会话失效的统一信号：{"errcode":"-1","message":"口令失败"}
                if (isAuthExpired(text, payload.contains("action=getStucj&") || payload.startsWith("action=getXtgn&step=xnxq"))) {
                    ApiResult.Error(ApiError.AUTH_EXPIRED, "登录已过期，需要重新登录")
                } else {
                    ApiResult.Success(text)
                }
            }
        }
    }

    /**
     * 判断响应是否为「会话失效」。
     *
     * 实测：需要会话的接口在 token 为空或过期时返回
     * `{"errcode":"-1","message":"口令失败"}`。
     *
     * 注意不能只看 `errcode` 是否出现 —— 业务错误（如 -2 签名问题）
     * 也带 errcode，只有 -1 才是需要重登的信号。
     */
    internal fun isAuthExpired(text: String, academicRead: Boolean = false): Boolean {
        val t = text.trim().trimStart('\uFEFF')
        if (!t.startsWith("{")) return false
        val end = t.lastIndexOf('}')
        val candidate = if (end >= 0) t.substring(0, end + 1) else t
        val o = runCatching { JSONObject(candidate) }.getOrNull() ?: return false
        if (o.optString("errcode") != "-1") return false
        // A business rejection must not repeatedly renew a perfectly valid login.
        // Missing diagnostics retain the original conservative session handling.
        if (!academicRead) return true
        val message = o.field("message") ?: o.field("msg") ?: return true
        return Regex("口令|会话|登录|登陆|令牌|凭证|认证|token|session", RegexOption.IGNORE_CASE).containsMatchIn(message)
    }

    private fun randomEcho(): String {
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890"
        val r = java.util.Random()
        return buildString { repeat(16) { append(chars[r.nextInt(chars.length)]) } }
    }

    private fun jsonOf(text: String): JSONObject? {
        val t = text.trim()
        if (t.isEmpty()) return null
        // 解密后尾部有控制字符，按最后一个 } 截断
        val end = t.lastIndexOf('}')
        val candidate = if (end >= 0) t.substring(0, end + 1) else t
        return runCatching { JSONObject(candidate) }.getOrNull()
    }

    private fun errParse(): ApiResult.Error =
        ApiResult.Error(ApiError.PARSE_ERROR, "响应结构无法解析")

    private fun JSONObject.toStringMap(): Map<String, String> {
        val m = HashMap<String, String>()
        keys().forEach { k ->
            val v = opt(k)
            if (v is String || v is Number || v is Boolean) m[k] = v.toString()
        }
        return m
    }

    /** 登录成功后的响应缓存，供 getProfile 用 */
    var lastLoginJson: JSONObject? = null

    private companion object {
        const val DEFAULT_SERVICE = "https://api.xiqueer.com/manager/"
        const val CONTROLLER = "wap/wapController.jsp"

        /**
         * 节次串的严格形态：`3` 或 `3-4`。
         *
         * 不允许逗号分隔的多段（`"1,3,5"`），也不允许非数字端点（`"3-?"`）——
         * 这两种用宽松 split 都会造出错误节次。
         */
        val SECTION_RE = Regex("""^(\d{1,2})(?:\s*-\s*(\d{1,2}))?$""")

    }
}

/** 学校列表解析（复用装配层，不依赖 Android Context） */
internal object SchoolRepositorySupport {
    fun parse(json: String): ApiResult<List<School>> {
        return try {
            val arr = JSONArray(json)
            val out = ArrayList<School>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("xxdm").trim()
                val name = o.optString("xxmc").trim()
                if (id.isEmpty() || name.isEmpty()) continue
                val raw = HashMap<String, String>()
                o.keys().forEach { k -> raw[k] = o.optString(k) }
                out.add(
                    School(
                        id = id,
                        name = name,
                        configVersion = o.optString("mode").takeIf { it.isNotBlank() },
                        serviceUrl = o.optString("serviceUrl").takeIf { it.isNotBlank() },
                        initial = o.optString("pinyin").firstOrNull()?.uppercaseChar()
                            ?: name.firstOrNull(),
                        raw = raw
                    )
                )
            }
            ApiResult.Success(out)
        } catch (_: Exception) {
            ApiResult.Error(ApiError.PARSE_ERROR, "学校数据解析失败")
        }
    }
}
