package com.water.widget.flutter

import android.content.Context
import android.os.SystemClock
import com.water.widget.plugin.daomeng.api.AppV2Client
import com.water.widget.plugin.daomeng.auth.LoginRepository
import com.water.widget.plugin.daomeng.auth.SecureStore
import com.water.widget.plugin.daomeng.auth.SessionManager
import com.water.widget.plugin.daomeng.auth.SessionState
import com.water.widget.plugin.daomeng.repository.Apph5Repository
import com.water.widget.plugin.daomeng.repository.PublicActivityRepository
import com.water.widget.plugin.daomeng.repository.WebActivityRepository
import org.json.JSONArray
import com.water.widget.plugin.daomeng.repository.CampusActivityRepository as Campus
import com.water.widget.plugin.daomeng.repository.WebActivityRepository as Web
import com.water.widget.wplug.WplugNetwork
import org.json.JSONObject

internal class DreamModule(context: Context) : ModuleBackend {
    override val plugin = ModulePlugin.DREAM
    private val app = context.applicationContext
    override fun ensureEnabled() {
        if (!com.water.widget.wplug.WplugOfficial.enabled(app, "builtin.daomeng")) {
            throw BackendFailure("plugin_disabled", "请先启用对应的官方插件")
        }
    }
    private val manager = SessionManager.get(context)
    private val legacy = app.getSharedPreferences("wplug_sessions", Context.MODE_PRIVATE)

    private fun restoreWeb(sm: SessionManager): PageData {
        val uid = requireNotNull(sm.userId())
        check(sm.webToken().isNullOrBlank()) { "当前账号已有网页会话" }
        val key = legacy.getString("migration.daomeng", null)
            ?.takeIf { it.startsWith("org.waterwidget.daomeng:") } ?: error("没有可恢复的旧版会话")
        val sealed = requireNotNull(legacy.getString(key, null))
        val raw = com.water.widget.ble.KeystoreSecretCipher("waterwidget_wplug_sessions").decrypt(sealed)
            ?: error("旧版会话无法解密，请重新扫码")
        val token = if (key.contains(":v2:")) raw else JSONObject(raw).optString("token")
        check(token.length in 1..4096 && token.all { it.isLetterOrDigit() || it in "-_." }) { "旧版会话无效" }
        val response = body(WplugNetwork.request(endpoint("/token/checkToken").newBuilder().addQueryParameter("token", token).build()))
        val owner = sm.verifiedOwner(response)
        check(response.optString("code") == "100" && owner == uid) { "旧版会话与当前账号不匹配，未合并" }
        sm.setWebToken(token, uid)
        legacy.edit().remove("migration.daomeng").apply()
        return feedback("已恢复本账号的旧版网页会话")
    }

    override fun session(): ModuleSession? {
        return manager.activeAccountKey()?.let(::ModuleSession)
    }

    override suspend fun execute(input: ModuleInput, session: ModuleSession?): PageData =
        if (input.op in setOf("login", "logout")) account(input) else run(input)

    private data class Challenge(val id: String,val owner: String,val expires: Long)
    private var challenge: Challenge? = null

    private fun account(a: ModuleInput): PageData {
        val session=manager
        return when(a.op) {
            "logout" -> { challenge=null;session.clearAll();feedback("已退出到梦空间账号") }
            "login" -> {
                challenge=null
                val login = authResult(LoginRepository(session).loginWithPassword(a.need("account").trim(),a.need("password")))
                // A separate, explicitly labelled login action opts into activity access.
                if (a.route != "daomeng/my" || a.text("activityConsent") != "yes") return login
                try {
                    authorizeActivities(session)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    feedback("账号已登录，活动授权未完成，可重试或使用官方扫码")
                }
            }
            else -> error("不支持此登录方式")
        }
    }
    private fun authResult(result: LoginRepository.LoginOutcome): PageData {
        val message=when(result) {
            is LoginRepository.LoginOutcome.Success -> return feedback("账号已核验")
            is LoginRepository.LoginOutcome.Biz -> result.message ?: "服务返回 ${result.code}"
            LoginRepository.LoginOutcome.InvalidPhone -> "请输入有效的手机号"
            LoginRepository.LoginOutcome.BadRequest -> "请检查手机号和密码"
            LoginRepository.LoginOutcome.SessionExpired -> throw BackendFailure("backend_session", "登录已过期")
            LoginRepository.LoginOutcome.VersionTooLow -> "服务端要求更新客户端"
            is LoginRepository.LoginOutcome.Malformed -> throw BackendFailure("backend_response", result.detail)
            is LoginRepository.LoginOutcome.Network -> throw BackendFailure("backend_transport", "网络请求失败")
        }
        error(message)
    }

