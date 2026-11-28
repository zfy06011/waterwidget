package com.water.widget.campus

import com.water.widget.ble.DoorKeyDerivation
import com.water.widget.ble.InMemoryDoorBindingStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 官方门锁 → 蓝牙绑定的映射。
 *
 * 重点在「不合格就明确拒绝」：凑出一个 authKey 长度不对的绑定，
 * 上真机会表现成认证失败，排查成本远高于在落库前拦住。
 */
class CampusLockMapperTest {

    private fun lock(
        authKey: String = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ",
        identity: String = "a02b4393ffe0391b",
        bleMac: String = "80:30:00:21:41:53"
    ) = CampusLock(
        deviceId = "1694959476496724027",
        identity = identity,
        authKey = authKey,
        building = "9号男生宿舍",
        floor = "5层",
        room = "536房间",
        bleMac = bleMac,
        bleName = "TY",
        bleVendor = "LJ"
    )

    @Test
    fun `maps a complete lock`() {
        val result = CampusLockMapper.map(lock())
        assertTrue(result is CampusLockMapper.MappingResult.Ok)
        val binding = (result as CampusLockMapper.MappingResult.Ok).binding

        assertEquals("1694959476496724027", binding.serviceDeviceId)
        assertEquals("a02b4393ffe0391b", binding.identity)
        assertEquals("23456789ABCDEFGHJKLMNPQRSTUVWXYZ", binding.authKey)
        assertEquals("80:30:00:21:41:53", binding.bleMac)
        assertEquals(DoorKeyDerivation.RAND16_HEX, binding.rand16Hex)
        assertEquals("9号男生宿舍 5层 536房间", binding.label)
    }

    @Test
    fun `uses the protocol rand16 constant by default`() {
        val binding = (CampusLockMapper.map(lock()) as CampusLockMapper.MappingResult.Ok).binding
        assertEquals("b4e5ee57b1891da80026e0764477ad86", binding.rand16Hex)
    }

    @Test
    fun `rejects wrong auth key length and names the device`() {
        val result = CampusLockMapper.map(lock(authKey = "short"))
        assertTrue(result is CampusLockMapper.MappingResult.Rejected)
        val reason = (result as CampusLockMapper.MappingResult.Rejected).reason
        assertTrue("应说明长度问题：$reason", reason.contains("32"))
        assertTrue("应带上设备名便于定位：$reason", reason.contains("536"))
    }

    @Test
    fun `rejects blank identity`() {
        val result = CampusLockMapper.map(lock(identity = "  "))
        assertTrue(result is CampusLockMapper.MappingResult.Rejected)
    }

    @Test
    fun `rejects missing bluetooth mac`() {
        val result = CampusLockMapper.map(lock(bleMac = ""))
        assertTrue(result is CampusLockMapper.MappingResult.Rejected)
        assertTrue(
            (result as CampusLockMapper.MappingResult.Rejected).reason.contains("MAC")
        )
    }

    @Test
    fun `rejects malformed bluetooth mac`() {
        val result = CampusLockMapper.map(lock(bleMac = "80-30-00-21-41-53"))
        assertTrue(result is CampusLockMapper.MappingResult.Rejected)
    }

    @Test
    fun `accepts lower case mac`() {
        val result = CampusLockMapper.map(lock(bleMac = "80:30:00:21:41:53".lowercase()))
        assertTrue(result is CampusLockMapper.MappingResult.Ok)
    }

    @Test
    fun `trims accidental whitespace`() {
        val result = CampusLockMapper.map(
            lock(
                authKey = "  23456789ABCDEFGHJKLMNPQRSTUVWXYZ  ",
                identity = " a02b4393ffe0391b ",
                bleMac = " 80:30:00:21:41:53 "
            )
        )
        val binding = (result as CampusLockMapper.MappingResult.Ok).binding
        assertEquals("23456789ABCDEFGHJKLMNPQRSTUVWXYZ", binding.authKey)
        assertEquals("a02b4393ffe0391b", binding.identity)
    }

