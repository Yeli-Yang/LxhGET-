package cn.yeliyang.lxhwallpaper.ui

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
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.RadioButton
import cn.yeliyang.lxhwallpaper.domain.AppPalette
import cn.yeliyang.lxhwallpaper.domain.ColorScheme
import cn.yeliyang.lxhwallpaper.domain.PaletteSeed
import cn.yeliyang.lxhwallpaper.domain.ThemeEngine
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import kotlin.math.max

/**
 * Programmatic Liquid Glass drawables, ambient orb backdrop, and fluid touch feedback
 * so Android surfaces and buttons match the Web's Apple Liquid Glass visual language.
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

    /** Full-bleed base + dual soft ambient orbs synced to active artwork hue (mirrors Web .ambient-backdrop). */
    fun buildAmbientBackdrop(palette: AppPalette): Drawable = AmbientOrbDrawable(palette)

    private class AmbientOrbDrawable(private val palette: AppPalette) : Drawable() {
        private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            if (w <= 0f || h <= 0f) return

            canvas.drawColor(palette.bg)

            // Top-center primary artwork glow
            val r1 = max(w * 0.72f, h * 0.42f)
            orbPaint.shader = RadialGradient(
                w * 0.5f,
                h * 0.08f,
                r1,
                intArrayOf(palette.bgGlow1, Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(b, orbPaint)

            // Bottom-right secondary ambient glow
            val r2 = max(w * 0.62f, h * 0.36f)
            orbPaint.shader = RadialGradient(
                w * 0.88f,
                h * 0.86f,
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

    /** Multi-layer optical Liquid Glass pill drawable (tinted accent or clear crystal). */
    fun buildLiquidGlassButtonDrawable(
        context: Context,
        palette: AppPalette,
        accent: Boolean,
        cornerRadiusDp: Float = 999f,
    ): Drawable {
        val radius = dp(context, cornerRadiusDp)
        val strokePx = dpInt(context, 1f)

        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            if (accent) {
                intArrayOf(palette.glassAccentTop, palette.glassAccentMid, palette.glassAccentBot)
            } else {
                intArrayOf(palette.glassClearTop, palette.glassClearBot)
            },
        ).apply {
            cornerRadius = radius
            setStroke(strokePx, if (accent) palette.glassAccentRim else palette.glassRimOuter)
        }

        // Smooth full-height top-lip optical specular sheen (zero mid-button hard seam)
        val specularTop = if (accent) {
            if (palette.scheme == ColorScheme.DAY) 0x52FFFFFF else 0x45FFFFFF
        } else {
            palette.glassSpecular
        }
        val specularMid = if (accent) 0x10FFFFFF else 0x12FFFFFF
        val specular = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(specularTop, specularMid, Color.TRANSPARENT, Color.TRANSPARENT),
        ).apply {
            cornerRadius = radius
        }

        // Subtle inner rim highlight catching top light
        val innerRim = GradientDrawable().apply {
            cornerRadius = radius
            setColor(Color.TRANSPARENT)
            setStroke(strokePx, if (accent) 0x44FFFFFF else palette.glassRim)
        }

        val layers = LayerDrawable(arrayOf(base, specular, innerRim)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, strokePx)
            setLayerInset(2, strokePx, strokePx, strokePx, strokePx)
        }

        val mask = GradientDrawable().apply {
            cornerRadius = radius
            setColor(Color.WHITE)
        }
        val rippleColor = if (accent) {
            ColorStateList.valueOf(0x38FFFFFF)
        } else {
            ColorStateList.valueOf(palette.accentSoft)
        }
        return RippleDrawable(rippleColor, layers, mask)
    }

    /** Translucent frosted rounded card / pill container with subtle glass border. */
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
        return GradientDrawable().apply {
            cornerRadius = radius
            setColor(customBg ?: if (strong) palette.surfaceStrong else palette.surface)
            setStroke(strokePx, customBorder ?: palette.surfaceBorder)
        }
    }

    /** Rounded top-corner glass modal sheet container (for BottomSheets & Onboarding). */
    fun buildSheetBackground(
        context: Context,
        palette: AppPalette,
        topRadiusDp: Float = 26f,
        allCorners: Boolean = false,
    ): Drawable {
        val r = dp(context, topRadiusDp)
        val strokePx = dpInt(context, 1f)
        return GradientDrawable().apply {
            if (allCorners) {
                cornerRadius = r
            } else {
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setColor(palette.surfaceStrong)
            setStroke(strokePx, palette.surfaceBorder)
        }
    }

    /** Compact segmented control track + sliding Liquid Glass droplet thumb. */
    fun buildSegmentedTrack(context: Context, palette: AppPalette): Drawable {
        val radius = dp(context, 999f)
        val strokePx = dpInt(context, 1f)
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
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
            setStroke(strokePx, palette.glassRimOuter)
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

    fun applyLiquidButton(
        button: MaterialButton,
        palette: AppPalette,
        accent: Boolean,
        cornerRadiusDp: Float = 999f,
    ) {
        button.backgroundTintList = null
        button.strokeWidth = 0
        button.elevation = if (accent) dp(button.context, 4f) else dp(button.context, 1.5f)
        button.stateListAnimator = null
        button.background = buildLiquidGlassButtonDrawable(button.context, palette, accent, cornerRadiusDp)
        button.setTextColor(if (accent) palette.accentFg else palette.ink)
        button.iconTint = ColorStateList.valueOf(if (accent) palette.accentFg else palette.ink)
        attachLiquidPressFeedback(button)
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

    /** Instant tactile press response (apple-design §1: respond on pointer-down, spring back smoothly). */
    @SuppressLint("ClickableViewAccessibility")
    fun attachLiquidPressFeedback(view: View, pressScale: Float = 0.965f) {
        view.setOnTouchListener { v, event ->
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
