package com.water.widget.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 官方链路客户端的解析与错误映射。
 *
 * 样本全部来自真机/参考实现实际见到的响应形态（裸数组、`{data:[...]}`、
 * `{code,success,message,data}` 信封），不联网、不依赖时钟：
 * [OfficialCampusClient] 的 `clock` 与 `transport` 都从构造参数注入。
 */
class OfficialCampusClientTest {

    // -----------------------------------------------------------------
    // 测试脚手架
    // -----------------------------------------------------------------

    /** 记录请求并按预设顺序回放的传输层。 */
    private class FakeTransport(private val responses: List<CampusHttpResponse>) : CampusHttpTransport {
        val requests = mutableListOf<CampusHttpRequest>()
        override fun execute(request: CampusHttpRequest): CampusHttpResponse {
            requests += request
            return responses.getOrElse(requests.size - 1) {
                CampusHttpResponse(500, """{"code":500,"success":false,"message":"no more"}""")
            }
        }
    }

    private fun client(vararg responses: CampusHttpResponse): Pair<OfficialCampusClient, FakeTransport> {
        val transport = FakeTransport(responses.toList())
        val client = OfficialCampusClient(
            transport = transport,
            clock = { 1_795_684_970_821L },
            salt = XSign.SALT
        )
        return client to transport
    }

    private fun ok(body: String) = CampusHttpResponse(200, body)

    // -----------------------------------------------------------------
    // 发码
    // -----------------------------------------------------------------

