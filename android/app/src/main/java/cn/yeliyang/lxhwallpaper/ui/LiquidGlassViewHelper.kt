package cn.yeliyang.lxhwallpaper.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.RadioButton
import cn.yeliyang.lxhwallpaper.domain.AppPalette
import cn.yeliyang.lxhwallpaper.domain.ColorScheme
import cn.yeliyang.lxhwallpaper.domain.PaletteSeed
import cn.yeliyang.lxhwallpaper.domain.ThemeEngine
import com.google.android.material.materialswitch.MaterialSwitch
import kotlin.math.max

/**
 * Real Gaussian blur & translucent Liquid Glass helper for Android:
 * - Android 12+ (API 31+): native GPU RenderEffect Gaussian blur on artwork backdrop + live
 *   cross-window Gaussian blur behind BottomSheets & Onboarding dialogs
 * - Android 8-11 (API 26-30): fast separable 2-pass Bitmap Gaussian blur fallback (< 3ms)
 * - Low-opacity crystal surfaces with Fresnel glass rims & tactile press response
 */
object LiquidGlassViewHelper {

    fun dp(context: Context, value: Float): Float = value * context.resources.displayMetrics.density

    fun dpInt(context: Context, value: Float): Int = dp(context, value).toInt().coerceAtLeast(1)

    fun extractSeedFromBitmap(bitmap: Bitmap): PaletteSeed {
        val sampleSize = 48
        val scaled = if (bitmap.width != sampleSize || bitmap.height != sampleSize) {
            Bitmap.createScaledBitmap(bitmap, sampleSize, sampleSize, true)
        } else {
            bitmap
        }
        val pixels = IntArray(sampleSize * sampleSize)
        return try {
            val readable = if (scaled.config == Bitmap.Config.HARDWARE) {
                scaled.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                scaled
            }
            readable.getPixels(pixels, 0, sampleSize, 0, 0, sampleSize, sampleSize)
            if (readable !== scaled) readable.recycle()
            ThemeEngine.extractPaletteFromArgb(pixels)
        } catch (_: Throwable) {
            ThemeEngine.DEFAULT_SEED
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    private var cachedBlurSourceId: Int = 0
    private var cachedBlurBitmap: Bitmap? = null

    /**
     * Populates a full-bleed Gaussian-blurred artwork wash behind translucent glass cards/buttons.
     * Uses real GPU RenderEffect on Android 12+ (API 31+) and cached 2-pass blur on API 26-30.
     */
    fun applyArtworkGaussianWash(target: ImageView, source: Bitmap, scheme: ColorScheme) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            target.setImageBitmap(source)
            target.setRenderEffect(
                RenderEffect.createBlurEffect(58f, 58f, Shader.TileMode.CLAMP),
            )
        } else {
            val sourceId = System.identityHashCode(source)
            val blurred = if (cachedBlurSourceId == sourceId && cachedBlurBitmap?.isRecycled == false) {
                cachedBlurBitmap!!
            } else {
                fastGaussianBlur(source, targetW = 96, targetH = 160, radius = 10).also {
                    cachedBlurSourceId = sourceId
                    cachedBlurBitmap = it
                }
            }
            target.setImageBitmap(blurred)
        }
        target.alpha = if (scheme == ColorScheme.DAY) 0.34f else 0.40f
        target.visibility = View.VISIBLE
    }

