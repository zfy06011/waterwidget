package com.water.widget.wplug

import android.content.Context
import com.water.widget.ble.KeystoreSecretCipher
import com.water.widget.wplug.runtime.WplugSandbox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal class WplugHost(private val context: Context, private val store: WplugStore) {
    private val sandbox = WplugSandbox(context.applicationContext)
    private val sessions = context.getSharedPreferences("wplug_sessions", Context.MODE_PRIVATE)
    private val localData = context.getSharedPreferences("wplug_local_data", Context.MODE_PRIVATE)
    private val cipher = KeystoreSecretCipher("waterwidget_wplug_sessions")
    private fun sessionKey(manifest: WplugManifest): String =
        "${manifest.id}:${manifest.fingerprint}:${manifest.auth?.hashCode() ?: 0}"

    private fun session(manifest: WplugManifest): JSONObject? {
        val sealed = sessions.getString(sessionKey(manifest), null) ?: return null
        return cipher.decrypt(sealed)?.let { runCatching { JSONObject(it) }.getOrNull() }
    }

    fun clearSessions(id: String) {
        val names = sessions.all.keys.filter { it.startsWith("$id:") }
        val editor = sessions.edit()
        names.forEach(editor::remove)
        check(editor.commit()) { "无法清理插件会话" }
    }

    fun clearLocalData(id: String) {
        val editor = localData.edit()
        localData.all.keys.filter { it.startsWith("$id:") }.forEach(editor::remove)
        check(editor.commit()) { "无法清理插件数据" }
    }

    suspend fun validateCandidate(token: String) {
        val (manifest, source) = withContext(Dispatchers.IO) { store.pendingScript(token) }
        if (manifest.runtime != null) {
            val probe = sandbox.evaluate(manifest.id, source, """{"action":"probe"}""") {
                """{"ok":false,"error":"导入预检不授予权限"}"""
            }
            require(JSONObject(probe).optBoolean("ready")) { "V2 Worker 未通过预检" }
            return
        }
        val event = JSONObject().put("page", manifest.pages.first().id)
            .put("action", JSONObject.NULL).put("fields", JSONObject()).put("signedIn", false)
        val value = JSONObject(sandbox.evaluate(manifest.id, source, event.toString()))
        require(value.has("blocks") || value.has("http") || value.has("storage") ||
            manifest.official && WplugOfficial.ownsRoute(manifest.id, value.optString("native"))) {
            "插件入口未返回有效页面"
        }
    }

    suspend fun render(id: String, page: String, action: String?, fields: Map<String, String>): Map<String, Any?> {
        val result = withContext(Dispatchers.IO) { store.loadEnabled(id) } ?: error("请先启用插件")
        val record = result.record
        val manifest = record.manifest
        if (manifest.runtime != null) {
            require(action == null && manifest.pages.any { it.id == page }) { "无效的插件页面" }
            return mapOf("html" to true, "title" to manifest.name)
        }
        require(manifest.pages.any { it.id == page } || page.startsWith("detail.") &&
            page.length <= 100 && manifest.pages.any { it.id == "detail" }) { "此页面不在插件清单中" }
        require(action == null || action.length <= 128) { "无效的页面操作" }
        require(fields.size <= 16 && fields.all { it.key.length <= 48 && it.value.length <= 2048 }) { "表单过大" }
        val event = JSONObject().put("page", page).put("action", action ?: JSONObject.NULL)
        val authAction = action == "host.login" || action == "host.logout"
        if (authAction) {
            require(page == manifest.loginPage && canAuthenticate(record)) { "请先授予此插件登录能力" }
            if (action == "host.login") {
                withContext(Dispatchers.IO) { login(record, fields) }
            } else withContext(Dispatchers.IO) { clearSessions(id) }
            event.put("action", JSONObject.NULL)
        } else {
            event.put("fields", JSONObject(fields.filterKeys { it != "password" && it != "account" }))
        }
        event.put("signedIn", canAuthenticate(record) && session(manifest) != null)

        var response = JSONObject(sandbox.evaluate(id, result.script, event.toString()))
        repeat(3) {
            val http = response.optJSONObject("http")
            val storage = response.optJSONObject("storage")
            if (http == null && storage == null) return display(record, response)
            require(http == null || storage == null) { "每次只能请求一项宿主能力" }
            withContext(Dispatchers.IO) {
                if (http != null) event.put("http", read(record, http))
                if (storage != null) event.put("storage", accessStorage(record, storage, action != null))
            }
            event.put("signedIn", canAuthenticate(record) && session(manifest) != null)
            response = JSONObject(sandbox.evaluate(id, result.script, event.toString()))
        }
        require(!response.has("http") && !response.has("storage")) { "插件请求次数超限" }
        return display(record, response)
    }

    private suspend fun display(record: WplugRecord, response: JSONObject): Map<String, Any?> {
        val manifest = record.manifest
        withContext(Dispatchers.IO) { requireActive(record) }
        val route = response.optString("native")
        if (route.isNotEmpty()) {
            require(manifest.official && WplugOfficial.ownsRoute(manifest.id, route) &&
                WplugOfficial.capability(manifest.id) in record.grants) { "此插件无权打开原生页面" }
        }
        val blocks = response.optJSONArray("blocks") ?: JSONArray()
        require(blocks.length() <= 64) { "插件页面内容超限" }
        return mapOf(
            "title" to response.optString("title", manifest.name).take(100),
            "blocks" to asChannelValue(blocks, 0),
            "hostRoute" to route.takeIf(String::isNotEmpty),
            "signedIn" to (canAuthenticate(record) && session(manifest) != null)
        )
    }

    private fun requireActive(record: WplugRecord) {
        val active = store.loadEnabled(record.manifest.id)?.record
        require(active != null && active.bundleHash == record.bundleHash && active.grants == record.grants) {
            "插件版本、状态或权限已变化，请重试"
        }
    }

    private fun login(record: WplugRecord, fields: Map<String, String>) {
        requireActive(record)
        val manifest = record.manifest
        val auth = requireNotNull(manifest.auth) { "此插件未配置登录服务" }
        val account = fields["account"]?.trim().orEmpty()
        val password = fields["password"].orEmpty()
        require(account.length in 1..256 && password.length in 1..256) { "请输入账号和密码" }
        val response = WplugNetwork.request(
            WplugNetwork.destination("https://${auth.domain}${auth.path}", setOf(auth.domain)),
            mapOf(auth.accountField to account, auth.passwordField to password)
        )
        require(response.status in 200..299) { "登录服务暂不可用" }
        val root = response.body as? JSONObject ?: error("登录服务返回无效")
        val token = at(root, auth.tokenPath)
        val uid = auth.uidPath?.let { at(root, it) }.orEmpty()
        require(token.isNotEmpty() && token.length <= 4096 && token.all { it.code in 33..126 }) {
            "账号验证失败，请检查输入"
        }
        require(uid.length <= 256 && uid.all { it.code in 33..126 }) { "登录服务返回无效" }
        saveSession(record, token, uid)
    }

    private fun read(record: WplugRecord, request: JSONObject): JSONObject {
        requireActive(record)
        require("net.https" in record.grants) { "请先授予插件网络能力" }
        val manifest = record.manifest
        val url = WplugNetwork.destination(request.optString("url"), manifest.domains)
        val auth = manifest.auth
        val authenticated = request.optBoolean("authenticated", false)
        val credentials = if (authenticated) {
            require("auth.session" in record.grants && auth != null && url.host == auth.domain) {
                "此网络请求不能使用登录会话"
            }
            requireNotNull(session(manifest)) { "请先在此插件内登录" }
        } else null
        val token = credentials?.optString("token").orEmpty()
        val headers = if (credentials != null && auth != null) {
            buildMap {
                put(auth.sessionHeader, auth.sessionPrefix + token)
                if (auth.uidHeader != null) put(auth.uidHeader, credentials.optString("uid"))
            }
        } else emptyMap()
        val form = request.optJSONObject("form")?.let { params ->
            require(params.length() <= 12) { "网络请求参数过多" }
            params.keys().asSequence().associateWith { key ->
                require(key.matches(Regex("[A-Za-z0-9_.-]{1,48}"))) { "无效的请求参数" }
                params.getString(key).also { require(it.length <= 512) { "网络请求参数过长" } }
            }
        }
        val response = WplugNetwork.request(url, form, headers)
        requireActive(record)
        if (authenticated && response.status in setOf(401, 403)) clearSessions(manifest.id)
        return JSONObject().put("status", response.status)
            .put("body", cleanJson(response.body, token, 0))
    }

    private fun at(root: JSONObject, path: List<String>): String {
        val parent = path.dropLast(1).fold(root as JSONObject?) { obj, key -> obj?.optJSONObject(key) }
        return (parent?.opt(path.last()) as? String).orEmpty()
    }

    private fun accessStorage(record: WplugRecord, request: JSONObject, userAction: Boolean): JSONObject = synchronized(store) {
        requireActive(record)
        require("storage.local" in record.grants) { "请先授予插件存储能力" }
        val key = request.optString("key")
        require(key.matches(Regex("[a-zA-Z0-9_.-]{1,48}"))) { "无效的插件存储键" }
        val manifest = record.manifest
        val identity = "${manifest.id}:${manifest.fingerprint}"
        val data = JSONObject(localData.getString(identity, "{}") ?: "{}")
        val operation = request.optString("operation")
        when (operation) {
            "get" -> Unit
            "set", "remove" -> {
                require(userAction) { "请通过用户操作修改插件数据" }
                if (operation == "remove") data.remove(key)
                else {
                    val value = request.opt("value") as? String ?: error("只支持保存字符串")
                    require(value.encodeToByteArray().size <= 4096) { "插件存储项过大" }
                    data.put(key, value)
                }
                val json = data.toString()
                require(data.length() <= 32 && json.encodeToByteArray().size <= 16384) { "插件存储空间已满" }
                check(localData.edit().putString(identity, json).commit()) { "无法保存插件数据" }
            }
            else -> error("无效的存储操作")
        }
        JSONObject().put("value", data.opt(key) ?: JSONObject.NULL)
    }

    private fun canAuthenticate(record: WplugRecord) = "auth.session" in record.grants

    private fun saveSession(record: WplugRecord, token: String, uid: String) {
        val value = cipher.encrypt(JSONObject().put("token", token).put("uid", uid).toString())
        synchronized(store) {
            requireActive(record)
            check(sessions.edit().putString(sessionKey(record.manifest), value).commit()) { "无法保存登录会话" }
        }
    }

    private fun cleanJson(value: Any?, secret: String, depth: Int): Any? {
        if (depth > 10) return JSONObject.NULL
        return when (value) {
            is JSONObject -> JSONObject().also { out ->
                value.keys().asSequence().take(128).forEach { key ->
                    if (!privateField.matches(key.lowercase())) out.put(key, cleanJson(value.opt(key), secret, depth + 1))
                }
            }
            is JSONArray -> JSONArray().also { out ->
                repeat(minOf(value.length(), 80)) { out.put(cleanJson(value.opt(it), secret, depth + 1)) }
            }
            is String -> if (secret.isEmpty()) value else value.replace(secret, "[已隐藏]")
            else -> value
        }
    }

    private fun asChannelValue(value: Any?, depth: Int): Any? {
        require(depth <= 10) { "插件页面层级过深" }
        return when (value) {
            is JSONObject -> value.keys().asSequence().associateWith { asChannelValue(value.opt(it), depth + 1) }
            is JSONArray -> List(value.length()) { asChannelValue(value.opt(it), depth + 1) }
            JSONObject.NULL -> null
            else -> value
        }
    }

    companion object {
        private val privateField = Regex(".*(token|cookie|authorization|password|secret).*")
    }
}
