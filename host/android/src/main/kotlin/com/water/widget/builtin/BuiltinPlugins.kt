package com.water.widget.builtin

import com.water.widget.plugin.PluginCard

internal data class BuiltinPlugin(
    val id: String,
    val title: String,
    val cards: List<PluginCard>
)

private val plugins = listOf(
    BuiltinPlugin(
        id = "builtin.water",
        title = "慧生活（内置）",
        cards = listOf(
            PluginCard("water.start", "立即取水", "选择饮水设备，开始或停止取水"),
            PluginCard("water.devices", "我的设备", "添加设备、设置别名与默认设备"),
            PluginCard("water.wallet", "钱包与账单", "余额、充值和账单"),
            PluginCard("water.tasks", "积分任务", "每日任务与执行结果"),
            PluginCard("water.account", "账户管理", "登录、切换账号与验证")
        )
    ),
    BuiltinPlugin(
        id = "builtin.door",
        title = "宿舍门禁（内置）",
        cards = listOf(
            PluginCard("door.open", "宿舍开门", "门锁操作与绑定"),
            PluginCard("door.history", "最近记录", "操作回执与耗时")
        )
    )
)

internal fun builtinPlugins(): List<BuiltinPlugin> = plugins

/** Old battery and binding shortcuts now lead to the consolidated door page. */
internal fun migrateBuiltinFavorites(ids: List<String>): List<String> = ids.map { id ->
    when (id) {
        "org.waterwidget.daomeng" -> "builtin.daomeng"
        "org.waterwidget.daomeng|events" -> "builtin.daomeng|daomeng.events"
        "org.waterwidget.daomeng|login" -> "builtin.daomeng|daomeng.account"
        "builtin.door|door.battery", "builtin.door|door.binding" -> "builtin.door|door.open"
        else -> id
    }
}.distinct()
