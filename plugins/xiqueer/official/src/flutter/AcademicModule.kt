package com.water.widget.flutter

import android.content.Context
import android.location.Location
import com.water.widget.plugin.xiqueer.model.ApiResult
import com.water.widget.plugin.xiqueer.model.SkqdProtocol
import com.water.widget.plugin.xiqueer.repository.XiqueerRepository

internal class AcademicModule(
    context: Context,
    private val screens: ModuleSystemScreens,
) : ModuleBackend {
    override val plugin = ModulePlugin.ACADEMIC
    private val app = context.applicationContext
    override fun ensureEnabled() {
        if (!com.water.widget.wplug.WplugOfficial.enabled(app, "builtin.xiqueer")) {
            throw BackendFailure("plugin_disabled", "请先启用对应的官方插件")
        }
    }
    private val repo by lazy { XiqueerRepository.get(context) }

    override fun session(): ModuleSession? =
        repo.activeAccountId()?.let(::ModuleSession)

    override suspend fun execute(input: ModuleInput, session: ModuleSession?): PageData = when (input.op) {
        "schools" -> mapOf("rows" to repo.searchSchools(input.text("query").trim())
            .take(120).map { row(it.label, id = it.id) })
        "login" -> {
            val school = repo.bundledSchools().firstOrNull { it.id == input.text("school") }
                ?: error("请选择学校")
            val password = input.need("password").toCharArray()
            try {
                repo.login(school, input.need("account").trim(), password).requireData()
                feedback("教务账号已登录")
            } finally {
                password.fill('\u0000')
            }
        }
        "logout" -> {
            repo.logout()
            feedback("已退出喜鹊儿账号")
        }
        else -> academic(input)
    }

    override suspend fun read(request: FeatureQuery): PageData {
        val feature = request.address.feature
        val week = request.week
        val selection = request.selection
        return when (feature) {
            "timetable", "checkin" -> {
                val snapshot = repo.timetableWithMeta(repo.currentSemesterId(), week).requireData()
                val courses = snapshot.courses
                val rows = courses.map { c -> row(c.name, listOfNotNull(c.classroom, c.teacher).joinToString(" · "),
                    "第${c.startSection}–${c.endSection}节", c.id) + mapOf("day" to c.weekday.toString(),
                    "start" to c.startSection.toString(), "end" to c.endSection.toString(), "time" to listOfNotNull(c.startTime, c.endTime).joinToString("–")) }
                page(snapshot.meta.currentWeek?.let { "第 $it 教学周" } ?: "我的课表", "本周课程", rows,
                    snapshot.meta.weekStart.orEmpty()) + mapOf("week" to snapshot.meta.currentWeek, "maxWeek" to snapshot.meta.maxWeek)
            }
            "grades" -> gradePage(selection, repo.fallbackSemester(), repo::semesters, repo::grades)
            "exams" -> repo.exams(repo.currentSemesterId()).requireData().let { exams ->
                page("${exams.size} 项考试", "考试安排", exams.map { row(it.courseName,
                    listOfNotNull(it.examDate, it.startTime, it.classroom, it.seatNumber).joinToString(" · "), it.examType) })
            }
            "messages" -> repo.messages().requireData().let { messages ->
                page("${messages.size} 条通知", "教务通知", messages.map { row(it.title, it.content, it.time) }) }
            "calendar" -> repo.calendar(repo.currentSemesterId()).requireData().let { cal ->
                page("教学日历", "校历", cal.months.flatMap { month -> month.weeks.map { row(month.label,
                    it.days.joinToString(" · "), "第 ${it.weekNo} 周") } }) }
            "schedule" -> page("作息时间", "节次", repo.sectionSchedule().requireData().map {
                row(it.label, it.note, listOfNotNull(it.start, it.end).joinToString("–").ifBlank { it.raw }) })
            "classrooms" -> repo.freeClassrooms().requireData().let { rooms ->
                page("${rooms.size} 间教室", "空闲教室", rooms.map {
                    row(it.name, listOfNotNull(it.campus, it.building).joinToString(" · "), it.capacity?.let { c -> "$c 座" }) }) }
            "level" -> page("等级考试", "成绩记录", repo.levelExamScores().requireData().map {
                row(it.examName, listOfNotNull(it.category, it.examMonth).joinToString(" · "), it.totalScore ?: it.writtenScore) })
            "training" -> repo.trainingPlan().requireData().let { plan ->
                page("${plan.totalCredits} 学分", "培养方案", (plan.semesters + plan.practices).flatMap { sem ->
                    sem.courses.map { row(it.displayName, listOfNotNull(sem.name, it.category).joinToString(" · "), it.credits?.let { c -> "$c 学分" }) } }) }
            "sync" -> {
                val synced = repo.lastSyncedAt()
                val lastUpdate = if (synced > 0) {
                    java.text.DateFormat.getDateTimeInstance().format(java.util.Date(synced))
                } else "暂无同步记录"
                page(lastUpdate, "同步范围", listOf(row("课表"), row("考试"), row("成绩")), "最近更新")
            }
            "account" -> repo.profile().requireData().let { p ->
                page(p.name?.ifBlank { null } ?: "教务账号", "学籍信息",
                    listOfNotNull(p.schoolName?.let { row("学校", value = it) },
                        p.college?.let { row("学院", value = it) }, p.major?.let { row("专业", value = it) },
                        p.className?.let { row("班级", value = it) })) + mapOf("autoRenew" to repo.autoRenewEnabled()) }
            else -> error("未知教务页面")
        }
    }

    private suspend fun academic(a: ModuleInput): PageData {
        if(a.op=="sync"){
            a.at("xiqueer/sync")
            val sem=repo.currentSemesterId()
            val results=listOf("课表" to repo.timetable(sem),"考试" to repo.exams(sem),"成绩" to repo.grades(sem))
            return page("同步结果","本次同步",results.map { (label,result)->
                when(result){is ApiResult.Success -> row(label,value="已更新"); is ApiResult.Error -> row(label,result.message,"未更新")} })
        }
        if(a.op=="renew"){
            a.at("xiqueer/account")
            repo.setAutoRenewEnabled(a.text("enabled")=="true")
            return feedback(if(repo.autoRenewEnabled()) "已开启自动续期" else "已关闭自动续期")
        }
        a.at("xiqueer/checkin","xiqueer/timetable")
        val course=repo.timetable(repo.currentSemesterId(),a.number("week",0).coerceIn(0,60)).requireData()
            .firstOrNull { it.id==a.need("item") && it.weekday==a.number("day",it.weekday) && it.startSection==a.number("start",it.startSection) }
            ?: error("当前课表中没有这门课，请刷新课表")
        val state=repo.checkinState(course).requireData()
        if(a.op=="course") return page(course.name,"签到状态",listOf(
            row("签到状态",state.message,state.label),row("签到方式",value=SkqdProtocol.methodLabel(state.qdfs)),
            row("考勤记录",value=SkqdProtocol.attendanceLabel(state.attendanceCode)),row("教室",value=course.classroom))) +
            mapOf("submit" to (state.canSubmit && !state.signed && state.method=="location"),"method" to state.method)
        if(a.op=="verify"){
            val r=repo.verifyCheckin(course)
            return feedback(r.detail)
        }
        check(a.op=="checkin" && state.canSubmit && !state.signed && state.method=="location") { "当前签到方式或状态不允许定位提交" }
        val fix=screens.position()
        val latest=repo.checkinState(course).requireData()
        check(latest.canSubmit && !latest.signed && latest.method=="location") { "签到状态已更新，请刷新" }
        val target=latest.teacherPoint.split(',').map { it.trim().toDoubleOrNull() }
        val lng=target.getOrNull(0); val lat=target.getOrNull(1)
        check(lng!=null && lng in -180.0..180.0 && lat!=null && lat in -90.0..90.0) { "服务未提供有效签到基准位置" }
        val distance=FloatArray(1)
        Location.distanceBetween(fix.latitude,fix.longitude,lat,lng,distance)
        val submitted=repo.submitCheckin(course,latest,repo.todayString(),"${fix.longitude},${fix.latitude}",distance[0].toInt().toString()).requireData()
        if(!submitted.done) return feedback(submitted.message.ifBlank { "服务端尚未确认受理" })
        val verified=repo.verifyCheckin(course)
        return feedback(listOf(submitted.message.ifBlank { "服务端已受理" },verified.detail).joinToString(" · "))
    }
}
