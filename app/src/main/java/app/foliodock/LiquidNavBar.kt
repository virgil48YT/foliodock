package app.foliodock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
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
 * Bottom navigation pill for FolioDock 4.3.
 *
 * - Default theme: clean full-width AMOLED bar with perfectly centered tabs.
 * - Liquid Glass theme: matches the iOS 26 Photos dark-mode floating stadium pill:
 *   • Frosted charcoal translucent outer capsule with crisp specular edge rim
 *   • Darker recessed smoky oval pill behind the active tab at rest
 *   • Crisp white inactive icons/labels + electric iOS sky-blue active icon/label
 *   • On hold/drag, the bubble expands outside the capsule bounds, turns crystal clear,
 *     dynamically masks icons/letters (blue inside the lens, white outside!), magnifies
 *     content inside, and on Android 13+ runs a real AGSL Snell refraction + 5-band
 *     chromatic prism dispersion shader over the live backdrop, capsule rim, and tabs.
 *   • Velocity-aware damped spring physics, droplet stretch, rubber-band edges, and
 *     scroll-to-compact chrome.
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
    private val posSpring = SpringValue(selectedIndex.toFloat(), stiffness = 400f, damping = 27f)
    private val pressSpring = SpringValue(0f, stiffness = 440f, damping = 24f)
    private val squishSpring = SpringValue(0f, stiffness = 320f, damping = 22f)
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
    private val prismLens = PrismLensRenderer()

    private val capsuleRect = RectF()
    private val lensRect = RectF()
    private val lensPath = Path()
    private val shadowRect = RectF()

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val capsuleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val capsuleRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val lensFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lensRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f * density
    }
    private val lensInnerShadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f * density
    }
    private val prismFallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }

    private val defaultIcons = mutableListOf<LineIconView>()
    private val defaultLabels = mutableListOf<TextView>()

    // Base row: white in Liquid Glass mode, or per-tab tinted in Default mode
    private val baseRow = buildRow(
        forcedColor = if (glass) Color.rgb(245, 246, 248) else null,
        filled = glass,
        collectRefs = !glass
    )
    // Secondary electric iOS sky-blue row masked strictly inside the lens in Liquid Glass mode
    private val blueRow: LinearLayout? = if (glass) {
        buildRow(
            forcedColor = AppTheme.accentBlue,
            filled = true,
            collectRefs = false
        )
    } else null

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        addView(baseRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        if (blueRow != null) {
            addView(blueRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
    }

    private fun buildRow(forcedColor: Int?, filled: Boolean, collectRefs: Boolean): LinearLayout {
        val hPad = if (glass) dp(6) else dp(4)
        val vPad = if (glass) dp(5) else dp(4)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(hPad, vPad, hPad, vPad)
            items.forEachIndexed { i, item ->
                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                }
                val tint = forcedColor ?: if (i == activeIndex) AppTheme.accentBlue else AppTheme.muted
                val icon = LineIconView(
                    context, item.icon,
                    color = tint,
                    sizeDp = if (glass) 23 else 22,
                    strokeDp = if (i == activeIndex) 2.0f else 1.7f,
                    filled = filled
                )
                val label = TextView(context).apply {
                    text = item.label
                    textSize = if (glass) 11f else 11f
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setSingleLine()
                    setTextColor(tint)
                    setTypeface(Typeface.DEFAULT, if (filled || i == activeIndex) Typeface.BOLD else Typeface.NORMAL)
                }
                if (collectRefs) {
                    defaultIcons += icon
                    defaultLabels += label
                }
                col.addView(icon, LinearLayout.LayoutParams(dp(if (glass) 23 else 22), dp(if (glass) 23 else 22)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                })
                col.addView(label, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = dp(3)
                })
                addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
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

    /** Programmatically move the active tab (e.g. Back button) with smooth spring motion. */
    fun setSelectedIndex(index: Int, animate: Boolean = true) {
        val clamped = index.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        selectedIndex = clamped
        activeIndex = clamped
        if (!glass) {
            refreshDefaultTints()
            invalidate()
            return
        }
        if (animate) {
            posSpring.target = clamped.toFloat()
            scheduleFrame()
        } else {
            posSpring.snapTo(clamped.toFloat())
            invalidate()
        }
    }

    /** Gently compact the floating pill while scrolling down; restore on scroll up. */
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

    private fun refreshDefaultTints() {
        defaultIcons.forEachIndexed { i, icon ->
            icon.setTint(if (i == activeIndex) AppTheme.accentBlue else AppTheme.muted)
        }
        defaultLabels.forEachIndexed { i, label ->
            val active = i == activeIndex
            label.setTextColor(if (active) AppTheme.accentBlue else AppTheme.muted)
            label.setTypeface(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun indexFromX(x: Float): Int {
        if (items.isEmpty() || baseRow.width <= 0) return 0
        val innerLeft = baseRow.paddingLeft.toFloat()
        val innerWidth = (baseRow.width - baseRow.paddingLeft - baseRow.paddingRight).coerceAtLeast(1).toFloat()
        val fraction = ((x - innerLeft) / innerWidth).coerceIn(0f, 0.9999f)
        return (fraction * items.size).toInt().coerceIn(0, items.lastIndex)
    }

    /** Continuous tab position with smooth rubber-band resistance beyond the outer tabs. */
    private fun rubberPosFromX(x: Float): Float {
        if (items.size <= 1 || baseRow.width <= 0) return 0f
        val innerLeft = baseRow.paddingLeft.toFloat()
        val innerWidth = (baseRow.width - baseRow.paddingLeft - baseRow.paddingRight).coerceAtLeast(1).toFloat()
        val tabW = innerWidth / items.size
        val raw = (x - innerLeft - tabW * 0.5f) / tabW
        val max = items.lastIndex.toFloat()
        return when {
            raw < 0f -> {
                val over = -raw
                -(over * 0.24f) / (1f + over * 0.55f)
            }
            raw > max -> {
                val over = raw - max
                max + (over * 0.24f) / (1f + over * 0.55f)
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
                        posSpring.target = downIndex.toFloat()
                    }
                    scheduleFrame()
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > dpf(6f)) isDragging = true
                if (glass && isDragging) {
                    val nowMs = event.eventTime
                    val dtSec = ((nowMs - lastMoveTimeMs).coerceAtLeast(4L)) / 1000f
                    val dx = event.x - lastMoveX
                    lastMoveX = event.x
                    lastMoveTimeMs = nowMs

                    val tabW = ((baseRow.width - baseRow.paddingLeft - baseRow.paddingRight) /
                        items.size.coerceAtLeast(1)).coerceAtLeast(1)
                    val velTabs = ((dx / tabW) / dtSec).coerceIn(-12f, 12f)
                    squishSpring.target = min(abs(velTabs) * 0.13f, 0.30f)
                    posSpring.velocity = velTabs * 0.22f
                    posSpring.value = rubberPosFromX(event.x)
                    posSpring.target = posSpring.value

                    val hover = indexFromX(event.x)
                    if (hover != lastHapticIndex) {
                        lastHapticIndex = hover
                        activeIndex = hover
                        AppTheme.hapticTick(this)
                    }
                    scheduleFrame()
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val target = if (isDragging) indexFromX(event.x) else downIndex
                val changed = target != selectedIndex
                isDragging = false
                activeIndex = target
                selectedIndex = target
                if (glass) {
                    pressSpring.target = 0f
                    squishSpring.target = 0f
                    posSpring.target = target.toFloat()
                    scheduleFrame()
                } else {
                    refreshDefaultTints()
                    invalidate()
                }
                AppTheme.hapticTick(this)
                if (changed || !glass) onSelect(target)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                activeIndex = selectedIndex
                if (glass) {
                    pressSpring.target = 0f
                    squishSpring.target = 0f
                    posSpring.target = selectedIndex.toFloat()
                    scheduleFrame()
                } else {
                    refreshDefaultTints()
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun computeBounds(w: Float, h: Float) {
        capsuleRect.set(dpf(0.5f), dpf(0.5f), w - dpf(0.5f), h - dpf(0.5f))
        val innerLeft = baseRow.paddingLeft.toFloat()
        val innerWidth = (w - baseRow.paddingLeft - baseRow.paddingRight).coerceAtLeast(1f)
        val tabW = innerWidth / items.size.coerceAtLeast(1)
        val press = pressSpring.value.coerceIn(-0.1f, 1.3f)
        val squish = squishSpring.value.coerceIn(0f, 0.4f)

        // At rest (press=0): neatly recessed oval inside capsule (inset 4dp top/bottom).
        // When held (press=1): expands ~7.5dp ABOVE & BELOW and ~10dp WIDE past capsule edge!
        val expandX = dpf(10.5f) * press + tabW * 0.14f * squish
        val expandY = dpf(11.5f) * press - dpf(3.0f) * squish
        val center = innerLeft + (posSpring.value + 0.5f) * tabW
        val halfW = tabW * 0.5f + expandX - dpf(1f)
        val lTop = dpf(4f) - expandY
        val lBottom = h - dpf(4f) + expandY
        lensRect.set(center - halfW, lTop, center + halfW, lBottom)
        val lRadius = ((lBottom - lTop) * 0.5f).coerceAtLeast(1f)
        lensPath.reset()
        lensPath.addRoundRect(lensRect, lRadius, lRadius, Path.Direction.CW)
    }

    /** Draw the frosted charcoal outer stadium capsule (used both directly and inside prism composite). */
    private fun drawOuterCapsule(canvas: Canvas, w: Float, h: Float, includeBackdrop: Boolean) {
        val radius = h * 0.5f
        if (includeBackdrop) {
            backdrop.blurRadius = 28f
            backdrop.lensCenterX = lensRect.centerX()
            backdrop.lensWidth = lensRect.width()
            backdrop.lensStrength = 0f
            backdrop.lightShift = ((lensRect.centerX() / w.coerceAtLeast(1f)) - 0.5f) * 2f
            val drewReal = backdrop.drawBackdrop(canvas, capsuleRect, radius)
            if (drewReal) {
                capsuleFillPaint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    intArrayOf(
                        Color.argb(148, 52, 54, 62),
                        Color.argb(156, 36, 38, 44),
                        Color.argb(164, 42, 44, 50)
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            } else {
                capsuleFillPaint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    intArrayOf(
                        Color.argb(226, 62, 64, 72),
                        Color.argb(232, 38, 40, 46),
                        Color.argb(236, 48, 50, 56)
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(capsuleRect, radius, radius, capsuleFillPaint)
        }
        // Subtle crisp specular outer capsule rim (stronger top/bottom, softer sides)
        capsuleRimPaint.shader = LinearGradient(
            0f, capsuleRect.top, 0f, capsuleRect.bottom,
            intArrayOf(
                Color.argb(142, 255, 255, 255),
                Color.argb(30, 255, 255, 255),
                Color.argb(102, 232, 238, 248)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(capsuleRect, radius, radius, capsuleRimPaint)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (!glass) {
            capsuleFillPaint.shader = null
            capsuleFillPaint.color = AppTheme.bottomBarBg
            canvas.drawRect(0f, 0f, w, h, capsuleFillPaint)
            capsuleRimPaint.shader = null
            capsuleRimPaint.color = AppTheme.cardStroke
            canvas.drawLine(0f, dpf(0.5f), w, dpf(0.5f), capsuleRimPaint)
            return
        }

        computeBounds(w, h)
        val radius = h * 0.5f

        // Soft floating shadow below capsule
        shadowPaint.color = Color.argb(85, 0, 0, 0)
        shadowRect.set(
            capsuleRect.left + dpf(4f),
            capsuleRect.top + dpf(4f),
            capsuleRect.right - dpf(4f),
            capsuleRect.bottom + dpf(6f)
        )
        canvas.drawRoundRect(shadowRect, radius, radius, shadowPaint)

        // Outer dark charcoal frosted stadium capsule
        drawOuterCapsule(canvas, w, h, includeBackdrop = true)

        // Darker recessed active oval pill (visible at rest; fades cleanly into clear glass on press!)
        val press = pressSpring.value.coerceIn(0f, 1.3f)
        val restFactor = (1f - press).coerceIn(0f, 1f)
        if (restFactor > 0.01f && items.isNotEmpty()) {
            val lRadius = (lensRect.height() * 0.5f).coerceAtLeast(1f)
            lensFillPaint.shader = null
            lensFillPaint.color = Color.argb((148 * restFactor).roundToInt(), 6, 8, 12)
            canvas.drawRoundRect(lensRect, lRadius, lRadius, lensFillPaint)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (!glass || blueRow == null || items.isEmpty() || width <= 0 || height <= 0) {
            baseRow.draw(canvas)
            return
        }

        val w = width
        val h = height
        val press = pressSpring.value.coerceIn(0f, 1.3f)
        val lRadius = (lensRect.height() * 0.5f).coerceAtLeast(1f)
        val cx = lensRect.centerX()
        val cy = lensRect.centerY()
        val magScale = 1.0f + 0.11f * press

        // 1. Crisp WHITE icons & labels OUTSIDE the lens bubble
        val saveOutside = canvas.save()
        canvas.clipOutPath(lensPath)
        baseRow.draw(canvas)
        canvas.restoreToCount(saveOutside)

        // 2. INSIDE the lens bubble:
        //    - On API 33+ while pressed/dragging: real GPU Snell refraction + 5-band chromatic
        //      dispersion over live backdrop + outer capsule rim + dual-masked blue/white tabs!
        //    - Otherwise (at rest or Android 8–12): crisp blueRow magnified smoothly inside lensPath.
        val drewPrism = if (press > 0.03f && prismLens.isSupported) {
            val padX = dpf(20f)
            val padY = dpf(18f)
            prismLens.drawLens(
                canvas = canvas,
                lensRectInView = lensRect,
                lensRadius = lRadius,
                strength = press,
                padX = padX,
                padY = padY,
                viewWidth = w,
                viewHeight = h
            ) { rec ->
                // Live scrolled screen behind capsule (so text above pill bends & prism-splits!)
                backdrop.drawUnclippedSource(rec)
                // Outer charcoal capsule + rim (so capsule edge refracts smoothly under bubble!)
                drawOuterCapsule(rec, w.toFloat(), h.toFloat(), includeBackdrop = true)
                // Outside lens: white icons/labels (bleeds into curved rim refraction!)
                val so = rec.save()
                rec.clipOutPath(lensPath)
                baseRow.draw(rec)
                rec.restoreToCount(so)
                // Inside lens: electric iOS sky-blue icons/labels slightly magnified
                val si = rec.save()
                rec.clipPath(lensPath)
                rec.scale(magScale, magScale, cx, cy)
                blueRow.draw(rec)
                rec.restoreToCount(si)
            }
        } else false

        if (!drewPrism) {
            val saveInside = canvas.save()
            canvas.clipPath(lensPath)
            if (press > 0.03f) {
                // Translucent glossy fallback glass fill on Android 8–12 while held
                lensFillPaint.shader = LinearGradient(
                    0f, lensRect.top, 0f, lensRect.bottom,
                    intArrayOf(
                        Color.argb((42 * press).roundToInt(), 255, 255, 255),
                        Color.argb((12 * press).roundToInt(), 180, 215, 255),
                        Color.argb((30 * press).roundToInt(), 240, 248, 255)
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(lensRect, lRadius, lRadius, lensFillPaint)
            }
            canvas.scale(magScale, magScale, cx, cy)
            blueRow.draw(canvas)
            canvas.restoreToCount(saveInside)

            // Subtle chromatic rim accents for Android 8–12 while held
            if (press > 0.08f) {
                prismFallbackPaint.shader = LinearGradient(
                    lensRect.left, lensRect.top, lensRect.right, lensRect.bottom,
                    intArrayOf(
                        Color.argb((85 * press).roundToInt(), 255, 130, 90),
                        Color.argb((60 * press).roundToInt(), 110, 225, 255),
                        Color.argb((85 * press).roundToInt(), 110, 175, 255)
                    ),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(
                    RectF(lensRect.left + dpf(1f), lensRect.top + dpf(1f), lensRect.right - dpf(1f), lensRect.bottom - dpf(1f)),
                    lRadius, lRadius, prismFallbackPaint
                )
            }
        }

        // 3. Delicate crisp outer Fresnel rim on the raised bubble (completes water-droplet edge)
        if (press > 0.03f) {
            lensInnerShadePaint.shader = LinearGradient(
                0f, lensRect.top, 0f, lensRect.bottom,
                intArrayOf(
                    Color.argb((34 * press).roundToInt(), 255, 255, 255),
                    Color.argb(0, 0, 0, 0),
                    Color.argb((42 * press).roundToInt(), 0, 0, 0)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(
                RectF(lensRect.left + dpf(1.2f), lensRect.top + dpf(1.2f), lensRect.right - dpf(1.2f), lensRect.bottom - dpf(1.2f)),
                lRadius, lRadius, lensInnerShadePaint
            )

            lensRimPaint.shader = LinearGradient(
                0f, lensRect.top, 0f, lensRect.bottom,
                intArrayOf(
                    Color.argb((190 * press).coerceAtMost(240f).roundToInt(), 255, 255, 255),
                    Color.argb((58 * press).roundToInt(), 255, 255, 255),
                    Color.argb((148 * press).roundToInt(), 220, 236, 255)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(lensRect, lRadius, lRadius, lensRimPaint)
        }
    }

    override fun onDetachedFromWindow() {
        if (frameScheduled) {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
            frameScheduled = false
        }
        super.onDetachedFromWindow()
    }
}
