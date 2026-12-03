package com.water.widget.plugin.weilai

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import com.water.widget.plugin.weilai.util.BarcodeDecoder
import com.water.widget.plugin.weilai.util.ImageRotation
import com.water.widget.plugin.weilai.util.QrParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W03 扫码链路的纯函数测试：旋转 → 解码 → 解析。
 *
 * 这条链上每一环错了在真机上都表现为「怎么扫都不出」，很难现场排查，
 * 所以全部钉死在单元测试里。
 *
 * 生成二维码用的是 ZXing 自己的 `MultiFormatWriter`，不引入额外依赖；
 * 不依赖 j2se 的 MatrixToImageWriter（那是 awt，Android 上没有），
 * 这里自己把 BitMatrix 转成 ARGB 数组。
 */
class ScanChainTest {

    /** 用 ZXing 生成一张二维码的 ARGB 像素。 */
    private fun qrArgb(text: String, size: Int = 240): ImageRotation.Rotated {
        val matrix: BitMatrix = MultiFormatWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(matrix.width * matrix.height)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                pixels[y * matrix.width + x] =
                    if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        return ImageRotation.Rotated(pixels, matrix.width, matrix.height)
    }

    private fun qrArgbCode128(text: String, width: Int = 480, height: Int = 160): ImageRotation.Rotated {
        val matrix: BitMatrix = MultiFormatWriter().encode(text, BarcodeFormat.CODE_128, width, height)
        val pixels = IntArray(matrix.width * matrix.height)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                pixels[y * matrix.width + x] =
                    if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        return ImageRotation.Rotated(pixels, matrix.width, matrix.height)
    }

    // ---- 解码 ----

    @Test
    fun `能解出自己生成的二维码`() {
        val image = qrArgb("DEMO1001")
        val result = BarcodeDecoder.decodeArgb(image.pixels, image.width, image.height)
        assertTrue("应识别为文本，实际 $result", result is BarcodeDecoder.Result.Text)
        assertEquals("DEMO1001", (result as BarcodeDecoder.Result.Text).text)
        assertEquals("QR_CODE", result.format)
    }

    @Test
    fun `能解出 Code128 一维码`() {
        val image = qrArgbCode128("DEMO2002")
        val result = BarcodeDecoder.decodeArgb(image.pixels, image.width, image.height)
        assertTrue("应识别为文本，实际 $result", result is BarcodeDecoder.Result.Text)
        assertEquals("DEMO2002", (result as BarcodeDecoder.Result.Text).text)
        assertEquals("CODE_128", result.format)
    }

    @Test
    fun `空白图返回 Nothing 而不是抛异常`() {
        val pixels = IntArray(100 * 100) { 0xFFFFFFFF.toInt() }
        assertEquals(BarcodeDecoder.Result.Nothing, BarcodeDecoder.decodeArgb(pixels, 100, 100))
    }

    @Test
    fun `尺寸非法时返回 Nothing`() {
        assertEquals(BarcodeDecoder.Result.Nothing, BarcodeDecoder.decodeArgb(IntArray(0), 0, 0))
        assertEquals(BarcodeDecoder.Result.Nothing, BarcodeDecoder.decodeArgb(IntArray(10), 100, 100))
    }

    // ---- 旋转 ----

    @Test
    fun `旋转 90 度后仍能解码二维码`() {
        val image = qrArgb("DEMO3003")
        val rotated = ImageRotation.rotate(image.pixels, image.width, image.height, 90)
        assertEquals(image.height, rotated.width)
        assertEquals(image.width, rotated.height)
        val result = BarcodeDecoder.decodeArgb(rotated.pixels, rotated.width, rotated.height)
        assertTrue(result is BarcodeDecoder.Result.Text)
        assertEquals("DEMO3003", (result as BarcodeDecoder.Result.Text).text)
    }

    @Test
    fun `旋转 180 度后仍能解码二维码`() {
        val image = qrArgb("ABCD1234")
        val rotated = ImageRotation.rotate(image.pixels, image.width, image.height, 180)
        val result = BarcodeDecoder.decodeArgb(rotated.pixels, rotated.width, rotated.height)
        assertEquals("ABCD1234", (result as BarcodeDecoder.Result.Text).text)
    }

