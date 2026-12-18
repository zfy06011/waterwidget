package com.water.widget.plugin.xiqueer.api

import com.water.widget.plugin.xiqueer.model.ApiError
import com.water.widget.plugin.xiqueer.model.ApiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.sun.net.httpserver.HttpServer
import com.water.widget.BuildConfig
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking

class AcademicSessionTest {
    private val saved = mutableListOf<String>()
    private val api = XiqueerApiImpl(GatewayClient(), object : XiqueerApiImpl.SessionHolder {
        override fun userId() = saved.lastOrNull().orEmpty()
        override fun token() = ""
        override fun uuid() = ""
        override fun userType() = "STU"
        override fun serviceUrl(): String? = null
        override fun save(token: String, userId: String, uuid: String, userType: String, serviceUrl: String?) {
            saved.add(userId)
        }
    })

    @Test fun gradeGatewayDistinguishesSessionExpiryFromGradesOverLoopback() {
        org.junit.Assume.assumeTrue(BuildConfig.XQ_ENVELOPE_KEY.isNotEmpty() && ResponseDecoder.configured)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val calls = AtomicInteger()
        val replies = listOf(
            """{"xnxq":[{"dm":"20260","mc":"秋季","dqxq":"1"}]}""",
            """{"errcode":"-1","message":"口令失败"}""",
            """{"errcode":"-1","message":"本学期暂不开放成绩查询"}""",
            """{"xscj":[{"kcmc":"示例课程","kscj":"83","xf":"2"}]}"""
        )
        server.createContext("/") { exchange ->
            exchange.use {
                it.requestBody.use { body -> body.readBytes() }
                val response = replies[calls.getAndIncrement()].toByteArray()
                it.sendResponseHeaders(200,response.size.toLong())
                it.responseBody.use { output -> output.write(response) }
            }
        }
        server.start()
        try {
            val school=XiqueerApiImpl(GatewayClient(),object:XiqueerApiImpl.SessionHolder{
                override fun userId()="student-test"
                override fun token()="local-session"
                override fun userType()="STU"
                override fun uuid()="local-test"
                override fun serviceUrl()="http://127.0.0.1:${server.address.port}"
                override fun save(token:String,userId:String,uuid:String,userType:String,serviceUrl:String?)=error("unexpected login")
            })
            runBlocking {
                val id=(school.getSemesters() as ApiResult.Success).data.single().id
                assertEquals("20260",id)
                assertEquals(ApiError.AUTH_EXPIRED,(school.getGrades(id) as ApiResult.Error).code)
                assertEquals(ApiError.SERVER_ERROR,(school.getGrades(id) as ApiResult.Error).code)
                assertEquals("83",(school.getGrades(id) as ApiResult.Success).data.single().score)
            }
            assertEquals(4,calls.get())
        } finally {server.stop(0)}
    }

    @Test fun semesterLookupIncludesStudentFieldsAndKeepsOnlyValidTerms() {
        saved.add("demo")
        assertEquals("action=getXtgn&step=xnxq&usertype=STU&userId=demo&sfid=demo&uuid=",api.semesterRequest())
        val response=api.parseSemesters("""{"data":{"xnxq":[{"dm":"20260","mc":"秋季"},{"dm":"20251","dqxq":"1"},{"dm":null},{"dm":"20251"},{"dm":"x&bad"}]}}""")
        val terms=(response as ApiResult.Success).data
        assertEquals(listOf("20260","20251"),terms.map{it.id})
        assertTrue(terms.last().isCurrent)
    }

    @Test fun academicBusinessFailureDoesNotTriggerLoginOrShowAnEmptyTranscript() {
        val denied="""{"errcode":"-1","message":"成绩暂未开放"}"""
        assertTrue(!api.isAuthExpired(denied,true))
        assertTrue(api.isAuthExpired("""{"errcode":-1,"message":"口令失败"}""",true))
        assertTrue(api.isAuthExpired("""{"errcode":-1}""",true))
        assertEquals(ApiError.SERVER_ERROR,(api.parseGrades(denied,"20260") as ApiResult.Error).code)
        assertEquals(ApiError.PARSE_ERROR,(api.parseGrades("{}","20260") as ApiResult.Error).code)
        assertTrue((api.parseGrades("""{"xscj":[]}""","20260") as ApiResult.Success).data.isEmpty())
    }

    @Test fun nestedAndPlainGradesKeepRealValuesAndNulls() {
        val items="""[{"kcmc":"高等数学","xf":"4","kscj":"92","jd":"3.8"},{"kcmc":"艺术","kscj":"优秀","jd":null}]"""
        for(text in listOf("""{"xscj":$items}""","""{"data":{"xscj":$items}}""",org.json.JSONObject().put("xscj",items).toString())){
            val parsed=(api.parseGrades(text,"20260") as ApiResult.Success).data
            assertEquals(listOf("92","优秀"),parsed.map{it.score})
            assertEquals(null,parsed[1].gradePoint)
        }
    }

    @Test fun malformedIdentityOrCredentialCannotReplaceExistingSession() {
        for (body in listOf(
            """{"flag":"0","token":"ok"}""",
            """{"flag":"0","userid":"null","token":"ok"}""",
            """{"flag":"0","userid":"school_b","token":"null"}""",
            """{"flag":"0","userid":"school_b","token":null}""",
        )) {
            val result = api.parseLogin(body, "school", null)
            assertEquals(ApiError.PARSE_ERROR, (result as ApiResult.Error).code)
        }
        assertTrue(saved.isEmpty())
    }

    @Test fun renewalForDifferentUserDoesNotChangeProfile() {
        val initial = """{"flag":"0","token":"first","userid":"school_a","xm":"A"}"""
        val another = """{"flag":"0","token":"second","userid":"school_b","xm":"B"}"""
        assertTrue(api.parseLogin(initial, "school", null) is ApiResult.Success)
        val rejected = api.parseLogin(another, "school", "school_a")
        assertEquals(ApiError.ACCESS_DENIED, (rejected as ApiResult.Error).code)
        assertEquals(listOf("school_a"), saved)
        assertEquals("A", (api.getProfile() as ApiResult.Success).data.name)
    }
}
