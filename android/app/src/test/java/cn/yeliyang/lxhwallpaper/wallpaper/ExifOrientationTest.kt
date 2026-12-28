package cn.yeliyang.lxhwallpaper.wallpaper

import cn.yeliyang.lxhwallpaper.domain.CropResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class ExifOrientationTest {

    private fun buildJpegWithExifOrientation(orientation: Int, littleEndian: Boolean): ByteArray {
        val tiff = ByteArrayOutputStream()
        if (littleEndian) {
            tiff.write(byteArrayOf('I'.code.toByte(), 'I'.code.toByte(), 0x2A, 0x00))
            tiff.write(byteArrayOf(0x08, 0x00, 0x00, 0x00)) // IFD0 offset = 8
            tiff.write(byteArrayOf(0x01, 0x00)) // 1 entry
            tiff.write(byteArrayOf(0x12, 0x01)) // tag 0x0112
            tiff.write(byteArrayOf(0x03, 0x00)) // type SHORT (3)
            tiff.write(byteArrayOf(0x01, 0x00, 0x00, 0x00)) // count = 1
            tiff.write(byteArrayOf((orientation and 0xFF).toByte(), 0x00, 0x00, 0x00))
        } else {
            tiff.write(byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0x00, 0x2A))
            tiff.write(byteArrayOf(0x00, 0x00, 0x00, 0x08)) // IFD0 offset = 8
            tiff.write(byteArrayOf(0x00, 0x01)) // 1 entry
            tiff.write(byteArrayOf(0x01, 0x12)) // tag 0x0112
            tiff.write(byteArrayOf(0x00, 0x03)) // type SHORT (3)
            tiff.write(byteArrayOf(0x00, 0x00, 0x00, 0x01)) // count = 1
            tiff.write(byteArrayOf(0x00, (orientation and 0xFF).toByte(), 0x00, 0x00))
        }
        val tiffBytes = tiff.toByteArray()
        val app1Payload = "Exif\u0000\u0000".toByteArray(Charsets.US_ASCII) + tiffBytes
        val segLen = app1Payload.size + 2

        val jpeg = ByteArrayOutputStream()
        jpeg.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte())) // SOI
        jpeg.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte())) // APP1
        jpeg.write(byteArrayOf(((segLen ushr 8) and 0xFF).toByte(), (segLen and 0xFF).toByte()))
        jpeg.write(app1Payload)
        jpeg.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte())) // EOI
        return jpeg.toByteArray()
    }

    @Test
    fun parsesJpegExifOrientationLittleAndBigEndianForAllValues() {
        for (ori in 1..8) {
            val le = buildJpegWithExifOrientation(ori, littleEndian = true)
            val be = buildJpegWithExifOrientation(ori, littleEndian = false)
            assertEquals("LE ori=$ori", ori, ExifOrientation.readOrientation(le))
            assertEquals("BE ori=$ori", ori, ExifOrientation.readOrientation(be))
        }
        // Invalid or empty buffers default safely to NORMAL (1)
        assertEquals(ExifOrientation.ORIENTATION_NORMAL, ExifOrientation.readOrientation(ByteArray(0)))
        assertEquals(ExifOrientation.ORIENTATION_NORMAL, ExifOrientation.readOrientation("not-an-image".toByteArray()))
    }

    @Test
    fun mapsOrientedCropRectBackToRawCoordinatesForRotations() {
        val rawW = 400
        val rawH = 200

        // Orientation 6 (90 deg CW): upright is 200x400; top-left (0, 0, 50, 100) comes from raw bottom-left (0, 150, 100, 50)
        assertEquals(200 to 400, ExifOrientation.orientedSize(rawW, rawH, ExifOrientation.ORIENTATION_ROTATE_90))
        val raw6 = ExifOrientation.mapOrientedRectToRaw(
            orientedCrop = CropResult(0, 0, 50, 100, false),
            rawW = rawW,
            rawH = rawH,
            orientation = ExifOrientation.ORIENTATION_ROTATE_90,
        )
        assertEquals(CropResult(0, 150, 100, 50, false), raw6)

        // Orientation 8 (270 deg CW): upright is 200x400; top-left (0, 0, 50, 100) comes from raw top-right (300, 0, 100, 50)
        val raw8 = ExifOrientation.mapOrientedRectToRaw(
            orientedCrop = CropResult(0, 0, 50, 100, false),
            rawW = rawW,
            rawH = rawH,
            orientation = ExifOrientation.ORIENTATION_ROTATE_270,
        )
        assertEquals(CropResult(300, 0, 100, 50, false), raw8)

        // Orientation 3 (180 deg): upright is 400x200; top-left (10, 20, 50, 40) comes from raw bottom-right (340, 140, 50, 40)
        val raw3 = ExifOrientation.mapOrientedRectToRaw(
            orientedCrop = CropResult(10, 20, 50, 40, false),
            rawW = rawW,
            rawH = rawH,
            orientation = ExifOrientation.ORIENTATION_ROTATE_180,
        )
        assertEquals(CropResult(340, 140, 50, 40, false), raw3)

        // All 8 orientations produce in-bounds rects
        for (ori in 1..8) {
            val (ow, oh) = ExifOrientation.orientedSize(rawW, rawH, ori)
            val mapped = ExifOrientation.mapOrientedRectToRaw(CropResult(10, 20, ow / 2, oh / 2, false), rawW, rawH, ori)
            assertTrue("ori=$ori x in bounds", mapped.x in 0 until rawW)
            assertTrue("ori=$ori y in bounds", mapped.y in 0 until rawH)
            assertTrue("ori=$ori right in bounds", mapped.x + mapped.w <= rawW)
            assertTrue("ori=$ori bottom in bounds", mapped.y + mapped.h <= rawH)
        }
    }

    @Test
    fun fallbackSampleSizePreventsOomOn8kAnd46MpImages() {
        // 8K square (7680x7680 = 59MP) must downsample to <= 4096 edge & <= 16MP (sample=2 -> 3840x3840 = 14.7MP)
        val s8k = ExifOrientation.computeFallbackSampleSize(7680, 7680, minSampleSize = 1)
        assertEquals(2, s8k)
        assertTrue((7680 / s8k) <= ExifOrientation.MAX_FALLBACK_EDGE_PX)
        assertTrue((7680L / s8k) * (7680L / s8k) <= ExifOrientation.MAX_FALLBACK_PIXELS)

        // 46MP portrait (5758x8000) -> sample=2 -> 2879x4000 = 11.5MP <= 4096 & <= 16MP
        val s46 = ExifOrientation.computeFallbackSampleSize(5758, 8000, minSampleSize = 1)
        assertEquals(2, s46)

        // Normal 1080x2400 stays at sample=1
        assertEquals(1, ExifOrientation.computeFallbackSampleSize(1080, 2400, minSampleSize = 1))
    }
}
