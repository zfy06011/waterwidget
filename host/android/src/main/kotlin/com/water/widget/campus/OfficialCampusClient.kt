package com.water.widget.campus

import org.json.JSONArray
import org.json.JSONObject

/**
 * 官方 `toplion` 链路客户端：短信登录 → 取 userId/unitId → 取门锁 authKey。
 *
 * ## 链路（全部出自已跑通的参考实现 `frida/lock_authkey.py`）
 *
 * ```
 * POST k8s-user                    /sms/code/send   {mobile}                      → data(sessionId)
 * POST k8s-user                    /sms/code/login  {userType,sessionId,code}     → access_token
 * GET  k8s-cloud-union-development /api/user/current?userType=Consumer            → id, unitId
 * GET  k8s-lock                    /api/applets/device/detail/{userId}/{unitId}   → authKey, identity…
 * ```
 *
 * ## 两个必须照抄的细节
 *
 * 1. **`userType` 大小写不一致**：发码/登录是 `CONSUMER`，查用户是 `Consumer`。
 *    这是服务端本来的行为，改成统一大小写会被判参数错误。
 * 2. **查询用户返回的是数组**，取第一个元素；有的部署返回 `{data:[...]}`，两种都要兜住。
 *
 * ## 不需要的东西
 *
 * 这条链路**不需要** `campusCode` / `campusAppId`。服务端只校验请求头 `appId` 与 `x-sign`，
 * 这也是为什么此前 `secrets.properties` 里那两项为空也能走通官方接口。
 */
