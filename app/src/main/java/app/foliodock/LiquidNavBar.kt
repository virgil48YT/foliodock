package app.foliodock

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Bottom navigation bar for FolioDock 4.0.
 *
 * - Default theme: crisp full-width AMOLED bar with perfectly centered icon + label columns.
 * - Liquid Glass theme: floating translucent capsule dock with an interactive iOS-style
 *   glass lens bubble that smoothly slides, scales up when pressed/held, follows horizontal
 *   dragging across tabs with subtle haptics, and snaps with a gentle overshoot on release.
 */
class LiquidNavBar(
    context: Context,
    private val items: List<NavItem>,
    initialIndex: Int,
    private val onSelect: (Int) -> Unit
) : FrameLayout(context) {
    data class NavItem(val icon: IconKind, val label: String)

    private val density = context.resources.displayMetrics.density
    private val glass = AppTheme.isGlass
    private var selectedIndex = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    private var activeIndex = selectedIndex

    // Floating lens animation state (in tab-index float space: 0f .. items.lastIndex)
    private var lensPos = selectedIndex.toFloat()
    private var lensPress = 0f // 0 = resting pill, 1 = held/dragged expanded glass lens
    private var posAnimator: ValueAnimator? = null
    private var pressAnimator: ValueAnimator? = null

    private var isDragging = false
    private var downX = 0f
    private var downIndex = selectedIndex
    private var lastHapticIndex = selectedIndex

    private val capsuleRect = RectF()
    private val lensRect = RectF()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val lensFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lensRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f * density
    }
    private val lensGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val iconViews = mutableListOf<LineIconView>()
    private val labelViews = mutableListOf<TextView>()

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        val hPad = if (glass) dp(8) else dp(4)
        val vPad = if (glass) dp(6) else dp(4)
        row.setPadding(hPad, vPad, hPad, vPad)

        items.forEachIndexed { i, item ->
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }
            val icon = LineIconView(
                context, item.icon,
                color = tintFor(i),
                sizeDp = 22,
                strokeDp = if (i == selectedIndex) 2.0f else 1.7f
            )
            val label = TextView(context).apply {
                text = item.label
                textSize = 11f
                gravity = Gravity.CENTER
                includeFontPadding = false
                setSingleLine()
                setTextColor(tintFor(i))
                setTypeface(typeface, if (i == selectedIndex) Typeface.BOLD else Typeface.NORMAL)
            }
            iconViews += icon
            labelViews += label
            col.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            })
            col.addView(label, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(4)
            })
            row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun dp(n: Int): Int = (n * density).roundToInt()
    private fun dpf(n: Float): Float = n * density

    private fun tintFor(index: Int): Int {
        return if (index == activeIndex) AppTheme.accentBlue
        else if (glass) Color.rgb(212, 218, 232)
        else AppTheme.muted
    }

    private fun refreshTabTints() {
        iconViews.forEachIndexed { i, icon ->
            icon.setTint(tintFor(i))
        }
        labelViews.forEachIndexed { i, label ->
            val active = i == activeIndex
            label.setTextColor(tintFor(i))
            label.setTypeface(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun animateLensTo(target: Float, overshoot: Boolean = true) {
        posAnimator?.cancel()
        posAnimator = ValueAnimator.ofFloat(lensPos, target).apply {
            duration = if (overshoot) 280L else 120L
            interpolator = if (overshoot) OvershootInterpolator(0.9f) else DecelerateInterpolator()
            addUpdateListener {
                lensPos = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun animatePress(target: Float) {
        pressAnimator?.cancel()
        pressAnimator = ValueAnimator.ofFloat(lensPress, target).apply {
            duration = if (target > lensPress) 160L else 220L
            interpolator = if (target > lensPress) DecelerateInterpolator() else OvershootInterpolator(1.1f)
            addUpdateListener {
                lensPress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun indexFromX(x: Float): Int {
        if (items.isEmpty() || row.width <= 0) return 0
        val innerLeft = row.paddingLeft.toFloat()
        val innerWidth = (row.width - row.paddingLeft - row.paddingRight).coerceAtLeast(1).toFloat()
        val fraction = ((x - innerLeft) / innerWidth).coerceIn(0f, 0.9999f)
        return (fraction * items.size).toInt().coerceIn(0, items.lastIndex)
    }

    private fun floatPosFromX(x: Float): Float {
        if (items.size <= 1 || row.width <= 0) return 0f
        val innerLeft = row.paddingLeft.toFloat()
        val innerWidth = (row.width - row.paddingLeft - row.paddingRight).coerceAtLeast(1).toFloat()
        val tabW = innerWidth / items.size
        val raw = (x - innerLeft - tabW * 0.5f) / tabW
        return raw.coerceIn(0f, items.lastIndex.toFloat())
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (items.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downIndex = indexFromX(event.x)
                lastHapticIndex = downIndex
                isDragging = false
                if (glass) {
                    animatePress(1f)
                    if (downIndex != activeIndex) {
                        activeIndex = downIndex
                        refreshTabTints()
                        animateLensTo(downIndex.toFloat(), overshoot = false)
                    }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > dpf(6f)) isDragging = true
                if (glass) {
                    posAnimator?.cancel()
                    lensPos = floatPosFromX(event.x)
                    val hover = indexFromX(event.x)
                    if (hover != lastHapticIndex) {
                        lastHapticIndex = hover
                        activeIndex = hover
                        refreshTabTints()
                        AppTheme.hapticTick(this)
                    }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val target = if (isDragging) indexFromX(event.x) else downIndex
                activeIndex = target
                selectedIndex = target
                refreshTabTints()
                if (glass) {
                    animatePress(0f)
                    animateLensTo(target.toFloat(), overshoot = true)
                }
                AppTheme.hapticTick(this)
                onSelect(target)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                activeIndex = selectedIndex
                refreshTabTints()
                if (glass) {
                    animatePress(0f)
                    animateLensTo(selectedIndex.toFloat(), overshoot = true)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (!glass) {
            // Default AMOLED bar with crisp top hairline
            bgPaint.color = AppTheme.bottomBarBg
            canvas.drawRect(0f, 0f, w, h, bgPaint)
            borderPaint.color = AppTheme.cardStroke
            canvas.drawLine(0f, dpf(0.5f), w, dpf(0.5f), borderPaint)
            return
        }

        // Liquid Glass floating capsule dock
        val radius = h / 2f
        capsuleRect.set(dpf(0.5f), dpf(0.5f), w - dpf(0.5f), h - dpf(0.5f))

        // Translucent frosted body
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                Color.argb(66, 200, 215, 240),
                Color.argb(40, 24, 30, 44),
                Color.argb(58, 16, 22, 34)
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(capsuleRect, radius, radius, bgPaint)

        // Subtle dark core for text legibility over bright scrolled content
        sheenPaint.color = Color.argb(115, 10, 14, 22)
        canvas.drawRoundRect(capsuleRect, radius, radius, sheenPaint)

        // Interactive sliding Liquid Glass lens bubble
        if (items.isNotEmpty()) {
            val innerLeft = row.paddingLeft.toFloat()
            val innerWidth = (w - row.paddingLeft - row.paddingRight).coerceAtLeast(1f)
            val tabW = innerWidth / items.size
            val expandX = dpf(6f) * lensPress
            val expandY = dpf(4f) * lensPress
            val lLeft = innerLeft + lensPos * tabW - expandX + dpf(2f)
            val lRight = lLeft + tabW + expandX * 2f - dpf(4f)
            val lTop = dpf(5f) - expandY
            val lBottom = h - dpf(5f) + expandY
            val lRadius = (lBottom - lTop) / 2f
            lensRect.set(lLeft, lTop, lRight, lBottom)

            // Subtle blue-white radial glow inside the lens
            val cx = (lLeft + lRight) / 2f
            val cy = (lTop + lBottom) / 2f
            lensGlowPaint.shader = RadialGradient(
                cx, cy - (lBottom - lTop) * 0.25f,
                ((lRight - lLeft) * 0.68f).coerceAtLeast(10f),
                intArrayOf(
                    Color.argb((68 + 38 * lensPress).roundToInt(), 210, 228, 255),
                    Color.argb((26 + 20 * lensPress).roundToInt(), 110, 165, 255),
                    Color.argb(0, 255, 255, 255)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(lensRect, lRadius, lRadius, lensGlowPaint)

            // Glossy translucent lens body
            lensFillPaint.shader = LinearGradient(
                0f, lTop, 0f, lBottom,
                intArrayOf(
                    Color.argb((66 + 44 * lensPress).roundToInt(), 255, 255, 255),
                    Color.argb((22 + 18 * lensPress).roundToInt(), 220, 234, 255),
                    Color.argb((38 + 26 * lensPress).roundToInt(), 255, 255, 255)
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(lensRect, lRadius, lRadius, lensFillPaint)

            // Crisp specular lens rim
            lensRimPaint.shader = LinearGradient(
                0f, lTop, 0f, lBottom,
                intArrayOf(
                    Color.argb((175 + 55 * lensPress).roundToInt(), 255, 255, 255),
                    Color.argb((52 + 30 * lensPress).roundToInt(), 255, 255, 255),
                    Color.argb((120 + 45 * lensPress).roundToInt(), 205, 225, 255)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(lensRect, lRadius, lRadius, lensRimPaint)
        }

        // Outer capsule specular rim (matches Image 2's smooth edge highlight)
        borderPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                Color.argb(145, 255, 255, 255),
                Color.argb(46, 255, 255, 255),
                Color.argb(105, 220, 232, 255)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(capsuleRect, radius, radius, borderPaint)
    }

    override fun onDetachedFromWindow() {
        posAnimator?.cancel()
        pressAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
