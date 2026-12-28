package cn.yeliyang.lxhwallpaper.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import cn.yeliyang.lxhwallpaper.domain.CropCalculator
import cn.yeliyang.lxhwallpaper.domain.SubjectBox
import cn.yeliyang.lxhwallpaper.domain.WallpaperTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

sealed class WallpaperApplyResult {
    data object Success : WallpaperApplyResult()
    data class Failed(val reason: String) : WallpaperApplyResult()
}

class WallpaperApplier(private val context: Context) {

    /**
     * Reads actual display pixel dimensions safely from an Application context via DisplayManager
     * without portrait normalization so tablets and unfolded foldables get accurate aspect crops.
     */
    fun getDeviceDisplaySize(): Pair<Int, Int> {
        val dm = context.getSystemService(DisplayManager::class.java)
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        if (display != null) {
            val dmMetrics = context.createDisplayContext(display).resources.displayMetrics
            if (dmMetrics.widthPixels > 0 && dmMetrics.heightPixels > 0) {
                return dmMetrics.widthPixels to dmMetrics.heightPixels
            }
            val mode = display.mode
            if (mode.physicalWidth > 0 && mode.physicalHeight > 0) {
                return mode.physicalWidth to mode.physicalHeight
            }
        }
        val res = context.resources.displayMetrics
        return res.widthPixels.coerceAtLeast(1080) to res.heightPixels.coerceAtLeast(2400)
    }

    suspend fun apply(
        verifiedImageFile: File,
        subjectBox: SubjectBox,
        target: WallpaperTarget,
    ): WallpaperApplyResult = withContext(Dispatchers.IO) {
        if (!verifiedImageFile.exists() || verifiedImageFile.length() == 0L) {
            return@withContext WallpaperApplyResult.Failed("本地图片文件不存在")
        }

        var croppedBitmap: Bitmap? = null
        var scaledBitmap: Bitmap? = null

        try {
            val (dstW, dstH) = getDeviceDisplaySize()
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(verifiedImageFile.absolutePath, boundsOpts)
            val rawW = boundsOpts.outWidth
            val rawH = boundsOpts.outHeight
            if (rawW <= 0 || rawH <= 0) {
                return@withContext WallpaperApplyResult.Failed("图片解码失败（无效尺寸）")
            }

            val orientation = ExifOrientation.readOrientation(verifiedImageFile)
            val (orientedW, orientedH) = ExifOrientation.orientedSize(rawW, rawH, orientation)

            // Compute subject-aware crop in upright (EXIF-transposed) coordinates,
            // then inverse-map back to raw undecoded pixel coordinates for BitmapRegionDecoder.
            val orientedCrop = CropCalculator.computeCrop(orientedW, orientedH, dstW, dstH, subjectBox)
            val rawCrop = ExifOrientation.mapOrientedRectToRaw(orientedCrop, rawW, rawH, orientation)
            val cropRect = Rect(rawCrop.x, rawCrop.y, rawCrop.x + rawCrop.w, rawCrop.y + rawCrop.h)
            val sampleSize = computeInSampleSize(orientedCrop.w, orientedCrop.h, dstW, dstH)

            croppedBitmap = decodeCroppedRegion(verifiedImageFile, cropRect, rawW, rawH, sampleSize)
                ?: return@withContext WallpaperApplyResult.Failed("图片区域解码失败")

            if (croppedBitmap.width <= 0 || croppedBitmap.height <= 0) {
                return@withContext WallpaperApplyResult.Failed("裁切结果为空位图")
            }

            val finalBitmap: Bitmap = if (orientation != ExifOrientation.ORIENTATION_NORMAL) {
                val transformed = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
                val matrix = ExifOrientation.buildOrientationScaleMatrix(
                    srcBw = croppedBitmap.width,
                    srcBh = croppedBitmap.height,
                    dstW = dstW,
                    dstH = dstH,
                    orientation = orientation,
                )
                val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
                Canvas(transformed).drawBitmap(croppedBitmap, matrix, paint)
                scaledBitmap = transformed
                // Release source crop immediately before WallpaperManager Binder IPC
                croppedBitmap.recycle()
                croppedBitmap = null
                transformed
            } else if (croppedBitmap.width != dstW || croppedBitmap.height != dstH) {
                val scaled = Bitmap.createScaledBitmap(croppedBitmap, dstW, dstH, true)
                scaledBitmap = scaled
                if (scaled !== croppedBitmap) {
                    // Release source crop immediately before WallpaperManager Binder IPC
                    croppedBitmap.recycle()
                    croppedBitmap = null
                }
                scaled
            } else {
                croppedBitmap
            }

            val wm = WallpaperManager.getInstance(context)
            val flags = when (target) {
                WallpaperTarget.BOTH -> WallpaperManager.FLAG_LOCK or WallpaperManager.FLAG_SYSTEM
                WallpaperTarget.LOCK -> WallpaperManager.FLAG_LOCK
                WallpaperTarget.HOME -> WallpaperManager.FLAG_SYSTEM
            }

            wm.setBitmap(finalBitmap, null, true, flags)
            WallpaperApplyResult.Success
        } catch (se: SecurityException) {
            WallpaperApplyResult.Failed("系统禁止在当前状态设置壁纸（${se.message ?: "SecurityException"}）")
        } catch (t: Throwable) {
            WallpaperApplyResult.Failed(t.message ?: "设置壁纸失败")
        } finally {
            if (scaledBitmap != null && scaledBitmap !== croppedBitmap) {
                scaledBitmap.recycle()
            }
            croppedBitmap?.recycle()
        }
    }

