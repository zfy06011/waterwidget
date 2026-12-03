package com.water.widget.plugin

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginRegistryTrustTest {
    private val packageName = "com.water.widget.plugin.sample"
    private val signer = "a".repeat(64)

    @Test
    fun signerMismatchRevokesPreviouslyEnabledPlugin() = runBlocking {
        val preferences = FakePreferences(enabled = setOf(packageName))
        val registry = registry(preferences, trusted = false)

        val listed = registry.listedPlugins().single()

        assertFalse(listed.enabled)
        assertFalse(listed.trusted)
        assertFalse(packageName in preferences.enabled)
    }

    @Test
    fun untrustedPluginCannotBeEnabled() = runBlocking {
        val registry = registry(FakePreferences(), trusted = false)

        try {
            registry.setEnabled(packageName, true)
            throw AssertionError("Untrusted plugin should not be enabled")
        } catch (_: IllegalArgumentException) {
            // Expected: explicit trust is required before activation.
        }
    }

    @Test
    fun loginRequiresAnActiveInstalledPluginWithItsOwnDeclaredActivity() {
        val descriptor = PluginDescriptor(packageName, "Sample", null, 1, null, 1, signer,
            emptyList(), loginActivity = "$packageName.AccountActivity")
        val plugin = RegisteredPlugin(packageName, enabled = true, trusted = true, descriptor = descriptor)
        assertEquals(descriptor.loginActivity, plugin.loginActivity)
        assertEquals(null, plugin.copy(installed = false).loginActivity)
        assertEquals(null, plugin.copy(enabled = false).loginActivity)
        assertEquals(null, plugin.copy(trusted = false).loginActivity)
        assertEquals(null, plugin.copy(descriptor = descriptor.copy(id = "another.package")).loginActivity)
        assertEquals(null, plugin.copy(descriptor = descriptor.copy(loginActivity = null)).loginActivity)
    }

    @Test
    fun trustedInstalledPluginCanBeEnabled() = runBlocking {
        val preferences = FakePreferences()
        val registry = registry(preferences, trusted = true)

        registry.setEnabled(packageName, true)

        assertTrue(packageName in preferences.enabled)
        assertTrue(registry.listedPlugins().single().enabled)
    }

    @Test
    fun explicitTrustStoresSignerAndImportRegistration() = runBlocking {
        val preferences = FakePreferences()
        val registry = registry(preferences, trusted = false)
        registry.stageImport(apk(), "com.water.widget")

        registry.confirmPluginTrust(packageName, setOf(signer))

        assertEquals(setOf(signer), preferences.trustedSigners(packageName))
        assertTrue(packageName in preferences.imported)
        expectRejected { registry.confirmPluginTrust(packageName, setOf(signer)) }
    }

    @Test
    fun confirmationWithoutVerifiedImportIsRejected() = runBlocking {
        val preferences = FakePreferences()
        val registry = registry(preferences, trusted = false)

        expectRejected { registry.confirmPluginTrust(packageName, setOf(signer)) }
        assertTrue(preferences.trustedSigners(packageName).isEmpty())
    }

    @Test
    fun mismatchedSignerCannotBeConfirmed() = runBlocking {
        val preferences = FakePreferences()
        val registry = registry(preferences, trusted = false)
        registry.stageImport(apk(), "com.water.widget")

        expectRejected { registry.confirmPluginTrust(packageName, setOf("b".repeat(64))) }
        assertTrue(preferences.trustedSigners(packageName).isEmpty())
    }

    @Test
    fun cancelledTrustCannotBeConfirmed() = runBlocking {
        val registry = registry(FakePreferences(), trusted = false)
        registry.stageImport(apk(), "com.water.widget")
        registry.cancelPendingTrust()

        expectRejected { registry.confirmPluginTrust(packageName, setOf(signer)) }
    }

    @Test
    fun replacementSignerDoesNotInheritEnabledState() = runBlocking {
        val preferences = FakePreferences(enabled = setOf(packageName))
        preferences.setTrustedSigners(packageName, setOf("b".repeat(64)))
        val registry = registry(preferences, trusted = false)
        registry.stageImport(apk(), "com.water.widget")

        registry.confirmPluginTrust(packageName, setOf(signer))

        assertFalse(packageName in preferences.enabled)
        assertEquals(setOf(signer), preferences.trustedSigners(packageName))
    }

    private fun apk() = PluginApkFacts(
        packageName,
        listOf(PluginApkService(exported = true, declaresPluginAction = true)),
        setOf(signer)
    )

    private suspend fun expectRejected(action: suspend () -> Unit) {
        try {
            action()
            throw AssertionError("Expected trust confirmation to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    private fun registry(preferences: FakePreferences, trusted: Boolean) = PluginRegistry(
        client = PluginClient(PluginTransport { _, _ -> error("Binder must not be called in this test") }),
        preferences = preferences,
        discoverPackages = { setOf(packageName) },
        isInstalledTrusted = { trusted }
    )

    private class FakePreferences(
        enabled: Set<String> = emptySet()
    ) : PluginPreferences {
        val enabled = enabled.toMutableSet()
        val imported = mutableSetOf<String>()
        private val signers = mutableMapOf<String, Set<String>>()

        override fun enabledPackages(): Set<String> = enabled.toSet()

        override fun setEnabled(packageName: String, enabled: Boolean) {
            if (enabled) this.enabled.add(packageName) else this.enabled.remove(packageName)
        }

        override fun importedPackages(): Set<String> = imported.toSet()

        override fun addImportedPackage(packageName: String) {
            imported.add(packageName)
        }

        override fun trustedSigners(packageName: String): Set<String> =
            signers[packageName].orEmpty()

        override fun setTrustedSigners(packageName: String, signers: Set<String>) {
            this.signers[packageName] = signers.toSet()
        }
    }
}
