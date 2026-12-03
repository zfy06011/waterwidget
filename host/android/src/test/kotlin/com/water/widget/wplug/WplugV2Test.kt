package com.water.widget.wplug

import java.io.ByteArrayOutputStream
import java.security.KeyPairGenerator
import java.security.KeyPair
import java.security.Signature
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WplugV2Test {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun differentPublishersAndAssetsCanBeInstalledInOneStore() {
        val store = WplugStore(temporary.newFolder())
        val first = store.stage(pack("org.example.a").inputStream())
        val second = store.stage(pack("org.example.b").inputStream())
        store.confirm(first.token, emptySet())
        store.confirm(second.token, emptySet())
        assertEquals(setOf("org.example.a", "org.example.b"), store.list().map { it.manifest.id }.toSet())
        assertEquals("ui/index.html", first.manifest.runtime?.ui)
        assertEquals("org.example.a", store.loadEnabled("org.example.a")?.assets?.get("ui/index.html")?.decodeToString())
        assertEquals("org.example.b", store.loadEnabled("org.example.b")?.assets?.get("ui/index.html")?.decodeToString())
    }

    @Test fun rejectsTamperedFilesTraversalUnsupportedHostAndUndeclaredNetwork() {
        for (payload in listOf(
            pack("org.example.app", changed = true),
            pack("org.example.app", unsafeEntry = "ui/../private.html"),
            pack("org.example.app", api = 3),
            pack("org.example.app", operation = true)
        )) {
            assertThrows(WplugException::class.java) { WplugBundle.read(payload.inputStream(), emptyMap()) }
        }
    }

    @Test fun localDeviceCapabilityRequiresPinnedPublisherWithoutPluginIdRegistration() {
        val key = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val payload = pack("org.example.local", capability = "local.lock", key = key)
        assertThrows(WplugException::class.java) { WplugBundle.read(payload.inputStream(), emptyMap()) }
        val published = WplugBundle.read(payload.inputStream(), mapOf("builtin.example" to wplugSha256(key.public.encoded)))
        assertFalse(published.manifest.official)
        assertTrue("local.lock" in published.manifest.requiredGrants)
    }

    @Test fun deviceKindsAcceptOnlyTheirFixedCommands() {
        assertTrue(com.water.widget.LocalDeviceType.parse("flow").allows("start"))
        assertTrue(com.water.widget.LocalDeviceType.parse("lock").allows("unlock"))
        assertFalse(com.water.widget.LocalDeviceType.parse("lock").allows("start"))
        assertFalse(com.water.widget.LocalDeviceType.parse("flow").allows("unlock"))
        assertFalse(com.water.widget.LocalDeviceType.parse("lock").allows("sendRaw"))
    }

    @Test fun backgroundAndWidgetContributionsRequireDeclaredGrantsAndAnExistingPage() {
        assertThrows(WplugException::class.java) {
            WplugBundle.read(pack("org.example.scheduler", contribution = "jobs").inputStream(), emptyMap())
        }
        val scheduler = WplugBundle.read(pack("org.example.scheduler", capability = "background.schedule",
            contribution = "jobs").inputStream(), emptyMap())
        assertEquals("testAction", scheduler.manifest.runtime?.jobs?.get("testEntry")?.action)
        assertThrows(WplugException::class.java) {
            WplugBundle.read(pack("org.example.widget", capability = "widget.status",
                contribution = "widgets", widgetPage = "missing").inputStream(), emptyMap())
        }
        val widget = WplugBundle.read(pack("org.example.widget", capability = "widget.status",
            contribution = "widgets").inputStream(), emptyMap())
        assertEquals("home", widget.manifest.runtime?.widgets?.get("testEntry")?.page)
    }

    private fun pack(
        id: String, changed: Boolean = false, unsafeEntry: String? = null, api: Int = 2, operation: Boolean = false,
        capability: String? = null, key: KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair(),
        contribution: String? = null, widgetPage: String = "home"
    ): ByteArray {
        val files = linkedMapOf(
            "ui/index.html" to id.encodeToByteArray(),
            "ui/app.css" to "main{}".encodeToByteArray(),
            "runtime/worker.js" to "async function onEvent(){return {ready:true}}".encodeToByteArray()
        )
        unsafeEntry?.let { files[it] = byteArrayOf(7) }
        val integrity = JSONObject(files.mapValues { wplugSha256(it.value) }).toString().encodeToByteArray()
        val manifest = JSONObject()
            .put("schemaVersion", 2).put("hostApi", api).put("id", id).put("name", id)
            .put("version", "1.0.0").put("ui", "ui/index.html").put("integritySha256", wplugSha256(integrity))
            .put("signerPublicKey", Base64.getEncoder().encodeToString(key.public.encoded))
            .put("pages", JSONArray().put(JSONObject().put("id", "home").put("title", "Home")))
        if (operation) manifest.put("operations", JSONObject().put("lookup", JSONObject()
            .put("domain", "api.example.org").put("method", "GET").put("path", "/info")))
        capability?.let { manifest.put("capabilities", JSONArray().put(JSONObject().put("id", it).put("required", true))) }
        contribution?.let {
            val entry = JSONObject().put("title", "Example").put("action", "testAction")
            if (it == "widgets") entry.put("page", widgetPage)
            manifest.put(it, JSONObject().put("testEntry", entry))
        }
        val raw = manifest.toString().encodeToByteArray()
        val signer = Signature.getInstance("Ed25519").apply { initSign(key.private); update(raw) }
        if (changed) files["ui/app.css"] = "altered".encodeToByteArray()
        files["manifest.json"] = raw
        files["integrity.json"] = integrity
        files["signature.ed25519"] = signer.sign()
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            for ((name, bytes) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
