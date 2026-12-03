package com.water.widget.plugin.water

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private var dispensing = false
    private var taskDone = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dispensing = savedInstanceState?.getBoolean("dispensing") ?: false
        taskDone = savedInstanceState?.getBoolean("taskDone") ?: false

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(28))
            addText(getString(R.string.app_name), size = 32f, bold = true)
            addText("饮水服务演示", size = 15f)
        }
        content.addSection("饮水启停") {
            addText("设备 ${WaterDemoData.currentDevice} · 今日 ${WaterDemoData.todayVolume}")
            val status = addText("", bold = true)
            val toggle = addButton()
            fun render() {
                status.text = if (dispensing) "运行中" else "已停止"
                toggle.text = if (dispensing) "停止取水" else "开始取水"
            }
            toggle.setOnClickListener {
                dispensing = !dispensing
                render()
            }
            render()
        }
        content.addSection("我的设备") {
            addText("${WaterDemoData.currentDevice} · 演示饮水机 A")
            addText("${WaterDemoData.secondDevice} · 演示饮水机 B")
        }
        content.addSection("钱包余额") {
            addText(WaterDemoData.walletBalance, size = 24f, bold = true)
        }
        content.addSection("积分与任务") {
            val points = addText("", size = 24f, bold = true)
            addText("每日签到 · +5 积分")
            val checkIn = addButton()
            fun render() {
                val balance = WaterDemoData.points + if (taskDone) 5 else 0
                points.text = "$balance 积分"
                checkIn.text = if (taskDone) "已签到" else "签到"
                checkIn.isEnabled = !taskDone
            }
            checkIn.setOnClickListener {
                taskDone = true
                render()
            }
            render()
        }

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.rgb(235, 245, 243))
            addView(content, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("dispensing", dispensing)
        outState.putBoolean("taskDone", taskDone)
    }

    private fun LinearLayout.addSection(title: String, populate: LinearLayout.() -> Unit) {
        val section = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(18).toFloat()
            }
            addText(title, size = 19f, bold = true)
            populate()
        }
        addView(section, rowParams(topMargin = 14))
    }

    private fun LinearLayout.addText(value: String, size: Float = 16f, bold: Boolean = false): TextView {
        val label = TextView(this@MainActivity).apply {
            text = value
            textSize = size
            setTextColor(Color.rgb(19, 55, 51))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
        addView(label, rowParams(topMargin = 4))
        return label
    }

    private fun LinearLayout.addButton(): Button {
        val button = Button(this@MainActivity)
        addView(button, rowParams(topMargin = 8))
        return button
    }

    private fun rowParams(topMargin: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { this.topMargin = dp(topMargin) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
