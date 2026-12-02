package com.water.widget.plugin.weilai

import com.water.widget.plugin.weilai.ui.HOST_CARD
import com.water.widget.plugin.weilai.ui.HOST_REDUCED_MOTION
import com.water.widget.plugin.weilai.ui.HOST_THEME
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 宿主额外传参的契约测试。
 *
 * ## 这些常量目前**没有宿主实现**
 *
 * 宿主的 `PluginClient` 只 bind 服务并调用 `protocolVersion()`/`fetchCards()`，
 * 全仓没有 `getLaunchIntentForPackage`，也不会给插件 Activity 传 extra。
 * 所以这些 key 现在是"单方面定义"。
 *
 * 测试的价值在于：**把 key 的字符串值钉死**。将来宿主若补上实现，
 * 两边必须用同一批字符串，否则静默失效（extra 取不到就走了默认分支，
 * 不报错、不崩溃，最难查）。这里锁定字面量，改一边就会红。
 */
class HostExtrasContractTest {

    @Test
    fun `extra key 字面量已锁定`() {
        assertEquals("com.water.widget.plugin.extra.THEME", HOST_THEME)
        assertEquals("com.water.widget.plugin.extra.REDUCED_MOTION", HOST_REDUCED_MOTION)
        assertEquals("com.water.widget.plugin.extra.CARD_ID", HOST_CARD)
    }

    @Test
    fun `三个 key 互不重复`() {
        val keys = setOf(HOST_THEME, HOST_REDUCED_MOTION, HOST_CARD)
        assertEquals("key 必须唯一，否则会互相覆盖", 3, keys.size)
    }

    @Test
    fun `key 都在插件命名空间下`() {
        // 防止拼错前缀：宿主的插件命名空间是 com.water.widget.plugin.
        listOf(HOST_THEME, HOST_REDUCED_MOTION, HOST_CARD).forEach { key ->
            assert(key.startsWith("com.water.widget.plugin.")) { "key 前缀不对：$key" }
        }
    }
}
