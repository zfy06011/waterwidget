package com.water.widget.plugin.weilai.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.ContextWrapper
import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/*
 * StarKit —— 与 WaterWidget 星域版对齐的共享设计层。
 *
 * 取值来源：star_field_motion.dart 的 StarPalette、star_field.dart 的 _curve / 圆角、
 * star_field_dock.dart 的底栏、star_field_trace.dart 的星轨与引脚。
 * 原则：控件用中性色，插件主色只出现在引脚、星轨、小面积状态上。
 * 两个插件各持一份（包名不同），内容由同一模板生成，保证体系一致。
 */

internal fun starAlpha(color: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    return (color and 0x00FFFFFF) or (a shl 24)
}

internal fun starBlend(from: Int, to: Int, t: Float): Int {
    val f = t.coerceIn(0f, 1f)
    fun ch(shift: Int): Int =
        (((from shr shift) and 0xFF) * (1f - f) + ((to shr shift) and 0xFF) * f + 0.5f).toInt()
    return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

internal class StarTheme(
    val dark: Boolean,
    val bg: Int,
    val bgTop: Int,
    val surface: Int,
    val ink: Int,
    val muted: Int,
    val line: Int,
    val neutral: Int,
    val control: Int,
    val onControl: Int,
    val selection: Int,
    val accent: Int,
    val accentInk: Int,
    val success: Int,
    val danger: Int,
    val warn: Int,
) {
    val accentSoft: Int = starAlpha(accent, if (dark) 0.16f else 0.11f)
    val surfaceTop: Int = starBlend(surface, Color.WHITE, if (dark) 0.04f else 0f)

    companion object {
        val DAY = StarTheme(
            dark = false,
            bg = 0xFFF0F5FA.toInt(), bgTop = 0xFFF8FBFF.toInt(), surface = 0xFFFFFFFF.toInt(),
            ink = 0xFF162B44.toInt(), muted = 0xFF53667E.toInt(), line = 0x3068635C,
            neutral = 0xFF737D85.toInt(), control = 0xFF214D79.toInt(), onControl = 0xFFFFFFFF.toInt(),
            selection = 0xFFE1EDFA.toInt(),
            accent = 0xFF7146A4.toInt(), accentInk = 0xFF7146A4.toInt(),
            success = 0xFF4F7A55.toInt(), danger = 0xFFB3564B.toInt(), warn = 0xFFA67C3D.toInt(),
        )
        val NIGHT = StarTheme(
            dark = true,
            bg = 0xFF0D1625.toInt(), bgTop = 0xFF172840.toInt(), surface = 0xFF152337.toInt(),
            ink = 0xFFEEF4FF.toInt(), muted = 0xFFADBED4.toInt(), line = 0x42B2BDCB,
            neutral = 0xFFBCD1DA.toInt(), control = 0xFFADD5FF.toInt(), onControl = 0xFF0D2544.toInt(),
            selection = 0xFF304050.toInt(),
            accent = 0xFFC5ADDD.toInt(), accentInk = 0xFFC5ADDD.toInt(),
            success = 0xFF7FBF92.toInt(), danger = 0xFFE08A7E.toInt(), warn = 0xFFD9B26A.toInt(),
        )

        fun of(dark: Boolean): StarTheme = if (dark) NIGHT else DAY
    }
}

internal object StarKit {
    const val EMPH_NONE = 0
    const val EMPH_PRIMARY = 1
    const val EMPH_OUTLINE = 2

    val SERIF: Typeface = Typeface.create(Typeface.SERIF, 500, false)
    val SERIF_BOLD: Typeface = Typeface.create(Typeface.SERIF, 700, false)
    val MONO: Typeface = Typeface.MONOSPACE

    fun dpf(ctx: Context, v: Float): Float = v * ctx.resources.displayMetrics.density
    fun dp(ctx: Context, v: Float): Int = (dpf(ctx, v) + 0.5f).toInt()
    fun dp(ctx: Context, v: Int): Int = dp(ctx, v.toFloat())

    /** 与 star_field.dart 的 _Surface 对应：17dp 圆角、细描边；主面用选区渐变 + 主色描边。 */
    fun surface(ctx: Context, t: StarTheme, radiusDp: Float = 17f, emphasis: Int = EMPH_NONE): GradientDrawable {
        val radius = dpf(ctx, radiusDp)
        val d = when (emphasis) {
            EMPH_PRIMARY -> GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(starAlpha(t.selection, 0.72f), t.surface),
            ).also { it.setStroke(dp(ctx, 1), starAlpha(t.accent, 0.32f)) }
            EMPH_OUTLINE -> GradientDrawable().also {
                it.setColor(Color.TRANSPARENT)
                it.setStroke(dp(ctx, 1), t.line)
            }
            else -> GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(t.surfaceTop, t.surface),
            ).also { it.setStroke(dp(ctx, 1), t.line) }
        }
        d.cornerRadius = radius
        return d
    }

    fun fill(ctx: Context, color: Int, radiusDp: Float): GradientDrawable =
        GradientDrawable().also {
            it.setColor(color)
            it.cornerRadius = dpf(ctx, radiusDp)
        }

    /** 触摸反馈：不用水波，按下时淡入一层主色高亮（对应宿主 NoSplash + highlightColor）。 */
    fun pressed(ctx: Context, t: StarTheme, radiusDp: Float): Drawable {
        val shape = GradientDrawable().also {
            it.cornerRadius = dpf(ctx, radiusDp)
            it.setColor(starAlpha(t.accent, if (t.dark) 0.14f else 0.08f))
        }
        return StateListDrawable().also {
            it.addState(intArrayOf(android.R.attr.state_pressed), shape)
            it.addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
            val quiet = StarMotion.still(ctx)
            it.setEnterFadeDuration(if (quiet) 0 else 50)
            it.setExitFadeDuration(if (quiet) 0 else 240)
        }
    }

    fun text(ctx: Context, s: CharSequence, color: Int, sizeSp: Float, face: Typeface? = null): TextView =
        TextView(ctx).also {
            it.text = s
            it.setTextColor(color)
            it.textSize = sizeSp
            if (face != null) it.typeface = face
        }

    fun divider(ctx: Context, t: StarTheme): View = View(ctx).also {
        it.setBackgroundColor(t.line)
        it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }
}

