package app.foliodock

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.roundToInt

enum class ThemeMode(val id: String, val label: String, val subtitle: String) {
    DEFAULT("default", "Default", "Pure #000000 AMOLED with clean monochrome cards"),
    LIQUID_GLASS("liquid_glass", "Liquid Glass", "Subtle translucent layers with specular highlights");

    companion object {
        fun fromId(id: String?): ThemeMode = when (id) {
            "liquid_glass" -> LIQUID_GLASS
            else -> DEFAULT
        }
    }
}

enum class AccentColor(val id: String, val label: String, val defaultColor: Int, val glassColor: Int) {
    BLUE("blue", "iOS Blue", Color.rgb(96, 160, 255), Color.rgb(18, 168, 255)),
    WHITE("white", "Pure White", Color.rgb(245, 245, 248), Color.rgb(255, 255, 255)),
    MINT("mint", "Mint", Color.rgb(66, 214, 164), Color.rgb(48, 224, 174)),
    AMBER("amber", "Amber", Color.rgb(255, 190, 72), Color.rgb(255, 196, 62)),
    CORAL("coral", "Coral", Color.rgb(255, 118, 110), Color.rgb(255, 110, 102));

    companion object {
        fun fromId(id: String?): AccentColor = values().firstOrNull { it.id == id } ?: BLUE
    }
}

/**
 * Refined design tokens & drawables for FolioDock 4.4.
 * Zero external dependencies; renders crisp at any DPI on Android 8.0+.
 */
object AppTheme {
    var mode: ThemeMode = ThemeMode.DEFAULT
    var accent: AccentColor = AccentColor.BLUE

    val isGlass: Boolean get() = mode == ThemeMode.LIQUID_GLASS

    val background: Int get() = if (isGlass) Color.rgb(7, 9, 14) else Color.BLACK
    val headerBg: Int get() = if (isGlass) Color.argb(195, 10, 13, 20) else Color.BLACK
    val cardFill: Int get() = if (isGlass) Color.argb(18, 255, 255, 255) else Color.rgb(13, 13, 16)
    val cardFillBottom: Int get() = if (isGlass) Color.argb(9, 255, 255, 255) else Color.rgb(11, 11, 13)
    val cardStroke: Int get() = if (isGlass) Color.argb(38, 255, 255, 255) else Color.rgb(34, 34, 40)
    val cardStrokeTop: Int get() = if (isGlass) Color.argb(58, 255, 255, 255) else Color.rgb(42, 42, 50)
    val divider: Int get() = if (isGlass) Color.argb(26, 255, 255, 255) else Color.rgb(28, 28, 34)
    val ink: Int get() = Color.rgb(245, 245, 248)
    val muted: Int get() = if (isGlass) Color.rgb(162, 168, 180) else Color.rgb(148, 148, 158)
    val sectionLabel: Int get() = if (isGlass) Color.rgb(142, 156, 178) else Color.rgb(122, 132, 148)
    val accentBlue: Int get() = if (isGlass) accent.glassColor else accent.defaultColor
    val pillActiveBg: Int get() = if (isGlass) Color.argb(235, 245, 248, 255) else Color.WHITE
    val pillActiveInk: Int get() = Color.BLACK
    val pillBg: Int get() = if (isGlass) Color.argb(20, 255, 255, 255) else Color.rgb(15, 15, 18)
    val pillStroke: Int get() = if (isGlass) Color.argb(42, 255, 255, 255) else Color.rgb(44, 44, 52)
    val bottomBarBg: Int get() = if (isGlass) Color.argb(210, 12, 15, 22) else Color.rgb(10, 10, 12)
    val scrim: Int get() = if (isGlass) Color.argb(175, 4, 6, 11) else Color.argb(215, 0, 0, 0)

    fun dp(ctx: Context, value: Int): Int = (value * ctx.resources.displayMetrics.density).roundToInt()
    fun dpf(ctx: Context, value: Float): Float = value * ctx.resources.displayMetrics.density

