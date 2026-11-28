package com.water.widget.plugin.door

internal object DoorPreview {
    const val account = "演示用户 · 已登录"
    const val binding = "已授权 · 已绑定 2 把锁"
    const val battery = "电量 100%"
    const val recentEntry = "今天 08:20 · 宿舍门 · 开门成功"

    fun fetchCards(): String = """
        {"cards":[
          {"id":"door.open","title":"宿舍开门","body":"已绑定 2 把锁 · $battery"},
          {"id":"door.battery","title":"电量","body":"宿舍门 · $battery"},
          {"id":"door.history","title":"今日记录","body":"$recentEntry"},
          {"id":"door.binding","title":"绑定状态","body":"$binding"}
        ]}
    """.trimIndent()
}
