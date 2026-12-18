package com.water.widget.flutter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BuiltinModuleRoutesTest {
    @Test fun savedCardIdsReachTheCorrespondingFlutterModule() {
        val aliases=mapOf("weilai.login" to "weilai/account","weilai.scan" to "weilai/scan",
            "xiqueer.exam" to "xiqueer/exams","xiqueer.sync" to "xiqueer/sync",
            "daomeng.myActivities" to "daomeng/my","daomeng.growth" to "daomeng/credits","daomeng.mine" to "daomeng/account")
        for((old,current) in aliases)assertEquals(current,BuiltinModuleRoutes.destination(old))
        assertNull(BuiltinModuleRoutes.destination("weilai/unknown"))
        assertNull(BuiltinModuleRoutes.destination("weilai/scan/details"))
    }
}
