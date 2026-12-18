package com.water.widget.flutter

/** Translate persisted host links to the same Flutter destinations as the atlas. */
internal object BuiltinModuleRoutes {
    private val aliases = mapOf(
        "builtin.water" to "water", "builtin.door" to "door",
        "builtin.weilai" to "weilai", "builtin.xiqueer" to "xiqueer", "builtin.daomeng" to "daomeng",
        "weilai.login" to "weilai/account", "xiqueer.exam" to "xiqueer/exams",
        "daomeng.discover" to "daomeng/events", "daomeng.myActivities" to "daomeng/my",
        "daomeng.growth" to "daomeng/credits", "daomeng.mine" to "daomeng/account"
    )
    private val modules = mapOf(
        "water" to setOf("start", "devices", "wallet", "tasks", "account"),
        "door" to setOf("open", "history"),
        "weilai" to setOf("scan","devices","control","orders","wallet","recharge","stats","favorites","messages","account","support"),
        "xiqueer" to setOf("timetable","grades","exams","checkin","messages","calendar","schedule","classrooms","level","training","account","sync"),
        "daomeng" to setOf("events","my","credits","messages","profile","account")
    )
    fun pages(id: String) = modules[id].orEmpty().mapTo(linkedSetOf()) { "$id.$it" }
    fun destination(link: String): String? {
        aliases[link]?.let { return it }
        val target = link.replace('.', '/')
        val plugin = target.substringBefore('/')
        return target.takeIf { it.substringAfter('/', "") in modules[plugin].orEmpty() }
    }
}
