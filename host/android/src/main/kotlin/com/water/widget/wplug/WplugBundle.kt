package com.water.widget.wplug

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.ZipInputStream
import org.bouncycastle.math.ec.rfc8032.Ed25519
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

internal data class WplugCapability(val id: String, val required: Boolean)
internal data class WplugPage(val id: String, val title: String, val description: String)

internal data class WplugAuth(
    val path: String,
    val domain: String,
    val accountField: String,
    val passwordField: String,
    val tokenPath: List<String>,
    val uidPath: List<String>?,
    val sessionHeader: String,
    val sessionPrefix: String,
    val uidHeader: String?,
)

internal data class WplugManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val category: String?,
    val pages: List<WplugPage>,
    val loginPage: String?,
    val capabilities: List<WplugCapability>,
    val domains: Set<String>,
    val fingerprint: String,
    val official: Boolean,
    val auth: WplugAuth?,
    val runtime: WplugV2? = null,
    val executable: Boolean = false,
) {
    val requestedGrants: Set<String> get() = capabilities.mapTo(linkedSetOf()) { it.id }
    val requiredGrants: Set<String> get() = capabilities.filter { it.required }.mapTo(linkedSetOf()) { it.id }
}

internal data class WplugBundle(val manifest: WplugManifest, val script: String, val bytes: ByteArray, val assets: Map<String, ByteArray> = emptyMap()) {
    val hash: String get() = wplugSha256(bytes)

    companion object {
        const val MAX_BUNDLE_BYTES = 8 * 1024 * 1024L
        private val limits = mapOf("plugin.json" to 24 * 1024, "entry.js" to 128 * 1024, "signature.ed25519" to 64)
        internal val idPattern = Regex("[a-z][a-z0-9-]{0,62}(\\.[a-z][a-z0-9-]{0,62})+")
        private val entryId = Regex("[a-z][a-z0-9_.-]{0,63}")
        internal val fingerprintPattern = Regex("[0-9a-f]{64}")
        private val domainName = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+")
        private val wireName = Regex("[A-Za-z][A-Za-z0-9_-]{0,63}")
        private val authPath = Regex("/[A-Za-z0-9._~/-]{1,254}")
        private val unsafeHeaders = setOf(
            "accept", "accept-encoding", "connection", "content-length", "content-type", "cookie", "host",
            "origin", "referer", "set-cookie", "te", "trailer", "transfer-encoding", "upgrade", "user-agent",
        )
        // RFC 8410 Ed25519 SubjectPublicKeyInfo with absent algorithm parameters.
        private val spkiPrefix = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)