    @Test
    fun `mapAll keeps good locks and reports rejections`() {
        val (bindings, rejections) = CampusLockMapper.mapAll(
            listOf(
                lock(),
                lock(authKey = "bad", identity = "ffffffffffffffff"),
                lock(identity = "1111111111111111", bleMac = "AA:BB:CC:DD:EE:FF")
            )
        )
        assertEquals(2, bindings.size)
        assertEquals(1, rejections.size)
    }

    @Test
    fun `mapAll on empty input returns nothing`() {
        val (bindings, rejections) = CampusLockMapper.mapAll(emptyList())
        assertTrue(bindings.isEmpty())
        assertTrue(rejections.isEmpty())
    }
}

/**
 * 一次完整登录的编排：四步串起来并落库。
 */
class OfficialCampusLoginTest {

    private class ScriptedTransport(
        private val responses: List<CampusHttpResponse>
    ) : CampusHttpTransport {
        val requests = mutableListOf<CampusHttpRequest>()
        override fun execute(request: CampusHttpRequest): CampusHttpResponse {
            requests += request
            return responses.getOrElse(requests.size - 1) {
                CampusHttpResponse(500, """{"code":500,"success":false,"message":"exhausted"}""")
            }
        }
    }

    private fun ok(body: String) = CampusHttpResponse(200, body)

    private val locksBody = """
        {"list":[{"id":"1694959476496724027","buildingName":"9号男生宿舍","floorName":"5层",
          "roomName":"536房间","identity":"a02b4393ffe0391b",
          "authKey":"23456789ABCDEFGHJKLMNPQRSTUVWXYZ",
          "deviceInfoBluetooth":"{\"deviceId\":\"80:30:00:21:41:53\",\"name\":\"TY\",\"DeviceVendor\":\"LJ\"}"}]}
    """.trimIndent()

    private fun setup(
        vararg responses: CampusHttpResponse
    ): Triple<OfficialCampusLogin, ScriptedTransport, InMemoryDoorBindingStorage> {
        val transport = ScriptedTransport(responses.toList())
        val client = OfficialCampusClient(
            transport = transport,
            clock = { 1_795_684_970_821L }
        )
        val storage = InMemoryDoorBindingStorage()
        return Triple(OfficialCampusLogin(client, storage), transport, storage)
    }

    @Test
    fun `full login writes binding and sets current`() {
        val (login, transport, storage) = setup(
            ok("""{"code":200,"success":true,"data":"sess-1"}"""),
            ok("""{"access_token":"tok-1","userId":"u1"}"""),
            ok("""[{"id":"1965274801493258242","unitId":"1340877959464001625"}]"""),
            ok(locksBody)
        )

        val sent = login.sendSmsCode("13900000001")
        assertTrue(sent is OfficialCampusLogin.Outcome.SmsSent)
        val challenge = (sent as OfficialCampusLogin.Outcome.SmsSent).challenge

        val outcome = login.login(challenge, "123456")

        assertTrue("实际：$outcome", outcome is OfficialCampusLogin.Outcome.Success)
        val success = outcome as OfficialCampusLogin.Outcome.Success
        assertEquals(1, success.bindings.size)
        assertTrue(success.rejections.isEmpty())
        assertEquals("a02b4393ffe0391b", success.bindings.first().identity)

        // 落库并设为当前
        assertEquals(1, storage.readAll().size)
        assertEquals("a02b4393ffe0391b", storage.currentIdentity())
        assertEquals(4, transport.requests.size)
    }

    @Test
    fun `login switches selection when the old one is not in the new lock list`() {
        // 换宿舍/换账号后：旧选择不在新清单里，必须切到新锁，
        // 否则界面显示新锁、实际仍按旧锁去开，门打不开。
        val (login, _, storage) = setup(
            ok("""{"code":200,"success":true,"data":"sess-1"}"""),
            ok("""{"access_token":"tok-1"}"""),
            ok("""[{"id":"u1","unitId":"n1"}]"""),
            ok(locksBody)
        )
        storage.setCurrent("other-identity")

        val challenge = (login.sendSmsCode("13900000001") as OfficialCampusLogin.Outcome.SmsSent).challenge
        login.login(challenge, "123456")

        assertEquals(
            "旧选择不在新清单里时应切到新锁",
            "a02b4393ffe0391b",
            storage.currentIdentity()
        )
    }

