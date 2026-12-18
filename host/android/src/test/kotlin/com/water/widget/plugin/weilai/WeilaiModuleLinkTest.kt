package com.water.widget.plugin.weilai

import com.water.widget.flutter.BuiltinModuleRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeilaiModuleLinkTest {
    @Test fun eachSavedCardOpensItsOwnModule() {
        for (key in listOf("scan", "devices", "orders", "wallet", "recharge")) {
            assertEquals("weilai/$key", BuiltinModuleRoutes.destination("weilai.$key"))
        }
        assertEquals("weilai/account", BuiltinModuleRoutes.destination("weilai.login"))
    }

    @Test fun onlyTheExplicitPluginEntryOpensTheAtlas() {
        assertEquals("weilai", BuiltinModuleRoutes.destination("builtin.weilai"))
        assertNull(BuiltinModuleRoutes.destination("weilai.unknown"))
    }
}
