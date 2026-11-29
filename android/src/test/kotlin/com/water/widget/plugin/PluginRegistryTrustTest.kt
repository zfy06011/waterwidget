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

        registry.confirmPluginTrust(packageName, setOf(signer))

        assertEquals(setOf(signer), preferences.trustedSigners(packageName))
        assertTrue(packageName in preferences.imported)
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
