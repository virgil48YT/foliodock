package app.foliodock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Bottom navigation bar for FolioDock 4.2.
 *
 * - Default theme: crisp full-width AMOLED bar with perfectly centered icon + label columns.
 * - Liquid Glass theme: floating capsule dock with real RenderNode blur (API 31+), AGSL
 *   edge refraction & subtle chromatic rim (API 33+), optical icon magnification inside
 *   the draggable lens (all Android versions), damped spring physics, velocity-driven
 *   droplet stretch, edge rubber-banding, shifting specular light, and scroll-to-compact.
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

    // Damped spring state (velocity-aware, smoothly interruptible)
    private val posSpring = SpringValue(selectedIndex.toFloat(), stiffness = 420f, damping = 28f)
    private val pressSpring = SpringValue(0f, stiffness = 480f, damping = 26f)
    private val squishSpring = SpringValue(0f, stiffness = 340f, damping = 22f)
    private val compactSpring = SpringValue(0f, stiffness = 260f, damping = 26f)
    private var lastFrameNs = 0L
    private var frameScheduled = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            frameScheduled = false
            val dt = if (lastFrameNs == 0L) 0.016f else (frameTimeNanos - lastFrameNs) / 1_000_000_000f
            lastFrameNs = frameTimeNanos
            var moving = false
            if (!isDragging) {
                moving = posSpring.step(dt) || moving
            }
            moving = pressSpring.step(dt) || moving
            moving = squishSpring.step(dt) || moving
            moving = compactSpring.step(dt) || moving
            applyCompactTransform()
            invalidate()
            if (moving) scheduleFrame() else lastFrameNs = 0L
        }
    }

    private var isDragging = false
    private var downX = 0f
    private var lastMoveX = 0f
    private var lastMoveTimeMs = 0L
    private var downIndex = selectedIndex
    private var lastHapticIndex = selectedIndex

    private val backdrop = GlassBackdropRenderer(this)
    private val capsuleRect = RectF()
    private val lensRect = RectF()
    private val lensPath = Path()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val lensFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lensInnerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    private val lensRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f * density
    }
    private val lensGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG)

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
                strokeDp = if (i == selectedIndex) 2.05f else 1.7f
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

    /** Gently compact the floating dock while scrolling down; restore when scrolling up. */
    fun setCompact(compact: Boolean) {
        if (!glass) return
        val target = if (compact && !isDragging) 1f else 0f
        if (compactSpring.target != target) {
            compactSpring.target = target
            scheduleFrame()
        }
    }

    private fun applyCompactTransform() {
        if (!glass) return
        val c = compactSpring.value.coerceIn(0f, 1f)
        val s = 1f - 0.055f * c
        scaleX = s
        scaleY = s
        translationY = dpf(8f) * c
    }

    private fun scheduleFrame() {
        if (!frameScheduled && isAttachedToWindow) {
            frameScheduled = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    private fun dp(n: Int): Int = (n * density).roundToInt()
    private fun dpf(n: Float): Float = n * density

    private fun tintFor(index: Int): Int = when {
        index == activeIndex -> AppTheme.accentBlue
        glass -> Color.rgb(218, 224, 238)
        else -> AppTheme.muted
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

    private fun indexFromX(x: Float): Int {
        if (items.isEmpty() || row.width <= 0) return 0
        val innerLeft = row.paddingLeft.toFloat()
        val innerWidth = (row.width - row.paddingLeft - row.paddingRight).coerceAtLeast(1).toFloat()
        val fraction = ((x - innerLeft) / innerWidth).coerceIn(0f, 0.9999f)
        return (fraction * items.size).toInt().coerceIn(0, items.lastIndex)
    }

    /** Continuous tab position with smooth rubber-band resistance beyond the first/last tab. */
    private fun rubberPosFromX(x: Float): Float {
        if (items.size <= 1 || row.width <= 0) return 0f
        val innerLeft = row.paddingLeft.toFloat()
        val innerWidth = (row.width - row.paddingLeft - row.paddingRight).coerceAtLeast(1).toFloat()
        val tabW = innerWidth / items.size
        val raw = (x - innerLeft - tabW * 0.5f) / tabW
        val max = items.lastIndex.toFloat()
        return when {
            raw < 0f -> {
                val over = -raw
                -(over * 0.22f) / (1f + over * 0.55f)
            }
            raw > max -> {
                val over = raw - max
                max + (over * 0.22f) / (1f + over * 0.55f)
            }
            else -> raw
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (items.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                lastMoveX = event.x
                lastMoveTimeMs = event.eventTime
                downIndex = indexFromX(event.x)
                lastHapticIndex = downIndex
                isDragging = false
                if (glass) {
                    compactSpring.target = 0f
                    pressSpring.target = 1f
                    if (downIndex != activeIndex) {
                        activeIndex = downIndex
                        refreshTabTints()
                        posSpring.target = downIndex.toFloat()
                    }
                    scheduleFrame()
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val moved = abs(event.x - downX)
                if (moved > dpf(6f)) isDragging = true
                if (glass && isDragging) {
                    val nowMs = event.eventTime
                    val dtSec = ((nowMs - lastMoveTimeMs).coerceAtLeast(4L)) / 1000f
                    val dx = event.x - lastMoveX
                    lastMoveX = event.x
                    lastMoveTimeMs = nowMs

                    val tabW = ((row.width - row.paddingLeft - row.paddingRight) / items.size.coerceAtLeast(1)).coerceAtLeast(1)
                    val velTabs = ((dx / tabW) / dtSec).coerceIn(-12f, 12f)
                    // Volume-preserving horizontal stretch proportional to drag speed
                    squishSpring.target = min(abs(velTabs) * 0.14f, 0.34f)
                    posSpring.velocity = velTabs * 0.25f
                    posSpring.value = rubberPosFromX(event.x)
                    posSpring.target = posSpring.value

                    val hover = indexFromX(event.x)
                    if (hover != lastHapticIndex) {
                        lastHapticIndex = hover
                        activeIndex = hover
                        refreshTabTints()
                        AppTheme.hapticTick(this)
                    }
                    scheduleFrame()
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val target = if (isDragging) indexFromX(event.x) else downIndex
                isDragging = false
                activeIndex = target
                selectedIndex = target
                refreshTabTints()
                if (glass) {
                    pressSpring.target = 0f
                    squishSpring.target = 0f
                    posSpring.target = target.toFloat()
                    scheduleFrame()
                }
                AppTheme.hapticTick(this)
                onSelect(target)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                activeIndex = selectedIndex
                refreshTabTints()
                if (glass) {
                    pressSpring.target = 0f
                    squishSpring.target = 0f
                    posSpring.target = selectedIndex.toFloat()
                    scheduleFrame()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun computeLensBounds(w: Float, h: Float) {
        val innerLeft = row.paddingLeft.toFloat()
        val innerWidth = (w - row.paddingLeft - row.paddingRight).coerceAtLeast(1f)
        val tabW = innerWidth / items.size.coerceAtLeast(1)
        val press = pressSpring.value.coerceIn(-0.15f, 1.3f)
        val squish = squishSpring.value.coerceIn(0f, 0.45f)

        val expandX = dpf(7f) * press + tabW * 0.16f * squish
        val expandY = dpf(4.5f) * press - dpf(4.5f) * squish
        val center = innerLeft + (posSpring.value + 0.5f) * tabW
        val halfW = tabW * 0.5f + expandX - dpf(2f)
        val lTop = (dpf(5f) - expandY).coerceAtLeast(dpf(1f))
        val lBottom = (h - dpf(5f) + expandY).coerceAtMost(h - dpf(1f))
        lensRect.set(center - halfW, lTop, center + halfW, lBottom)
        val lRadius = ((lBottom - lTop) * 0.5f).coerceAtLeast(1f)
        lensPath.reset()
        lensPath.addRoundRect(lensRect, lRadius, lRadius, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (!glass) {
            bgPaint.shader = null
            bgPaint.color = AppTheme.bottomBarBg
            canvas.drawRect(0f, 0f, w, h, bgPaint)
            borderPaint.shader = null
            borderPaint.color = AppTheme.cardStroke
            canvas.drawLine(0f, dpf(0.5f), w, dpf(0.5f), borderPaint)
            return
        }

        val radius = h * 0.5f
        capsuleRect.set(dpf(0.5f), dpf(0.5f), w - dpf(0.5f), h - dpf(0.5f))
        computeLensBounds(w, h)

        val lightShift = ((lensRect.centerX() / w.coerceAtLeast(1f)) - 0.5f) * 2f

        // Soft ambient drop shadow beneath floating dock
        shadowPaint.color = Color.argb(65, 0, 0, 0)
        val sh = RectF(capsuleRect.left + dpf(4f), capsuleRect.top + dpf(4f), capsuleRect.right - dpf(4f), capsuleRect.bottom + dpf(5f))
        canvas.drawRoundRect(sh, radius, radius, shadowPaint)

        // Real RenderNode blur + AGSL lens refraction (API 31+ / 33+)
        backdrop.blurRadius = 28f
        backdrop.lensCenterX = lensRect.centerX()
        backdrop.lensWidth = lensRect.width()
        backdrop.lensStrength = (0.35f + 0.65f * pressSpring.value.coerceIn(0f, 1.2f))
        backdrop.lightShift = lightShift
        val drewRealBackdrop = backdrop.drawBackdrop(canvas, capsuleRect, radius)

        if (drewRealBackdrop) {
            // Very delicate dark veil to guarantee crisp white/blue legibility over bright cards
            sheenPaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    Color.argb(48, 200, 218, 248),
                    Color.argb(92, 10, 14, 24),
                    Color.argb(62, 18, 26, 42)
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(capsuleRect, radius, radius, sheenPaint)
        } else {
            // Fallback layered translucent glass for Android 8–11
            bgPaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    Color.argb(76, 195, 212, 240),
                    Color.argb(44, 24, 30, 44),
                    Color.argb(62, 16, 22, 34)
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(capsuleRect, radius, radius, bgPaint)
            sheenPaint.shader = null
            sheenPaint.color = Color.argb(120, 10, 14, 22)
            canvas.drawRoundRect(capsuleRect, radius, radius, sheenPaint)
        }

        // Translucent draggable Liquid Glass lens body (behind icons)
        if (items.isNotEmpty()) {
            val press = pressSpring.value.coerceIn(0f, 1.3f)
            val lRadius = (lensRect.height() * 0.5f).coerceAtLeast(1f)
            val cx = lensRect.centerX()
            val cy = lensRect.centerY()

            lensGlowPaint.shader = RadialGradient(
                cx, cy - lensRect.height() * 0.28f,
                (lensRect.width() * 0.72f).coerceAtLeast(10f),
                intArrayOf(
                    Color.argb((66 + 44 * press).roundToInt(), 212, 232, 255),
                    Color.argb((26 + 24 * press).roundToInt(), 96, 160, 255),
                    Color.argb(0, 255, 255, 255)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(lensRect, lRadius, lRadius, lensGlowPaint)

            lensFillPaint.shader = LinearGradient(
                0f, lensRect.top, 0f, lensRect.bottom,
                intArrayOf(
                    Color.argb((64 + 48 * press).roundToInt(), 255, 255, 255),
                    Color.argb((20 + 22 * press).roundToInt(), 215, 232, 255),
                    Color.argb((38 + 30 * press).roundToInt(), 245, 250, 255)
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(lensRect, lRadius, lRadius, lensFillPaint)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (!glass || items.isEmpty() || width <= 0 || height <= 0) {
            super.dispatchDraw(canvas)
            return
        }

        val w = width.toFloat()
        val h = height.toFloat()
        val radius = h * 0.5f
        val press = pressSpring.value.coerceIn(0f, 1.3f)
        val lRadius = (lensRect.height() * 0.5f).coerceAtLeast(1f)
        val cx = lensRect.centerX()
        val cy = lensRect.centerY()

        // 1. Draw base icon/label row OUTSIDE the lens so magnified pass has zero ghosting
        val saveBase = canvas.save()
        canvas.clipOutPath(lensPath)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(saveBase)

        // 2. Optical magnification pass INSIDE the Liquid Glass lens bubble (API 26+)
        val magScale = 1.07f + 0.08f * press
        val saveMag = canvas.save()
        canvas.clipPath(lensPath)
        canvas.scale(magScale, magScale, cx, cy)
        row.draw(canvas)
        canvas.restoreToCount(saveMag)

        // 3. Soft inner edge shadow opposite the top light edge (gives true 3D thickness)
        lensInnerShadowPaint.shader = LinearGradient(
            0f, lensRect.top, 0f, lensRect.bottom,
            intArrayOf(
                Color.argb(0, 0, 0, 0),
                Color.argb((36 + 22 * press).roundToInt(), 0, 0, 0)
            ),
            floatArrayOf(0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(
            RectF(lensRect.left + dpf(1f), lensRect.top + dpf(1f), lensRect.right - dpf(1f), lensRect.bottom - dpf(1f)),
            lRadius, lRadius, lensInnerShadowPaint
        )

        // 4. Crisp specular lens rim wrapping over magnified icons
        lensRimPaint.shader = LinearGradient(
            0f, lensRect.top, 0f, lensRect.bottom,
            intArrayOf(
                Color.argb((195 + 55 * press).coerceAtMost(255f).roundToInt(), 255, 255, 255),
                Color.argb((52 + 34 * press).roundToInt(), 255, 255, 255),
                Color.argb((132 + 48 * press).roundToInt(), 205, 226, 255)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(lensRect, lRadius, lRadius, lensRimPaint)

        // 5. Outer capsule specular rim + subtle shifting light glint along top curve
        borderPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                Color.argb(155, 255, 255, 255),
                Color.argb(44, 255, 255, 255),
                Color.argb(112, 215, 230, 255)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(capsuleRect, radius, radius, borderPaint)

        val glintX = cx.coerceIn(radius, w - radius)
        glintPaint.shader = RadialGradient(
            glintX, dpf(1f), dpf(54f),
            intArrayOf(Color.argb(120, 255, 255, 255), Color.argb(0, 255, 255, 255)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawLine(
            (glintX - dpf(48f)).coerceAtLeast(radius * 0.6f), dpf(1f),
            (glintX + dpf(48f)).coerceAtMost(w - radius * 0.6f), dpf(1f),
            glintPaint.apply { strokeWidth = dpf(1.4f); strokeCap = Paint.Cap.ROUND }
        )
    }

    override fun onDetachedFromWindow() {
        if (frameScheduled) {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
            frameScheduled = false
        }
        super.onDetachedFromWindow()
    }
}