class OfficialCampusClient(
    private val transport: CampusHttpTransport = HttpUrlTransport(),
    private val hosts: CampusHosts = CampusHosts.DEFAULT,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val salt: String = XSign.SALT
) {

    /** 四个官方 host。 */
    data class CampusHosts(
        val user: String,
        val developer: String,
        val lock: String,
        val cloud: String
    ) {
        companion object {
            val DEFAULT = CampusHosts(
                user = "https://k8s-user.toplion.com.cn",
                developer = "https://k8s-cloud-union-development.toplion.com.cn",
                lock = "https://k8s-lock.toplion.com.cn",
                cloud = "https://k8s-cloud-union-operate.toplion.com.cn"
            )
        }
    }

    // -----------------------------------------------------------------
    // 第一步：发短信验证码
    // -----------------------------------------------------------------

    /**
     * 请求发送短信验证码。
     *
     * @return `sessionId`，登录时必须带上；服务端未给 `data` 时按业务失败处理
     */
    fun sendSmsCode(mobile: String): CampusResult<SmsChallenge> {
        val trimmed = mobile.trim()
        if (!trimmed.matches(Regex("^1\\d{10}$"))) {
            return CampusResult.err(CampusFailure.BAD_INPUT, "请输入 11 位手机号")
        }
        val response = post(
            host = hosts.user,
            path = "/sms/code/send",
            body = JSONObject().put("mobile", trimmed)
        )
        return when (val parsed = readEnvelope(response)) {
            is Envelope.Failed -> CampusResult.err(parsed.failure, parsed.message)
            is Envelope.Ok -> {
                // `data` 可能是裸字符串（参考实现见到的形态），也可能是 `{sessionId: "..."}`。
                val sessionId = when (val data = parsed.data) {
                    null, JSONObject.NULL -> ""
                    is String -> data
                    is JSONObject -> data.optString("sessionId")
                        .ifBlank { data.optString("id") }
                    else -> data.toString()
                }
                if (sessionId.isBlank() || sessionId == "null") {
                    // 实测：号码未绑定校园账号时，服务端仍回 `code:200 message:"调用成功" data:null`。
                    // 直接透出「调用成功」会误导用户以为发出去了，所以这里改写成人话，
                    // 但保留原文在括号里，便于对照后台。
                    val echoed = parsed.message.takeIf { it.isNotBlank() && it != "调用成功" }
                    CampusResult.err(
                        CampusFailure.CODE_EXPIRED,
                        buildString {
                            append("没有收到发码结果，请确认该手机号已绑定校园账号")
                            if (echoed != null) append("（服务端：$echoed）")
                        }
                    )
                } else {
                    CampusResult.ok(SmsChallenge(sessionId = sessionId, mobile = trimmed))
                }
            }
        }
    }

    // -----------------------------------------------------------------
    // 第二步：短信验证码登录
    // -----------------------------------------------------------------

    fun loginBySms(challenge: SmsChallenge, code: String): CampusResult<CampusToken> {
        val trimmed = code.trim()
        if (trimmed.length < 4) {
            return CampusResult.err(CampusFailure.BAD_INPUT, "请输入短信验证码")
        }
        val response = post(
            host = hosts.user,
            path = "/sms/code/login",
            body = JSONObject()
                .put("userType", LOGIN_USER_TYPE)
                .put("sessionId", challenge.sessionId)
                .put("code", trimmed)
        )
        val envelope = readEnvelope(response)
        if (envelope is Envelope.Failed) {
            return CampusResult.err(envelope.failure, envelope.message)
        }
        // 登录响应的 `access_token` 在**顶层**，不在 `data` 里（参考实现直接读顶层）。
        // 有的部署会包一层 `{data:{access_token}}`，两种都兜住。
        val envelopeOk = envelope as Envelope.Ok
        val payload = (envelopeOk.data as? JSONObject) ?: envelopeOk.raw
        val token = payload.optString("access_token").takeIf { it.isNotBlank() }
            ?: return CampusResult.err(
                CampusFailure.BAD_CREDENTIALS,
                payload.optString("message").ifBlank { "登录失败，未拿到 access_token" }
            )
        return CampusResult.ok(
            CampusToken(
                accessToken = token,
                userId = payload.optString("userId"),
                scope = payload.optString("scope"),
                refreshToken = payload.optString("refresh_token"),
                expiresInSeconds = payload.optLong("expires_in", 0L)
            )
        )
    }

    // -----------------------------------------------------------------
    // 第三步：取 userId / unitId
    // -----------------------------------------------------------------

    fun currentUser(token: CampusToken): CampusResult<CampusIdentity> {
        val response = get(
            host = hosts.developer,
            path = "/api/user/current?userType=$QUERY_USER_TYPE",
            token = token.accessToken
        )
        val body = response.body
        if (body.isBlank()) {
            return CampusResult.err(CampusFailure.NETWORK, "用户信息响应为空")
        }
        // 两种形态都兜住：裸数组 / {data:[...]}
        val array = runCatching { JSONArray(body) }.getOrNull()
            ?: runCatching { JSONObject(body).optJSONArray("data") }.getOrNull()
        if (array == null) {
            return CampusResult.err(
                CampusFailure.BAD_RESPONSE,
                "用户信息格式无法识别：${body.take(160)}"
            )
        }
        if (array.length() == 0) {
            return CampusResult.err(CampusFailure.BAD_CREDENTIALS, "该账号没有校园用户信息")
        }
        val user = array.optJSONObject(0) ?: return CampusResult.err(
            CampusFailure.BAD_RESPONSE,
            "用户信息首元素不是对象"
        )
        val userId = user.optString("id").ifBlank { user.optString("userId") }
        val unitId = user.optString("unitId")
        if (userId.isBlank() || unitId.isBlank()) {
            return CampusResult.err(
                CampusFailure.BAD_CREDENTIALS,
                "账号缺少 userId/unitId，可能尚未绑定校园身份"
            )
        }
        return CampusResult.ok(
            CampusIdentity(
                userId = userId,
                unitId = unitId,
                name = user.optString("name").ifBlank { user.optString("realName") },
                phone = user.optString("mobile").ifBlank { user.optString("phone") }
            )
        )
    }

    // -----------------------------------------------------------------
    // 第四步：取门锁列表（含 authKey）
    // -----------------------------------------------------------------

    fun locks(token: CampusToken, identity: CampusIdentity): CampusResult<List<CampusLock>> {
        val path = "/api/applets/device/detail/${identity.userId}/${identity.unitId}"
        val response = get(host = hosts.lock, path = path, token = token.accessToken)
        val body = response.body
        if (body.isBlank()) {
            return CampusResult.err(CampusFailure.NETWORK, "门锁列表响应为空")
        }
        val array = runCatching { JSONArray(body) }.getOrNull()
            ?: runCatching { JSONObject(body).optJSONArray("data") }.getOrNull()
            ?: runCatching {
                JSONObject(body).optJSONObject("data")?.optJSONArray("records")
            }.getOrNull()
            // 实测形态：门锁列表是 `{"list":[...]}`（不是裸数组，也不是 data/records）
            ?: runCatching { JSONObject(body).optJSONArray("list") }.getOrNull()
            ?: runCatching {
                JSONObject(body).optJSONObject("data")?.optJSONArray("list")
            }.getOrNull()
        if (array == null) {
            return CampusResult.err(
                CampusFailure.BAD_RESPONSE,
                "门锁列表格式无法识别：${body.take(160)}"
            )
        }
        val locks = (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let(::parseLock)
        }
        if (locks.isEmpty()) {
            return CampusResult.err(CampusFailure.BAD_CREDENTIALS, "该账号下没有可用门锁")
        }
        return CampusResult.ok(locks)
    }

    /**
     * 把服务端门锁对象整理成开锁需要的字段。
     *
     * `authKey` 缺失的条目直接丢弃：没有它无法完成蓝牙认证，留着只会让人误以为能开。
     */
    private fun parseLock(obj: JSONObject): CampusLock? {
        val authKey = obj.optString("authKey")
        val identity = obj.optString("identity")
        if (authKey.length != 32 || identity.isBlank()) return null

        val bluetooth = runCatching {
            obj.optString("deviceInfoBluetooth").takeIf { it.isNotBlank() }?.let(::JSONObject)
        }.getOrNull()

        return CampusLock(
            deviceId = obj.optString("id"),
            identity = identity,
            authKey = authKey,
            name = obj.optString("name"),
            building = obj.optString("buildingName"),
            floor = obj.optString("floorName"),
            room = obj.optString("roomName").ifBlank { obj.optString("dormitoryName") },
            bleMac = bluetooth?.optString("deviceId").orEmpty(),
            // 实测两种键名都出现过：设备信息里是 `name`，小程序广播里是 `localName`。
            bleName = bluetooth?.optString("localName").orEmpty()
                .ifBlank { bluetooth?.optString("name").orEmpty() },
            bleVendor = bluetooth?.optString("DeviceVendor").orEmpty()
        )
    }

    // -----------------------------------------------------------------
    // HTTP
    // -----------------------------------------------------------------

    private fun post(host: String, path: String, body: JSONObject): CampusHttpResponse {
        val timestamp = clock().toString()
        val fields = LinkedHashMap<String, Any?>()
        body.keys().forEach { key -> fields[key] = body.opt(key) }
        val signed = XSign.sign(path, fields, timestamp, salt)
        return execute(
            CampusHttpRequest(
                method = "POST",
                url = host + path,
                headers = headers(signed, token = null),
                body = body.toString().toByteArray(Charsets.UTF_8)
            )
        )
    }

    private fun get(host: String, path: String, token: String): CampusHttpResponse {
        val timestamp = clock().toString()
        val signed = XSign.sign(path, body = null, timestamp = timestamp, salt = salt)
        return execute(
            CampusHttpRequest(
                method = "GET",
                url = host + path,
                headers = headers(signed, token)
            )
        )
    }

    private fun headers(signed: XSign.Result, token: String?): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        map["User-Agent"] = USER_AGENT
        map[XSign.HEADER_APP_ID] = XSign.APP_ID
        map[XSign.HEADER_SIGN] = signed.sign
        map[XSign.HEADER_TIMESTAMP] = signed.timestamp
        map["Content-Type"] = "application/json"
        if (!token.isNullOrBlank()) map["Authorization"] = "Bearer $token"
        return map
    }

    /**
     * 执行请求。传输层抛的所有 IO 异常都收敛成 [CampusResult.Err]，
     * 让调用方只处理一种失败形态。
     */
    private fun execute(request: CampusHttpRequest): CampusHttpResponse =
        runCatching { transport.execute(request) }
            .getOrElse { error ->
                CampusHttpResponse(status = -1, body = "NETWORK:${error.message.orEmpty()}")
            }

    /** 官方响应信封：`{code, success, message, data}`。 */
    private sealed class Envelope {
        /** [raw] 保留整个响应对象：登录的 `access_token` 在顶层，不在 `data` 里。 */
        data class Ok(val data: Any?, val message: String, val raw: JSONObject) : Envelope()
        data class Failed(val failure: CampusFailure, val message: String) : Envelope()
    }

    private fun readEnvelope(response: CampusHttpResponse): Envelope {
        if (response.status == -1) {
            return Envelope.Failed(
                CampusFailure.NETWORK,
                "网络请求失败：${response.body.removePrefix("NETWORK:")}"
            )
        }
        val json = runCatching { JSONObject(response.body) }.getOrNull()
            ?: return Envelope.Failed(
                if (response.status in 200..299) CampusFailure.BAD_RESPONSE else CampusFailure.BAD_CREDENTIALS,
                "响应无法解析（HTTP ${response.status}）：${response.body.take(160)}"
            )
        val code = json.optInt("code", response.status)
        val success = json.optBoolean("success", code == 200)
        if (!success || code != 200) {
            val message = json.optString("message").ifBlank { "服务端返回 code=$code" }
            val failure = when (code) {
                401, 403 -> CampusFailure.SESSION_EXPIRED
                429 -> CampusFailure.RATE_LIMITED
                in 400..499 -> CampusFailure.BAD_CREDENTIALS
                else -> CampusFailure.SERVER
            }
            return Envelope.Failed(failure, message)
        }
        return Envelope.Ok(
            data = json.opt("data"),
            message = json.optString("message"),
            raw = json
        )
    }

    companion object {
        /** 登录链路用大写。 */
        const val LOGIN_USER_TYPE = "CONSUMER"

        /** 查询用户用小写开头，与登录不同 —— 服务端本来的行为。 */
        const val QUERY_USER_TYPE = "Consumer"

        const val USER_AGENT = "okhttp/4.9.0"
    }
}

/** 短信发码成功后拿到的挑战。 */
data class SmsChallenge(val sessionId: String, val mobile: String)

/** 登录换到的令牌。 */
data class CampusToken(
    val accessToken: String,
    val userId: String = "",
    val scope: String = "",
    val refreshToken: String = "",
    val expiresInSeconds: Long = 0L
)

/** 校园身份。 */
data class CampusIdentity(
    val userId: String,
    val unitId: String,
    val name: String = "",
    val phone: String = ""
)

/** 一把带 authKey 的门锁。字段对齐蓝牙开锁所需。 */
data class CampusLock(
    val deviceId: String,
    val identity: String,
    val authKey: String,
    val name: String = "",
    val building: String = "",
    val floor: String = "",
    val room: String = "",
    val bleMac: String = "",
    val bleName: String = "",
    val bleVendor: String = ""
) {
    /** 可直接落库/展示的名称，如「9号宿舍 5层 536房间」。 */
    val displayLabel: String
        get() = listOf(building, floor, room).filter { it.isNotBlank() }.joinToString(" ")
            .ifBlank { name.ifBlank { "门锁 ${identity.takeLast(4)}" } }
}
