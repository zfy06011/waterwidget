package com.water.widget.wplug

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WplugStoreTest {
    @get:Rule val temporary = TemporaryFolder()
    private val publisher = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val script = "globalThis.handle = (event) => ({ title: event.page });".toByteArray()

    @Test fun approvalIsBoundToVerifiedBytesAndSurvivesRestart() {
        val root = temporary.newFolder()
        val store = WplugStore(root)
        val proposal = store.stage(bundle().inputStream())
        assertTrue(store.list().isEmpty())
        assertEquals("org.example.campus", proposal.manifest.id)
        val record = store.confirm(proposal.token, emptySet())
        assertEquals(wplugSha256(publisher.public.encoded), record.manifest.fingerprint)
        assertTrue(record.enabled)
        assertThrows(WplugException::class.java) { store.confirm(proposal.token, emptySet()) }
        val restored = WplugStore(root)
        assertEquals(script.toString(Charsets.UTF_8), restored.loadEnabled(record.manifest.id)?.script)
        restored.setEnabled(record.manifest.id, false)
        assertNull(WplugStore(root).loadEnabled(record.manifest.id))
        restored.remove(record.manifest.id)
        assertTrue(WplugStore(root).list().isEmpty())
    }

    @Test fun rejectsTamperingArchiveEntriesAndUnofficialReservedIdentity() {
        assertThrows(WplugException::class.java) { read(bundle(scriptOnDisk = "changed".toByteArray())) }
        assertThrows(WplugException::class.java) { read(bundle(invalidSignature = true)) }
        assertThrows(WplugException::class.java) { read(bundle(extraEntry = "other.js")) }
        assertThrows(WplugException::class.java) { read(bundle(id = "builtin.water")) }
        assertTrue(read(bundle(id = "builtin.water"), mapOf("builtin.water" to wplugSha256(publisher.public.encoded))).manifest.official)
        assertThrows(WplugException::class.java) {
            read(bundle(id = "builtin.water", customize = { put("capabilities", caps("official.door")) }),
                mapOf("builtin.water" to wplugSha256(publisher.public.encoded)))
        }
    }

    @Test fun updateRejectsSignerSwapAndReapprovesExpandedDomainList() {
        val store = WplugStore(temporary.newFolder())
        val original = { json: JSONObject -> json.put("capabilities", caps("net.https"))
            .put("domains", JSONArray(listOf("api.example.org"))) }
        val first = store.stage(bundle(customize = { original(this) }).inputStream())
        store.confirm(first.token, setOf("net.https"))
        val other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        assertThrows(WplugException::class.java) { store.stage(bundle(version = "1.0.1", key = other).inputStream()) }
        val pending = store.stage(bundle(version = "1.0.1", customize = {
            original(this)
            put("domains", JSONArray(listOf("api.example.org", "more.example.org")))
        }).inputStream())
        assertTrue(pending.update)
        assertTrue(pending.suggestedGrants.isEmpty())
        val update = store.confirm(pending.token, setOf("net.https"))
        assertTrue(update.hasRollback)
        store.setGrants(update.manifest.id, emptySet())
        val rollback = store.rollback(update.manifest.id)
        assertEquals("1.0.0", rollback.manifest.version)
        assertTrue(rollback.grants.isEmpty())
        assertFalse(rollback.enabled)
        assertFalse(rollback.hasRollback)
        assertNull(store.loadEnabled(update.manifest.id))
    }

    @Test fun weilaiNativeAccessRequiresItsPublisherIdentityAndGrant() {
        val id = WplugOfficial.WEILAI
        val capability = WplugOfficial.capability(id)
        val keyDigest = wplugSha256(publisher.public.encoded)
        val bytes = bundle(id = id, customize = { put("capabilities", caps(capability)) })
        assertThrows(WplugException::class.java) { read(bytes) }
        val store = WplugStore(temporary.newFolder(), mapOf(id to keyDigest))
        val candidate = store.stage(bytes.inputStream())
        assertTrue(candidate.manifest.official)
        val record = store.confirm(candidate.token, emptySet())
        assertFalse(record.enabled)
        assertNull(store.loadEnabled(id))
        store.setGrants(id, setOf(capability))
        store.setEnabled(id, true)
        assertEquals(id, WplugOfficial.routeOwner("weilai.recharge"))
        assertFalse(WplugOfficial.ownsRoute(WplugOfficial.WATER, "weilai.recharge"))
        assertFalse(WplugOfficial.ownsRoute(id, "water.wallet"))
        assertTrue(store.loadEnabled(id)?.record?.manifest?.official == true)
    }

    @Test fun versionUsesSemVerOrdering() {
        assertTrue(requireNotNull(WplugVersion.parse("1.0.1-beta.10")) > requireNotNull(WplugVersion.parse("1.0.1-beta.2")))
        assertTrue(requireNotNull(WplugVersion.parse("1.0.1")) > requireNotNull(WplugVersion.parse("1.0.1-beta.10")))
        assertEquals(0, requireNotNull(WplugVersion.parse("1.0.1+build.2")).compareTo(requireNotNull(WplugVersion.parse("1.0.1+build.1"))))
        assertNull(WplugVersion.parse("1.0.0-beta.01"))
    }

    @Test fun stagedApprovalCannotUndoConcurrentRevocation() {
        val store = WplugStore(temporary.newFolder())
        val customize: JSONObject.() -> Unit = { put("capabilities", caps("storage.local")) }
        val first = store.stage(bundle(customize = customize).inputStream())
        store.confirm(first.token, setOf("storage.local"))
        val update = store.stage(bundle(version = "1.0.1", customize = customize).inputStream())
        assertEquals(setOf("storage.local"), update.suggestedGrants)
        assertEquals("1.0.1", store.pendingScript(update.token).first.version)
        store.setGrants(first.manifest.id, emptySet())
        assertThrows(WplugException::class.java) { store.confirm(update.token, setOf("storage.local")) }
        store.cancel(update.token)
        assertThrows(WplugException::class.java) { store.pendingScript(update.token) }
        assertEquals("1.0.0", store.list().single().manifest.version)
    }

    @Test fun authEndpointsAreBoundToADeclaredDomainAndSafeHeaderNames() {
        fun readAuth(domain: String, header: String) = read(bundle(customize = {
            put("capabilities", caps("auth.session", "net.https"))
            put("domains", JSONArray(listOf("api.example.org")))
            put("loginPage", "events")
            put("auth", JSONObject().put("domain", domain).put("path", "/api/login")
                .put("accountField", "account").put("passwordField", "password")
                .put("tokenPath", JSONArray(listOf("data", "token")))
                .put("sessionHeader", header).put("sessionPrefix", "Bearer "))
        })).manifest.auth
        assertEquals("Bearer ", readAuth("api.example.org", "Authorization")?.sessionPrefix)
        assertThrows(WplugException::class.java) { readAuth("other.example.org", "Authorization") }
        assertThrows(WplugException::class.java) { readAuth("api.example.org", "Host") }
    }

    private fun caps(vararg permissions: String) = JSONArray(permissions.map { JSONObject().put("id", it).put("required", true) })

    private fun read(bytes: ByteArray, signers: Map<String, String> = emptyMap()) =
        WplugBundle.read(ByteArrayInputStream(bytes), signers)

    private fun bundle(
        id: String = "org.example.campus",
        version: String = "1.0.0",
        key: KeyPair = publisher,
        scriptOnDisk: ByteArray = script,
        invalidSignature: Boolean = false,
        extraEntry: String? = null,
        customize: JSONObject.() -> Unit = {},
    ): ByteArray {
        val data = JSONObject().put("schemaVersion", 1).put("id", id).put("version", version)
            .put("name", "校园活动").put("signerPublicKey", Base64.getEncoder().encodeToString(key.public.encoded))
            .put("entrySha256", wplugSha256(script))
            .put("pages", JSONArray(listOf(JSONObject().put("id", "events").put("title", "活动"))))
            .apply(customize).toString().toByteArray(Charsets.UTF_8)
        val signature = Signature.getInstance("Ed25519").apply { initSign(key.private); update(data) }.sign()
        if (invalidSignature) signature[0] = (signature[0].toInt() xor 1).toByte()
        val file = ByteArrayOutputStream()
        ZipOutputStream(file).use { output ->
            fun add(name: String, bytes: ByteArray) {
                output.putNextEntry(ZipEntry(name))
                output.write(bytes)
                output.closeEntry()
            }
            add("plugin.json", data)
            add("entry.js", scriptOnDisk)
            add("signature.ed25519", signature)
            extraEntry?.let { add(it, byteArrayOf(1)) }
        }
        return file.toByteArray()
    }
}