        fun read(input: InputStream, officialSigners: Map<String, String>): WplugBundle = try {
            val archive = input.readBounded(MAX_BUNDLE_BYTES.toInt())
            val files = mutableMapOf<String, ByteArray>()
            var total = 0
            ZipInputStream(ByteArrayInputStream(archive), Charsets.UTF_8).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val limit = if (entry.name == "backend.dex") 4 * 1024 * 1024
                        else limits[entry.name] ?: WplugV2.fileLimit(entry.name)
                    checkBundle(!entry.isDirectory && limit != null && entry.name !in files && files.size < 96) {
                        "插件包包含意外或重复的文件"
                    }
                    files[entry.name] = zip.readBounded(requireNotNull(limit))
                    total += files.getValue(entry.name).size
                    checkBundle(total <= MAX_BUNDLE_BYTES) { "插件解包体积超限" }
                    zip.closeEntry()
                }
            }
            if ("backend.dex" in files) readOfficial(files, archive, officialSigners)
            else if ("manifest.json" in files) readV2(files, archive, officialSigners)
            else {
                checkBundle(files.keys == limits.keys && archive.size <= 2 * 1024 * 1024) { "旧插件包格式无效" }
                val manifestBytes = files.getValue("plugin.json")
                val scriptBytes = files.getValue("entry.js")
                val signature = files.getValue("signature.ed25519")
                val manifestJson = parseObject(decodeUtf8(manifestBytes))
                val publicKey = Base64.getDecoder().decode(manifestJson.string("signerPublicKey", 64))
                checkBundle(publicKey.size == 44 && publicKey.copyOfRange(0, spkiPrefix.size).contentEquals(spkiPrefix)) {
                    "插件签名公钥必须为 Ed25519 SPKI"
                }
                checkBundle(signature.size == Ed25519.SIGNATURE_SIZE &&
                    Ed25519.verify(signature, 0, publicKey, spkiPrefix.size, manifestBytes, 0, manifestBytes.size)) {
                    "插件签名无效"
                }
                val expected = manifestJson.string("entrySha256", 64)
                checkBundle(wplugSha256(scriptBytes) == expected) { "插件脚本的完整性校验失败" }
                val script = decodeUtf8(scriptBytes)
                checkBundle(script.isNotBlank() && '\u0000' !in script) { "插件脚本无效" }
                WplugBundle(parseManifest(manifestJson, wplugSha256(publicKey), officialSigners), script, archive)
            }
        } catch (error: WplugException) {
            throw error
        } catch (_: JSONException) {
            throw WplugException("插件清单格式无效")
        } catch (_: IllegalArgumentException) {
            throw WplugException("插件包格式无效")
        } catch (_: IOException) {
            throw WplugException("无法读取插件包")
        }

        private fun readOfficial(files: Map<String, ByteArray>, archive: ByteArray, signers: Map<String, String>): WplugBundle {
            checkBundle(files.keys == setOf("plugin.json", "backend.dex", "signature.ed25519")) { "官方插件内容不完整" }
            val raw = files.getValue("plugin.json")
            val json = parseObject(decodeUtf8(raw))
            val key = Base64.getDecoder().decode(json.string("signerPublicKey", 64))
            val signature = files.getValue("signature.ed25519")
            val id = json.string("id", 100)
            val fingerprint = wplugSha256(key)
            checkBundle(signers[id] == fingerprint && fingerprint == WplugOfficial.BUNDLED_SIGNER &&
                WplugOfficial.known(id) && key.size == 44 &&
                key.copyOfRange(0, spkiPrefix.size).contentEquals(spkiPrefix) &&
                signature.size == Ed25519.SIGNATURE_SIZE &&
                Ed25519.verify(signature, 0, key, spkiPrefix.size, raw, 0, raw.size)) { "官方插件签名无效" }
            val dex = files.getValue("backend.dex")
            checkBundle(json.opt("schemaVersion") == 3 && json.remove("hostApi") == 1 &&
                json.string("entrySha256", 64) == wplugSha256(dex) && dex.size >= 112 &&
                dex.copyOfRange(0, 4).contentEquals("dex\n".toByteArray())) { "插件接口或内容校验失败" }
            json.put("schemaVersion", 1)
            val manifest = parseManifest(json, fingerprint, signers)
            val grant = setOf(WplugOfficial.capability(id))
            checkBundle(manifest.official && manifest.requiredGrants == grant && manifest.requestedGrants == grant &&
                manifest.pages.map { it.id }.toSet() == WplugOfficial.pages(id)) { "官方能力或入口不匹配" }
            return WplugBundle(manifest.copy(executable = true), "", archive, mapOf("backend.dex" to dex))
        }

        private fun readV2(files: Map<String, ByteArray>, archive: ByteArray, signers: Map<String, String>): WplugBundle {
            val raw = files["manifest.json"] ?: throw WplugException("V2 缺少清单")
            val integrity = files["integrity.json"] ?: throw WplugException("V2 缺少完整性清单")
            val signature = files["signature.ed25519"] ?: throw WplugException("V2 缺少签名")
            val json = parseObject(decodeUtf8(raw))
            checkBundle(json.opt("schemaVersion") == 2 && json.opt("hostApi") == 2) { "宿主协议不兼容" }
            val key = Base64.getDecoder().decode(json.string("signerPublicKey", 64))
            checkBundle(key.size == 44 && key.copyOfRange(0, spkiPrefix.size).contentEquals(spkiPrefix) &&
                signature.size == Ed25519.SIGNATURE_SIZE &&
                Ed25519.verify(signature, 0, key, spkiPrefix.size, raw, 0, raw.size)) { "V2 插件签名无效" }
            checkBundle(json.string("integritySha256", 64) == wplugSha256(integrity)) { "完整性清单被修改" }
            val payload = files - setOf("manifest.json", "integrity.json", "signature.ed25519")
            val hashes = parseObject(decodeUtf8(integrity))
            checkBundle(hashes.keys().asSequence().toSet() == payload.keys &&
                payload.keys.all { name -> name.startsWith("ui/") || name == WplugV2.WORKER } &&
                payload.all { (name, content) -> hashes.opt(name) == wplugSha256(content) }) { "V2 文件清单或哈希不匹配" }
            val runtime = WplugV2.read(json, payload)
            val script = decodeUtf8(payload.getValue(WplugV2.WORKER))
            checkBundle(script.isNotBlank() && '\u0000' !in script) { "Worker 内容无效" }
            listOf("integritySha256", "hostApi", "ui", "operations", "jobs", "widgets").forEach { json.remove(it) }
            json.put("schemaVersion", 1)
            val manifest = parseManifest(json, wplugSha256(key), signers)
            checkBundle(manifest.requestedGrants.none { it in WplugV2.localCapabilities } ||
                manifest.fingerprint in signers.values) { "本机设备能力需要经过验证的发布者" }
            checkBundle(manifest.auth == null && manifest.requestedGrants.all { it in WplugV2.capabilities } &&
                runtime.operations.values.all { op -> op.domain in manifest.domains &&
                    (op.session == "none" || "vault.session" in manifest.requestedGrants) &&
                    (op.effect == null || op.effect in manifest.requestedGrants) } &&
                (runtime.operations.isEmpty() || "net.https" in manifest.requestedGrants)) {
                "V2 能力或网络操作未声明"
            }
            checkBundle((runtime.jobs.isEmpty() || "background.schedule" in manifest.requestedGrants) &&
                (runtime.widgets.isEmpty() || "widget.status" in manifest.requestedGrants) &&
                runtime.widgets.values.all { widget -> manifest.pages.any { it.id == widget.page } }) {
                "后台任务或组件缺少权限或页面"
            }
            return WplugBundle(manifest.copy(runtime = runtime), script, archive, payload.filterKeys { it.startsWith("ui/") })
        }

        private fun parseManifest(json: JSONObject, fingerprint: String, officialSigners: Map<String, String>): WplugManifest {
            json.onlyKeys("schemaVersion", "id", "name", "version", "description", "category", "signerPublicKey",
                "entrySha256", "capabilities", "domains", "pages", "loginPage", "auth")
            checkBundle(json.opt("schemaVersion") == 1) { "插件清单版本不受支持" }
            val id = json.string("id", 100)
            checkBundle(idPattern.matches(id)) { "插件标识必须使用反向域名格式" }
            val version = json.string("version", 80)
            checkBundle(WplugVersion.parse(version) != null) { "插件版本必须使用 SemVer 格式" }
            val official = officialSigners[id] == fingerprint
            checkBundle(!id.startsWith("builtin.") || official) { "官方插件签名与宿主不匹配" }
            val capabilities = json.array("capabilities", 16).map { item ->
                val declaration = item.asObject()
                declaration.onlyKeys("id", "required")
                val capability = declaration.string("id", 72)
                checkBundle(idPattern.matches(capability)) { "插件权限标识格式无效" }
                checkBundle(!capability.startsWith("official.") || (official && "official.${id.removePrefix("builtin.")}" == capability)) {
                    "插件没有申请该官方能力的资格"
                }
                val required = declaration.opt("required") ?: false
                checkBundle(required is Boolean) { "插件必需权限声明无效" }
                WplugCapability(capability, required as Boolean)
            }
            checkBundle(capabilities.map { it.id }.distinct().size == capabilities.size) { "插件声明了重复权限" }
            val domains = json.array("domains", 16).map { item ->
                val domain = item as? String ?: throw WplugException("插件访问域名格式无效")
                checkBundle(domain.length <= 253 && domainName.matches(domain) && domain.substringAfterLast('.').any { it in 'a'..'z' }) {
                    "插件只能声明完整的 HTTPS 主机名"
                }
                domain
            }
            val hasNetwork = capabilities.any { it.id == "net.https" }
            checkBundle(hasNetwork == domains.isNotEmpty() && domains.distinct().size == domains.size) {
                "网络权限必须对应一组完整且唯一的访问域名"
            }
            val pages = json.array("pages", 24).map { item ->
                val page = item.asObject()
                page.onlyKeys("id", "title", "description")
                val pageId = page.string("id", 64)
                checkBundle(entryId.matches(pageId)) { "插件页面标识格式无效" }
                WplugPage(pageId, page.string("title", 80), page.optionalString("description", 240).orEmpty())
            }
            checkBundle(pages.isNotEmpty() && pages.map { it.id }.distinct().size == pages.size) {
                "插件需声明至少一个页面且页面标识不得重复"
            }
            val loginPage = json.optionalString("loginPage", 64)
            checkBundle(loginPage == null || pages.any { it.id == loginPage }) { "插件登录入口未在 pages 中声明" }
            val auth = json.opt("auth")?.let { item ->
                checkBundle(loginPage != null && capabilities.any { it.id == "auth.session" } && hasNetwork) {
                    "宿主管理登录需要登录页面、会话权限和网络域名"
                }
                parseAuth(item.asObject(), domains)
            }
            checkBundle(auth != null || capabilities.none { it.id == "auth.session" }) { "插件会话权限缺少登录配置" }
            return WplugManifest(
                id, json.string("name", 80), version, json.optionalString("description", 480).orEmpty(),
                json.optionalString("category", 32), pages, loginPage, capabilities, domains.toSet(), fingerprint, official, auth,
            )
        }

        private fun parseAuth(json: JSONObject, domains: List<String>): WplugAuth {
            json.onlyKeys("path", "domain", "accountField", "passwordField", "tokenPath", "uidPath",
                "sessionHeader", "sessionPrefix", "uidHeader")
            val path = json.string("path", 255)
            checkBundle(authPath.matches(path) && path == URI(path).normalize().path && "//" !in path) {
                "插件登录接口路径无效"
            }
            val domain = json.string("domain", 253)
            checkBundle(domain in domains) { "插件登录域名不在授权范围内" }
            val account = json.string("accountField", 64)
            val password = json.string("passwordField", 64)
            checkBundle(wireName.matches(account) && wireName.matches(password) && account != password) {
                "插件登录字段无效"
            }
            val sessionHeader = json.string("sessionHeader", 64)
            val uidHeader = json.optionalString("uidHeader", 64)
            checkBundle(isSessionHeader(sessionHeader) && (uidHeader == null ||
                (!uidHeader.equals(sessionHeader, true) && isSessionHeader(uidHeader)))) { "插件会话字段无效" }
            val tokenPath = authFields(json, "tokenPath")
            val uidPath = json.opt("uidPath")?.let { authFields(json, "uidPath") }
            checkBundle(tokenPath.isNotEmpty() && (uidHeader == null) == (uidPath == null) &&
                (uidPath == null || (uidPath.isNotEmpty() && uidPath != tokenPath))) { "插件登录响应字段无效" }
            val sessionPrefix = json.optionalString("sessionPrefix", 24, allowBlank = true).orEmpty()
            checkBundle(sessionPrefix.all { it in ' '..'~' }) { "插件会话值前缀无效" }
            return WplugAuth(path, domain, account, password, tokenPath, uidPath, sessionHeader, sessionPrefix, uidHeader)
        }

        private fun authFields(json: JSONObject, field: String): List<String> = json.array(field, 6).map { item ->
            checkBundle(item is String && wireName.matches(item)) { "插件登录响应字段无效" }
            item as String
        }

        private fun isSessionHeader(header: String): Boolean {
            val name = header.lowercase()
            return wireName.matches(header) && name !in unsafeHeaders && !name.startsWith("sec-") && !name.startsWith("proxy-")
        }
    }
}

