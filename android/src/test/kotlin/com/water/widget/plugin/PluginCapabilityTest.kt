package com.water.widget.plugin

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginCapabilityTest {
    private val packageName = "com.water.widget.plugin.sample"
    private val signer = "a".repeat(64)
    private val identity = PluginCapabilities.signerIdentity(setOf(signer))!!
    private val firstInstallTime = 50L
    private val installationIdentity = "$identity:$firstInstallTime"

    @Test
    fun parsesOnlyBoundedUniqueCapabilityIds() {
        assertEquals(
            listOf("host.network.request", "host.notifications.local"),
            PluginCapabilities.parse(" host.network.request,host.notifications.local,host.network.request ")
        )
        assertTrue(PluginCapabilities.parse("bad id,UPPERCASE").isEmpty())
        assertTrue(PluginCapabilities.parse("x".repeat(1_025)).isEmpty())
    }

    @Test
    fun unknownAndSensitiveCapabilitiesAreNeverGrantable() {
        assertFalse(PluginCapabilities.definition("unknown.capability").grantable)
        assertFalse(PluginCapabilities.definition("device.door.unlock").grantable)
        assertFalse(PluginCapabilities.definition("payment.execute").grantable)
        assertTrue(PluginCapabilities.definition("host.storage.selected.read").grantable)
    }

    @Test
    fun requestedCapabilitiesAreDeniedUntilExplicitlyGrantedAndCanBeRevoked() = runBlocking {
        val preferences = FakePreferences()
        val registry = registry(preferences)

        assertFalse(registry.hasCapability(packageName, "host.network.request"))
        registry.setCapabilityGranted(packageName, "host.network.request", true)
        assertTrue(registry.hasCapability(packageName, "host.network.request"))
        registry.setCapabilityGranted(packageName, "host.network.request", false)
        assertFalse(registry.hasCapability(packageName, "host.network.request"))
    }

    @Test
    fun undeclaredAndRestrictedCapabilitiesCannotBeGranted() = runBlocking {
        val registry = registry(FakePreferences())

        expectRejected { registry.setCapabilityGranted(packageName, "host.clipboard.read", true) }
        expectRejected { registry.setCapabilityGranted(packageName, "device.door.unlock", true) }
        assertFalse(registry.hasCapability(packageName, "device.door.unlock"))
    }

    @Test
    fun signerRotationClearsOldGrantRecords() = runBlocking {
        val preferences = FakePreferences()
        val oldSigner = PluginCapabilities.signerIdentity(setOf("b".repeat(64)))!!
        val oldIdentity = "$oldSigner:$firstInstallTime"
        preferences.resetCapabilityGrants(packageName, oldIdentity)
        preferences.setCapabilityGranted(packageName, oldIdentity, "host.network.request", true)

        val registry = registry(preferences)
        assertFalse(registry.hasCapability(packageName, "host.network.request"))

        assertTrue(preferences.grantedCapabilities(packageName, oldIdentity).isEmpty())
        assertEquals(installationIdentity, preferences.capabilityIdentity(packageName))
    }

    @Test
    fun untrustedInstalledPluginLosesGrantsEvenWhenDisabled() = runBlocking {
        val preferences = FakePreferences()
        preferences.resetCapabilityGrants(packageName, installationIdentity)
        preferences.setCapabilityGranted(packageName, installationIdentity, "host.network.request", true)
        val registry = PluginRegistry(
            client = PluginClient(PluginTransport { _, _ -> error("No Binder calls expected") }),
            preferences = preferences,
            discoverPackages = { setOf(packageName) },
            isInstalledTrusted = { false }
        )

        registry.listedPlugins()

        assertTrue(preferences.grantedCapabilities(packageName, installationIdentity).isEmpty())
        assertEquals(null, preferences.capabilityIdentity(packageName))
    }

    @Test
    fun uninstallClearsStoredCapabilityGrants() = runBlocking {
        val preferences = FakePreferences(imported = setOf(packageName))
        preferences.resetCapabilityGrants(packageName, installationIdentity)
        preferences.setCapabilityGranted(packageName, installationIdentity, "host.network.request", true)
        val registry = PluginRegistry(
            client = PluginClient(PluginTransport { _, _ -> error("No Binder calls expected") }),
            preferences = preferences,
            discoverPackages = { emptySet() }
        )

        registry.listedPlugins()

        assertTrue(preferences.grantedCapabilities(packageName, installationIdentity).isEmpty())
        assertEquals(null, preferences.capabilityIdentity(packageName))
    }

    @Test
    fun grantsAreBoundToTheCurrentSignerIdentity() = runBlocking {
        val preferences = FakePreferences()
        val registry = registry(preferences)
        registry.setCapabilityGranted(packageName, "host.network.request", true)
        assertTrue(registry.hasCapability(packageName, "host.network.request"))

        val replaced = registry(preferences, signerIdentity = PluginCapabilities.signerIdentity(setOf("b".repeat(64)))!!)
        assertFalse(replaced.hasCapability(packageName, "host.network.request"))
    }

    @Test
    fun sameSignerUpdateKeepsGrants() = runBlocking {
        val preferences = FakePreferences()
        val capability = SelectedPluginFile.CAPABILITY
        registry(preferences).setCapabilityGranted(packageName, capability, true)

        val updated = registry(preferences, versionCode = 2L, updateTime = 200L)

        assertTrue(updated.hasCapability(packageName, capability))
        assertEquals(installationIdentity, preferences.capabilityIdentity(packageName))
    }

    @Test
    fun sameSignerReinstallClearsGrantsWithoutObservingUninstall() = runBlocking {
        val preferences = FakePreferences()
        val capability = SelectedPluginFile.CAPABILITY
        val original = registry(preferences)
        original.setEnabled(packageName, true)
        original.setCapabilityGranted(packageName, capability, true)
        val oldTarget = checkNotNull(original.selectedFileTarget(packageName))

        val reinstalled = registry(preferences, installTime = firstInstallTime + 1)

        assertEquals(
            PluginResult.Failure(PluginFailure.PERMISSION_DENIED),
            reinstalled.importSelectedFile(oldTarget, byteArrayOf(1), "text/plain")
        )
        assertFalse(reinstalled.hasCapability(packageName, capability))
        assertTrue(preferences.grantedCapabilities(packageName, installationIdentity).isEmpty())
        reinstalled.setCapabilityGranted(packageName, capability, true)
        assertTrue(reinstalled.hasCapability(packageName, capability))
        assertEquals(firstInstallTime + 1, reinstalled.selectedFileTarget(packageName)?.installTime)
    }

    @Test
    fun legacyGrantWithoutInstallTimeRequiresFreshConsent() = runBlocking {
        val preferences = FakePreferences()
        val capability = SelectedPluginFile.CAPABILITY
        preferences.resetCapabilityGrants(packageName, identity)
        preferences.setCapabilityGranted(packageName, identity, capability, true)

        assertFalse(registry(preferences).hasCapability(packageName, capability))
        assertTrue(preferences.grantedCapabilities(packageName, identity).isEmpty())
        assertEquals(installationIdentity, preferences.capabilityIdentity(packageName))
    }

    @Test
    fun selectedFileTargetRequiresEnabledGrantedV2AndRejectsUpdate() = runBlocking {
        val preferences = FakePreferences()
        var version = 1
        var updateTime = 100L
        val registry = PluginRegistry(
            client = PluginClient(PluginTransport { _, _ -> error("No Binder calls expected") }),
            preferences = preferences,
            discoverPackages = { setOf(packageName) },
            isInstalledTrusted = { true },
            readDescriptor = {
                PluginDescriptor(
                    packageName, "Sample", "1.0", 1, "tools", version,
                    identity, listOf(SelectedPluginFile.CAPABILITY),
                    installTime = firstInstallTime, updateTime = updateTime,
                    currentSigners = setOf(signer)
                )
            }
        )
        registry.setEnabled(packageName, true)
        registry.setCapabilityGranted(packageName, SelectedPluginFile.CAPABILITY, true)
        assertEquals(null, registry.selectedFileTarget(packageName))
        version = 2
        val target = checkNotNull(registry.selectedFileTarget(packageName))
        updateTime++
        assertEquals(
            PluginResult.Failure(PluginFailure.PERMISSION_DENIED),
            registry.importSelectedFile(target, byteArrayOf(1), "text/plain")
        )
        registry.setCapabilityGranted(packageName, SelectedPluginFile.CAPABILITY, false)
        assertEquals(null, registry.selectedFileTarget(packageName))
        registry.setCapabilityGranted(packageName, SelectedPluginFile.CAPABILITY, true)
        registry.setEnabled(packageName, false)
        assertEquals(null, registry.selectedFileTarget(packageName))
    }

    private fun registry(
        preferences: FakePreferences,
        signerIdentity: String = identity,
        installTime: Long = firstInstallTime,
        versionCode: Long = 1L,
        updateTime: Long = 100L
    ) = PluginRegistry(
        client = PluginClient(PluginTransport { _, _ -> error("Binder must not be called in this test") }),
        preferences = preferences,
        discoverPackages = { setOf(packageName) },
        isInstalledTrusted = { true },
        readDescriptor = {
            PluginDescriptor(
                id = packageName,
                title = "Sample",
                versionName = "1.0",
                versionCode = versionCode,
                category = "tools",
                declaredProtocol = PluginContract.FILE_VERSION,
                signerIdentity = signerIdentity,
                requestedCapabilities = listOf(
                    "host.network.request",
                    "host.storage.selected.read",
                    "device.door.unlock"
                ),
                installTime = installTime,
                updateTime = updateTime,
                currentSigners = setOf(signer)
            )
        }
    )

    private suspend fun expectRejected(action: suspend () -> Unit) {
        try {
            action()
            throw AssertionError("Expected capability request to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    private class FakePreferences(imported: Set<String> = emptySet()) : PluginPreferences {
        private val grants = mutableMapOf<Pair<String, String>, Set<String>>()
        private val identities = mutableMapOf<String, String>()
        private val imported = imported.toMutableSet()
        private val enabled = mutableSetOf<String>()
        override fun enabledPackages() = enabled.toSet()
        override fun setEnabled(packageName: String, enabled: Boolean) {
            if (enabled) this.enabled.add(packageName) else this.enabled.remove(packageName)
        }
        override fun trustedSigners(packageName: String) = setOf("a".repeat(64))
        override fun importedPackages() = imported.toSet()
        override fun addImportedPackage(packageName: String) { imported.add(packageName) }
        override fun grantedCapabilities(packageName: String, installationIdentity: String) =
            grants[packageName to installationIdentity].orEmpty()
        override fun setCapabilityGranted(
            packageName: String,
            installationIdentity: String,
            capability: String,
            granted: Boolean
        ) {
            val key = packageName to installationIdentity
            val current = grants[key].orEmpty()
            val next = if (granted) current + capability else current - capability
            if (next.isEmpty()) grants.remove(key) else grants[key] = next
        }
        override fun resetCapabilityGrants(packageName: String, installationIdentity: String?) {
            grants.keys.filter { it.first == packageName }.forEach(grants::remove)
            if (installationIdentity == null) identities.remove(packageName)
            else identities[packageName] = installationIdentity
        }
        override fun capabilityIdentity(packageName: String) = identities[packageName]
    }
}
