package com.water.widget.wplug

import android.content.Context
import android.content.Intent
import com.water.widget.LocalDeviceEndpoints
import com.water.widget.LocalDeviceType
import com.water.widget.ble.KeystoreSecretCipher
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal interface V2UiActions {
    suspend fun confirm(title: String, message: String): Boolean
    suspend fun scan(): String?
    fun openCheckout(provider: String, destination: String): Boolean
    suspend fun requestNearby(): Boolean
    fun openDeviceSettings(intent: Intent): Boolean
    fun foreground(): Boolean
}

internal class V2Broker(
    private val context: Context,
    private val store: WplugStore,
    private val record: WplugRecord,
    private val ui: V2UiActions
) {
    private val manifest = record.manifest
    private val runtime = requireNotNull(manifest.runtime)
    private val prefs = context.getSharedPreferences("wplug_sessions", Context.MODE_PRIVATE)
    private val storage = context.getSharedPreferences("wplug_local_data", Context.MODE_PRIVATE)
    private val cipher = KeystoreSecretCipher("waterwidget_wplug_sessions")
    private val prefix = "${manifest.id}:v2:${manifest.fingerprint}:"
    private var checkout = emptyMap<String, String>()
    private val devices = LocalDeviceEndpoints(context)
    private val schedules = V2Schedules(context)

    suspend fun call(raw: String): String {
        val request = JSONObject(raw)
        val params = request.optJSONObject("params") ?: JSONObject()
        val result = when (request.optString("method")) {
            "camera.scan" -> {
                requireActive("camera.scan")
                check(ui.confirm("打开扫码相机", manifest.name)) { "已取消" }
                requireActive("camera.scan")
                JSONObject().put("text", ui.scan()?.take(2048) ?: JSONObject.NULL)
            }
            "network.request" -> request(params)
            "code.qr" -> withContext(Dispatchers.Default) {
                checkActive("code.qr")
                val content = params.getString("text")
                require(content.encodeToByteArray().size in 1..1024)
                val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0,
                    mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
                val cells = buildString(matrix.width * matrix.height) {
                    for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                        append(if (matrix.get(x, y)) '1' else '0')
                    }
                }
                JSONObject().put("size", matrix.width).put("cells", cells)
            }
            "localTask.status", "localTask.authorize", "localTask.run" -> localTask(request.getString("method"))
            "schedule.state", "schedule.set", "schedule.disable", "schedule.permission" ->
                schedule(request.getString("method"), params)
            "localDevice.state", "localDevice.setup", "localDevice.permission", "localDevice.run" ->
                localDevice(request.getString("method"), params)
            "storage.get", "storage.set" -> accessStorage(request.getString("method"), params)
            "checkout.open" -> {
                requireActive("payment.request")
                val provider = params.getString("provider")
                val target = requireNotNull(checkout[provider]) { "当前没有可用的收银台" }
                checkout = emptyMap()
                val service = if (provider == "alipay") "支付宝" else java.net.URI(target).host
                val confirmed = ui.confirm("打开官方收银台", "${manifest.name}\n$service")
                if (confirmed) requireActive("payment.request")
                JSONObject().put("opened", confirmed && ui.openCheckout(provider, target))
            }
            "vault.clear" -> withContext(Dispatchers.IO) {
                synchronized(store) {
                    checkActive("vault.session")
                    val editor = prefs.edit()
                    prefs.all.keys.filter { it.startsWith(prefix) }.forEach(editor::remove)
                    check(editor.commit())
                }
                JSONObject().put("signedIn", false)
            }
            "vault.status" -> withContext(Dispatchers.IO) {
                checkActive("vault.session")
                JSONObject().put("signedIn", runtime.operations.values.any { token(it.domain) != null })
            }
            else -> error("未支持的插件能力")
        }
        return JSONObject().put("ok", true).put("result", result).toString()
    }

    private suspend fun localDevice(method: String, params: JSONObject): JSONObject {
        val type = LocalDeviceType.parse(params.getString("type"))
        requireActive(type.capability)
        return when (method) {
            "localDevice.state" -> withContext(Dispatchers.IO) { devices.state(type) }
            "localDevice.setup" -> {
                if (!ui.confirm("打开设备设置", "${manifest.name}\n${type.title}")) return result("cancelled")
                requireActive(type.capability)
                result(if (ui.foreground() && ui.openDeviceSettings(devices.setupIntent(type))) "opened" else "failed")
            }
            "localDevice.permission" -> {
                check(type == LocalDeviceType.LOCK)
                if (!ui.confirm("允许使用附近设备", "${manifest.name}\n${type.title}")) return result("cancelled")
                requireActive(type.capability)
                result(if (ui.foreground() && ui.requestNearby()) "granted" else "denied")
            }
            else -> {
                val action = withContext(Dispatchers.IO) { devices.prepare(type, params.getString("command")) }
                if (!ui.confirm(action.title, "${manifest.name}\n${action.description}")) return result("cancelled")
                requireActive(type.capability)
                if (!ui.foreground()) return result("cancelled")
                result(action.run())
            }
        }
    }

    private fun result(status: String) = JSONObject().put("status", status)

    private suspend fun localTask(method: String): JSONObject {
        requireActive("local.tasks")
        if (method == "localTask.status") return V2LocalTask.status(context)
        if (method == "localTask.authorize") {
            val accepted = ui.confirm("确认任务风险", "${manifest.name}\n" +
                "运行这类账号任务可能触发服务方限制，导致积分扣除、任务失败或账号受限。请确认已了解并自愿运行。")
            if (!accepted) return result("cancelled")
            requireActive("local.tasks")
            if (!ui.foreground()) return result("cancelled")
            V2LocalTask.authorize(context)
            return V2LocalTask.status(context)
        }
        if (!ui.confirm("现在运行账号任务", manifest.name)) return result("cancelled")
        requireActive("local.tasks")
        return if (ui.foreground()) V2LocalTask.start(context) else result("cancelled")
    }

    private suspend fun schedule(method: String, params: JSONObject): JSONObject {
        requireActive("background.schedule")
        val id = params.getString("job")
        val job = requireNotNull(runtime.jobs[id])
        when (method) {
            "schedule.permission" -> {
                if (schedules.permitted()) return result("granted")
                if (!ui.confirm("打开系统闹钟权限设置", manifest.name)) return result("cancelled")
                requireActive("background.schedule")
                val intent = Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    android.net.Uri.parse("package:${context.packageName}"))
                return result(if (ui.foreground() && ui.openDeviceSettings(intent)) "opened" else "failed")
            }
            "schedule.disable" -> withContext(Dispatchers.IO) {
                checkActive("background.schedule")
                schedules.disable(manifest.id, id)
            }
            "schedule.set" -> {
                val minute = params.opt("minute") as? Int ?: error("时间无效")
                require(minute in 0..1439)
                if (!schedules.permitted()) return result("permissionRequired")
                if ("local.tasks" in manifest.requestedGrants) {
                    requireActive("local.tasks")
                    val task = V2LocalTask.status(context)
                    if (!task.optBoolean("consented")) return result("riskRequired")
                    if (task.optBoolean("legacyEnabled")) return result("legacyEnabled")
                }
                val clock = "%02d:%02d".format(minute / 60, minute % 60)
                if (!ui.confirm("启用每日后台任务", "${manifest.name} · ${job.title}\n本地时间 $clock")) return result("cancelled")
                withContext(Dispatchers.IO) {
                    checkActive("background.schedule")
                    if ("local.tasks" in manifest.requestedGrants) {
                        checkActive("local.tasks")
                        val task = V2LocalTask.status(context)
                        check(task.optBoolean("consented") && !task.optBoolean("legacyEnabled"))
                    }
                    schedules.configure(record, id, minute)
                }
            }
        }
        return withContext(Dispatchers.IO) { schedules.state(record, id) }
    }

    private suspend fun request(params: JSONObject): JSONObject {
        requireActive("net.https")
        val op = requireNotNull(runtime.operations[params.optString("operation")])
        val body = params.optJSONObject("body") ?: JSONObject()
        require(body.toString().encodeToByteArray().size <= 8192)
        val rawQuery = params.opt("query")
        require(rawQuery == null || rawQuery is JSONObject)
        val query = rawQuery as? JSONObject ?: JSONObject()
        require(query.toString().encodeToByteArray().size <= 8192)
        op.effect?.let { requireActive(it) }
        val saved = if (op.session == "attach") withContext(Dispatchers.IO) {
            checkActive("vault.session")
            requireNotNull(token(op.domain))
        } else null
        if (op.checkout != null) checkout = emptyMap()
        if (op.method == "POST") {
            val details = op.confirmationFields.entries.joinToString("\n") { (key, label) ->
                val value = body.opt(key)
                require(value is String || value is Number)
                val shown = value.toString()
                require(shown.isNotBlank() && shown.length <= 100 && shown.none { it.isISOControl() })
                "$label：$shown"
            }
            val summary = params.optString("summary").take(180).filterNot { it.isISOControl() }
            val title = when (op.effect) {
                "payment.request" -> "确认订单或支付请求"
                "device.control" -> "确认设备操作"
                else -> "确认插件请求"
            }
            if (!ui.confirm(title, listOf(manifest.name, summary, details, op.domain + op.path)
                    .filter(String::isNotBlank).joinToString("\n"))) return JSONObject().put("cancelled", true)
        }
        return withContext(Dispatchers.IO) {
            checkActive("net.https")
            if (op.session != "none") checkActive("vault.session")
            op.effect?.let(::checkActive)
            if (saved != null) check(token(op.domain) == saved) { "登录已变化，请重新确认" }
            val result = exchange(op, query, body, saved)
            val candidate = captureCandidate(op, result)
            val verified = if (candidate != null && op.wire.verifyWith != null) {
                currentCoroutineContext().ensureActive()
                checkActive("net.https")
                checkActive("vault.session")
                val verifier = runtime.operations.getValue(op.wire.verifyWith)
                acceptedSession(verifier, exchange(verifier, JSONObject(), JSONObject(), candidate))
            } else candidate != null
            currentCoroutineContext().ensureActive()
            synchronized(store) {
                checkActive("net.https")
                if (op.session != "none") checkActive("vault.session")
                if (saved != null) check(token(op.domain) == saved) { "登录已变化，请重新查询" }
                op.effect?.let(::checkActive)
                networkResult(op, result, candidate.takeIf { verified })
            }
        }
    }

    private fun exchange(op: V2Operation, query: JSONObject, body: JSONObject, credential: String?): WplugNetwork.Result {
        val url = WplugNetwork.destination("https://${op.domain}${op.path}", manifest.domains).newBuilder()
        query.keys().forEach { name ->
            val value = scalar(query.opt(name))
            require(name in op.wire.queryKeys && value.length <= 1024) { "查询参数未声明或超限" }
            url.addQueryParameter(name, value)
        }
        val credentialQuery = op.wire.credentialQuery
        if (credential != null && credentialQuery != null) url.addQueryParameter(credentialQuery, credential)
        op.wire.jsonp?.let { url.addQueryParameter("callback", it) }
        val headers = if (credential == null || credentialQuery != null) op.headers
        else op.headers + ("Authorization" to credential)
        val form = if (op.wire.form) body.keys().asSequence().associateWith { scalar(body.opt(it)) } else null
        return WplugNetwork.request(url.build(), headers = headers, jsonp = op.wire.jsonp, form = form,
            jsonBody = body.takeIf { op.method == "POST" && form == null })
    }

    private fun scalar(value: Any?): String {
        require(value is String || value is Number || value is Boolean)
        val text = value.toString()
        require(text.none { it.isISOControl() })
        return text
    }

    private fun captureCandidate(op: V2Operation, result: WplugNetwork.Result): String? {
        if (op.session != "capture" || result.status !in 200..299) return null
        val json = result.body as? JSONObject ?: return null
        val code = json.optString("code")
        if ((op.successCode != null && code != op.successCode) || code in op.wire.rejectedCodes) return null
        return (field(json, op.tokenPath) as? String)?.takeIf { value ->
            value.length in 1..4096 && value.all { it.code in 33..126 } && value !in op.wire.ignoredTokens
        }
    }

    private fun acceptedSession(op: V2Operation, result: WplugNetwork.Result): Boolean {
        val json = result.body as? JSONObject ?: return false
        val objectPath = op.wire.sessionObject ?: return false
        return result.status in 200..299 && json.optString("code") == op.successCode &&
            field(json, objectPath.split('.')) is JSONObject
    }

    private fun networkResult(op: V2Operation, result: WplugNetwork.Result, verifiedToken: String?): JSONObject {
        val body = result.body
        if (op.session == "capture") {
            val code = (body as? JSONObject)?.optString("code").orEmpty()
            if (verifiedToken != null) {
                check(prefs.edit().putString(prefix + op.domain, cipher.encrypt(verifiedToken)).commit())
            }
            return JSONObject().put("signedIn", verifiedToken != null).put("status", result.status)
                .put("code", op.successCode?.takeIf { it == code && it != verifiedToken }.orEmpty())
        }
        val saved = token(op.domain)
        if (op.session == "attach" && result.status in setOf(401, 403)) {
            prefs.edit().remove(prefix + op.domain).commit()
        }
        val output = body.toString()
        val sanitized = if (saved != null && output.contains(saved)) JSONObject() else body
        if (op.wire.sessionObject != null) {
            val verified = acceptedSession(op, result)
            val json = body as? JSONObject
            if (!verified && result.status in 200..299 && !json?.optString("code").isNullOrBlank()) {
                prefs.edit().remove(prefix + op.domain).commit()
            }
            val fields = JSONObject()
            if (verified && json != null) for ((name, path) in op.wire.fields) {
                val value = (field(json, path.split('.')) as? String)?.take(200)
                if (value != null && (saved == null || !value.contains(saved))) fields.put(name, value)
            }
            return JSONObject().put("verified", verified).put("signedIn", token(op.domain) != null)
                .put("status", result.status).put("fields", fields)
        }
        val checkoutConfig = op.checkout
        if (checkoutConfig != null) {
            val json = sanitized as? JSONObject
            if (json != null && result.status in 200..299 && json.optString("code") == op.successCode) {
                checkout = buildMap {
                    checkoutConfig.urlPaths.firstNotNullOfOrNull { path ->
                        takeField(json, path)?.let { V2CheckoutTarget.https(it, checkoutConfig.hosts) }
                    }?.let { put("https", it) }
                    checkoutConfig.alipayPath?.let { takeField(json, it) }?.let(V2CheckoutTarget::alipayOrder)
                        ?.let { put("alipay", it) }
                }
            }
            val details = if (json == null) JSONObject() else JSONObject(json.toString()).also { filtered ->
                (checkoutConfig.urlPaths + listOfNotNull(checkoutConfig.alipayPath)).forEach { path ->
                    val parts = path.split('.')
                    parts.dropLast(1).fold(filtered as JSONObject?) { obj, name -> obj?.optJSONObject(name) }
                        ?.remove(parts.last())
                }
            }
            return JSONObject().put("status", result.status).put("body", details)
                .put("providers", org.json.JSONArray(checkout.keys.toList()))
        }
        return JSONObject().put("status", result.status).put("body", sanitized)
    }

    private fun takeField(body: JSONObject, path: String): String? =
        field(body, path.split('.')) as? String

    private fun field(body: JSONObject, parts: List<String>): Any? {
        val parent = parts.dropLast(1).fold(body as JSONObject?) { obj, name -> obj?.optJSONObject(name) }
        return parent?.opt(parts.last())
    }

    private suspend fun accessStorage(method: String, params: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        synchronized(store) {
            checkActive("storage.local")
            val key = params.getString("key")
            require(key.matches(Regex("[a-zA-Z0-9_.-]{1,48}")))
            val data = JSONObject(storage.getString(prefix, "{}") ?: "{}")
            if (method == "storage.set") {
                val value = params.getString("value")
                require(value.encodeToByteArray().size <= 4096)
                data.put(key, value)
                val json = data.toString()
                require(data.length() <= 24 && json.encodeToByteArray().size <= 16384)
                check(storage.edit().putString(prefix, json).commit())
            }
            JSONObject().put("value", data.optString(key))
        }
    }

    private fun token(domain: String): String? = prefs.getString(prefix + domain, null)?.let(cipher::decrypt)

    private suspend fun requireActive(capability: String) = withContext(Dispatchers.IO) { checkActive(capability) }

    private fun checkActive(capability: String) {
        val active = store.loadEnabled(manifest.id)?.record
        check(active != null && active.bundleHash == record.bundleHash && capability in active.grants) { "插件已停用、更新或撤销权限" }
    }
}
