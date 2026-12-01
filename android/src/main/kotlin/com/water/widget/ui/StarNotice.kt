package com.water.widget.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.water.widget.ThemeSettings
import kotlin.math.roundToInt

private const val NOTICE_TAG = "waterwidget.star.notice"

/** In-app feedback stays in the activity window and leaves the bottom action bar free. */
internal fun showStarNotice(context: Context, message: String, long: Boolean = false) {
    val activity = generateSequence(context) {
        (it as? ContextWrapper)?.baseContext?.takeUnless { base -> base === it }
    }.filterIsInstance<Activity>().firstOrNull() ?: return
    val root = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
    root.post {
        if (!root.isAttachedToWindow || activity.isFinishing || activity.isDestroyed) return@post
        val density = root.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        val palette = starColors(ThemeSettings.isDark(activity))
        val origin = IntArray(2)
        root.getLocationInWindow(origin)
        val inset = root.rootWindowInsets
            ?.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())?.top ?: 0
        root.findViewWithTag<View>(NOTICE_TAG)?.let(root::removeView)
        val notice = TextView(activity).apply {
            tag = NOTICE_TAG
            text = message
            textSize = 14f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor(palette.onSurface.toArgb())
            maxWidth = (root.width - dp(36)).coerceIn(dp(72), dp(440))
            setPadding(dp(16), dp(10), dp(16), dp(10))
            elevation = dp(4).toFloat()
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(palette.surface.toArgb())
                setStroke(dp(1), palette.outlineVariant.toArgb())
            }
        }
        root.addView(notice, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = (inset - origin[1]).coerceAtLeast(0) + dp(10)
        })
        root.postDelayed({ root.removeView(notice) }, if (long) 4200L else 3000L)
    }
}