    /** Fast pure-Kotlin 2-pass separable box-Gaussian blur for pre-Android 12 devices. */
    fun fastGaussianBlur(src: Bitmap, targetW: Int = 96, targetH: Int = 160, radius: Int = 10): Bitmap {
        val small = Bitmap.createScaledBitmap(src, targetW, targetH, true)
        val readable = if (small.config == Bitmap.Config.HARDWARE) {
            small.copy(Bitmap.Config.ARGB_8888, false).also { small.recycle() }
        } else {
            small
        }
        val w = readable.width
        val h = readable.height
        val pix = IntArray(w * h)
        readable.getPixels(pix, 0, w, 0, 0, w, h)
        if (readable !== src) readable.recycle()

        val tmp = IntArray(w * h)
        val r = radius.coerceIn(2, 24)
        val div = r * 2 + 1

        repeat(2) {
            // Horizontal pass
            for (y in 0 until h) {
                val row = y * w
                var sr = 0
                var sg = 0
                var sb = 0
                for (i in -r..r) {
                    val p = pix[row + i.coerceIn(0, w - 1)]
                    sr += (p ushr 16) and 0xFF
                    sg += (p ushr 8) and 0xFF
                    sb += p and 0xFF
                }
                for (x in 0 until w) {
                    tmp[row + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                    val pOut = pix[row + (x - r).coerceIn(0, w - 1)]
                    val pIn = pix[row + (x + r + 1).coerceIn(0, w - 1)]
                    sr += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                    sg += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                    sb += (pIn and 0xFF) - (pOut and 0xFF)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                var sr = 0
                var sg = 0
                var sb = 0
                for (i in -r..r) {
                    val p = tmp[i.coerceIn(0, h - 1) * w + x]
                    sr += (p ushr 16) and 0xFF
                    sg += (p ushr 8) and 0xFF
                    sb += p and 0xFF
                }
                for (y in 0 until h) {
                    pix[y * w + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                    val pOut = tmp[(y - r).coerceIn(0, h - 1) * w + x]
                    val pIn = tmp[(y + r + 1).coerceIn(0, h - 1) * w + x]
                    sr += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                    sg += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                    sb += (pIn and 0xFF) - (pOut and 0xFF)
                }
            }
        }
        return Bitmap.createBitmap(pix, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Enables genuine Android 12+ live cross-window Gaussian blur behind BottomSheets & Dialogs. */
    fun enableWindowGlassBlur(window: Window?, blurRadiusPx: Int = 72, dimAmount: Float = 0.28f) {
        if (window == null) return
        runCatching {
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(dimAmount)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply {
                    blurBehindRadius = blurRadiusPx
                }
                window.setBackgroundBlurRadius(blurRadiusPx)
            }
        }
    }

    /** Translucent inner glass card for rows/sections inside sheets & dialogs (replaces opaque bg). */
    fun buildInnerGlassCard(
        context: Context,
        palette: AppPalette,
        cornerRadiusDp: Float = 18f,
    ): Drawable {
        val radius = dp(context, cornerRadiusDp)
        val strokePx = dpInt(context, 1f)
        val topTint = if (palette.scheme == ColorScheme.DAY) {
            (palette.surfaceStrong and 0x00FFFFFF) or (0x6E shl 24)
        } else {
            (palette.surface and 0x00FFFFFF) or (0x52 shl 24)
        }
        val botTint = if (palette.scheme == ColorScheme.DAY) {
            (palette.surface and 0x00FFFFFF) or (0x4A shl 24)
        } else {
            (palette.surface and 0x00FFFFFF) or (0x34 shl 24)
        }
        val body = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(topTint, botTint),
        ).apply {
            cornerRadius = radius
            setStroke(strokePx, palette.surfaceBorder)
        }
        val rim = GradientDrawable().apply {
            cornerRadius = radius
            setColor(Color.TRANSPARENT)
            setStroke(strokePx, palette.surfaceHighlight)
        }
        return LayerDrawable(arrayOf(body, rim)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, strokePx)
        }
    }

    /** Rounded translucent floating dialog window background with outer margin for real Android 12+ blur. */
    fun buildDialogWindowBackground(
        context: Context,
        palette: AppPalette,
        cornerRadiusDp: Float = 28f,
        insetHorizontalDp: Float = 16f,
        insetVerticalDp: Float = 20f,
    ): Drawable {
        val sheet = buildSheetBackground(context, palette, topRadiusDp = cornerRadiusDp, allCorners = true)
        val ih = dpInt(context, insetHorizontalDp)
        val iv = dpInt(context, insetVerticalDp)
        return android.graphics.drawable.InsetDrawable(sheet, ih, iv, ih, iv)
    }

    /** Liquid Glass pill for horizontal year switcher items. */
    fun buildYearPillDrawable(
        context: Context,
        palette: AppPalette,
        selected: Boolean,
    ): Drawable {
        val radius = dp(context, 999f)
        val strokePx = dpInt(context, 1f)
        return if (selected) {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(palette.segThumbTop, palette.segThumbBot),
            ).apply {
                cornerRadius = radius
                setStroke(strokePx, palette.glassRim)
            }
        } else {
            GradientDrawable().apply {
                cornerRadius = radius
                setColor(Color.TRANSPARENT)
            }
        }
    }

    /** Full-bleed base + dual soft ambient orbs synced to active artwork hue. */
    fun buildAmbientBackdrop(palette: AppPalette): Drawable = AmbientOrbDrawable(palette)

    private class AmbientOrbDrawable(private val palette: AppPalette) : Drawable() {
        private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            if (w <= 0f || h <= 0f) return

            canvas.drawColor(palette.bg)

            val r1 = max(w * 0.78f, h * 0.44f)
            orbPaint.shader = RadialGradient(
                w * 0.5f,
                h * 0.08f,
                r1,
                intArrayOf(palette.bgGlow1, Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(b, orbPaint)

            val r2 = max(w * 0.66f, h * 0.38f)
            orbPaint.shader = RadialGradient(
                w * 0.85f,
                h * 0.84f,
                r2,
                intArrayOf(palette.bgGlow2, Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(b, orbPaint)
            orbPaint.shader = null
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
    }

    /** Translucent Liquid Glass circle/pill drawable for icon-only triggers (e.g. Settings button). */
    fun buildLiquidGlassIconDrawable(
        context: Context,
        palette: AppPalette,
        cornerRadiusDp: Float = 999f,
    ): Drawable {
        val radius = dp(context, cornerRadiusDp)
        val strokePx = dpInt(context, 1.2f)

        val base = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(palette.glassClearTop, palette.glassClearBot),
        ).apply {
            cornerRadius = radius
            setStroke(strokePx, palette.glassRimOuter)
        }

        val specular = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(palette.glassSpecular, 0x10FFFFFF, Color.TRANSPARENT),
        ).apply {
            cornerRadius = radius
        }

        val rim = GradientDrawable().apply {
            cornerRadius = radius
            setColor(Color.TRANSPARENT)
            setStroke(strokePx, palette.glassRim)
        }

        val layers = LayerDrawable(arrayOf(base, specular, rim)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, strokePx)
            setLayerInset(2, strokePx, strokePx, strokePx, strokePx)
        }

        val mask = GradientDrawable().apply {
            cornerRadius = radius
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(palette.accentSoft), layers, mask)
    }

    /** Translucent frosted rounded glass card with specular inner edge. */
    fun buildGlassSurface(
        context: Context,
        palette: AppPalette,
        cornerRadiusDp: Float = 22f,
        strong: Boolean = false,
        customBg: Int? = null,
        customBorder: Int? = null,
    ): Drawable {
        val radius = dp(context, cornerRadiusDp)
        val strokePx = dpInt(context, 1f)
        val body = GradientDrawable().apply {
            cornerRadius = radius
            setColor(customBg ?: if (strong) palette.surfaceStrong else palette.surface)
            setStroke(strokePx, customBorder ?: palette.surfaceBorder)
        }
        val innerEdge = GradientDrawable().apply {
            cornerRadius = radius
            setColor(Color.TRANSPARENT)
            setStroke(strokePx, palette.surfaceHighlight)
        }
        return LayerDrawable(arrayOf(body, innerEdge)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, strokePx)
        }
    }

    /** Rounded translucent glass modal sheet container (pairs with live Android 12+ window blur). */
    fun buildSheetBackground(
        context: Context,
        palette: AppPalette,
        topRadiusDp: Float = 28f,
        allCorners: Boolean = false,
    ): Drawable {
        val r = dp(context, topRadiusDp)
        val strokePx = dpInt(context, 1.2f)
        val topAlpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (palette.scheme == ColorScheme.DAY) 0xD8 else 0xC8
        } else {
            0xF0
        }
        val botAlpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (palette.scheme == ColorScheme.DAY) 0xCC else 0xBA
        } else {
            0xEB
        }
        val baseRgb = palette.bg and 0x00FFFFFF
        val topRgb = palette.surfaceStrong and 0x00FFFFFF
        val body = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf((topAlpha shl 24) or topRgb, (botAlpha shl 24) or baseRgb),
        ).apply {
            if (allCorners) {
                cornerRadius = r
            } else {
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setStroke(strokePx, palette.surfaceBorder)
        }
        val highlight = GradientDrawable().apply {
            if (allCorners) {
                cornerRadius = r
            } else {
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setColor(Color.TRANSPARENT)
            setStroke(dpInt(context, 1f), palette.surfaceHighlight)
        }
        return LayerDrawable(arrayOf(body, highlight)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, if (allCorners) strokePx else 0)
        }
    }

    fun buildSegmentedTrack(context: Context, palette: AppPalette): Drawable {
        val radius = dp(context, 999f)
        val strokePx = dpInt(context, 1.1f)
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(palette.glassClearTop, palette.segTrack),
        ).apply {
            cornerRadius = radius
            setStroke(strokePx, palette.glassRimOuter)
        }
    }

    fun buildSegmentedThumb(context: Context, palette: AppPalette): Drawable {
        val radius = dp(context, 999f)
        val strokePx = dpInt(context, 1f)
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(palette.segThumbTop, palette.segThumbBot),
        ).apply {
            cornerRadius = radius
            setStroke(strokePx, palette.glassRim)
        }
    }

    fun buildPillBadge(context: Context, bgColor: Int, borderColor: Int? = null): Drawable {
        return GradientDrawable().apply {
            cornerRadius = dp(context, 999f)
            setColor(bgColor)
            if (borderColor != null) {
                setStroke(dpInt(context, 1f), borderColor)
            }
        }
    }

    fun styleSwitch(sw: MaterialSwitch, palette: AppPalette) {
        sw.setTextColor(palette.ink)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(states, intArrayOf(palette.accentFg, palette.surfaceStrong))
        sw.trackTintList = ColorStateList(states, intArrayOf(palette.accent, palette.surfaceBorder))
    }

    fun styleRadio(rb: RadioButton, palette: AppPalette) {
        rb.setTextColor(palette.ink)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        rb.buttonTintList = ColorStateList(states, intArrayOf(palette.accent, palette.inkSoft))
    }

    fun clipRoundedCorners(view: View, cornerRadiusDp: Float) {
        val r = dp(view.context, cornerRadiusDp)
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, r)
            }
        }
        view.clipToOutline = true
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachLiquidPressFeedback(view: View, pressScale: Float = 0.965f) {
        view.setOnTouchListener { v, event ->
            if (!ValueAnimator.areAnimatorsEnabled()) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(pressScale)
                        .scaleY(pressScale)
                        .setDuration(85L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(190L)
                        .setInterpolator(OvershootInterpolator(1.2f))
                        .start()
                }
            }
            false
        }
    }
}
