package com.water.widget.wplug

import org.json.JSONObject

internal data class V2Checkout(val hosts: Set<String>, val urlPaths: List<String>, val alipayPath: String?)

internal data class V2Operation(
    val domain: String,
    val path: String,
    val method: String,
    val headers: Map<String, String>,
    val session: String,
    val successCode: String?,
    val tokenPath: List<String>,
    val effect: String?,
    val confirmationFields: Map<String, String>,
    val checkout: V2Checkout?,
    val wire: V2WirePolicy
)

internal data class V2Contribution(val title: String, val action: String, val page: String?)

internal data class WplugV2(
    val ui: String,
    val operations: Map<String, V2Operation>,
    val jobs: Map<String, V2Contribution>,
    val widgets: Map<String, V2Contribution>
) {
    companion object {
        const val WORKER = "runtime/worker.js"
        val localCapabilities = setOf("local.flow", "local.lock", "local.tasks")
        val capabilities = setOf("net.https", "camera.scan", "code.qr", "vault.session", "storage.local",
            "device.control", "payment.request", "background.schedule", "widget.status") + localCapabilities
        private val segment = Regex("[a-zA-Z0-9_-][a-zA-Z0-9_.-]{0,79}")
        private val wireName = Regex("[A-Za-z][A-Za-z0-9_-]{0,47}")
        private val route = Regex("/[A-Za-z0-9._~/-]{1,280}")

        fun mime(path: String): String? = when (path.substringAfterLast('.')) {
            "html" -> "text/html"
            "js" -> "text/javascript"
            "css" -> "text/css"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "woff2" -> "font/woff2"
            "json" -> "application/json"
            else -> null
        }

        fun fileLimit(path: String): Int? = when (path) {
            "manifest.json" -> 24 * 1024
            "integrity.json" -> 24 * 1024
            WORKER -> 128 * 1024
            else -> if (path.startsWith("ui/") && path.length <= 220 &&
                path.split('/').all(segment::matches) && mime(path) != null) 2 * 1024 * 1024 else null
        }

        fun read(json: JSONObject, payload: Map<String, ByteArray>): WplugV2 {
            val ui = json.opt("ui") as? String ?: throw WplugException("缺少插件页面")
            checkBundle(ui.startsWith("ui/") && ui.endsWith(".html") && ui in payload && WORKER in payload) {
                "V2 页面或 Worker 文件缺失"
            }
            val ops = json.opt("operations") ?: JSONObject()
            checkBundle(ops is JSONObject && ops.length() <= 16) { "网络操作清单无效" }
            ops as JSONObject
            val operations = ops.keys().asSequence().associateWith { name ->
                checkBundle(wireName.matches(name)) { "网络操作名称无效" }
                operation(ops.getJSONObject(name))
            }
            operations.values.forEach { from ->
                from.wire.verifyWith?.let { name ->
                    val target = operations[name]
                    checkBundle(target != null && target.domain == from.domain && target.method == "GET" &&
                        target.session == "attach" && target.wire.sessionObject != null &&
                        target.wire.queryKeys.isEmpty() && target.wire.jsonp == null) { "会话核验操作无效" }
                }
            }
            return WplugV2(ui, operations, contributions(json, "jobs"), contributions(json, "widgets"))
        }

        private fun contributions(json: JSONObject, name: String): Map<String, V2Contribution> {
            val entries = json.opt(name) ?: return emptyMap()
            checkBundle(entries is JSONObject && entries.length() <= 4) { "插件扩展入口过多或格式无效" }
            entries as JSONObject
            return entries.keys().asSequence().associateWith { key ->
                checkBundle(wireName.matches(key)) { "扩展入口 ID 无效" }
                val item = entries.getJSONObject(key)
                checkBundle(item.keys().asSequence().all { it in setOf("title", "action", "page") }) { "扩展入口字段无效" }
                val title = item.getString("title")
                val action = item.getString("action")
                val page = item.opt("page")?.let { it as? String ?: throw WplugException("入口页面无效") }
                checkBundle(title.isNotBlank() && title.length <= 50 && title.none { it.isISOControl() } &&
                    wireName.matches(action) && (name == "widgets" || page == null)) { "扩展入口声明无效" }
                V2Contribution(title, action, page)
            }
        }

        private fun operation(value: JSONObject): V2Operation {
            checkBundle(value.keys().asSequence().all {
                it in setOf("domain", "path", "method", "headers", "session", "successCode", "tokenPath",
                    "effect", "confirmationFields", "checkout", "wire")
            }) { "网络操作字段无效" }
            val path = value.getString("path")
            val method = value.getString("method")
            checkBundle(route.matches(path) && "//" !in path &&
                path.split('/').none { it == "." || it == ".." } && method in setOf("GET", "POST")) {
                "网络操作仅支持固定路径的 GET 或 POST"
            }
            val rawHeaders = value.optJSONObject("headers") ?: JSONObject()
            checkBundle(rawHeaders.length() <= 8) { "请求头过多" }
            val headers = rawHeaders.keys().asSequence().associateWith { name ->
                val header = rawHeaders.getString(name)
                checkBundle(wireName.matches(name) && name.lowercase() in setOf("version", "server-version", "x-client-version") &&
                    header.length <= 80 && header.all { it.code in 32..126 }) { "网络操作的请求头无效" }
                header
            }
            val session = value.optString("session", "none")
            val tokenPath = value.optJSONArray("tokenPath")?.let { pathParts ->
                List(pathParts.length()) { pathParts.getString(it) }
            }.orEmpty()
            val success = value.opt("successCode") as? String
            val wire = V2WirePolicy.read(if (value.has("wire")) value.getJSONObject("wire") else JSONObject(),
                method, session, success)
            checkBundle(session in setOf("none", "attach", "capture") &&
                tokenPath.size <= 4 && tokenPath.all(wireName::matches) &&
                (session != "capture" || tokenPath.isNotEmpty() &&
                    (wire.verifyWith != null || method == "POST" && !success.isNullOrBlank())) &&
                (session == "capture" || tokenPath.isEmpty())) { "会话操作配置无效" }
            val effect = value.opt("effect")?.let { it as? String ?: throw WplugException("操作类型无效") }
            checkBundle(effect == null || method == "POST" && session == "attach" &&
                effect in setOf("device.control", "payment.request")) { "该操作无法申请敏感能力" }
            val fields = value.optJSONObject("confirmationFields") ?: JSONObject()
            checkBundle(fields.length() <= 6 && (effect == null || fields.length() > 0)) { "缺少操作确认字段" }
            val confirmation = fields.keys().asSequence().associateWith { name ->
                val label = fields.getString(name)
                checkBundle(wireName.matches(name) && label.isNotBlank() && label.length <= 25 && label.none { it.isISOControl() }) {
                    "确认字段无效"
                }
                label
            }
            val checkout = value.optJSONObject("checkout")?.let {
                checkBundle(effect == "payment.request" && !success.isNullOrBlank()) { "收银台需要声明成功状态" }
                checkout(it)
            }
            return V2Operation(value.getString("domain"), path, method, headers, session, success, tokenPath,
                effect, confirmation, checkout, wire)
        }

        private fun checkout(json: JSONObject): V2Checkout {
            checkBundle(json.keys().asSequence().all { it in setOf("hosts", "urlPaths", "alipayPath") }) { "收银台声明无效" }
            val names = json.optJSONArray("hosts")
            val hosts = if (names == null) emptySet() else (0 until names.length()).map(names::getString).toSet()
            val paths = json.optJSONArray("urlPaths")
            val urlPaths = if (paths == null) emptyList() else (0 until paths.length()).map(paths::getString)
            val alipayPath = json.opt("alipayPath") as? String
            val domain = Regex("[a-z0-9-]+(?:\\.[a-z0-9-]+)+")
            fun validPath(path: String) = path.length <= 128 && path.split('.').all(wireName::matches)
            checkBundle(hosts.size <= 12 && hosts.all { domain.matches(it) && it.substringAfterLast('.').any { c -> c.isLetter() } } &&
                urlPaths.size <= 6 && urlPaths.all(::validPath) && hosts.isNotEmpty() == urlPaths.isNotEmpty() &&
                (alipayPath == null || validPath(alipayPath)) && (urlPaths.isNotEmpty() || alipayPath != null)) { "收银台路径或域名无效" }
            return V2Checkout(hosts, urlPaths, alipayPath)
        }
    }
}
