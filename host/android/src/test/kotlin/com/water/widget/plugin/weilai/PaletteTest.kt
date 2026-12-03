package com.water.widget.plugin.weilai

import com.water.widget.plugin.weilai.ui.ColorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 颜色计算测试。
 *
 * 颜色算错的表现是「看着有点怪」而不是崩溃，最难被发现，
 * 所以位运算这部分必须钉死。
 */
class PaletteTest {

    private val accent = 0xFF428389.toInt()

    @Test
    fun `withAlpha 只改透明度不动 RGB`() {
        val half = ColorMath.withAlpha(accent, 0.5f)
        assertEquals(accent and 0x00FFFFFF, half and 0x00FFFFFF)
        assertEquals(127, (half ushr 24) and 0xFF)
    }

    @Test
    fun `withAlpha 边界收敛`() {
        assertEquals(0, (ColorMath.withAlpha(accent, -5f) ushr 24) and 0xFF)
        assertEquals(255, (ColorMath.withAlpha(accent, 5f) ushr 24) and 0xFF)
        assertEquals(accent, ColorMath.withAlpha(accent, 1f))
    }

    @Test
    fun `blend 在端点原样返回`() {
        val a = 0xFF112233.toInt()
        val b = 0xFF445566.toInt()
        assertEquals(a, ColorMath.blend(a, b, 0f))
        assertEquals(b, ColorMath.blend(a, b, 1f))
    }

    @Test
    fun `blend 中间值不越界且接近中点`() {
        val mixed = ColorMath.blend(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f)
        val r = (mixed shr 16) and 0xFF
        assertTrue("应落在 0..255，实际 $r", r in 0..255)
        assertTrue("0 与 255 的中点应接近 127，实际 $r", r in 126..128)
    }

    @Test
    fun `blend 结果恒为不透明`() {
        val mixed = ColorMath.blend(0x00112233, 0x00445566, 0.5f)
        assertEquals(255, (mixed ushr 24) and 0xFF)
    }

    @Test
    fun `调色板常量与 Flutter 预览一致`() {
        // 直接比对 weilai_ui.dart 里 _Colors 的字面值，改一处就会失败。
        assertEquals(0xFF428389.toInt(), com.water.widget.plugin.weilai.ui.PaletteSpec.accent)
        assertEquals(0xFFF3F4EF.toInt(), com.water.widget.plugin.weilai.ui.PaletteSpec.lightBg)
        assertEquals(0xFF0A1015.toInt(), com.water.widget.plugin.weilai.ui.PaletteSpec.darkBg)
        assertEquals(0xFFFBFCF7.toInt(), com.water.widget.plugin.weilai.ui.PaletteSpec.lightSurface)
        assertEquals(0xFF111C23.toInt(), com.water.widget.plugin.weilai.ui.PaletteSpec.darkSurface)
        assertEquals(0xFF233B3E.toInt(), com.water.widget.plugin.weilai.ui.PaletteSpec.lightInk)
        assertEquals(0xFFEDF1ED.toInt(), com.water.widget.plugin.weilai.ui.PaletteSpec.darkInk)
        assertEquals(0xFF526B70.toInt(), com.water.widget.plugin.weilai.ui.PaletteSpec.lightMuted)
        assertEquals(0xFF9BAEB5.toInt(), com.water.widget.plugin.weilai.ui.PaletteSpec.darkMuted)
        assertEquals(0xFFD8E1DC.toInt(), com.water.widget.plugin.weilai.ui.PaletteSpec.lightHairline)
        assertEquals(0xFF34444E.toInt(), com.water.widget.plugin.weilai.ui.PaletteSpec.darkHairline)
    }
}
