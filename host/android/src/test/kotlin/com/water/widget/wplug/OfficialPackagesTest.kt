package com.water.widget.wplug

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfficialPackagesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val assets = File("build/official-assets/builtin-wplug")
    private val signers = WplugOfficial.names.keys.associateWith { WplugOfficial.BUNDLED_SIGNER }
    private fun archive(id: String) = File(assets, id.substringAfter('.') + ".wplug")

    @Test fun updatesAndRollbacksAreIndependentAndDurableForAllFive() {
        val fixtures = File("../build/design-check/v66-fixtures")
        assumeTrue(assets.exists() && fixtures.exists())
        val root = tmp.newFolder()
        val store = WplugStore(root, signers)
        for (id in signers.keys) {
            WplugOfficial.install(store, id, true) { File(fixtures, archive(id).name).inputStream() }
        }
        for (id in signers.keys) {
            val others = store.list().filterNot { it.manifest.id == id }
            store.setEnabled(id, false)
            val pending = archive(id).inputStream().use { store.stage(it) }
            assertTrue(pending.update)
            val record = store.confirm(pending.token, pending.suggestedGrants)
            val expectedVersion = if (id in setOf(WplugOfficial.WEILAI,WplugOfficial.XIQUEER,WplugOfficial.DAOMENG)) "3.0.1" else "3.0.0"
            assertEquals(expectedVersion, record.manifest.version)
            assertTrue(record.hasRollback)
            assertNull(WplugStore(root, signers).loadEnabled(id))
            store.setEnabled(id, true)
            assertEquals(expectedVersion, WplugStore(root, signers).loadEnabled(id)?.record?.manifest?.version)
            assertEquals("2.99.0-test", store.rollback(id).manifest.version)
            assertFalse(WplugStore(root, signers).loadEnabled(id)!!.record.hasRollback)
            assertEquals(others, store.list().filterNot { it.manifest.id == id })
        }
    }

    @Test fun floorUpgradeKeepsDisabledStateAndDoesNotOverrideRollback() {
        val old = File("../build/design-check/v73-base/weilai.wplug")
        assumeTrue(old.isFile && assets.exists())
        val id = WplugOfficial.WEILAI
        val store = WplugStore(tmp.newFolder(), signers)
        val prior = WplugOfficial.install(store, id, false) { old.inputStream() }
        assertEquals("3.0.0", prior.manifest.version)
        assertTrue(WplugOfficial.needsFloorUpdate(prior, false))
        assertFalse(WplugOfficial.needsFloorUpdate(null, false))
        assertFalse(WplugOfficial.needsFloorUpdate(prior.copy(grants=emptySet()), false))
        assertFalse(WplugOfficial.needsFloorUpdate(prior.copy(sourceUrl="custom"), false))
        val updated = WplugOfficial.install(store, id, true) { archive(id).inputStream() }
        assertFalse(updated.enabled)
        assertEquals("3.0.1", updated.manifest.version)
        assertFalse(WplugOfficial.needsFloorUpdate(updated, false))
        val rollback = store.rollback(id)
        assertEquals(prior.bundleHash, rollback.bundleHash)
        assertFalse(WplugOfficial.needsFloorUpdate(rollback, true))
    }

    @Test fun sessionUpdatesOnlyApplyToExactBundledPackagesOnce() {
        val fixtures=File("../build/design-check/v74-base")
        assumeTrue(fixtures.exists() && assets.exists())
        for (id in listOf(WplugOfficial.XIQUEER,WplugOfficial.DAOMENG)) {
            val old=File(fixtures, archive(id).name)
            val store=WplugStore(tmp.newFolder(),signers)
            val before=WplugOfficial.install(store,id,false){old.inputStream()}
            assertTrue(WplugOfficial.needsSessionUpdate(before,false))
            assertFalse(WplugOfficial.needsSessionUpdate(before.copy(sourceUrl="custom"),false))
            assertFalse(WplugOfficial.needsSessionUpdate(before.copy(grants=emptySet()),false))
            val next=WplugOfficial.install(store,id,true){archive(id).inputStream()}
            assertEquals("3.0.1",next.manifest.version)
            assertFalse(next.enabled)
            assertFalse(WplugOfficial.needsSessionUpdate(next,false))
            assertFalse(WplugOfficial.needsSessionUpdate(store.rollback(id),true))
        }
    }

    @Test fun actualPackagesHaveIndependentLifecyclesAndExactly36Routes() {
        assumeTrue(assets.exists())
        val root = tmp.newFolder()
        val store = WplugStore(root, signers)
        val pages = mutableSetOf<String>()
        for (id in signers.keys) {
            val record = WplugOfficial.install(store, id, id != WplugOfficial.XIQUEER) { archive(id).inputStream() }
            assertEquals(id, record.manifest.id)
            assertTrue(record.manifest.executable)
            assertEquals(setOf(WplugOfficial.capability(id)), record.grants)
            for (page in record.manifest.pages) {
                assertTrue(pages.add(page.id))
                assertEquals(id, WplugOfficial.routeOwner(page.id))
            }
        }
        assertEquals(36, pages.size)
        assertEquals(5, store.list().size)
        assertNull(store.loadEnabled(WplugOfficial.XIQUEER))
        for (id in signers.keys) {
            val others = store.list().filterNot { it.manifest.id == id }
            store.setEnabled(id, false)
            assertNull(WplugStore(root, signers).loadEnabled(id))
            store.setEnabled(id, true)
            val original = requireNotNull(store.loadEnabled(id))
            assertTrue(original.assets.getValue("backend.dex").size > 1024)
            assertThrows(WplugException::class.java) { archive(id).inputStream().use { store.stage(it) } }
            store.remove(id)
            assertFalse(WplugStore(root, signers).contains(id))
            assertEquals(others, store.list())
            assertEquals(original.record.bundleHash,
                WplugOfficial.install(store, id, true) { archive(id).inputStream() }.bundleHash)
        }
    }

    @Test fun tamperOrWrongPublisherOrWrongTargetNeverActivatesCode() {
        assumeTrue(assets.exists())
        val id = WplugOfficial.WATER
        val original = archive(id)
        val store = WplugStore(tmp.newFolder(), signers)
        assertThrows(WplugException::class.java) { original.inputStream().use { WplugBundle.read(it, emptyMap()) } }
        assertThrows(IllegalArgumentException::class.java) {
            WplugOfficial.install(store, WplugOfficial.DOOR, true) { original.inputStream() }
        }
        for (part in listOf("plugin.json", "signature.ed25519", "backend.dex")) {
            val bytes = ByteArrayOutputStream()
            ZipFile(original).use { source ->
                ZipOutputStream(bytes).use { zip ->
                    for (entry in source.entries()) {
                        val data = source.getInputStream(entry).readBytes()
                        if (entry.name == part) data[data.lastIndex] = (data.last().toInt() xor 1).toByte()
                        zip.putNextEntry(ZipEntry(entry.name))
                        zip.write(data)
                        zip.closeEntry()
                    }
                }
            }
            assertThrows(WplugException::class.java) { store.stage(bytes.toByteArray().inputStream()) }
        }
        assertTrue(store.list().isEmpty())
    }

    @Test fun migrationFromTheThreeOldLaunchersPreservesDisabledStateAndDoesNotOfferBrokenRollback() {
        val old = File("../build/design-check/v65-original-packages")
        assumeTrue(assets.exists() && old.exists())
        val root = tmp.newFolder()
        val dir = File(root, "packages").apply { mkdirs() }
        val index = JSONObject()
        for (file in old.listFiles().orEmpty().filter { it.extension == "wplug" }) {
            val bundle = file.inputStream().use { WplugBundle.read(it, signers) }
            val id = bundle.manifest.id
            file.copyTo(File(dir, "${bundle.hash}.wplug"))
            index.put(id, JSONObject().put("enabled", id != WplugOfficial.DOOR)
                .put("active", JSONObject().put("hash", bundle.hash)
                .put("grants", org.json.JSONArray(bundle.manifest.requestedGrants))))
        }
        assertEquals(3, index.length())
        File(root, "plugins.json").writeText(index.toString())
        val store = WplugStore(root, signers)
        for (id in index.keys()) {
            val record = WplugOfficial.install(store, id, true) { archive(id).inputStream() }
            assertEquals(id != WplugOfficial.DOOR, record.enabled)
            assertFalse(record.hasRollback)
            assertTrue(record.manifest.executable)
        }
    }
}
