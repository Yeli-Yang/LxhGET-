package cn.yeliyang.lxhwallpaper.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.appcompat.widget.AppCompatButton
import cn.yeliyang.lxhwallpaper.domain.AppPalette
import cn.yeliyang.lxhwallpaper.domain.ColorScheme
import cn.yeliyang.lxhwallpaper.domain.SchemeMode
import cn.yeliyang.lxhwallpaper.domain.ThemeEngine
import kotlin.math.max

/**
 * Genuine custom-drawn Apple Liquid Glass capsule button for Android:
 * - Low-opacity crystal body letting the Gaussian-blurred artwork backdrop shine through
 * - Angled Fresnel bezel rim (bright white top-left specular + chromatic bottom-right caustic)
 * - Live finger-tracked specular spotlight + opposite-side convex lens refraction on touch/drag
 * - Instant physical press compression & spring release
 */
class LiquidGlassButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : AppCompatButton(context, attrs, defStyleAttr) {

    private var palette: AppPalette = ThemeEngine.buildPalette(
        ThemeEngine.DEFAULT_SEED,
        ThemeEngine.resolveSchemeForMode(SchemeMode.AUTO),
    )
    private var isAccentStyle: Boolean = false

    private val rect = RectF()
    private val rimRect = RectF()
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val causticPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val outerHairlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private var touchX: Float = 0.5f
    private var touchY: Float = 0.2f
    private var glowIntensity: Float = 0f
    private var glowAnimator: ValueAnimator? = null

    init {
        gravity = Gravity.CENTER
        isAllCaps = false
        background = null
        stateListAnimator = null
        isClickable = true
        isFocusable = true
    }

    fun applyLiquidStyle(newPalette: AppPalette, accent: Boolean) {
        palette = newPalette
        isAccentStyle = accent
        setTextColor(if (accent) newPalette.accentFg else newPalette.ink)
        if (accent) {
            setShadowLayer(LiquidGlassViewHelper.dp(context, 2f), 0f, LiquidGlassViewHelper.dp(context, 0.7f), 0x38000000)
        } else {
            setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
        invalidate()
    }

    private fun animateGlowTo(target: Float, durationMs: Long) {
        glowAnimator?.cancel()
        glowAnimator = ValueAnimator.ofFloat(glowIntensity, target).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                glowIntensity = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return super.onTouchEvent(event)
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchX = (event.x / w).coerceIn(0f, 1f)
                touchY = (event.y / h).coerceIn(0f, 1f)
                animateGlowTo(1f, 110L)
                animate()
                    .scaleX(0.962f)
                    .scaleY(0.962f)
                    .setDuration(85L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
            MotionEvent.ACTION_MOVE -> {
                touchX = (event.x / w).coerceIn(0f, 1f)
                touchY = (event.y / h).coerceIn(0f, 1f)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                animateGlowTo(0f, 280L)
                animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(200L)
                    .setInterpolator(OvershootInterpolator(1.25f))
                    .start()
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w > 0f && h > 0f) {
            val strokePx = LiquidGlassViewHelper.dp(context, 1.35f)
            val halfStroke = strokePx * 0.5f
            val r = h * 0.5f

            rect.set(halfStroke, halfStroke, w - halfStroke, h - halfStroke)
            rimRect.set(strokePx, strokePx, w - strokePx, h - strokePx)

            // 1. Translucent optical glass body (low opacity so Gaussian-blurred artwork glows through)
            bodyPaint.shader = if (isAccentStyle) {
                LinearGradient(
                    0f,
                    0f,
                    w * 0.25f,
                    h,
                    intArrayOf(palette.glassAccentTop, palette.glassAccentMid, palette.glassAccentBot),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP,
                )
            } else {
                LinearGradient(
                    0f,
                    0f,
                    w * 0.25f,
                    h,
                    intArrayOf(palette.glassClearTop, palette.glassClearBot),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRoundRect(rect, r, r, bodyPaint)

            // 2. Curved glass ambient top highlight + opposite-side lens caustic refraction
            val px = touchX * w
            val py = touchY * h
            val ox = (1f - touchX) * w
            val oy = (1f - touchY) * h
            val spotRadius = max(w * 0.42f, h * 1.45f)

            val ambientSpecularAlpha = if (isAccentStyle) 0.24f else 0.34f
            specularPaint.shader = LinearGradient(
                0f,
                0f,
                0f,
                h,
                intArrayOf(
                    withAlpha(0xFFFFFFFF.toInt(), ambientSpecularAlpha),
                    Color.TRANSPARENT,
                    withAlpha(0xFFFFFFFF.toInt(), ambientSpecularAlpha * 0.28f),
                ),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(rect, r, r, specularPaint)

            // Live touch-tracked specular hotspot + opposite-side chromatic lens caustic
            if (glowIntensity > 0.01f) {
                specularPaint.shader = RadialGradient(
                    px,
                    py,
                    spotRadius,
                    intArrayOf(
                        withAlpha(0xFFFFFFFF.toInt(), 0.42f * glowIntensity),
                        withAlpha(0xFFFFFFFF.toInt(), 0.12f * glowIntensity),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.38f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRoundRect(rect, r, r, specularPaint)

                causticPaint.shader = RadialGradient(
                    ox,
                    oy,
                    spotRadius * 1.05f,
                    intArrayOf(
                        withAlpha(palette.glassCaustic, 0.55f * glowIntensity),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRoundRect(rect, r, r, causticPaint)
            }

            // 3. Subtle dark refractive outer hairline (keeps crystal silhouette sharp on bright Day backgrounds)
            if (palette.scheme == ColorScheme.DAY) {
                outerHairlinePaint.strokeWidth = LiquidGlassViewHelper.dp(context, 0.85f)
                outerHairlinePaint.color = palette.glassRimOuter
                canvas.drawRoundRect(rect, r, r, outerHairlinePaint)
            }

            // 4. Anisotropic Fresnel crystal bezel rim (bright top-left specular + chromatic bottom-right bounce)
            rimPaint.strokeWidth = strokePx
            rimPaint.shader = LinearGradient(
                0f,
                0f,
                w,
                h,
                intArrayOf(
                    if (isAccentStyle) palette.glassAccentRim else palette.glassRim,
                    palette.surfaceBorder,
                    palette.glassCaustic,
                ),
                floatArrayOf(0f, 0.46f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(rimRect, r, r, rimPaint)

            // 5. Finger-reactive intense rim flare right next to touch point
            if (glowIntensity > 0.01f) {
                rimPaint.shader = RadialGradient(
                    px,
                    py,
                    max(w * 0.36f, h * 1.25f),
                    intArrayOf(
                        withAlpha(0xFFFFFFFF.toInt(), 0.96f * glowIntensity),
                        withAlpha(0xFFFFFFFF.toInt(), 0.35f * glowIntensity),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRoundRect(rimRect, r, r, rimPaint)
            }

            bodyPaint.shader = null
            specularPaint.shader = null
            causticPaint.shader = null
            rimPaint.shader = null
        }
        super.onDraw(canvas)
    }

    private fun withAlpha(argb: Int, alphaFraction: Float): Int {
        val a = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        return (argb and 0x00FFFFFF) or (a shl 24)
    }
}