    @Test
    fun `send sms code reads session id from bare string data`() {
        val (c, transport) = client(ok("""{"code":200,"success":true,"message":"调用成功","data":"sess-abc"}"""))

        val result = c.sendSmsCode("13900000001")

        assertTrue(result is CampusResult.Ok)
        assertEquals("sess-abc", (result as CampusResult.Ok).value.sessionId)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `send sms code reads session id from object data`() {
        val (c, _) = client(ok("""{"code":200,"success":true,"data":{"sessionId":"sess-obj"}}"""))
        val result = c.sendSmsCode("13900000001")
        assertEquals("sess-obj", (result as CampusResult.Ok).value.sessionId)
    }

    @Test
    fun `send sms code rejects bad phone before any request`() {
        val (c, transport) = client(ok("{}"))
        val result = c.sendSmsCode("12345")
        assertTrue(result is CampusResult.Err)
        assertEquals(CampusFailure.BAD_INPUT, (result as CampusResult.Err).failure)
        assertTrue("手机号不合法时不应发出请求", transport.requests.isEmpty())
    }

    @Test
    fun `send sms code reports server message when data is null`() {
        // 实测形态：号码未绑定/超限时 code=200 但 data=null。
        // 不能把服务端的「调用成功」直接甩给用户，必须说明真实情况。
        val (c, _) = client(ok("""{"code":200,"success":true,"message":"调用成功","data":null}"""))
        val result = c.sendSmsCode("13900000001")
        assertTrue(result is CampusResult.Err)
        val message = (result as CampusResult.Err).message
        assertTrue("应说明未拿到发码结果：$message", message.contains("没有收到发码结果"))
        assertTrue("不应回显误导性的「调用成功」：$message", !message.contains("（服务端：调用成功）"))
    }

    @Test
    fun `send sms code signs the request`() {
        val (c, transport) = client(ok("""{"code":200,"success":true,"data":"s"}"""))
        c.sendSmsCode("13900000001")

        val request = transport.requests.first()
        assertEquals("POST", request.method)
        assertEquals("https://k8s-user.toplion.com.cn/sms/code/send", request.url)
        assertEquals(XSign.APP_ID, request.headers["appId"])
        assertEquals("1795684970821", request.headers["x-timestamp"])
        assertEquals("""{"mobile":"13900000001"}""", String(request.body!!, Charsets.UTF_8))

        // x-sign 必须与用同一 timestamp 独立算出的值一致
        val expected = XSign.sign(
            "/sms/code/send",
            mapOf("mobile" to "13900000001"),
            "1795684970821"
        )
        assertEquals(expected.sign, request.headers["x-sign"])
    }

    // -----------------------------------------------------------------
    // 登录
    // -----------------------------------------------------------------

    @Test
    fun `login extracts access token and uses upper case user type`() {
        val (c, transport) = client(ok("""{"access_token":"tok-1","userId":"u-9","scope":"all"}"""))

        val result = c.loginBySms(SmsChallenge("sess-abc", "13900000001"), "123456")

        assertTrue(result is CampusResult.Ok)
        val token = (result as CampusResult.Ok).value
        assertEquals("tok-1", token.accessToken)
        assertEquals("u-9", token.userId)

        val body = String(transport.requests.first().body!!, Charsets.UTF_8)
        assertTrue("登录必须用大写 CONSUMER，实际：$body", body.contains(""""userType":"CONSUMER""""))
        assertTrue(body.contains(""""sessionId":"sess-abc""""))
        assertTrue(body.contains(""""code":"123456""""))
    }

    @Test
    fun `login fails clearly when token missing`() {
        val (c, _) = client(ok("""{"code":400,"message":"验证码错误"}"""))
        val result = c.loginBySms(SmsChallenge("s", "13900000001"), "000000")
        assertTrue(result is CampusResult.Err)
        assertEquals("验证码错误", (result as CampusResult.Err).message)
    }

    @Test
    fun `login rejects too short code without request`() {
        val (c, transport) = client(ok("{}"))
        val result = c.loginBySms(SmsChallenge("s", "13900000001"), "12")
        assertEquals(CampusFailure.BAD_INPUT, (result as CampusResult.Err).failure)
        assertTrue(transport.requests.isEmpty())
    }

    // -----------------------------------------------------------------
    // 当前用户
    // -----------------------------------------------------------------

    @Test
    fun `current user parses bare array`() {
        val (c, transport) = client(
            ok("""[{"id":"1965274801493258242","unitId":"1340878474117709911","name":"张三"}]""")
        )
        val result = c.currentUser(CampusToken("tok-1"))
        val identity = (result as CampusResult.Ok).value
        assertEquals("1965274801493258242", identity.userId)
        assertEquals("1340878474117709911", identity.unitId)
        assertEquals("张三", identity.name)

        val request = transport.requests.first()
        assertEquals(
            "https://k8s-cloud-union-development.toplion.com.cn/api/user/current?userType=Consumer",
            request.url
        )
        assertEquals("Bearer tok-1", request.headers["Authorization"])
    }

    @Test
    fun `current user parses wrapped data array`() {
        val (c, _) = client(ok("""{"data":[{"id":"u1","unitId":"n1"}]}"""))
        val identity = (c.currentUser(CampusToken("t")) as CampusResult.Ok).value
        assertEquals("u1", identity.userId)
    }

    @Test
    fun `current user accepts userId alias`() {
        val (c, _) = client(ok("""[{"userId":"u2","unitId":"n2"}]"""))
        val identity = (c.currentUser(CampusToken("t")) as CampusResult.Ok).value
        assertEquals("u2", identity.userId)
    }

    @Test
    fun `current user flags missing unit id`() {
        val (c, _) = client(ok("""[{"id":"u1"}]"""))
        val result = c.currentUser(CampusToken("t"))
        assertTrue(result is CampusResult.Err)
        assertTrue((result as CampusResult.Err).message.contains("userId/unitId"))
    }

    @Test
    fun `current user reports unparsable body`() {
        val (c, _) = client(ok("<html>login</html>"))
        val result = c.currentUser(CampusToken("t"))
        assertEquals(CampusFailure.BAD_RESPONSE, (result as CampusResult.Err).failure)
    }

    // -----------------------------------------------------------------
    // 门锁列表
    // -----------------------------------------------------------------

    @Test
    fun `locks parses auth key and bluetooth info`() {
        val body = """
            [{"id":"1694959476496724027","identity":"a02b4393ffe0391b",
              "authKey":"23456789ABCDEFGHJKLMNPQRSTUVWXYZ",
              "buildingName":"9号男生宿舍","floorName":"5层","roomName":"536房间",
              "deviceInfoBluetooth":"{\"deviceId\":\"80:30:00:21:41:53\",\"localName\":\"TY\",\"DeviceVendor\":\"LJ\"}"}]
        """.trimIndent()
        val (c, transport) = client(ok(body))

        val result = c.locks(CampusToken("tok-1"), CampusIdentity("u1", "n1"))
        val locks = (result as CampusResult.Ok).value
        assertEquals(1, locks.size)

        val lock = locks.first()
        assertEquals("1694959476496724027", lock.deviceId)
        assertEquals("a02b4393ffe0391b", lock.identity)
        assertEquals("23456789ABCDEFGHJKLMNPQRSTUVWXYZ", lock.authKey)
        assertEquals("80:30:00:21:41:53", lock.bleMac)
        assertEquals("TY", lock.bleName)
        assertEquals("LJ", lock.bleVendor)
        assertEquals("9号男生宿舍 5层 536房间", lock.displayLabel)

        assertEquals(
            "https://k8s-lock.toplion.com.cn/api/applets/device/detail/u1/n1",
            transport.requests.first().url
        )
    }

    @Test
    fun `locks drops entries without usable auth key`() {
        val body = """
            [{"id":"1","identity":"aa","authKey":"short"},
             {"id":"2","identity":"bb","authKey":"${"k".repeat(32)}"}]
        """.trimIndent()
        val (c, _) = client(ok(body))
        val locks = (c.locks(CampusToken("t"), CampusIdentity("u", "n")) as CampusResult.Ok).value
        assertEquals("authKey 长度不对的条目必须丢弃", 1, locks.size)
        assertEquals("2", locks.first().deviceId)
    }

    @Test
    fun `locks parses the list envelope seen on the live server`() {
        // 实测响应形态：`{"list":[{...}]}` —— 不是裸数组，也不是 data/records。
        // 这一条来自 2026-11-26 用真实 token 打锁服务得到的真实结构。
        val body = """
            {"list":[{"id":"1694959476496724027","name":"9-536","quantity":"21",
              "buildingName":"9号男生宿舍","floorName":"5层","roomName":"536房间",
              "identity":"a02b4393ffe0391b","authKey":"23456789ABCDEFGHJKLMNPQRSTUVWXYZ",
              "needActive":false,
              "deviceInfoBluetooth":"{\"deviceId\":\"80:30:00:21:41:53\",\"name\":\"TY\",\"RSSI\":-63,\"connectable\":true,\"DeviceVendor\":\"LJ\"}"}]}
        """.trimIndent()
        val (c, _) = client(ok(body))

        val result = c.locks(CampusToken("tok"), CampusIdentity("1965274801493258242", "1340877959464001625"))
        val lock = (result as CampusResult.Ok).value.first()

        assertEquals("1694959476496724027", lock.deviceId)
        assertEquals("a02b4393ffe0391b", lock.identity)
        assertEquals("23456789ABCDEFGHJKLMNPQRSTUVWXYZ", lock.authKey)
        assertEquals("80:30:00:21:41:53", lock.bleMac)
        assertEquals("TY", lock.bleName)
        assertEquals("LJ", lock.bleVendor)
        assertEquals("9号男生宿舍 5层 536房间", lock.displayLabel)
    }

    @Test
    fun `locks reports empty list as rejection`() {
        val (c, _) = client(ok("[]"))
        val result = c.locks(CampusToken("t"), CampusIdentity("u", "n"))
        assertTrue(result is CampusResult.Err)
    }

    @Test
    fun `locks parses records style payload`() {
        val body = """{"data":{"records":[{"id":"9","identity":"cc","authKey":"${"k".repeat(32)}"}]}}"""
        val (c, _) = client(ok(body))
        val locks = (c.locks(CampusToken("t"), CampusIdentity("u", "n")) as CampusResult.Ok).value
        assertEquals("9", locks.first().deviceId)
    }

    // -----------------------------------------------------------------
    // 错误映射
    // -----------------------------------------------------------------

    @Test
    fun `http failure maps to network`() {
        val transport = object : CampusHttpTransport {
            override fun execute(request: CampusHttpRequest): CampusHttpResponse =
                throw java.io.IOException("boom")
        }
        val c = OfficialCampusClient(transport = transport)
        val result = c.sendSmsCode("13900000001")
        assertEquals(CampusFailure.NETWORK, (result as CampusResult.Err).failure)
    }

    @Test
    fun `server business error keeps its message`() {
        val (c, _) = client(ok("""{"code":403,"success":false,"message":"无权访问"}"""))
        val result = c.sendSmsCode("13900000001")
        val err = result as CampusResult.Err
        assertEquals("无权访问", err.message)
    }

    @Test
    fun `rate limit code maps to rate limited`() {
        val (c, _) = client(ok("""{"code":429,"success":false,"message":"太频繁"}"""))
        val result = c.sendSmsCode("13900000001")
        assertEquals(CampusFailure.RATE_LIMITED, (result as CampusResult.Err).failure)
    }

    @Test
    fun `non json body maps to bad response`() {
        val (c, _) = client(ok("<html>oops</html>"))
        val result = c.sendSmsCode("13900000001")
        assertNotNull(result)
        assertEquals(CampusFailure.BAD_RESPONSE, (result as CampusResult.Err).failure)
    }

    // -----------------------------------------------------------------
    // userType 大小写（服务端本来就不一致）
    // -----------------------------------------------------------------

    @Test
    fun `user type casing differs between login and query`() {
        assertEquals("CONSUMER", OfficialCampusClient.LOGIN_USER_TYPE)
        assertEquals("Consumer", OfficialCampusClient.QUERY_USER_TYPE)
    }
}