    @Test
    fun `login keeps the selection when it is still in the new lock list`() {
        // 同一把锁重复登录，选择不应该跳动。
        val (login, _, storage) = setup(
            ok("""{"code":200,"success":true,"data":"sess-1"}"""),
            ok("""{"access_token":"tok-1"}"""),
            ok("""[{"id":"u1","unitId":"n1"}]"""),
            ok(locksBody)
        )
        storage.setCurrent("a02b4393ffe0391b")

        val challenge = (login.sendSmsCode("13900000001") as OfficialCampusLogin.Outcome.SmsSent).challenge
        login.login(challenge, "123456")

        assertEquals("a02b4393ffe0391b", storage.currentIdentity())
    }

    @Test
    fun `bad code stops after login step`() {
        val (login, transport, storage) = setup(
            ok("""{"code":200,"success":true,"data":"sess-1"}"""),
            ok("""{"code":400,"success":false,"message":"验证码错误"}""")
        )
        val challenge = (login.sendSmsCode("13900000001") as OfficialCampusLogin.Outcome.SmsSent).challenge

        val outcome = login.login(challenge, "000000")
        assertTrue(outcome is OfficialCampusLogin.Outcome.Failed)
        assertEquals(
            CampusFailure.BAD_CREDENTIALS,
            (outcome as OfficialCampusLogin.Outcome.Failed).failure
        )
        assertEquals("验证码错误", outcome.message)
        assertTrue("登录失败后不应继续请求", transport.requests.size == 2)
        assertTrue("失败时不该写库", storage.readAll().isEmpty())
    }

    @Test
    fun `no usable locks reports identity and message`() {
        val (login, _, storage) = setup(
            ok("""{"code":200,"success":true,"data":"sess-1"}"""),
            ok("""{"access_token":"tok-1"}"""),
            ok("""[{"id":"u1","unitId":"n1"}]"""),
            ok("""{"list":[]}""")
        )
        val challenge = (login.sendSmsCode("13900000001") as OfficialCampusLogin.Outcome.SmsSent).challenge

        val outcome = login.login(challenge, "123456")
        assertTrue(outcome is OfficialCampusLogin.Outcome.NoLocks)
        assertEquals("u1", (outcome as OfficialCampusLogin.Outcome.NoLocks).identity.userId)
        assertTrue(storage.readAll().isEmpty())
    }

    @Test
    fun `locks with bad auth key are skipped and reported`() {
        val badBody = """
            {"list":[{"id":"1","identity":"bad","authKey":"oops","buildingName":"X"}]}
        """.trimIndent()
        val (login, _, storage) = setup(
            ok("""{"code":200,"success":true,"data":"sess-1"}"""),
            ok("""{"access_token":"tok-1"}"""),
            ok("""[{"id":"u1","unitId":"n1"}]"""),
            ok(badBody)
        )
        val challenge = (login.sendSmsCode("13900000001") as OfficialCampusLogin.Outcome.SmsSent).challenge

        val outcome = login.login(challenge, "123456")
        assertTrue("全都不合格时应报 NoLocks", outcome is OfficialCampusLogin.Outcome.NoLocks)
        assertTrue(storage.readAll().isEmpty())
    }

    @Test
    fun `send sms masks the phone in the message`() {
        val (login, _, _) = setup(ok("""{"code":200,"success":true,"data":"sess-1"}"""))
        val outcome = login.sendSmsCode("13900000001") as OfficialCampusLogin.Outcome.SmsSent
        assertTrue(outcome.message.contains("139****0001"))
        assertTrue("不应回显完整手机号", !outcome.message.contains("13900000001"))
    }

    @Test
    fun `send sms failure surfaces reason`() {
        val (login, _, _) = setup(ok("""{"code":200,"success":true,"data":null}"""))
        val outcome = login.sendSmsCode("13900000001")
        assertTrue(outcome is OfficialCampusLogin.Outcome.Failed)
    }
}