internal object StarMotion {
    private const val REDUCED = "com.water.widget.plugin.extra.REDUCED_MOTION"

    fun still(ctx: Context, hostReduced: Boolean = false): Boolean {
        var current: Context? = ctx
        var reduced = hostReduced
        while (current != null) {
            if (current is Activity) {
                reduced = reduced || current.intent.getBooleanExtra(REDUCED, false)
                break
            }
            val next = (current as? ContextWrapper)?.baseContext
            if (next === current) break
            current = next
        }
        if (reduced || !ValueAnimator.areAnimatorsEnabled()) return true
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm?.isPowerSaveMode == true
    }
}

internal object StarGlyphs {
    const val NONE = 0
    const val WASHER = 1
    const val DRYER = 2
    const val HAIR = 3
    const val WATER = 4
    const val DEVICE = 5
    const val STAR = 6
    const val STAR_OUT = 7
    const val CLOCK = 8
    const val RECEIPT = 9
    const val SWAP = 10
    const val PHONE = 11
    const val HELP = 12
    const val CHECK = 13
    const val CROSS = 14
    const val ARROW = 15
    const val DOT = 16
    const val DOT_RING = 17
    const val GRID = 20
    const val DOC = 21
    const val BARS = 22
    const val BELL = 23
    const val CALENDAR = 24
    const val ROOM = 25
    const val CERT = 26
    const val PLAN = 27
    const val SCAN = 30
    const val WALLET = 31
    const val ORBIT = 32
    const val USER = 33

    private val strokes = arrayOfNulls<Path>(40)
    private val fills = arrayOfNulls<Path>(40)

    fun forSymbol(symbol: String): Int = when (symbol.trim()) {
        "◍" -> WASHER
        "◑" -> DRYER
        "≋" -> HAIR
        "◒" -> WATER
        "◇" -> DEVICE
        "★" -> STAR
        "☆" -> STAR_OUT
        "◷" -> CLOCK
        "▤" -> RECEIPT
        "⇄" -> SWAP
        "☎" -> PHONE
        "?" -> HELP
        "▸" -> ARROW
        "✕" -> CROSS
        "●" -> DOT
        "○" -> DOT_RING
        "·" -> DOT_RING
        else -> NONE
    }

    fun draw(canvas: Canvas, kind: Int, stroke: Paint, fill: Paint) {
        if (kind <= 0 || kind >= strokes.size) return
        val s = strokes[kind] ?: build(kind, false).also { strokes[kind] = it }
        canvas.drawPath(s, stroke)
        val f = fills[kind] ?: build(kind, true).also { fills[kind] = it }
        canvas.drawPath(f, fill)
    }