    @Test
    fun `旋转 270 度后仍能解码二维码`() {
        val image = qrArgb("ZZ99887766")
        val rotated = ImageRotation.rotate(image.pixels, image.width, image.height, 270)
        val result = BarcodeDecoder.decodeArgb(rotated.pixels, rotated.width, rotated.height)
        assertEquals("ZZ99887766", (result as BarcodeDecoder.Result.Text).text)
    }

    @Test
    fun `旋转 90 度像素位置正确`() {
        // 2x3 图，标出左上角唯一像素，验证顺时针 90 后落在右上角。
        val pixels = intArrayOf(
            1, 0,
            0, 0,
            0, 0,
        )
        val rotated = ImageRotation.rotate(pixels, 2, 3, 90)
        assertEquals(3, rotated.width)
        assertEquals(2, rotated.height)
        // 源 (0,0) → 目标 (height-1-0, 0) = (2,0)，即 index 2
        assertEquals(1, rotated.pixels[2])
        assertEquals(1, rotated.pixels.count { it == 1 })
    }

    @Test
    fun `旋转 180 度首尾互换`() {
        val pixels = intArrayOf(1, 2, 3, 4)
        val rotated = ImageRotation.rotate(pixels, 2, 2, 180)
        assertEquals(listOf(4, 3, 2, 1), rotated.pixels.toList())
    }

    @Test
    fun `非 90 倍数角度原样返回`() {
        val pixels = intArrayOf(1, 2, 3, 4)
        val rotated = ImageRotation.rotate(pixels, 2, 2, 45)
        assertEquals(listOf(1, 2, 3, 4), rotated.pixels.toList())
        assertEquals(2, rotated.width)
    }

    @Test
    fun `像素数与尺寸不符时抛错`() {
        var thrown = false
        try {
            ImageRotation.rotate(IntArray(3), 2, 2, 90)
        } catch (_: IllegalArgumentException) {
            thrown = true
        }
        assertTrue(thrown)
    }

    // ---- 端到端：解码结果交给 QrParser ----

    @Test
    fun `扫码全链路从图像到设备编码`() {
        val image = qrArgb("DEMO1001")
        val rotated = ImageRotation.rotate(image.pixels, image.width, image.height, 90)
        val decoded = BarcodeDecoder.decodeArgb(rotated.pixels, rotated.width, rotated.height)
        assertTrue(decoded is BarcodeDecoder.Result.Text)
        val parsed = QrParser.parse((decoded as BarcodeDecoder.Result.Text).text)
        assertTrue(parsed is QrParser.ParsedCode.DeviceCode)
        assertEquals("DEMO1001", (parsed as QrParser.ParsedCode.DeviceCode).code)
    }

    @Test
    fun `链接形态的二维码也能提取设备编码`() {
        val image = qrArgb("https://weilaicampus.iweilaixi.com/scan?deviceCode=DEMO2002&from=qr")
        val decoded = BarcodeDecoder.decodeArgb(image.pixels, image.width, image.height)
        assertTrue(decoded is BarcodeDecoder.Result.Text)
        val parsed = QrParser.parse((decoded as BarcodeDecoder.Result.Text).text)
        assertEquals("DEMO2002", (parsed as QrParser.ParsedCode.DeviceCode).code)
    }

    @Test
    fun `二维码里塞 javascript 协议不会被当成设备码`() {
        // 用大写形态：ZXing 3.5.3 生成小写文本走 byte 模式，
        // 自家解码器回读会 NotFoundException（编码器/解码器不对称），
        // 与「协议被拒」这件事无关，所以这里避开它，专测协议判断。
        val image = qrArgb("JAVASCRIPT:ALERT(1)")
        val decoded = BarcodeDecoder.decodeArgb(image.pixels, image.width, image.height)
        assertTrue(decoded is BarcodeDecoder.Result.Text)
        val parsed = QrParser.parse((decoded as BarcodeDecoder.Result.Text).text)
        assertTrue("必须拒绝", parsed is QrParser.ParsedCode.Unsupported)
    }

    @Test
    fun `小写自定义协议同样被拒绝`() {
        // 直接喂给解析器，绕开二维码编解码环节。
        assertTrue(QrParser.parse("javascript:alert(1)") is QrParser.ParsedCode.Unsupported)
        assertTrue(QrParser.parse("file:///etc/passwd") is QrParser.ParsedCode.Unsupported)
        assertTrue(QrParser.parse("weixin://dl/business") is QrParser.ParsedCode.Unsupported)
    }
}
