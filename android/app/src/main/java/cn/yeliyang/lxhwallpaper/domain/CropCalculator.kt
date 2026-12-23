package cn.yeliyang.lxhwallpaper.domain

import kotlin.math.floor

data class SubjectBox(
    val x: Double,
    val y: Double,
    val w: Double,
    val h: Double,
)

data class CropResult(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val clipped: Boolean,
)

object CropCalculator {

    private const val CLIP_EPSILON_PX = 1.0

    private fun roundHalfUp(value: Double): Int = floor(value + 0.5).toInt()

    /**
     * Exact pixel-for-pixel match with tools/lxh_tool/crop.py (schema/crop-golden-vectors.json).
     * Never normalizes dstW/dstH orientation so tablets and unfolded foldables crop accurately.
     */
    fun computeCrop(
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        box: SubjectBox,
    ): CropResult {
        require(srcW > 0 && srcH > 0) { "Invalid source dimensions: ${srcW}x$srcH" }
        require(dstW > 0 && dstH > 0) { "Invalid target dimensions: ${dstW}x$dstH" }

        val targetRatio = dstW.toDouble() / dstH.toDouble()
        val srcRatio = srcW.toDouble() / srcH.toDouble()

        val cw: Double
        val ch: Double
        if (srcRatio > targetRatio) {
            ch = srcH.toDouble()
            cw = srcH.toDouble() * targetRatio
        } else {
            cw = srcW.toDouble()
            ch = srcW.toDouble() / targetRatio
        }

        val cx = (box.x + box.w / 2.0) * srcW.toDouble()
        val cy = (box.y + box.h / 2.0) * srcH.toDouble()

        val maxLeft = (srcW.toDouble() - cw).coerceAtLeast(0.0)
        val maxTop = (srcH.toDouble() - ch).coerceAtLeast(0.0)
        val leftF = (cx - cw / 2.0).coerceIn(0.0, maxLeft)
        val topF = (cy - ch / 2.0).coerceIn(0.0, maxTop)

        val x = roundHalfUp(leftF).coerceIn(0, srcW - 1)
        val y = roundHalfUp(topF).coerceIn(0, srcH - 1)
        val w = roundHalfUp(cw).coerceIn(1, srcW - x)
        val h = roundHalfUp(ch).coerceIn(1, srcH - y)

        val sbLeft = box.x * srcW.toDouble()
        val sbTop = box.y * srcH.toDouble()
        val sbRight = (box.x + box.w) * srcW.toDouble()
        val sbBottom = (box.y + box.h) * srcH.toDouble()

        val clipped =
            sbLeft < x - CLIP_EPSILON_PX ||
                sbTop < y - CLIP_EPSILON_PX ||
                sbRight > x + w + CLIP_EPSILON_PX ||
                sbBottom > y + h + CLIP_EPSILON_PX

        return CropResult(x = x, y = y, w = w, h = h, clipped = clipped)
    }
}
