package com.water.widget.wplug

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal data class WplugRecord(
    val manifest: WplugManifest,
    val enabled: Boolean,
    val grants: Set<String>,
    val sourceUrl: String?,
    val hasRollback: Boolean,
    val bundleHash: String,
)

internal data class WplugInstalled(val record: WplugRecord, val script: String, val assets: Map<String, ByteArray>)

internal data class WplugImport(
    val token: String,
    val manifest: WplugManifest,
    val sourceUrl: String?,
    val suggestedGrants: Set<String>,
    val update: Boolean,
)

/** Stores immutable bundle versions and replaces a small index atomically after all blob writes. */
internal class WplugStore(private val root: File, private val officialSigners: Map<String, String> = emptyMap()) {
    private data class Slot(val hash: String, val grants: Set<String>, val source: String?)
    private data class Entry(val active: Slot, val previous: Slot?, val enabled: Boolean)
    private data class Pending(val bundle: WplugBundle, val source: String?, val base: Entry?, val time: Long)

    private val index = File(root, "plugins.json")
    private val blobs = File(root, "packages")
    private val entries by lazy { readIndex() }
    private val pending = linkedMapOf<String, Pending>()

    fun stage(input: java.io.InputStream, sourceUrl: String? = null): WplugImport {
        val bundle = WplugBundle.read(input, officialSigners)
        return synchronized(this) {
            prunePending()
            val manifest = bundle.manifest
            checkBundle(manifest.id != "org.waterwidget.daomeng") { "旧版到梦空间已并入官方插件，请在插件管理中安装" }
            checkBundle(!manifest.official || manifest.executable || manifest.fingerprint != WplugOfficial.BUNDLED_SIGNER) {
                "旧版官方入口包不含独立后端，请使用新版插件"
            }
            val oldEntry = entries[manifest.id]
            val old = oldEntry?.let { load(manifest.id, it.active) }
            if (old != null) {
                checkBundle(old.manifest.fingerprint == manifest.fingerprint) { "插件发布者签名与已导入版本不一致" }
                checkBundle(requireNotNull(WplugVersion.parse(manifest.version)) > requireNotNull(WplugVersion.parse(old.manifest.version))) {
                    "插件版本未更新，请选择更新版本或使用回滚"
                }
            }
            val token = UUID.randomUUID().toString()
            if (pending.size >= MAX_PENDING) pending.remove(pending.keys.first())
            pending[token] = Pending(bundle, sourceUrl, oldEntry, System.nanoTime())
            WplugImport(token, manifest, sourceUrl,
                old?.let { reusable(it.manifest, requireNotNull(oldEntry).active.grants, manifest) }.orEmpty(), old != null)
        }
    }

    @Synchronized fun cancel(token: String) { pending.remove(token) }

    @Synchronized fun pendingScript(token: String): Pair<WplugManifest, String> {
        val bundle = requirePending(token).bundle
        return bundle.manifest to bundle.script
    }

    @Synchronized fun candidate(token: String): WplugBundle = requirePending(token).bundle

    @Synchronized fun confirm(token: String, grants: Set<String>, defaultEnabled: Boolean = true): WplugRecord {
        val approval = requirePending(token)
        val manifest = approval.bundle.manifest
        validateGrants(manifest, grants)
        val old = entries[manifest.id]
        checkBundle(old == approval.base) { "插件版本或权限已经变化，请重新导入" }
        checkBundle(old != null || entries.size < MAX_PLUGINS) { "已达到插件数量上限" }
        val hash = approval.bundle.hash
        val file = blob(hash)
        if (file.isFile) {
            val valid = file.length() == approval.bundle.bytes.size.toLong() && wplugSha256(file.readBytes()) == hash
            if (!valid) atomicWrite(file, approval.bundle.bytes)
        } else {
            atomicWrite(file, approval.bundle.bytes)
        }
        val canEnable = grants.containsAll(manifest.requiredGrants)
        val previous = old?.active?.takeIf { !manifest.executable || load(manifest.id, it).manifest.executable }
        val entry = Entry(Slot(hash, grants.toSet(), approval.source ?: old?.active?.source), previous,
            canEnable && (old?.enabled ?: defaultEnabled))
        replace(manifest.id, entry)
        pending.remove(token)
        pruneBlobs()
        return record(manifest, entry)
    }

    @Synchronized fun contains(id: String) = entries.containsKey(id)
    @Synchronized fun activeHash(id: String): String? = entries[id]?.takeIf { it.enabled }?.active?.hash

    @Synchronized fun list(): List<WplugRecord> = entries.mapNotNull { (id, entry) ->
        try {
            record(load(id, entry.active).manifest, entry)
        } catch (_: WplugException) {
            null
        }
    }

    @Synchronized fun loadEnabled(id: String): WplugInstalled? {
        val entry = entries[id]?.takeIf { it.enabled } ?: return null
        val version = load(id, entry.active)
        val status = record(version.manifest, entry)
        return if (status.enabled) WplugInstalled(status, version.script, version.assets) else null
    }

    @Synchronized fun setEnabled(id: String, enabled: Boolean): WplugRecord {
        val entry = requireEntry(id)
        val manifest = load(id, entry.active).manifest
        checkBundle(!enabled || entry.active.grants.containsAll(manifest.requiredGrants)) { "请先授权插件的必需权限" }
        val next = entry.copy(enabled = enabled)
        replace(id, next)
        return record(manifest, next)
    }

    @Synchronized fun setGrants(id: String, grants: Set<String>): WplugRecord {
        val entry = requireEntry(id)
        val manifest = load(id, entry.active).manifest
        validateGrants(manifest, grants)
        val next = entry.copy(active = entry.active.copy(grants = grants.toSet()),
            enabled = entry.enabled && grants.containsAll(manifest.requiredGrants))
        replace(id, next)
        return record(manifest, next)
    }

