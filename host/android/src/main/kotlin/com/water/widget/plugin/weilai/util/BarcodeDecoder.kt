package com.water.widget.plugin.weilai.util

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

/**
 * 条码解码。
 *
 * ## 为什么是纯函数
 *
 * 解码逻辑不碰 Android，只吃「像素数组 + 宽高 + 格式」，因此可以用
 * 单元测试覆盖：给一张用 ZXing 自己生成的二维码，断言能读回原文。
 * 相机、权限、旋转这些易错点都在别处，解码本身必须是确定性的。
 *
 * ## 支持的格式
 *
 * 只开两种：QR Code（蔚来设备码最常见）和 Code 128（部分设备贴的是
 * 一维条码）。**不开启** EAN/UPC/ITF 等零售码格式 —— 那些码在校园里
 * 到处都有（饮料瓶、快递单），开了只会误扫。
 */
object BarcodeDecoder {

    /** 解码结果。 */
    sealed interface Result {
        /** 读到了条码。 */
        data class Text(val text: String, val format: String) : Result

        /** 这一帧里没有可识别的码。正常情况，不是错误。 */
        data object Nothing : Result
    }

    private val FORMATS = listOf(
        BarcodeFormat.QR_CODE,
        BarcodeFormat.CODE_128,
    )

    /**
     * 从 RGBA 像素解码。
     *
     * @param argb 每像素一个 int（ARGB_8888 排布）。
     * @param width 宽。
     * @param height 高。
     */
    fun decodeArgb(argb: IntArray, width: Int, height: Int): Result {
        if (width <= 0 || height <= 0 || argb.size < width * height) return Result.Nothing
        val source = RGBLuminanceSource(width, height, argb)
        return runReader(BinaryBitmap(HybridBinarizer(source)))
    }

    /**
     * 从 YUV NV21 亮度平面解码。
     *
     * 有些机型 `ImageAnalysis` 只给 YUV_420_888，这条路径用第一个平面
     * （Y）直接做灰度，跳过彩色转换，速度快且对条码足够。
     *
     * @param yPlane 亮度数据。
     * @param width 宽。
     * @param height 高。
     */
    fun decodeLuminance(yPlane: ByteArray, width: Int, height: Int): Result {
        if (width <= 0 || height <= 0 || yPlane.size < width * height) return Result.Nothing
        val source = PlanarYUVLuminanceSource(
            yPlane,
            width,
            height,
            0,
            0,
            width,
            height,
            false,
        )
        return runReader(BinaryBitmap(HybridBinarizer(source)))
    }

    private fun runReader(bitmap: BinaryBitmap): Result {
        val hints = mapOf<DecodeHintType, Any>(
            DecodeHintType.POSSIBLE_FORMATS to FORMATS,
            // 设备码短，关闭「尝试更久」反而更快；单帧读不出就下一帧。
            DecodeHintType.TRY_HARDER to false,
        )
        val reader = MultiFormatReader().apply { setHints(hints) }
        return try {
            val result = reader.decodeWithState(bitmap)
            val text = result.text
            if (text.isNullOrBlank()) {
                Result.Nothing
            } else {
                Result.Text(text, result.barcodeFormat.name)
            }
        } catch (_: NotFoundException) {
            // 这一帧没码，是最常见的正常情况。
            Result.Nothing
        } catch (_: Exception) {
            // 解码器内部的其它异常（格式不符、校验失败）同样视为「这帧没读出来」，
            // 不能让一帧坏数据把整个扫码流程打断。
            Result.Nothing
        } finally {
            reader.reset()
        }
    }
}