    /** Screen backdrop: pure black in Default, calm obsidian ambient-orb canvas in Liquid Glass. */
    fun screenBackground(): Drawable = if (isGlass) {
        AmbientGlassDrawable()
    } else {
        GradientDrawable().apply { setColor(Color.BLACK) }
    }

    /** Sleek grouped settings card or document row card with subtle specular top edge in Glass mode. */
    fun card(ctx: Context, radiusDp: Int = 16): Drawable {
        val r = dpf(ctx, radiusDp.toFloat())
        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(cardFill, cardFillBottom)
        ).apply {
            cornerRadius = r
            setStroke(dp(ctx, 1), cardStroke)
        }
        if (!isGlass) return base
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(24, 255, 255, 255), Color.argb(0, 255, 255, 255))
        ).apply {
            cornerRadius = r
            setStroke(dp(ctx, 1), cardStrokeTop)
        }
        return LayerDrawable(arrayOf(base, sheen)).apply {
            setLayerInset(1, 0, 0, 0, dp(ctx, 1))
        }
    }

    /** Rounded pill container for search bar, chips, buttons, and status badges. */
    fun pill(ctx: Context, active: Boolean = false, radiusDp: Int = 24): Drawable {
        val r = dpf(ctx, radiusDp.toFloat())
        if (active) {
            return GradientDrawable().apply {
                setColor(pillActiveBg)
                cornerRadius = r
            }
        }
        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            if (isGlass) intArrayOf(Color.argb(26, 255, 255, 255), Color.argb(12, 255, 255, 255))
            else intArrayOf(pillBg, pillBg)
        ).apply {
            cornerRadius = r
            setStroke(dp(ctx, 1), pillStroke)
        }
        return base
    }

    /** Subtle status badge pill below "Your documents". */
    fun statusBadge(ctx: Context): Drawable = GradientDrawable().apply {
        setColor(if (isGlass) Color.argb(18, 255, 255, 255) else Color.rgb(22, 22, 26))
        cornerRadius = dpf(ctx, 12f)
        if (isGlass) setStroke(dp(ctx, 1), Color.argb(28, 255, 255, 255))
    }

    /** Frosted bottom bar surface with crisp top hairline border. */
    fun bottomBar(ctx: Context): Drawable {
        val bg = GradientDrawable().apply { setColor(bottomBarBg) }
        val line = GradientDrawable().apply { setColor(cardStroke) }
        return LayerDrawable(arrayOf(bg, line)).apply {
            setLayerGravity(1, android.view.Gravity.TOP)
            setLayerHeight(1, dp(ctx, 1))
        }
    }

    /** Sheet background used by the Reader 3-dot overlay panel. */
    fun sheetBackground(ctx: Context): Drawable = if (isGlass) {
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(238, 16, 20, 30),
                Color.argb(242, 10, 13, 20)
            )
        ).apply {
            val r = dpf(ctx, 24f)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setStroke(dp(ctx, 1), Color.argb(46, 255, 255, 255))
        }
    } else {
        GradientDrawable().apply {
            setColor(Color.BLACK)
            val r = dpf(ctx, 20f)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setStroke(dp(ctx, 1), Color.rgb(30, 30, 36))
        }
    }

    /** Subtle tactile tick for switches, tabs, bookmarks, and pins. */
    fun hapticTick(view: View?) {
        view?.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= 21) HapticFeedbackConstants.CLOCK_TICK
            else HapticFeedbackConstants.VIRTUAL_KEY
        )
    }

    /** Apply hardware frosted blur behind modal sheets on Android 12+ in Liquid Glass mode. */
    fun setBackdropBlur(view: View?, enabled: Boolean) {
        if (view == null || Build.VERSION.SDK_INT < 31) return
        view.setRenderEffect(
            if (enabled && isGlass) RenderEffect.createBlurEffect(22f, 22f, Shader.TileMode.CLAMP)
            else null
        )
    }

    /** Smooth iOS-inspired subtle scale press feedback. */
    fun attachPressEffect(view: View) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(0.97f).scaleY(0.97f).alpha(0.88f)
                        .setDuration(90L).setInterpolator(DecelerateInterpolator()).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).alpha(1f)
                        .setDuration(160L).setInterpolator(DecelerateInterpolator()).start()
                }
            }
            false
        }
    }
}

