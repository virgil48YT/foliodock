package app.foliodock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Shared bottom navigation bar for PDF and Office readers.
 *
 * - Default theme: full-width AMOLED bar (`48dp`) with top hairline.
 * - Liquid Glass theme: floating centered smoky glass stadium pill with real
 *   RenderNode blur (API 31+) + AGSL glass refraction (API 33+) over the live page.
 */
class ReaderNavBar(
    context: Context,
    private val onPrevious: () -> Unit,
    private val onCenter: () -> Unit,
    private val onGrid: () -> Unit,
    private val onNext: () -> Unit
) : FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private val glass = AppTheme.isGlass
    private val backdrop = GlassBackdropRenderer(this)
    private val capsuleRect = RectF()
    private val shadowRect = RectF()

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }

    private val prevIcon = LineIconView(context, IconKind.PREV, AppTheme.ink, sizeDp = 18, strokeDp = 2.0f)
    private val nextIcon = LineIconView(context, IconKind.NEXT, AppTheme.ink, sizeDp = 18, strokeDp = 2.0f)
    private val gridIcon = LineIconView(context, IconKind.GRID, AppTheme.ink, sizeDp = 17, strokeDp = 1.85f)

    private val prevBtn = makeIconBtn(prevIcon, "Previous") { onPrevious() }
    private val nextBtn = makeIconBtn(nextIcon, "Next") { onNext() }
    private val gridBtn = makeIconBtn(gridIcon, "Thumbnail grid") { onGrid() }
    private val counterLabel = TextView(context).apply {
        textSize = 13.5f
        gravity = Gravity.CENTER
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(AppTheme.ink)
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(8), 0, dp(8), 0)
        isClickable = true
        isFocusable = true
        setOnClickListener {
            AppTheme.hapticTick(this)
            onCenter()
        }
    }

    private var shown = true

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        AppTheme.attachPressEffect(counterLabel)

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(if (glass) dp(6) else dp(4), 0, if (glass) dp(6) else dp(4), 0)
            addView(prevBtn, LinearLayout.LayoutParams(dp(44), LayoutParams.MATCH_PARENT))
            addView(counterLabel, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            addView(gridBtn, LinearLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
            addView(nextBtn, LinearLayout.LayoutParams(dp(44), LayoutParams.MATCH_PARENT))
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun dp(n: Int): Int = (n * density).roundToInt()
    private fun dpf(n: Float): Float = n * density

    private fun makeIconBtn(icon: LineIconView, description: String, action: () -> Unit): FrameLayout =
        FrameLayout(context).apply {
            contentDescription = description
            isClickable = true
            isFocusable = true
            addView(icon, LayoutParams(dp(18), dp(18), Gravity.CENTER))
            AppTheme.attachPressEffect(this)
            setOnClickListener {
                if (isEnabled) {
                    AppTheme.hapticTick(this)
                    action()
                }
            }
        }

    fun bindBackdrop(source: View?) {
        if (glass) {
            backdrop.bindSource(source)
            invalidate()
        }
    }

    fun notifyBackdropChanged() {
        if (glass) {
            backdrop.markDirty()
            invalidate()
        }
    }

    fun update(
        label: String,
        canPrev: Boolean,
        canNext: Boolean,
        centerEnabled: Boolean,
        showGrid: Boolean,
        prevDescription: String,
        nextDescription: String,
        centerDescription: String
    ) {
        val disabledTint = if (glass) Color.argb(90, 210, 218, 232) else Color.rgb(80, 80, 88)
        prevBtn.isEnabled = canPrev
        prevBtn.contentDescription = prevDescription
        prevIcon.setTint(if (canPrev) AppTheme.ink else disabledTint)

        nextBtn.isEnabled = canNext
        nextBtn.contentDescription = nextDescription
        nextIcon.setTint(if (canNext) AppTheme.ink else disabledTint)

        counterLabel.isEnabled = centerEnabled
        counterLabel.text = label
        counterLabel.contentDescription = centerDescription
        counterLabel.setTextColor(if (centerEnabled) AppTheme.ink else disabledTint)

        gridBtn.visibility = if (showGrid) View.VISIBLE else View.GONE
        gridBtn.isEnabled = centerEnabled && showGrid
        gridIcon.setTint(if (centerEnabled) AppTheme.accentBlue else disabledTint)
    }

    fun setBarVisible(visible: Boolean, animate: Boolean = true) {
        if (shown == visible && !animate) {
            visibility = if (visible) View.VISIBLE else View.GONE
            return
        }
        shown = visible
        animate().cancel()
        if (!animate) {
            visibility = if (visible) View.VISIBLE else View.GONE
            alpha = if (visible) 1f else 0f
            translationY = if (visible) 0f else dpf(24f)
            return
        }
        if (visible) {
            visibility = View.VISIBLE
            alpha = 0f
            translationY = dpf(22f)
            animate().alpha(1f).translationY(0f)
                .setDuration(200L).setInterpolator(DecelerateInterpolator()).start()
        } else {
            animate().alpha(0f).translationY(dpf(22f))
                .setDuration(170L).setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    if (!shown) visibility = View.GONE
                }.start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (!glass) {
            fillPaint.shader = null
            fillPaint.color = Color.BLACK
            canvas.drawRect(0f, 0f, w, h, fillPaint)
            borderPaint.shader = null
            borderPaint.color = Color.rgb(32, 32, 38)
            canvas.drawLine(0f, dpf(0.5f), w, dpf(0.5f), borderPaint)
            return
        }

        val radius = h * 0.5f
        capsuleRect.set(dpf(0.5f), dpf(0.5f), w - dpf(0.5f), h - dpf(0.5f))

        // Ambient floating shadow
        shadowPaint.color = Color.argb(95, 0, 0, 0)
        shadowRect.set(
            capsuleRect.left + dpf(4f),
            capsuleRect.top + dpf(4f),
            capsuleRect.right - dpf(4f),
            capsuleRect.bottom + dpf(6f)
        )
        canvas.drawRoundRect(shadowRect, radius, radius, shadowPaint)

        // Real GPU blur + subtle AGSL glass refraction over the live rendered document
        backdrop.blurRadius = 28f
        backdrop.lensCenterX = w * 0.5f
        backdrop.lensWidth = w * 0.55f
        backdrop.lensStrength = 0f
        backdrop.lightShift = 0f
        val drewReal = backdrop.drawBackdrop(canvas, capsuleRect, radius)

        if (drewReal) {
            fillPaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    Color.argb(162, 22, 24, 30),
                    Color.argb(176, 14, 16, 22),
                    Color.argb(182, 18, 20, 26)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        } else {
            fillPaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    Color.argb(232, 42, 45, 54),
                    Color.argb(238, 20, 22, 28),
                    Color.argb(240, 26, 29, 36)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(capsuleRect, radius, radius, fillPaint)

        // Crisp specular rim
        borderPaint.shader = LinearGradient(
            0f, capsuleRect.top, 0f, capsuleRect.bottom,
            intArrayOf(
                Color.argb(150, 255, 255, 255),
                Color.argb(34, 255, 255, 255),
                Color.argb(106, 225, 234, 248)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(capsuleRect, radius, radius, borderPaint)
    }
}