    private fun run(a: ModuleInput): PageData {
        val sm=manager
        return when(a.op){
            "authorizeActivities" -> {
                a.at("daomeng/my","daomeng/account")
                check(a.text("activityConsent")=="yes") { "请本人确认活动授权" }
                authorizeActivities(sm)
            }
            "restoreWeb" -> { a.at("daomeng/account"); restoreWeb(sm) }
            "verifyAccount" -> {a.at("daomeng/account","daomeng/profile");authResult(LoginRepository(sm).restoreSession())}
            "qrBegin","qrPoll" -> {
                a.at("daomeng/my","daomeng/account")
                if(a.op=="qrBegin") startQr(sm) else pollQr(sm)
            }
            "myRecord" -> {
                a.at("daomeng/my")
                val (uid, token) = sm.webSession() ?: throw BackendFailure("backend_web_session", "请先核验网页会话")
                val result=Web().detail(token,uid,a.need("item"))
                if (result !is Web.Result.Detail) failWeb(result, uid to token)
                describe(result.data)
            }
            else -> campus(a,sm)
        }
    }
    private fun describe(obj: JSONObject): PageData {
        val fields=mapOf("activitytime" to "活动时间","startTime" to "开始时间","endTime" to "结束时间",
            "address" to "地点","place" to "地点","catalog2name" to "活动分类","maxScore" to "学分","statusText" to "状态","joinWayDesc" to "报名方式")
        return page(Campus.titleOf(obj) ?: Web.titleOf(obj) ?: "活动详情","活动信息",
            fields.mapNotNull { (key,label)->obj.optString(key).takeIf { it.isNotBlank() && it!="null" }?.let { row(label,value=it) } },
            Campus.summaryOf(obj))
    }
    private fun campus(a: ModuleInput,sm: SessionManager): PageData {
        a.at("daomeng/events","daomeng/my")
        val repo=Campus(sm)
        if(a.op=="campusList"){
            val index=a.number("page",1).coerceIn(1,9999)
            val response=repo.activities(page=index,joinableOnly=true,campusOnly=true,keyword=a.text("query"))
            if(response !is Campus.Result.Page) fail(response)
            return page("本校可报名活动","活动列表",response.rows.mapNotNull { r ->
                Campus.activityIdOf(r)?.let { id->row(Campus.titleOf(r)?:"活动",Campus.summaryOf(r),Campus.statusOf(r),id) }
            }) + ("hasMore" to response.hasMore)
        }
        check(a.op in setOf("campusEvent","signup","cancelSignup","signupResult")) { "未知活动操作" }
        if (a.op=="signupResult"){
            val result=repo.signupResult()
            if(result !is Campus.Result.ResultRow) fail(result)
            return feedback(result.value.describe())
        }
        val id=a.need("item")
        val detail=repo.detail(id)
        if(detail !is Campus.Result.Detail) fail(detail)
        val my=Campus.myStatusOf(detail.data)
        if(a.op=="campusEvent") return describe(detail.data) + mapOf("join" to (!my.joined && my.canJoin),
            "cancel" to (my.joined && my.canCancel && !my.signUpId.isNullOrBlank()),"rule" to (my.joinWayName() ?: my.statusText))
        if(a.op=="cancelSignup") {
            check(my.joined && my.canCancel && !my.signUpId.isNullOrBlank()) { "当前报名不可取消" }
            val r=repo.cancel(requireNotNull(my.signUpId))
            if(r !is Campus.Result.Cancelled) fail(r)
            return feedback("已取消报名")
        }
        check(!my.joined && my.canJoin) { my.countdownText ?: my.statusText ?: "当前不可报名" }
        val info=repo.signupInfo(id)
        if(info !is Campus.Result.SignupInfo) fail(info)
        check(!info.info.needCaptcha && !info.info.openCaptcha) { "本次报名需要活动方的验证码，此页暂不支持提交" }
        val r=repo.submit(id)
        if(r !is Campus.Result.Submitted) fail(r)
        return feedback(if(r.getResult) "报名已提交，服务端已返回结果" else "已提交，等待服务端审核或抽签")
    }
    private fun fail(r: Campus.Result): Nothing = error(when(r){
        is Campus.Result.Biz -> r.message ?: "业务码 ${r.code}"
        is Campus.Result.Rejected -> r.message ?: "服务端拒绝了本次请求"
        is Campus.Result.MissingParam -> r.message ?: "活动需要额外报名资料"
        is Campus.Result.Malformed -> throw BackendFailure("backend_response", r.detail)
        is Campus.Result.Network -> throw BackendFailure("backend_transport", "请求未确认，请刷新活动记录后核对")
        Campus.Result.NoSession, Campus.Result.SessionExpired -> throw BackendFailure("backend_session", "请重新登录到梦空间")
        else -> "没有收到有效的活动数据"
    })

