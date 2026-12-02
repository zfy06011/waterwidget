package com.water.widget.plugin.weilai

internal enum class WeilaiTab(val label: String) {
    OVERVIEW("总览"), DEVICES("设备"), ORDERS("订单"), MINE("我的");

    companion object {
        fun forCard(id: String?): WeilaiTab = when (id) {
            "weilai.scan", "weilai.devices" -> DEVICES
            "weilai.orders" -> ORDERS
            "weilai.login", "weilai.recharge", "weilai.wallet" -> MINE
            else -> OVERVIEW
        }
    }
}
