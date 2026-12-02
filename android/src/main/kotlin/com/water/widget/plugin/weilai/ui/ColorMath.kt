package com.water.widget.plugin.weilai.ui

/**
 * 颜色计算。
 *
 * ## 为什么和 [WeilaiPalette] 分开
 *
 * [WeilaiPalette] 要读 `Context` 才知道当前是不是深色模式，进不了纯 JVM
 * 单测。但**真正容易算错的是这里的位运算**（透明度改错位、混合越界），
 * 那部分完全不依赖 Android。拆出来后这些问题能被单测钉住，
 * 不用为了一处颜色引入 Robolectric 那一整套框架。
 */
object ColorMath {

    /**
     * 改变不透明度，保留 RGB。
     *
     * @param color 原始颜色（含 alpha 位）。
     * @param alpha 目标不透明度 0..1，越界会被夹住。
     */
    fun withAlpha(color: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        return (a shl 24) or (color and 0x00FFFFFF)
    }

    /**
     * 两色线性混合。
     *
     * @param from 起色。
     * @param to 止色。
     * @param ratio 0 全是 from，1 全是 to，越界会被夹住。
     */
    fun blend(from: Int, to: Int, ratio: Float): Int {
        val r = ratio.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            return (a + (b - a) * r).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}

/**
 * 与 `android/flutter_ui/lib/weilai_ui.dart` 的 `_Colors` 逐字对齐的色值表。
 *
 * 单独列成常量是为了**能被单测比对**：UI 里改错一个色号、或者两边
 * 不同步，测试会直接失败，而不是等到肉眼发现「颜色有点不对」。
 */
object PaletteSpec {
    const val accent = 0xFF428389.toInt()

    const val lightBg = 0xFFF3F4EF.toInt()
    const val lightBgTop = 0xFFE8EFEB.toInt()
    const val lightSurface = 0xFFFBFCF7.toInt()
    const val lightInk = 0xFF233B3E.toInt()
    const val lightMuted = 0xFF526B70.toInt()
    const val lightHairline = 0xFFD8E1DC.toInt()
    const val lightAlternate = 0xFFF7F9F4.toInt()

    const val darkBg = 0xFF0A1015.toInt()
    const val darkBgTop = 0xFF142129.toInt()
    const val darkSurface = 0xFF111C23.toInt()
    const val darkInk = 0xFFEDF1ED.toInt()
    const val darkMuted = 0xFF9BAEB5.toInt()
    const val darkHairline = 0xFF34444E.toInt()
    const val darkAlternate = 0xFF19262E.toInt()
}