    private fun decodeCroppedRegion(
        file: File,
        rect: Rect,
        rawW: Int,
        rawH: Int,
        sampleSize: Int,
    ): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        // Prefer low-memory BitmapRegionDecoder (prevents OOM on 6000x6000 originals)
        val regionResult = runCatching {
            val decoder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                BitmapRegionDecoder.newInstance(file.absolutePath)
            } else {
                @Suppress("DEPRECATION")
                BitmapRegionDecoder.newInstance(file.absolutePath, false)
            }
            try {
                decoder.decodeRegion(rect, opts)
            } finally {
                decoder.recycle()
            }
        }.getOrNull()

        if (regionResult != null) return regionResult

        // Fallback for formats not supported by BitmapRegionDecoder on older ROMs:
        // recompute safe full-image sampleSize (long edge <= 4096px, <= 16MP) to avoid 300MB OOM.
        val fallbackSample = ExifOrientation.computeFallbackSampleSize(rawW, rawH, minSampleSize = sampleSize)
        val fallbackOpts = BitmapFactory.Options().apply {
            inSampleSize = fallbackSample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val full = BitmapFactory.decodeFile(file.absolutePath, fallbackOpts) ?: return null
        return try {
            val scaleX = full.width.toDouble() / rawW.toDouble()
            val scaleY = full.height.toDouble() / rawH.toDouble()
            val sx = (rect.left * scaleX).roundToInt().coerceIn(0, full.width - 1)
            val sy = (rect.top * scaleY).roundToInt().coerceIn(0, full.height - 1)
            val sw = (rect.width() * scaleX).roundToInt().coerceIn(1, full.width - sx)
            val sh = (rect.height() * scaleY).roundToInt().coerceIn(1, full.height - sy)
            Bitmap.createBitmap(full, sx, sy, sw, sh)
        } finally {
            full.recycle()
        }
    }

    internal fun computeInSampleSize(cropW: Int, cropH: Int, dstW: Int, dstH: Int): Int {
        var sample = 1
        while (cropW / (sample * 2) >= dstW && cropH / (sample * 2) >= dstH) {
            sample *= 2
        }
        return sample
    }
}
