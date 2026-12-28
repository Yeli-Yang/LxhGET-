package cn.yeliyang.lxhwallpaper.wallpaper

import android.graphics.Matrix
import cn.yeliyang.lxhwallpaper.domain.CropResult
import java.io.File
import java.io.InputStream

/**
 * Pure-Kotlin, zero-dependency EXIF Orientation (tag 0x0112) reader and coordinate/matrix
 * mapper supporting JPEG (APP1) and WebP (RIFF EXIF chunk).
 */
object ExifOrientation {

    const val ORIENTATION_NORMAL = 1
    const val ORIENTATION_FLIP_HORIZONTAL = 2
    const val ORIENTATION_ROTATE_180 = 3
    const val ORIENTATION_FLIP_VERTICAL = 4
    const val ORIENTATION_TRANSPOSE = 5
    const val ORIENTATION_ROTATE_90 = 6
    const val ORIENTATION_TRANSVERSE = 7
    const val ORIENTATION_ROTATE_270 = 8

    private const val MAX_HEADER_SCAN_BYTES = 256 * 1024
    const val MAX_FALLBACK_EDGE_PX = 4096
    const val MAX_FALLBACK_PIXELS = 16_000_000L

    fun isSwappedDimensions(orientation: Int): Boolean = orientation in 5..8

    fun orientedSize(rawW: Int, rawH: Int, orientation: Int): Pair<Int, Int> {
        return if (isSwappedDimensions(orientation)) rawH to rawW else rawW to rawH
    }

    /**
     * Maps a crop rectangle computed in upright (EXIF-transposed) display coordinates back
     * into raw undecoded pixel coordinates suitable for [android.graphics.BitmapRegionDecoder].
     */
    fun mapOrientedRectToRaw(
        orientedCrop: CropResult,
        rawW: Int,
        rawH: Int,
        orientation: Int,
    ): CropResult {
        val x = orientedCrop.x
        val y = orientedCrop.y
        val w = orientedCrop.w
        val h = orientedCrop.h

        val (rx, ry, rw, rh) = when (orientation) {
            ORIENTATION_FLIP_HORIZONTAL -> intArrayOf(rawW - x - w, y, w, h)
            ORIENTATION_ROTATE_180 -> intArrayOf(rawW - x - w, rawH - y - h, w, h)
            ORIENTATION_FLIP_VERTICAL -> intArrayOf(x, rawH - y - h, w, h)
            ORIENTATION_TRANSPOSE -> intArrayOf(y, x, h, w)
            ORIENTATION_ROTATE_90 -> intArrayOf(y, rawH - x - w, h, w)
            ORIENTATION_TRANSVERSE -> intArrayOf(rawW - y - h, rawH - x - w, h, w)
            ORIENTATION_ROTATE_270 -> intArrayOf(rawW - y - h, x, h, w)
            else -> intArrayOf(x, y, w, h)
        }

        val clampedX = rx.coerceIn(0, (rawW - 1).coerceAtLeast(0))
        val clampedY = ry.coerceIn(0, (rawH - 1).coerceAtLeast(0))
        val clampedW = rw.coerceIn(1, (rawW - clampedX).coerceAtLeast(1))
        val clampedH = rh.coerceIn(1, (rawH - clampedY).coerceAtLeast(1))
        return CropResult(clampedX, clampedY, clampedW, clampedH, orientedCrop.clipped)
    }

    /**
     * Builds a single [Matrix] that applies EXIF orientation and scales a raw decoded crop
     * ([srcBw] x [srcBh]) directly into the target ([dstW] x [dstH]) bitmap.
     */
    fun buildOrientationScaleMatrix(
        srcBw: Int,
        srcBh: Int,
        dstW: Int,
        dstH: Int,
        orientation: Int,
    ): Matrix {
        val matrix = Matrix()
        matrix.postTranslate(-srcBw / 2f, -srcBh / 2f)
        when (orientation) {
            ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        }
        val orientedW = if (isSwappedDimensions(orientation)) srcBh.toFloat() else srcBw.toFloat()
        val orientedH = if (isSwappedDimensions(orientation)) srcBw.toFloat() else srcBh.toFloat()
        matrix.postScale(dstW / orientedW, dstH / orientedH)
        matrix.postTranslate(dstW / 2f, dstH / 2f)
        return matrix
    }

    /**
     * Computes power-of-two `inSampleSize` for full-image fallback decode so decoded dimensions
     * stay within [maxEdgePx] on the long edge and [maxPixels] total pixels (preventing OOM on 8K).
     */
    fun computeFallbackSampleSize(
        rawW: Int,
        rawH: Int,
        minSampleSize: Int = 1,
        maxEdgePx: Int = MAX_FALLBACK_EDGE_PX,
        maxPixels: Long = MAX_FALLBACK_PIXELS,
    ): Int {
        var sample = 1
        while (sample < minSampleSize) {
            sample *= 2
        }
        while (
            (rawW / sample) > maxEdgePx ||
            (rawH / sample) > maxEdgePx ||
            (rawW / sample).toLong() * (rawH / sample).toLong() > maxPixels
        ) {
            sample *= 2
        }
        return sample
    }

    fun readOrientation(file: File): Int {
        return runCatching {
            file.inputStream().use { readOrientation(it) }
        }.getOrDefault(ORIENTATION_NORMAL)
    }

    fun readOrientation(stream: InputStream): Int {
        val buf = ByteArray(MAX_HEADER_SCAN_BYTES)
        var total = 0
        while (total < buf.size) {
            val read = stream.read(buf, total, buf.size - total)
            if (read <= 0) break
            total += read
        }
        return readOrientation(buf, total)
    }

