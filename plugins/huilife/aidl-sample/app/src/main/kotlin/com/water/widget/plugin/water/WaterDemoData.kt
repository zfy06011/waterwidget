package com.water.widget.plugin.water

internal object WaterDemoData {
    const val currentDevice = "DEMO-01"
    const val secondDevice = "DEMO-02"
    const val todayVolume = "0.81 L"
    const val walletBalance = "¥12.50"
    const val points = 120

    private val cardsJson = """
        {"cards":[
          {"id":"water.start","title":"立即取水","body":"设备 $currentDevice · 今日 $todayVolume"},
          {"id":"water.devices","title":"我的设备","body":"$currentDevice、$secondDevice"},
          {"id":"water.wallet","title":"钱包","body":"余额 $walletBalance"},
          {"id":"water.tasks","title":"积分任务","body":"$points 积分 · 每日签到 +5 积分"}
        ]}
    """.trimIndent()

    fun fetchCards(): String = cardsJson
}