    private val host="www.5idream.net"
    private fun endpoint(path:String)=WplugNetwork.destination("https://$host$path",setOf(host))
    private fun body(r:WplugNetwork.Result):JSONObject{
        check(r.status in 200..299 && r.body is JSONObject) { "扫码服务暂不可用" }
        return r.body
    }

    private fun failWeb(result: Web.Result, used: Pair<String,String>): Nothing {
        throw when(result) {
            Web.Result.TokenInvalid, Web.Result.NoWebToken -> {
                manager.discardExpiredWebSession(used)
                BackendFailure("backend_web_session", "活动授权已过期，请使用当前账号重新授权")
            }
            is Web.Result.Network -> BackendFailure("backend_transport","活动服务连接失败，请稍后重试")
            is Web.Result.Malformed -> BackendFailure("backend_response","无法识别活动列表，请刷新后重试")
            else -> BackendFailure("backend_operation","活动服务暂未返回记录，请稍后重试")
        }
    }

    // Only accept a fresh challenge issued for this device, never a caller-supplied QR or URL.
    private fun authorizeActivities(sm: SessionManager): PageData {
        challenge = null
        val appSession = sm.appSession() ?: throw BackendFailure("backend_session","请先登录到梦空间")
        val started = SystemClock.elapsedRealtime()
        val issued = body(WplugNetwork.request(endpoint("/scan_login/getSecurityId")))
        val result = issued.optJSONObject("result") ?: error("活动授权服务暂不可用")
        val id = result.optString("securityId")
        check(issued.optString("code") == "100" && id.matches(Regex("[a-fA-F0-9]{32}"))) { "未能发起活动授权" }
        val path = "/scan_login/updateSecurityIdAndUid"
        val url = WplugNetwork.destination(result.optString("url").replaceFirst(Regex("^http://"),"https://"),
            setOf(host, "5idream.net","apph5.5idream.net"))
        check(url.encodedPath == path && sm.appSession()==appSession) { "授权信息已变化，请重新确认" }
        ensureEnabled()
        val device = AppV2Client.Device(uid=appSession.first,token=appSession.second,version=AppV2Client.DEVICE_VERSION)
        when (AppV2Client().call("/v2/login/scan", mapOf("key" to "$path?securityId=$id"),device)) {
            is AppV2Client.Outcome.Ok -> Unit
            AppV2Client.Outcome.SessionExpired -> throw BackendFailure("backend_session","账号登录已过期，请重新登录到梦空间")
            else -> throw BackendFailure("backend_web_session","当前账号授权未通过，请用官方 App 扫码确认")
        }
        val ticket = endpoint("/scan_login/rollPoling").newBuilder()
            .addQueryParameter("securityId",id).addQueryParameter("callback","waterwidgetLogin").build()
        val reply = body(WplugNetwork.request(ticket,form=emptyMap(),jsonp="waterwidgetLogin"))
        check(reply.optString("code")=="100") { "活动授权未完成，请用官方 App 确认" }
        val token = reply.opt("result") as? String ?: error("未收到活动授权")
        return bindActivitySession(sm, appSession, token, started+120_000)
    }