internal class WplugException(message: String) : IllegalArgumentException(message)

internal inline fun checkBundle(condition: Boolean, message: () -> String) {
    if (!condition) throw WplugException(message())
}

internal fun wplugSha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
    .digest(bytes).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

private fun InputStream.readBounded(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        if (count == 0) {
            val byte = read()
            if (byte < 0) break
            output.write(byte)
        } else {
            output.write(buffer, 0, count)
        }
        checkBundle(output.size() <= limit) { "插件包或其中的文件超出大小限制" }
    }
    return output.toByteArray()
}

private fun decodeUtf8(bytes: ByteArray): String = Charsets.UTF_8.newDecoder()
    .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
    .decode(ByteBuffer.wrap(bytes)).toString()

private fun parseObject(text: String): JSONObject {
    checkBundle('\u0000' !in text) { "插件清单结构无效" }
    var depth = 0
    var quote = false
    var escape = false
    for (char in text) {
        when {
            escape -> escape = false
            quote && char == '\\' -> escape = true
            char == '"' -> quote = !quote
            !quote && (char == '[' || char == '{') -> {
                depth++
                checkBundle(depth <= 8) { "插件清单嵌套层级过深" }
            }
            !quote && (char == ']' || char == '}') -> {
                depth--
                checkBundle(depth >= 0) { "插件清单结构无效" }
            }
        }
    }
    checkBundle(!quote && depth == 0) { "插件清单结构无效" }
    val tokener = JSONTokener(text)
    val result = tokener.nextValue().asObject()
    checkBundle(tokener.nextClean() == '\u0000') { "插件清单包含多余内容" }
    return result
}