/**
 * Smooth iOS-style animated toggle switch matching Photo 1.
 * Crisp white thumb with smooth sliding transition in both AMOLED & Liquid Glass modes.
 */
class GlassSwitch(context: Context, initial: Boolean = false) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val trackRect = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val thumbRect = RectF()
    private var progress = if (initial) 1f else 0f
    private var pressScale = 0f
    private var animator: ValueAnimator? = null
    private var pressAnim: ValueAnimator? = null

    var isChecked: Boolean = initial
        private set

    fun setPressedVisual(pressed: Boolean) {
        val target = if (pressed) 1f else 0f
        pressAnim?.cancel()
        pressAnim = ValueAnimator.ofFloat(pressScale, target).apply {
            duration = if (pressed) 120L else 190L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                pressScale = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun setChecked(checked: Boolean, animate: Boolean = true) {
        if (isChecked == checked && animator == null) return
        isChecked = checked
        val target = if (checked) 1f else 0f
        animator?.cancel()
        if (!animate) {
            progress = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = 190L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension((46f * density).roundToInt(), (26f * density).roundToInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f
        val pad = 1f * density
        trackRect.set(pad, pad, w - pad, h - pad)

        // Blend track color smoothly from subtle dark/glass to chosen accent
        val offColor = if (AppTheme.isGlass) Color.argb(46, 255, 255, 255) else Color.rgb(34, 34, 40)
        val isWhiteAccent = AppTheme.accent == AccentColor.WHITE
        val onColor = if (isWhiteAccent) {
            if (AppTheme.isGlass) Color.argb(235, 238, 242, 248) else Color.rgb(235, 235, 240)
        } else {
            AppTheme.accentBlue
        }
        trackPaint.color = blendColor(offColor, onColor, progress)
        if (AppTheme.isGlass && progress > 0.5f && isWhiteAccent) {
            trackPaint.shader = LinearGradient(0f, 0f, 0f, h, Color.WHITE, Color.rgb(218, 228, 245), Shader.TileMode.CLAMP)
        } else {
            trackPaint.shader = null
        }
        canvas.drawRoundRect(trackRect, r, r, trackPaint)

        strokePaint.color = blendColor(
            if (AppTheme.isGlass) Color.argb(72, 255, 255, 255) else Color.rgb(66, 66, 76),
            Color.argb(0, 255, 255, 255),
            progress
        )
        canvas.drawRoundRect(trackRect, r, r, strokePaint)

        val thumbR = (h - 6f * density) / 2f
        val startX = 3f * density + thumbR
        val endX = w - 3f * density - thumbR
        val cx = startX + (endX - startX) * progress
        val cy = h / 2f
        val stretchX = thumbR + 4.5f * density * pressScale
        val stretchY = thumbR + 1.5f * density * pressScale
        thumbRect.set(cx - stretchX, cy - stretchY, cx + stretchX, cy + stretchY)
        if (AppTheme.isGlass && pressScale > 0.05f) {
            // iOS 26 liquid lens pill while pressed/toggling
            thumbPaint.color = blendColor(
                Color.rgb(218, 224, 236),
                Color.argb(185, 240, 246, 255),
                pressScale
            )
            thumbRimPaint.color = Color.argb((190 * pressScale).roundToInt(), 255, 255, 255)
            canvas.drawRoundRect(thumbRect, stretchY, stretchY, thumbPaint)
            canvas.drawRoundRect(thumbRect, stretchY, stretchY, thumbRimPaint)
        } else {
            val activeThumb = if (isWhiteAccent) Color.rgb(18, 20, 26) else Color.WHITE
            thumbPaint.color = blendColor(Color.rgb(210, 212, 220), activeThumb, progress)
            canvas.drawRoundRect(thumbRect, stretchY, stretchY, thumbPaint)
        }
    }

    private fun blendColor(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        return Color.argb(
            (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * k).roundToInt(),
            (Color.red(a) + (Color.red(b) - Color.red(a)) * k).roundToInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * k).roundToInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).roundToInt()
        )
    }
}