    private fun bindActivitySession(sm: SessionManager, expected: Pair<String,String>, token: String, expires: Long): PageData {
        check(token.length in 1..4096 && token !in setOf("dummy","null") &&
            token.all { it.isLetterOrDigit() || it in "-_." }) { "活动授权未完成，请用官方 App 确认" }
        val profile=body(WplugNetwork.request(endpoint("/token/checkToken").newBuilder().addQueryParameter("token",token).build()))
        check(expires > SystemClock.elapsedRealtime()) { "授权已过期，请重试" }
        ensureEnabled()
        sm.acceptActivitySession(expected,profile,token)
        return feedback("当前账号已授权我的活动")+("verified" to true)
    }

    // Manual confirmation using the official client remains available.
    private fun startQr(sm: SessionManager): PageData {
        challenge=null
        val json=body(WplugNetwork.request(endpoint("/scan_login/getSecurityId")))
        val result=json.optJSONObject("result") ?: error("未收到登录二维码")
        val id=result.optString("securityId")
        require(id.matches(Regex("[a-fA-F0-9]{32}"))) { "二维码无效" }
        val raw=result.optString("url").replaceFirst(Regex("^http://"),"https://")
        val url=WplugNetwork.destination(raw,setOf(host,"5idream.net","apph5.5idream.net"))
            .newBuilder().setQueryParameter("securityId",id).build()
        val qr=JSONObject().put("qrCode",url.toString()).put("qrType","4").toString()
        challenge=Challenge(id,sm.accountKey(),SystemClock.elapsedRealtime()+120_000)
        return mapOf("qr" to qr,"message" to "请用到梦空间官方 App 扫码并确认")
    }
    private fun pollQr(sm: SessionManager): PageData{
        val expected = sm.appSession() ?: error("请先登录到梦空间")
        val current=challenge?.takeIf { it.owner==sm.accountKey() && it.expires>SystemClock.elapsedRealtime() } ?: error("二维码已过期，请重新获取")
        val url=endpoint("/scan_login/rollPoling").newBuilder().addQueryParameter("securityId",current.id)
            .addQueryParameter("callback","waterwidgetLogin").build()
        val json=body(WplugNetwork.request(url,jsonp="waterwidgetLogin"))
        val token=json.opt("result") as? String
        if(token.isNullOrBlank() || token=="dummy" || json.optString("code")!="100")return feedback("等待在官方 App 确认")
        check(current.owner==sm.accountKey()) { "账号已变更，请重新确认" }
        challenge=null
        return bindActivitySession(sm,expected,token,current.expires)
    }