private fun Any.asObject(): JSONObject = this as? JSONObject ?: throw WplugException("插件清单格式无效")

private fun JSONObject.onlyKeys(vararg keys: String) {
    checkBundle(this.keys().asSequence().all { it in keys }) { "插件清单包含未知字段" }
}

private fun JSONObject.array(name: String, max: Int): List<Any> {
    val value = opt(name) ?: return emptyList()
    checkBundle(value is JSONArray && value.length() <= max) { "插件清单字段 $name 格式无效" }
    val array = value as JSONArray
    return (0 until array.length()).map(array::get)
}

private fun JSONObject.optionalString(field: String, max: Int, allowBlank: Boolean = false): String? {
    val value = opt(field) ?: return null
    checkBundle(value is String && value.length <= max && (allowBlank || value.isNotBlank()) &&
        value.none { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }) { "插件清单字段 $field 格式无效" }
    return value as String
}

private fun JSONObject.string(field: String, max: Int): String = optionalString(field, max)
    ?: throw WplugException("插件清单缺少字段 $field")

internal class WplugVersion private constructor(private val core: List<String>, private val pre: List<String>) : Comparable<WplugVersion> {
    override fun compareTo(other: WplugVersion): Int {
        for (i in core.indices) compareNumber(core[i], other.core[i]).takeIf { it != 0 }?.let { return it }
        if (pre.isEmpty() || other.pre.isEmpty()) return other.pre.size.compareTo(pre.size)
        for (i in 0 until minOf(pre.size, other.pre.size)) {
            val a = pre[i]
            val b = other.pre[i]
            val numberA = a.all { it in '0'..'9' }
            val numberB = b.all { it in '0'..'9' }
            val ordering = when {
                numberA && numberB -> compareNumber(a, b)
                numberA -> -1
                numberB -> 1
                else -> a.compareTo(b)
            }
            if (ordering != 0) return ordering
        }
        return pre.size.compareTo(other.pre.size)
    }

    private fun compareNumber(a: String, b: String): Int = a.length.compareTo(b.length).takeIf { it != 0 } ?: a.compareTo(b)

    companion object {
        private val pattern = Regex("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-([a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)*))?(?:\\+([a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)*))?")

        fun parse(value: String): WplugVersion? {
            val match = pattern.matchEntire(value) ?: return null
            val pre = match.groups[4]?.value?.split('.') ?: emptyList()
            if (pre.any { it.length > 1 && it[0] == '0' && it.all { c -> c in '0'..'9' } }) return null
            return WplugVersion(match.groupValues.subList(1, 4), pre)
        }
    }
}
