package com.water.widget.plugin.weilai.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View

/**
 * 与 [android/flutter_ui/lib/weilai_ui.dart] 对齐的调色板。
 *
 * ## 为什么单独抽一个类
 *
 * 界面里有几十处颜色与圆角。散落在各个 Activity 里会有两个后果：
 * 一是换主题要改几十处；二是浅色/深色各写一遍，必然有一处漏掉。
 * 全部收在这里，换主题只改这个文件。
 *
 * ## 取值来源
 *
 * 直接照抄 Flutter 预览里的 `_Colors`，一个色号都没改：
 *
 * | 语义 | 浅色 | 深色 |
 * |---|---|---|
 * | accent（青绿） | `#428389` | 同 |
 * | bg | `#F3F4EF` | `#0A1015` |
 * | bgTop（渐变起点） | `#E8EFEB` | `#142129` |
 * | surface（卡片底） | `#FBFCF7` | `#111C23` |
 * | ink（主文字） | `#233B3E` | `#EDF1ED` |
 * | muted（次要文字） | `#526B70` | `#9BAEB5` |
 * | hairline（描边） | `#D8E1DC` | `#34444E` |
 *
 * 语义色（成功/危险）预览里没有，按其青绿色调补两个协调值。
 *
 * ## 字体
 *
 * 预览用 `Source Han Serif`（思源宋体）。那个 OTF 一个 11 MB，
 * 两个字重 22 MB，塞进 1.4 MB 的插件包不现实。这里退到系统
 * `Typeface.SERIF` —— 中文设备上通常映射到思源宋体或宋体，
 * 视觉方向一致，包体积零成本。
 */
class WeilaiPalette(private val context: Context) {

    /** 是否深色模式。 */
    val dark: Boolean = context.weilaiUsesDarkTheme()

    // ---- 主色 ----

    /** 强调色：青绿。整页唯一的高饱和色，只用于强调，不做大面积背景。 */
    val accent: Int = PaletteSpec.accent
    val actionFill: Int = if (dark) 0xFF81C7CA.toInt() else 0xFF34666C.toInt()
    val onAction: Int = if (dark) 0xFF0A1015.toInt() else 0xFFFFFFFF.toInt()

    /** 强调色的柔和版，用于图标底、选中态。 */
    val softAccent: Int = ColorMath.withAlpha(accent, if (dark) 0.15f else 0.105f)

    // ---- 底色与文字 ----

    val bg: Int = if (dark) PaletteSpec.darkBg else PaletteSpec.lightBg

    /** 渐变起点，比 [bg] 略亮/略深，制造一点纵深。 */
    val bgTop: Int = if (dark) PaletteSpec.darkBgTop else PaletteSpec.lightBgTop

    val surface: Int = if (dark) PaletteSpec.darkSurface else PaletteSpec.lightSurface

    /** 次级区块底色，比 surface 再偏一档。 */
    val alternate: Int = if (dark) PaletteSpec.darkAlternate else PaletteSpec.lightAlternate

    val ink: Int = if (dark) PaletteSpec.darkInk else PaletteSpec.lightInk

    val muted: Int = if (dark) PaletteSpec.darkMuted else PaletteSpec.lightMuted

    val hairline: Int = if (dark) PaletteSpec.darkHairline else PaletteSpec.lightHairline

    // ---- 语义色 ----

    /** 可用 / 成功。比强调色更绿一档，与青绿主色能区分开。 */
    val success: Int = if (dark) 0xFF5FBF8A.toInt() else 0xFF1F7A46.toInt()

    /** 故障 / 警告。 */
    val danger: Int = if (dark) 0xFFE4796E.toInt() else 0xFFB3261E.toInt()

    // ---- 字体 ----

    /** 标题用衬线，和预览的 `Source Han Serif` 对应。 */
    val serif: Typeface = Typeface.SERIF

    /** 正文用无衬线。 */
    val sans: Typeface = Typeface.DEFAULT

    /**
     * 预览里的 `Archive Mono`，用于小号大写 kicker。
     * 系统等宽字体，同样零体积成本。
     */
    val mono: Typeface = Typeface.MONOSPACE

    // ---- 尺寸 ----

    /** dp 转 px。 */
    fun dp(value: Number): Int {
        val density = context.resources.displayMetrics.density
        return (value.toFloat() * density).toInt()
    }

    /** sp 转 px，跟随系统字号。 */
    fun sp(value: Number): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        value.toFloat(),
        context.resources.displayMetrics,
    )

    // ---- 绘制 ----

    /**
     * 卡片背景：圆角 + 描边，可选强调描边与微阴影。
     *
     * @param highlighted 是否高亮（强调色描边 + 掺一点主色）。
     * @param radiusDp 圆角，默认 20 与预览一致。
     */
    fun panelBackground(highlighted: Boolean = false, radiusDp: Number = 20): GradientDrawable {
        val fill = if (highlighted) blend(surface, accent, if (dark) 0.065f else 0.045f) else surface
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            setStroke(
                dp(1),
                if (highlighted) withAlpha(accent, 0.42f) else withAlpha(hairline, 0.85f),
            )
        }
    }

    /** 整页背景渐变，对应预览的 `_StarsPainter` 底色。 */
    fun pageBackground(): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(bgTop, bg),
    )

    /** 圆角纯色块，用于图标底座、选中态。 */
    fun roundedFill(color: Int, radiusDp: Number): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
        }

    /**
     * 胶囊描边，对应预览的 `_Tag`。
     *
     * @param active 选中态：主色底 + 主色描边 + 主色字。
     * @param radiusDp 圆角，胶囊一般给高度一半。
     */
    fun pillBackground(active: Boolean, radiusDp: Number = 20): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(if (active) withAlpha(accent, if (dark) 0.24f else 0.12f) else surface)
            setStroke(
                dp(1),
                if (active) withAlpha(accent, 0.65f) else hairline,
            )
        }

    /**
     * 改变不透明度。
     * @param color 原始颜色（含 alpha 位）。
     * @param alpha 目标不透明度 0..1。
     */
    fun withAlpha(color: Int, alpha: Float): Int = ColorMath.withAlpha(color, alpha)

    /**
     * 两色线性混合。
     * @param from 起色。
     * @param to 止色。
     * @param ratio 0 全是 from，1 全是 to。
     */
    fun blend(from: Int, to: Int, ratio: Float): Int = ColorMath.blend(from, to, ratio)

    /** 给任意 View 套上卡片底。 */
    fun paintAsPanel(view: View, highlighted: Boolean = false) {
        view.background = panelBackground(highlighted)
    }
}