    override suspend fun read(request: FeatureQuery): PageData {
        val feature = request.address.feature
        val index = request.page
        val item = request.item
        val filter = request.filter
        val session = manager
        val h5 = Apph5Repository(session)
        return when (feature) {
            "events" -> {
                val repo = PublicActivityRepository()
                when (val result = if (item.isEmpty()) repo.list(index) else repo.detail(item)) {
                    is PublicActivityRepository.Result.Page -> result.page.let { p -> page("${p.totalRecords} 项活动",
                        "公开活动", p.items.map { row(it.title, it.timeRange, id = it.id) }, pages = p.totalPages) }
                    is PublicActivityRepository.Result.Detail -> result.activity.let { a -> page(a.title, "活动安排",
                        listOf(row("活动时间", value = a.timeRange), row("活动说明", a.summary ?: android.text.Html.fromHtml(
                            a.descriptionHtml.orEmpty(), android.text.Html.FROM_HTML_MODE_COMPACT).toString()))) }
                    is PublicActivityRepository.Result.Biz -> error(result.message ?: "活动服务返回 ${result.code}")
                    is PublicActivityRepository.Result.Rejected -> error(result.message ?: "当前活动不可用")
                    else -> error("未能读取活动数据")
                }
            }
            "my" -> {
                val (uid, token) = session.webSession()
                    ?: throw BackendFailure("backend_web_session", "请授权当前到梦空间账号读取报名、签到和关注记录。")
                val web=WebActivityRepository()
                val result=when(filter){"checkin" -> web.myCheckin(token,uid,index); "follow" -> web.myFocuse(token,uid,index); else -> web.myJoin(token,uid,index)}
                when (val r = result) {
                    is WebActivityRepository.Result.Page -> page(r.total?.let { "$it 项活动" } ?: "我的活动", when(filter){"checkin"->"已签到活动";"follow"->"已关注活动";else->"已报名活动"},
                        r.rows.map { row(WebActivityRepository.titleOf(it) ?: "活动", it.optString("startTime"),
                            it.optString("statusName"), WebActivityRepository.activityIdOf(it)) }, pages = ((r.total ?: r.rows.size) + 19) / 20)
                    else -> failWeb(r,uid to token)
                }
            }
            "account" -> {
                val accountState = if (session.state() == SessionState.ACTIVE) "已核验" else "待核验"
                val webState = if (session.webToken().isNullOrBlank()) "待授权" else "已授权"
                page("已登录", "账号状态", listOf(row("账号核验", value = accountState), row("网页会话", value = webState))) +
                    ("canRestoreWeb" to (session.webToken().isNullOrBlank() && legacy.contains("migration.daomeng")))
            }
            "credits", "profile", "messages" -> {
                val result = when (feature) {
                    "credits" -> h5.scoreDetail()
                    "messages" -> h5.noticeList()
                    else -> h5.userInfo()
                }
                val json = when (result) {
                    is Apph5Repository.Result.Ok -> result.data
                    Apph5Repository.Result.SessionExpired -> throw BackendFailure("backend_session", "到梦空间登录已过期，请重新登录")
                    is Apph5Repository.Result.Biz -> error(result.message ?: "到梦空间服务暂不可用")
                    else -> error("未能读取数据，请核验账号后重试")
                }
                val obj = json.optJSONObject("data") ?: json
                if (feature == "messages") {
                    val a = obj.optJSONArray("rows") ?: obj.optJSONArray("list") ?: json.optJSONArray("data") ?: JSONArray()
                    val rows = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
                        row(it.optString("title", it.optString("name", "通知")), it.optString("content"), it.optString("createTime")) }
                    page("${rows.size} 条通知", "活动消息", rows)
                } else {
                    val fields = if (feature == "credits") mapOf("scoreNumber" to "学分", "hoursNumber" to "学时", "locusNumber" to "参与次数")
                        else mapOf("realName" to "姓名", "name" to "名称", "schoolName" to "学校", "collegeName" to "学院", "professional" to "专业")
                    val rows = fields.mapNotNull { (key, label) -> obj.optString(key).takeIf { it.isNotBlank() && it != "null" }?.let { row(label, value = it) } }
                    page(if (feature == "credits") obj.optString("scoreNumber").ifBlank { "—" } else "个人信息", "账号资料", rows)
                }
            }
            else -> error("未知到梦页面")
        }
    }

}