    @Synchronized fun rollback(id: String): WplugRecord {
        val entry = requireEntry(id)
        val previous = entry.previous ?: throw WplugException("没有可恢复的插件版本")
        val current = load(id, entry.active).manifest
        val restored = load(id, previous).manifest
        checkBundle(current.fingerprint == restored.fingerprint) { "上一版插件的发布者签名不一致" }
        val grants = reusable(current, entry.active.grants, restored).intersect(previous.grants)
        val next = Entry(previous.copy(grants = grants), null, entry.enabled && grants.containsAll(restored.requiredGrants))
        replace(id, next)
        pruneBlobs()
        return record(restored, next)
    }

    @Synchronized fun remove(id: String) {
        replace(id, null)
        pending.entries.removeAll { it.value.bundle.manifest.id == id }
        pruneBlobs()
    }

    private fun validateGrants(manifest: WplugManifest, grants: Set<String>) {
        checkBundle(manifest.requestedGrants.containsAll(grants)) { "插件未声明此权限" }
    }

    private fun reusable(old: WplugManifest, grants: Set<String>, next: WplugManifest): Set<String> {
        val unchanged = grants.intersect(next.requestedGrants).toMutableSet()
        if (!old.domains.containsAll(next.domains)) unchanged.remove("net.https")
        if (old.auth != next.auth) unchanged.remove("auth.session")
        if (old.runtime?.operations != next.runtime?.operations) {
            unchanged.removeAll(setOf("net.https", "vault.session", "device.control", "payment.request"))
        }
        return unchanged
    }

    private fun record(manifest: WplugManifest, entry: Entry): WplugRecord {
        val grants = entry.active.grants.intersect(manifest.requestedGrants)
        return WplugRecord(manifest, entry.enabled && grants.containsAll(manifest.requiredGrants), grants,
            entry.active.source, entry.previous != null, entry.active.hash)
    }

    private fun requireEntry(id: String): Entry = entries[id] ?: throw WplugException("插件未导入")

    private fun requirePending(token: String): Pending {
        prunePending()
        return pending[token] ?: throw WplugException("插件确认已过期，请重新导入")
    }

    private fun load(id: String, slot: Slot): WplugBundle {
        val bundle = try {
            blob(slot.hash).inputStream().use { WplugBundle.read(it, officialSigners) }
        } catch (_: IOException) {
            throw WplugException("插件文件已损坏，请重新导入")
        }
        checkBundle(bundle.hash == slot.hash && bundle.manifest.id == id) { "插件文件已损坏，请重新导入" }
        return bundle
    }

    private fun blob(hash: String): File {
        checkBundle(WplugBundle.fingerprintPattern.matches(hash)) { "插件索引已损坏" }
        return File(blobs, "$hash.wplug")
    }

    private fun replace(id: String, entry: Entry?) {
        val next = entries.toMutableMap()
        if (entry == null) next.remove(id) else next[id] = entry
        val json = JSONObject()
        next.forEach { (plugin, item) ->
            json.put(plugin, JSONObject().put("active", slotJson(item.active)).put("enabled", item.enabled).apply {
                item.previous?.let { put("previous", slotJson(it)) }
            })
        }
        atomicWrite(index, json.toString().toByteArray(Charsets.UTF_8))
        entries.clear()
        entries.putAll(next)
    }

    private fun readIndex(): MutableMap<String, Entry> {
        if (!index.exists()) return linkedMapOf()
        checkBundle(index.length() <= 1024 * 1024) { "插件索引已损坏" }
        val json = JSONObject(index.readText(Charsets.UTF_8))
        checkBundle(json.length() <= MAX_PLUGINS) { "插件索引已损坏" }
        return json.keys().asSequence().associateWithTo(linkedMapOf()) { id ->
            val entry = json.getJSONObject(id)
            Entry(readSlot(entry.getJSONObject("active")), entry.optJSONObject("previous")?.let(::readSlot),
                entry.getBoolean("enabled"))
        }
    }

    private fun readSlot(json: JSONObject): Slot {
        val grants = json.getJSONArray("grants")
        val source = if (json.has("source")) json.getString("source") else null
        return Slot(json.getString("hash"), (0 until grants.length()).map(grants::getString).toSet(), source)
    }

    private fun slotJson(slot: Slot): JSONObject = JSONObject().put("hash", slot.hash)
        .put("grants", JSONArray(slot.grants.sorted())).apply { slot.source?.let { put("source", it) } }

    private fun atomicWrite(target: File, bytes: ByteArray) {
        val parent = requireNotNull(target.parentFile)
        if (!parent.isDirectory && !parent.mkdirs() && !parent.isDirectory) throw WplugException("无法创建插件目录")
        val temporary = File.createTempFile(".wplug-", ".tmp", parent)
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(bytes)
                stream.fd.sync()
            }
            Files.move(temporary.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    private fun pruneBlobs() {
        val retain = entries.values.flatMap { listOfNotNull(it.active.hash, it.previous?.hash) }.toSet()
        blobs.listFiles()?.filter { it.name.endsWith(".wplug") && it.nameWithoutExtension !in retain }?.forEach { it.delete() }
    }

    private fun prunePending() {
        val now = System.nanoTime()
        pending.entries.removeAll { now - it.value.time > APPROVAL_NANOS }
    }

    private companion object {
        const val MAX_PLUGINS = 69
        const val MAX_PENDING = 4
        const val APPROVAL_NANOS = 300_000_000_000L
    }
}
