package com.water.widget.plugin.weilai.ui

import android.os.SystemClock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * 页面背景：底色渐变 + 星点。
 *
 * 对应 Flutter 预览里的 `_StarsPainter`：
 * 一层 `TL_BR` 渐变打底，再撒 145 颗确定性分布的小点，
 * 最后在右上角叠一个很大的淡色圆做光晕。
 *
 * ## 为什么自己画而不是用 drawable
 *
 * 星点位置和数量随尺寸变化，多层叠加也就几十次 drawCircle，
 * 比准备一张几 MB 的背景图更省。且深浅色只需换调色板，不用换图。
 *
 * ## 确定性
 *
 * 位置由 `(i * 131 + 13) % 997` 这类整数递推算出，**不用 Random**。
 * 好处是旋转屏幕、重绘时星点不会乱跳 —— 预览里也是这么写的。
 */
class StarfieldView(context: Context) : View(context) {

    /** 调色板；由宿主 Activity 注入，缺省用浅色。 */
    var palette: WeilaiPalette = WeilaiPalette(context)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // ① 底色渐变。
        fill.shader = android.graphics.LinearGradient(
            0f, 0f, w, h,
            intArrayOf(palette.bgTop, palette.bg),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null

        // ② 星点：稀疏、低对比，不能抢内容。
        val density = resources.displayMetrics.density
        for (i in 0 until STARS) {
            val x = ((i * 131 + 13) % 997) / 997f * w
            val y = ((i * 263 + 101) % 991) / 991f * h
            val radius = (if (i % 13 == 0) 1.0f else 0.42f) * density
            val alpha = if (palette.dark) {
                if (i % 4 == 0) 0.27f else 0.10f
            } else {
                if (i % 4 == 0) 0.16f else 0.055f
            }
            dot.color = palette.withAlpha(palette.accent, alpha)
            canvas.drawCircle(x, y, radius, dot)
        }

        // ③ 右上角大光晕。
        val haloCenter = Pair(w * 0.83f, h * 0.14f)
        val haloRadius = w * 0.27f
        if (haloRadius > 0f) {
            dot.shader = RadialGradient(
                haloCenter.first, haloCenter.second, haloRadius,
                intArrayOf(
                    palette.withAlpha(palette.accent, if (palette.dark) 0.095f else 0.05f),
                    palette.withAlpha(palette.accent, 0f),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(haloCenter.first, haloCenter.second, haloRadius, dot)
            dot.shader = null
        }
    }

    /** 调色板变了（比如切深浅色）要重绘。 */
    fun applyPalette(next: WeilaiPalette) {
        palette = next
        invalidate()
    }

    private companion object {
        /** 星点数量，与预览一致。 */
        const val STARS = 145
    }
}

/**
 * 星环。
 *
 * 对应预览里的 `_OrbitCore` / `_OrbitPainter`：三层椭圆轨道 + 核心圆 +
 * 一圈散点 + 一颗卫星。
 *
 * 与预览使用相同的 24 秒周期，只在总览前台运行。
 */
class OrbitView(context: Context) : View(context) {

    var palette: WeilaiPalette = WeilaiPalette(context)

    /** 轨道整体旋转相位，0..1。 */
    private var phase: Float = 0f

    /** 是否在跑动画。默认 false：不白耗电。 */
    private var animating = false
    private var lastFrame = 0L

    /** 图标：用一个字母/符号居中替代预览里的 IconData。 */
    var glyph: String = "◎"

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val r = size * 0.30f
        val dark = palette.dark
        val accent = palette.accent

        // ① 光晕。
        solid.shader = RadialGradient(
            cx, cy, (r * 1.78f).coerceAtLeast(1f),
            intArrayOf(
                palette.withAlpha(accent, if (dark) 0.23f else 0.15f),
                palette.withAlpha(accent, 0.02f),
                0x00000000,
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, r * 1.78f, solid)
        solid.shader = null

        // ② 三层椭圆轨道，互不同心角度。
        for (i in 0 until 3) {
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(((i - 1) * 0.53f + phase * (if (i % 2 == 0) 0.09f else -0.11f)) * 57.2958f)
            val ovalW = r * (2.1f + i * 0.28f)
            val ovalH = r * (0.85f + i * 0.17f)
            stroke.color = palette.withAlpha(accent, if (i == 1) 0.68f else 0.30f)
            stroke.strokeWidth = (if (i == 1) 1.15f else 0.7f) * resources.displayMetrics.density
            canvas.drawOval(-ovalW / 2f, -ovalH / 2f, ovalW / 2f, ovalH / 2f, stroke)
            canvas.restore()
        }

        // ③ 核心圆。
        solid.color = palette.withAlpha(accent, 0.08f)
        canvas.drawCircle(cx, cy, r * 0.46f, solid)
        stroke.color = palette.withAlpha(accent, 0.6f)
        stroke.strokeWidth = 0.9f * resources.displayMetrics.density
        canvas.drawCircle(cx, cy, r * 0.46f, stroke)

        // ④ 散点，黄金角分布。
        val density = resources.displayMetrics.density
        for (i in 0 until DOTS) {
            val p = i * 2.3999f + phase * 0.28f
            val dist = r * (0.45f + ((i * 17) % 37) / 37f * 0.92f)
            val x = cx + cos(p) * dist
            val y = cy + sin(p) * dist * 0.68f
            solid.color = palette.withAlpha(accent, if (i % 3 == 0) 0.6f else 0.28f)
            canvas.drawCircle(x, y, (if (i % 7 == 0) 1.1f else 0.57f) * density, solid)
        }

        // ⑤ 卫星。
        val satX = cx + cos(phase + 0.7f) * r * 1.28f
        val satY = cy + sin(phase + 0.7f) * r * 0.47f
        solid.color = accent
        canvas.drawCircle(satX, satY, 2.6f * density, solid)
        solid.color = palette.withAlpha(accent, 0.13f)
        canvas.drawCircle(satX, satY, 6.5f * density, solid)

        // ⑥ 中心符号。
        if (glyph.isNotBlank()) {
            glyphPaint.color = accent
            glyphPaint.textSize = size * 0.20f
            glyphPaint.typeface = palette.sans
            val metrics = glyphPaint.fontMetrics
            val baseline = cy - metrics.ascent / 2f - metrics.descent / 2f
            canvas.drawText(glyph, cx, baseline, glyphPaint)
        }
    }

    /**
     * 开关动画。
     *
     * @param enable true 开始慢速旋转；false 停在当前相位。
     */
    fun setAnimating(enable: Boolean) {
        if (animating == enable) return
        animating = enable
        if (enable && isAttachedToWindow) scheduleAnimation()
        if (!enable) removeCallbacks(step)
    }

    private fun scheduleAnimation() {
        lastFrame = SystemClock.uptimeMillis()
        postOnAnimation(step)
    }

    private val step = object : Runnable {
        override fun run() {
            if (!animating || !isAttachedToWindow) return
            val now = SystemClock.uptimeMillis()
            phase = (phase + (now - lastFrame) / 24_000f) % 1f
            lastFrame = now
            invalidate()
            postOnAnimation(this)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animating) scheduleAnimation()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(step)
        super.onDetachedFromWindow()
    }

    fun applyPalette(next: WeilaiPalette) {
        palette = next
        invalidate()
    }

    private companion object {
        /** 散点数量，与预览一致。 */
        const val DOTS = 64
    }
}