    fun readOrientation(bytes: ByteArray, length: Int = bytes.size): Int {
        val len = length.coerceAtMost(bytes.size)
        if (len < 12) return ORIENTATION_NORMAL

        // JPEG SOI: FF D8
        if ((bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xD8) {
            return readJpegOrientation(bytes, len)
        }

        // WebP RIFF....WEBP
        if (
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return readWebpOrientation(bytes, len)
        }

        return ORIENTATION_NORMAL
    }

    private fun readJpegOrientation(bytes: ByteArray, len: Int): Int {
        var pos = 2
        while (pos + 4 <= len) {
            if ((bytes[pos].toInt() and 0xFF) != 0xFF) break
            // Skip fill 0xFF bytes
            while (pos < len && (bytes[pos].toInt() and 0xFF) == 0xFF) {
                pos++
            }
            if (pos >= len) break
            val marker = bytes[pos].toInt() and 0xFF
            pos++

            // SOS (DA) or EOI (D9): metadata ends
            if (marker == 0xDA || marker == 0xD9) break
            // Standalone markers without length
            if (marker == 0x01 || marker in 0xD0..0xD7) continue

            if (pos + 2 > len) break
            val segLen = readU16BE(bytes, pos)
            if (segLen < 2) break
            val segEnd = pos + segLen
            if (segEnd > len) break

            if (marker == 0xE1 && segLen >= 8) {
                val dataStart = pos + 2
                if (hasExifPrefix(bytes, dataStart, segEnd)) {
                    val tiffStart = dataStart + 6
                    val ori = parseTiffOrientation(bytes, tiffStart, segEnd - tiffStart)
                    if (ori in 1..8) return ori
                }
            }
            pos = segEnd
        }
        return ORIENTATION_NORMAL
    }

    private fun readWebpOrientation(bytes: ByteArray, len: Int): Int {
        var pos = 12
        while (pos + 8 <= len) {
            val isExif =
                bytes[pos] == 'E'.code.toByte() &&
                    bytes[pos + 1] == 'X'.code.toByte() &&
                    bytes[pos + 2] == 'I'.code.toByte() &&
                    bytes[pos + 3] == 'F'.code.toByte()
            val chunkSize = readU32LE(bytes, pos + 4)
            if (chunkSize < 0) break
            val dataStart = pos + 8
            val dataEnd = (dataStart + chunkSize).coerceAtMost(len)
            if (isExif && dataEnd - dataStart >= 8) {
                val tiffStart = if (hasExifPrefix(bytes, dataStart, dataEnd)) dataStart + 6 else dataStart
                val ori = parseTiffOrientation(bytes, tiffStart, dataEnd - tiffStart)
                if (ori in 1..8) return ori
            }
            val padded = chunkSize + (chunkSize and 1)
            val next = dataStart + padded
            if (next <= pos || next > len) break
            pos = next
        }
        return ORIENTATION_NORMAL
    }

    private fun hasExifPrefix(bytes: ByteArray, offset: Int, limit: Int): Boolean {
        if (offset + 6 > limit) return false
        return bytes[offset] == 'E'.code.toByte() &&
            bytes[offset + 1] == 'x'.code.toByte() &&
            bytes[offset + 2] == 'i'.code.toByte() &&
            bytes[offset + 3] == 'f'.code.toByte() &&
            bytes[offset + 4] == 0.toByte() &&
            bytes[offset + 5] == 0.toByte()
    }

    internal fun parseTiffOrientation(bytes: ByteArray, tiffStart: Int, tiffLen: Int): Int {
        if (tiffLen < 8 || tiffStart + tiffLen > bytes.size) return ORIENTATION_NORMAL
        val littleEndian = when {
            bytes[tiffStart] == 'I'.code.toByte() && bytes[tiffStart + 1] == 'I'.code.toByte() -> true
            bytes[tiffStart] == 'M'.code.toByte() && bytes[tiffStart + 1] == 'M'.code.toByte() -> false
            else -> return ORIENTATION_NORMAL
        }
        val magic = readU16(bytes, tiffStart + 2, littleEndian)
        if (magic != 42) return ORIENTATION_NORMAL

        val ifd0Offset = readU32(bytes, tiffStart + 4, littleEndian)
        if (ifd0Offset < 8 || ifd0Offset + 2 > tiffLen) return ORIENTATION_NORMAL

        val entryCount = readU16(bytes, tiffStart + ifd0Offset, littleEndian)
        var entryPos = tiffStart + ifd0Offset + 2
        val tiffEnd = tiffStart + tiffLen
        for (i in 0 until entryCount) {
            if (entryPos + 12 > tiffEnd) break
            val tag = readU16(bytes, entryPos, littleEndian)
            if (tag == 0x0112) {
                val type = readU16(bytes, entryPos + 2, littleEndian)
                val count = readU32(bytes, entryPos + 4, littleEndian)
                if (type == 3 && count == 1) {
                    val value = readU16(bytes, entryPos + 8, littleEndian)
                    return if (value in 1..8) value else ORIENTATION_NORMAL
                }
            }
            entryPos += 12
        }
        return ORIENTATION_NORMAL
    }

    private fun readU16(bytes: ByteArray, offset: Int, littleEndian: Boolean): Int {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        return if (littleEndian) (b0 or (b1 shl 8)) else ((b0 shl 8) or b1)
    }

    private fun readU16BE(bytes: ByteArray, offset: Int): Int = readU16(bytes, offset, false)

    private fun readU32(bytes: ByteArray, offset: Int, littleEndian: Boolean): Int {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        val b2 = bytes[offset + 2].toInt() and 0xFF
        val b3 = bytes[offset + 3].toInt() and 0xFF
        return if (littleEndian) {
            b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        } else {
            (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        }
    }

    private fun readU32LE(bytes: ByteArray, offset: Int): Int = readU32(bytes, offset, true)
}
