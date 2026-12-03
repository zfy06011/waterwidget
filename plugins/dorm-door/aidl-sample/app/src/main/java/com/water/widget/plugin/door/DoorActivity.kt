package com.water.widget.plugin.door

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class DoorActivity : Activity() {
    private lateinit var openButton: Button
    private var confirmed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        confirmed = savedInstanceState?.getBoolean(STATE_CONFIRMED) ?: false

        val lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(lightBars, lightBars)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(20))
            addView(label("宿舍门禁", 30, inkColor, bold = true).apply {
                isAccessibilityHeading = true
            })
            addView(label("演示数据", 14, detailColor), spacedRow(4))
            addView(section("登录状态", DoorPreview.account), spacedRow(20))
            addView(section("授权绑定", DoorPreview.binding), spacedRow(12))
            addView(section("开门", "宿舍门 · 本地确认").apply {
                openButton = Button(this@DoorActivity).apply {
                    isAllCaps = false
                    textSize = 16f
                    setTextColor(0xFFFFFFFF.toInt())
                    background = RippleDrawable(
                        ColorStateList.valueOf(0x33FFFFFF),
                        panel(0xFF245F4E.toInt(), 12),
                        null,
                    )
                    setOnClickListener { confirmOpen() }
                }
                updateOpenButton()
                addView(openButton, spacedRow(14))
            }, spacedRow(12))
            addView(section("电量与开门记录", "宿舍门 · ${DoorPreview.battery}").apply {
                addView(label(DoorPreview.recentEntry, 14, detailColor), spacedRow(8))
            }, spacedRow(12))
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(0xFFF0F5F1.toInt())
            clipToPadding = false
            isFillViewport = true
            addView(content)
            setOnApplyWindowInsetsListener { view, insets ->
                val safeArea = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                )
                view.setPadding(safeArea.left, safeArea.top, safeArea.right, safeArea.bottom)
                insets
            }
        }
        setContentView(scroll)
        scroll.requestApplyInsets()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_CONFIRMED, confirmed)
    }

    private fun confirmOpen() {
        confirmed = true
        updateOpenButton()
    }

    private fun updateOpenButton() {
        openButton.text = if (confirmed) "已确认" else "开门"
    }

    private fun section(title: String, detail: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = panel(0xFFFFFFFF.toInt(), 16)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        addView(label(title, 18, inkColor, bold = true).apply {
            isAccessibilityHeading = true
        })
        addView(label(detail, 15, detailColor), spacedRow(6))
    }

    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun panel(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun spacedRow(top: Int) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = dp(top) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        const val STATE_CONFIRMED = "confirmed"
        val inkColor = 0xFF142920.toInt()
        val detailColor = 0xFF465E54.toInt()
    }
}
