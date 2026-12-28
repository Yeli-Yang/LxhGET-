package cn.yeliyang.lxhwallpaper.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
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
import kotlin.math.roundToInt

/**
 * Genuine custom-drawn Apple Liquid Glass capsule button for Android with zero-allocation
 * `onDraw()`: static linear gradients are cached on size/style changes and dynamic radial
 * spotlights reuse pre-allocated unit-circle shaders transformed via [Matrix.setLocalMatrix].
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
    private val shaderMatrix = Matrix()

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ambientSpecularPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val causticPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val rimFlarePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val outerHairlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    // Cached static shaders (rebuilt only on size or style change)
    private var cachedWidth: Int = 0
    private var cachedHeight: Int = 0
    private var shadersDirty: Boolean = true
    private var strokePx: Float = 0f
    private var hairlinePx: Float = 0f

    // Pre-allocated unit-circle radial shaders transformed in-place without JNI allocation
    private val spotShader = RadialGradient(
        0f,
        0f,
        1f,
        intArrayOf(
            withAlpha(0xFFFFFFFF.toInt(), 0.42f),
            withAlpha(0xFFFFFFFF.toInt(), 0.12f),
            Color.TRANSPARENT,
        ),
        floatArrayOf(0f, 0.38f, 1f),
        Shader.TileMode.CLAMP,
    )
    private var causticShader: RadialGradient? = null
    private val rimFlareShader = RadialGradient(
        0f,
        0f,
        1f,
        intArrayOf(
            withAlpha(0xFFFFFFFF.toInt(), 0.96f),
            withAlpha(0xFFFFFFFF.toInt(), 0.35f),
            Color.TRANSPARENT,
        ),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP,
    )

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
        strokePx = LiquidGlassViewHelper.dp(context, 1.35f)
        hairlinePx = LiquidGlassViewHelper.dp(context, 0.85f)
        spotPaint.shader = spotShader
        rimFlarePaint.shader = rimFlareShader
        rebuildCausticShader()
    }

    fun applyLiquidStyle(newPalette: AppPalette, accent: Boolean) {
        val styleChanged = newPalette != palette || accent != isAccentStyle
        palette = newPalette
        isAccentStyle = accent
        setTextColor(if (accent) newPalette.accentFg else newPalette.ink)
        if (accent) {
            setShadowLayer(LiquidGlassViewHelper.dp(context, 2f), 0f, LiquidGlassViewHelper.dp(context, 0.7f), 0x38000000)
        } else {
            setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
        if (styleChanged) {
            shadersDirty = true
            rebuildCausticShader()
        }
        invalidate()
    }

    private fun rebuildCausticShader() {
        causticShader = RadialGradient(
            0f,
            0f,
            1f,
            intArrayOf(
                withAlpha(palette.glassCaustic, 0.55f),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        causticPaint.shader = causticShader
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != cachedWidth || h != cachedHeight) {
            cachedWidth = w
            cachedHeight = h
            shadersDirty = true
        }
    }

    private fun ensureStaticShaders(w: Float, h: Float) {
        if (!shadersDirty) return
        shadersDirty = false

        val halfStroke = strokePx * 0.5f
        rect.set(halfStroke, halfStroke, w - halfStroke, h - halfStroke)
        rimRect.set(strokePx, strokePx, w - strokePx, h - strokePx)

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

        val ambientSpecularAlpha = if (isAccentStyle) 0.24f else 0.34f
        ambientSpecularPaint.shader = LinearGradient(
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

        outerHairlinePaint.strokeWidth = hairlinePx
        outerHairlinePaint.color = palette.glassRimOuter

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
        rimFlarePaint.strokeWidth = strokePx
    }

    private fun animateGlowTo(target: Float, durationMs: Long) {
        glowAnimator?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            glowIntensity = target
            invalidate()
            return
        }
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

    override fun onDetachedFromWindow() {
        glowAnimator?.cancel()
        glowAnimator = null
        super.onDetachedFromWindow()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return super.onTouchEvent(event)
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val animEnabled = ValueAnimator.areAnimatorsEnabled()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchX = (event.x / w).coerceIn(0f, 1f)
                touchY = (event.y / h).coerceIn(0f, 1f)
                animateGlowTo(1f, 110L)
                if (animEnabled) {
                    animate()
                        .scaleX(0.962f)
                        .scaleY(0.962f)
                        .setDuration(85L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                touchX = (event.x / w).coerceIn(0f, 1f)
                touchY = (event.y / h).coerceIn(0f, 1f)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                animateGlowTo(0f, 280L)
                if (animEnabled) {
                    animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200L)
                        .setInterpolator(OvershootInterpolator(1.25f))
                        .start()
                } else {
                    scaleX = 1f
                    scaleY = 1f
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w > 0f && h > 0f) {
            ensureStaticShaders(w, h)
            val r = h * 0.5f

            // 1. Translucent optical glass body
            canvas.drawRoundRect(rect, r, r, bodyPaint)

            // 2. Curved glass ambient top highlight
            canvas.drawRoundRect(rect, r, r, ambientSpecularPaint)

            // Live touch-tracked specular hotspot + opposite-side chromatic lens caustic (zero alloc)
            val glow = glowIntensity
            if (glow > 0.01f) {
                val alphaInt = (glow.coerceIn(0f, 1f) * 255f).roundToInt()
                val px = touchX * w
                val py = touchY * h
                val ox = (1f - touchX) * w
                val oy = (1f - touchY) * h
                val spotRadius = max(w * 0.42f, h * 1.45f)

                shaderMatrix.setScale(spotRadius, spotRadius)
                shaderMatrix.postTranslate(px, py)
                spotShader.setLocalMatrix(shaderMatrix)
                spotPaint.alpha = alphaInt
                canvas.drawRoundRect(rect, r, r, spotPaint)

                causticShader?.let { cs ->
                    val causticRadius = spotRadius * 1.05f
                    shaderMatrix.setScale(causticRadius, causticRadius)
                    shaderMatrix.postTranslate(ox, oy)
                    cs.setLocalMatrix(shaderMatrix)
                    causticPaint.alpha = alphaInt
                    canvas.drawRoundRect(rect, r, r, causticPaint)
                }
            }

            // 3. Subtle dark refractive outer hairline on bright Day backgrounds
            if (palette.scheme == ColorScheme.DAY) {
                canvas.drawRoundRect(rect, r, r, outerHairlinePaint)
            }

            // 4. Anisotropic Fresnel crystal bezel rim
            canvas.drawRoundRect(rimRect, r, r, rimPaint)

            // 5. Finger-reactive intense rim flare right next to touch point (zero alloc)
            if (glow > 0.01f) {
                val px = touchX * w
                val py = touchY * h
                val flareRadius = max(w * 0.36f, h * 1.25f)
                shaderMatrix.setScale(flareRadius, flareRadius)
                shaderMatrix.postTranslate(px, py)
                rimFlareShader.setLocalMatrix(shaderMatrix)
                rimFlarePaint.alpha = (glow.coerceIn(0f, 1f) * 255f).roundToInt()
                canvas.drawRoundRect(rimRect, r, r, rimFlarePaint)
            }
        }
        super.onDraw(canvas)
    }

    private fun withAlpha(argb: Int, alphaFraction: Float): Int {
        val a = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        return (argb and 0x00FFFFFF) or (a shl 24)
    }
}
