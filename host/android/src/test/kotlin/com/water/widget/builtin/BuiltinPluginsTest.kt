package com.water.widget.builtin

import com.water.widget.plugin.PluginClient
import com.water.widget.plugin.PluginPreferences
import com.water.widget.plugin.PluginRegistry
import com.water.widget.plugin.PluginTransport
import com.water.widget.plugin.RegisteredPlugin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinPluginsTest {
    @Test
    fun containsBothBuiltinPlugins() {
        assertEquals(
            mapOf("builtin.water" to "慧生活（内置）", "builtin.door" to "宿舍门禁（内置）"),
            builtinPlugins().associate { it.id to it.title }
        )
    }

    @Test
    fun eachPluginHasItsCanonicalDestinations() {
        val plugins = builtinPlugins().associate { plugin -> plugin.id to plugin.cards.map { it.id } }
        assertEquals(
            mapOf(
                "builtin.water" to listOf("water.start", "water.devices", "water.wallet", "water.tasks", "water.account"),
                "builtin.door" to listOf("door.open", "door.history")
            ),
            plugins
        )
    }

    @Test
    fun retiredDoorBookmarksCollapseAtTheirFirstPositionAndCanBeMigratedAgain() {
        val original = listOf(
            "builtin.water|water.wallet", "builtin.door|door.binding", "vendor.calendar",
            "builtin.door|door.open", "builtin.water|water.tasks", "builtin.door|door.battery",
            "builtin.door|door.history"
        )
        val expected = listOf(
            "builtin.water|water.wallet", "builtin.door|door.open", "vendor.calendar",
            "builtin.water|water.tasks", "builtin.door|door.history"
        )
        assertEquals(expected, migrateBuiltinFavorites(original))
        assertEquals(expected, migrateBuiltinFavorites(expected))
    }

    @Test
    fun everyCardHasAnIdTitleAndBody() {
        for (plugin in builtinPlugins()) {
            for (card in plugin.cards) {
                assertTrue(plugin.id, card.id.isNotBlank())
                assertTrue(card.id, card.title.isNotBlank())
                assertTrue(card.id, card.body.isNotBlank())
            }
        }
    }

    @Test
    fun catalogStaysFixedAsExternalPluginStateChanges() = runBlocking {
        val packageName = "com.example.external"
        var installed = emptySet<String>()
        val enabledPackages = mutableSetOf<String>()
        val registry = PluginRegistry(
            client = PluginClient(PluginTransport { _, _ -> error("Unexpected Binder call") }),
            preferences = object : PluginPreferences {
                override fun enabledPackages() = enabledPackages.toSet()
                override fun setEnabled(packageName: String, enabled: Boolean) {
                    if (enabled) enabledPackages.add(packageName) else enabledPackages.remove(packageName)
                }
                override fun importedPackages() = emptySet<String>()
                override fun addImportedPackage(packageName: String) = error("Unexpected import")
            },
            discoverPackages = { installed },
            isInstalledTrusted = { it in installed }
        )

        assertEquals(emptyList<RegisteredPlugin>(), registry.listedPlugins())
        val expected = builtinPlugins().map { it.copy(cards = it.cards.toList()) }
        assertEquals(2, expected.size)

        installed = setOf(packageName)
        assertEquals(
            listOf(RegisteredPlugin(packageName, enabled = false, installed = true, trusted = true)),
            registry.listedPlugins()
        )
        assertEquals(expected, builtinPlugins())

        registry.setEnabled(packageName, true)
        assertEquals(listOf(RegisteredPlugin(packageName, enabled = true, trusted = true)), registry.listedPlugins())
        assertEquals(expected, builtinPlugins())

        installed = emptySet()
        assertEquals(emptyList<RegisteredPlugin>(), registry.listedPlugins())
        assertEquals(expected, builtinPlugins())
    }
}
