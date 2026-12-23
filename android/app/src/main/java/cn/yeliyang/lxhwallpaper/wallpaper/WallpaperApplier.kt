package cn.yeliyang.lxhwallpaper.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import cn.yeliyang.lxhwallpaper.domain.CropCalculator
import cn.yeliyang.lxhwallpaper.domain.SubjectBox
import cn.yeliyang.lxhwallpaper.domain.WallpaperTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed class WallpaperApplyResult {
    data object Success : WallpaperApplyResult()
    data class Failed(val reason: String) : WallpaperApplyResult()
}

class WallpaperApplier(private val context: Context) {

    /**
     * Reads actual display pixel dimensions without portrait normalization
     * so landscape tablets and unfolded foldables get accurate aspect crops.
     */
    fun getDeviceDisplaySize(): Pair<Int, Int> {
        val wm = context.getSystemService(WindowManager::class.java)
        if (wm != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.currentWindowMetrics.bounds
                if (bounds.width() > 0 && bounds.height() > 0) {
                    return bounds.width() to bounds.height()
                }
            } else {
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay?.getRealMetrics(metrics)
                if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
                    return metrics.widthPixels to metrics.heightPixels
                }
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

        val (dstW, dstH) = getDeviceDisplaySize()
        var croppedBitmap: Bitmap? = null
        var scaledBitmap: Bitmap? = null

        try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(verifiedImageFile.absolutePath, boundsOpts)
            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW <= 0 || srcH <= 0) {
                return@withContext WallpaperApplyResult.Failed("图片解码失败（无效尺寸）")
            }

            val crop = CropCalculator.computeCrop(srcW, srcH, dstW, dstH, subjectBox)
            val cropRect = Rect(crop.x, crop.y, crop.x + crop.w, crop.y + crop.h)
            val sampleSize = computeInSampleSize(crop.w, crop.h, dstW, dstH)

            croppedBitmap = decodeCroppedRegion(verifiedImageFile, cropRect, sampleSize)
                ?: return@withContext WallpaperApplyResult.Failed("图片区域解码失败")

            if (croppedBitmap.width <= 0 || croppedBitmap.height <= 0) {
                return@withContext WallpaperApplyResult.Failed("裁切结果为空位图")
            }

            val finalBitmap = if (croppedBitmap.width != dstW || croppedBitmap.height != dstH) {
                scaledBitmap = Bitmap.createScaledBitmap(croppedBitmap, dstW, dstH, true)
                scaledBitmap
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

    private fun decodeCroppedRegion(file: File, rect: Rect, sampleSize: Int): Bitmap? {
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

        // Fallback for formats not supported by BitmapRegionDecoder on older ROMs
        val full = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        return try {
            val sx = (rect.left / sampleSize).coerceIn(0, full.width - 1)
            val sy = (rect.top / sampleSize).coerceIn(0, full.height - 1)
            val sw = (rect.width() / sampleSize).coerceIn(1, full.width - sx)
            val sh = (rect.height() / sampleSize).coerceIn(1, full.height - sy)
            Bitmap.createBitmap(full, sx, sy, sw, sh)
        } finally {
            full.recycle()
        }
    }

    private fun computeInSampleSize(cropW: Int, cropH: Int, dstW: Int, dstH: Int): Int {
        var sample = 1
        while (cropW / (sample * 2) >= dstW && cropH / (sample * 2) >= dstH) {
            sample *= 2
        }
        return sample
    }
}
