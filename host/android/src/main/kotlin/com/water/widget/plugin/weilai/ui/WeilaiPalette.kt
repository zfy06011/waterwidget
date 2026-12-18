package com.water.widget.plugin.weilai.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View

/**
 * 蔚来校园调色板。数值取自星域版 StarPalette（见 StarKit.kt），不再沿用旧档案版的青绿 + 蓝黑。
 *
 * - 底色、墨色、描边与宿主一致，控件（主按钮、选中态）用中性色。
 * - 主色改为星域为蔚来校园指定的淡紫（日 #826A9A / 夜 #C5ADDD），只用于引脚、星轨与小面积状态。
 * - 字体沿用系统衬线 / 无衬线 / 等宽，零体积成本；标题使用 500 字重的衬线。
 *
 * 公开成员与旧版保持一致，调用方无需改动。
 */
class WeilaiPalette(private val context: Context) {

    val dark: Boolean = context.weilaiUsesDarkTheme()

    internal val theme: StarTheme = StarTheme.of(dark)

    val accent: Int = theme.accent
    val actionFill: Int = theme.control
    val onAction: Int = theme.onControl
    val softAccent: Int = theme.accentSoft

    val bg: Int = theme.bg
    val bgTop: Int = theme.bgTop
    val surface: Int = theme.surface
    val alternate: Int = theme.selection
    val ink: Int = theme.ink
    val muted: Int = theme.muted
    val hairline: Int = theme.line

    val success: Int = theme.success
    val danger: Int = theme.danger

    val serif: Typeface = StarKit.SERIF
    val sans: Typeface = Typeface.DEFAULT
    val mono: Typeface = StarKit.MONO

    fun dp(value: Number): Int {
        val density = context.resources.displayMetrics.density
        return (value.toFloat() * density + 0.5f).toInt()
    }

    fun sp(value: Number): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        value.toFloat(),
        context.resources.displayMetrics,
    )

    fun panelBackground(highlighted: Boolean = false, radiusDp: Number = 17): GradientDrawable =
        StarKit.surface(
            context, theme, radiusDp.toFloat(),
            if (highlighted) StarKit.EMPH_PRIMARY else StarKit.EMPH_NONE,
        )

    fun pageBackground(): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(bgTop, bg),
    )

    fun roundedFill(color: Int, radiusDp: Number): GradientDrawable =
        StarKit.fill(context, color, radiusDp.toFloat())

    /** 胶囊：选中为选区底色 + 加深描边，未选中为透明底 + 细描边。 */
    fun pillBackground(active: Boolean, radiusDp: Number = 12): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(if (active) alternate else 0x00000000)
            setStroke(dp(1), if (active) withAlpha(ink, 0.30f) else hairline)
        }

    fun withAlpha(color: Int, alpha: Float): Int = starAlpha(color, alpha)

    fun blend(from: Int, to: Int, ratio: Float): Int = starBlend(from, to, ratio)

    fun paintAsPanel(view: View, highlighted: Boolean = false) {
        view.background = panelBackground(highlighted)
    }
}
