package com.water.widget.plugin.weilai.util

/**
 * 图像旋转。
 *
 * ## 为什么单独抽出来
 *
 * CameraX 给的分析帧是**传感器方向**的，`imageInfo.rotationDegrees` 告诉
 * 我们要转多少度才是「正着看」。ZXing 的 Code128 是横向码，不转就识别不出；
 * QR 虽然对旋转不敏感，但统一处理更稳。
 *
 * 旋转是纯整数数组操作，不依赖 Android，因此可以写单元测试把四个角度
 * 的像素位置钉死 —— 转错方向在真机上表现为「怎么扫都不出」，很难查。
 */
object ImageRotation {

    /** 一张已旋转的 ARGB 像素图。 */
    data class Rotated(val pixels: IntArray, val width: Int, val height: Int) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Rotated) return false
            return width == other.width && height == other.height && pixels.contentEquals(other.pixels)
        }

        override fun hashCode(): Int = (width * 31 + height) * 31 + pixels.contentHashCode()
    }

    /**
     * 把 ARGB 像素数组按顺时针 [degrees] 旋转。
     *
     * 只接受 0/90/180/270，其余角度原样返回（相机不会给出别的值，
     * 出现别的值说明调用方算错了，宁可不动也不要瞎转）。
     *
     * @param pixels 源像素，长度必须是 `width * height`。
     * @param width 源宽。
     * @param height 源高。
     * @param degrees 顺时针角度。
     */
    fun rotate(pixels: IntArray, width: Int, height: Int, degrees: Int): Rotated {
        require(pixels.size == width * height) {
            "像素数 ${pixels.size} 与尺寸 ${width}x$height 不符"
        }
        return when (((degrees % 360) + 360) % 360) {
            90 -> Rotated(rotate90(pixels, width, height), height, width)
            180 -> Rotated(rotate180(pixels, width, height), width, height)
            270 -> Rotated(rotate270(pixels, width, height), height, width)
            else -> Rotated(pixels.copyOf(), width, height)
        }
    }

    /** 顺时针 90 度：新宽 = 原高，新高 = 原宽。 */
    private fun rotate90(src: IntArray, width: Int, height: Int): IntArray {
        val out = IntArray(src.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                // 源 (x,y) → 目标 (height-1-y, x)
                out[x * height + (height - 1 - y)] = src[y * width + x]
            }
        }
        return out
    }

    /** 顺时针 180 度：宽高不变。 */
    private fun rotate180(src: IntArray, width: Int, height: Int): IntArray {
        val out = IntArray(src.size)
        val last = src.size - 1
        for (index in src.indices) {
            out[last - index] = src[index]
        }
        return out
    }

    /** 顺时针 270 度：新宽 = 原高，新高 = 原宽。 */
    private fun rotate270(src: IntArray, width: Int, height: Int): IntArray {
        val out = IntArray(src.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                // 源 (x,y) → 目标 (y, width-1-x)
                out[(width - 1 - x) * height + y] = src[y * width + x]
            }
        }
        return out
    }
}