    private fun build(kind: Int, filled: Boolean): Path {
        val p = Path()
        if (filled) {
            when (kind) {
                WASHER -> p.addCircle(7.5f, 6.8f, 0.7f, Path.Direction.CW)
                HELP -> p.addCircle(12f, 17.2f, 0.9f, Path.Direction.CW)
                DOT -> p.addCircle(12f, 12f, 3f, Path.Direction.CW)
                ROOM -> p.addCircle(13.5f, 12.5f, 0.9f, Path.Direction.CW)
                STAR -> star(p)
                WALLET -> p.addCircle(16.8f, 13f, 1f, Path.Direction.CW)
                ORBIT -> p.addCircle(18.4f, 7.2f, 1.4f, Path.Direction.CW)
                USER -> Unit
                else -> Unit
            }
            return p
        }
        when (kind) {
            WASHER, DRYER -> {
                p.addRoundRect(RectF(4.5f, 3.5f, 19.5f, 20.5f), 2.5f, 2.5f, Path.Direction.CW)
                p.addCircle(12f, 13.5f, 4.2f, Path.Direction.CW)
                if (kind == DRYER) p.addCircle(12f, 13.5f, 1.5f, Path.Direction.CW)
            }
            HAIR -> {
                p.moveTo(4f, 8f); p.quadTo(8f, 5f, 12f, 8f); p.quadTo(16f, 11f, 20f, 8f)
                p.moveTo(4f, 13f); p.quadTo(8f, 10f, 12f, 13f); p.quadTo(16f, 16f, 20f, 13f)
                p.moveTo(4f, 18f); p.quadTo(8f, 15f, 12f, 18f)
            }
            WATER -> {
                p.moveTo(12f, 3.5f)
                p.cubicTo(15.5f, 8f, 18f, 11f, 18f, 14.5f)
                p.cubicTo(18f, 18f, 15.3f, 20.5f, 12f, 20.5f)
                p.cubicTo(8.7f, 20.5f, 6f, 18f, 6f, 14.5f)
                p.cubicTo(6f, 11f, 8.5f, 8f, 12f, 3.5f)
                p.close()
            }
            DEVICE -> {
                p.moveTo(12f, 4f); p.lineTo(20f, 12f); p.lineTo(12f, 20f); p.lineTo(4f, 12f); p.close()
            }
            STAR_OUT -> star(p)
            CLOCK -> {
                p.addCircle(12f, 12f, 8.5f, Path.Direction.CW)
                p.moveTo(12f, 7f); p.lineTo(12f, 12f); p.lineTo(15.5f, 14f)
            }
            RECEIPT -> {
                p.moveTo(6f, 3.5f); p.lineTo(18f, 3.5f); p.lineTo(18f, 20.5f); p.lineTo(15f, 18.5f)
                p.lineTo(12f, 20.5f); p.lineTo(9f, 18.5f); p.lineTo(6f, 20.5f); p.close()
                p.moveTo(9f, 8.5f); p.lineTo(15f, 8.5f); p.moveTo(9f, 12f); p.lineTo(15f, 12f)
            }
            SWAP -> {
                p.moveTo(6f, 8f); p.lineTo(19f, 8f); p.moveTo(15.5f, 4.5f); p.lineTo(19f, 8f); p.lineTo(15.5f, 11.5f)
                p.moveTo(18f, 16f); p.lineTo(5f, 16f); p.moveTo(8.5f, 12.5f); p.lineTo(5f, 16f); p.lineTo(8.5f, 19.5f)
            }
            PHONE -> {
                p.addRoundRect(RectF(7f, 3.5f, 17f, 20.5f), 2.5f, 2.5f, Path.Direction.CW)
                p.moveTo(11f, 17.5f); p.lineTo(13f, 17.5f)
            }
            HELP -> {
                p.addCircle(12f, 12f, 9f, Path.Direction.CW)
                p.moveTo(9.7f, 9.6f); p.cubicTo(9.7f, 6.6f, 14.3f, 6.6f, 14.3f, 9.6f)
                p.cubicTo(14.3f, 11.6f, 12f, 11.6f, 12f, 14f)
            }
            CHECK -> { p.moveTo(5f, 12.5f); p.lineTo(10f, 17.5f); p.lineTo(19f, 7f) }
            CROSS -> { p.moveTo(6f, 6f); p.lineTo(18f, 18f); p.moveTo(18f, 6f); p.lineTo(6f, 18f) }
            ARROW -> { p.moveTo(5f, 12f); p.lineTo(19f, 12f); p.moveTo(13f, 6f); p.lineTo(19f, 12f); p.lineTo(13f, 18f) }
            DOT_RING -> p.addCircle(12f, 12f, 3.2f, Path.Direction.CW)
            GRID -> {
                p.addRoundRect(RectF(4f, 5f, 20f, 20f), 2.2f, 2.2f, Path.Direction.CW)
                p.moveTo(4f, 10f); p.lineTo(20f, 10f); p.moveTo(9.3f, 10f); p.lineTo(9.3f, 20f)
                p.moveTo(14.7f, 10f); p.lineTo(14.7f, 20f)
            }
            DOC -> {
                p.moveTo(7f, 3.5f); p.lineTo(14.5f, 3.5f); p.lineTo(18f, 7f); p.lineTo(18f, 20.5f); p.lineTo(7f, 20.5f); p.close()
                p.moveTo(10f, 12f); p.lineTo(15f, 12f); p.moveTo(10f, 15.5f); p.lineTo(15f, 15.5f)
            }
            BARS -> {
                p.moveTo(7f, 19f); p.lineTo(7f, 12f); p.moveTo(12f, 19f); p.lineTo(12f, 6f); p.moveTo(17f, 19f); p.lineTo(17f, 10f)
            }
            BELL -> {
                p.moveTo(6f, 17f); p.lineTo(18f, 17f); p.lineTo(16.5f, 15.5f); p.lineTo(16.5f, 11f)
                p.cubicTo(16.5f, 7.5f, 13.5f, 5.5f, 12f, 5.5f); p.cubicTo(10.5f, 5.5f, 7.5f, 7.5f, 7.5f, 11f)
                p.lineTo(7.5f, 15.5f); p.close()
                p.moveTo(10.5f, 19.5f); p.quadTo(12f, 21f, 13.5f, 19.5f)
            }
            CALENDAR -> {
                p.addRoundRect(RectF(4f, 5.5f, 20f, 20f), 2.2f, 2.2f, Path.Direction.CW)
                p.moveTo(4f, 10f); p.lineTo(20f, 10f)
                p.moveTo(8.5f, 3.5f); p.lineTo(8.5f, 7.5f); p.moveTo(15.5f, 3.5f); p.lineTo(15.5f, 7.5f)
            }
            ROOM -> p.addRoundRect(RectF(6f, 3.5f, 16f, 20.5f), 1.5f, 1.5f, Path.Direction.CW)
            CERT -> {
                p.addCircle(12f, 10f, 5f, Path.Direction.CW)
                p.moveTo(9f, 14.5f); p.lineTo(8f, 20.5f); p.lineTo(12f, 18.5f); p.lineTo(16f, 20.5f); p.lineTo(15f, 14.5f)
            }
            PLAN -> {
                p.moveTo(4.5f, 5.5f); p.lineTo(11.5f, 7f); p.lineTo(11.5f, 19.5f); p.lineTo(4.5f, 18f); p.close()
                p.moveTo(19.5f, 5.5f); p.lineTo(12.5f, 7f); p.lineTo(12.5f, 19.5f); p.lineTo(19.5f, 18f); p.close()
            }
            SCAN -> {
                p.moveTo(4f, 9f); p.lineTo(4f, 5f); p.lineTo(8f, 5f)
                p.moveTo(16f, 5f); p.lineTo(20f, 5f); p.lineTo(20f, 9f)
                p.moveTo(20f, 15f); p.lineTo(20f, 19f); p.lineTo(16f, 19f)
                p.moveTo(8f, 19f); p.lineTo(4f, 19f); p.lineTo(4f, 15f)
                p.moveTo(7.5f, 12f); p.lineTo(16.5f, 12f)
            }
            WALLET -> {
                p.addRoundRect(RectF(3.5f, 6.5f, 20.5f, 19.5f), 2.5f, 2.5f, Path.Direction.CW)
                p.moveTo(3.5f, 10.5f); p.lineTo(20.5f, 10.5f)
            }
            ORBIT -> {
                p.addCircle(12f, 12f, 4.5f, Path.Direction.CW)
                p.addOval(RectF(3f, 8f, 21f, 16f), Path.Direction.CW)
            }
            USER -> {
                p.addCircle(12f, 8f, 3.4f, Path.Direction.CW)
                p.moveTo(5.5f, 20f); p.lineTo(5.5f, 18f); p.quadTo(5.5f, 13.5f, 12f, 13.5f)
                p.quadTo(18.5f, 13.5f, 18.5f, 18f); p.lineTo(18.5f, 20f)
            }
            else -> Unit
        }
        return p
    }

    private fun star(p: Path) {
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) 8.6f else 3.7f
            val a = (-Math.PI / 2 + i * Math.PI / 5).toFloat()
            val x = 12f + r * cos(a)
            val y = 12.6f + r * sin(a)
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }
}

/** 单个图标视图。 */
internal class StarIcon(
    context: Context,
    var kind: Int,
    var tint: Int,
    private val sizeDp: Float = 20f,
) : View(context) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).also {
        it.style = Paint.Style.STROKE
        it.strokeCap = Paint.Cap.ROUND
        it.strokeJoin = Paint.Join.ROUND
        it.strokeWidth = 1.6f
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = context.resources.displayMetrics.density

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = (sizeDp * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onDraw(canvas: Canvas) {
        stroke.color = tint
        fill.color = tint
        val scale = min(width, height) / 24f
        canvas.save()
        canvas.translate((width - 24f * scale) / 2f, (height - 24f * scale) / 2f)
        canvas.scale(scale, scale)
        StarGlyphs.draw(canvas, kind, stroke, fill)
        canvas.restore()
    }
}

// ───────────────────────── 底栏 ─────────────────────────
