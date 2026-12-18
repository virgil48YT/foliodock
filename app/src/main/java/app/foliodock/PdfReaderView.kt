package app.foliodock

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.OverScroller
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Multi-page PDF reader with guaranteed viewport-based lazy rendering, pinch-to-zoom,
 * double-tap zoom, smooth panning/fling, and a compact bottom page-navigation strip.
 *
 * Uses exact mathematical page layout computed from page aspect ratios so pages are
 * never stuck unrendered waiting for child View bounds.
 */
class PdfReaderView(
    context: Context,
    file: File,
    private val initialPage: Int = 0,
    private val onPageChanged: ((Int) -> Unit)? = null,
    var onToggleChrome: (() -> Unit)? = null,
    private val report: (String) -> Unit
) : FrameLayout(context), AutoCloseable {
    private val density = resources.displayMetrics.density
    private val pageGap = 12f * density
    private val labelHeight = 20f * density
    private val sideMargin = 6f * density
    private val maxCacheEntries = 6

    private val worker = Executors.newSingleThreadExecutor()
    private var renderer: PdfRenderer? = null
    private var descriptor: ParcelFileDescriptor? = null
    private var pageRatios = FloatArray(0) // height / width for each page
    private val bitmaps = LinkedHashMap<Int, CachedBitmap>(8, 0.75f, true)
    private val pending = mutableSetOf<Int>()
    private data class CachedBitmap(val bitmap: Bitmap, val renderWidth: Int)

    @Volatile private var closed = false
    @Volatile private var generation = 0
    @Volatile private var currentPage = 0
    private var totalPages = 0
    private var nightMode = false
    private var failed = false

    // Viewport state (in virtual unscaled-width coordinates for Y; offsetX/Y in pixels)
    private var scale = 1f
    private var panX = 0f
    private var panY = 0f
    private var pageWidthBase = 100f
    private var pageTops = FloatArray(0)
    private var pageHeights = FloatArray(0)
    private var totalContentHeight = 0f
    private var initializedLayout = false
    private var restoredInitialPage = false

    private val surface = PdfSurface()
    private val scroller = OverScroller(context)
    private val previousBtn = navButton("‹", "Previous page") { previousPage() }
    private val pageCounter = navButton("", "Choose page") { showPageChooser() }.apply { textSize = 14f }
    private val nextBtn = navButton("›", "Next page") { nextPage() }
    private val navBar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.BLACK)
        visibility = View.GONE
        addView(previousBtn, LinearLayout.LayoutParams(dp(56), dp(48)))
        addView(pageCounter, LinearLayout.LayoutParams(0, dp(48), 1f))
        addView(nextBtn, LinearLayout.LayoutParams(dp(56), dp(48)))
    }
    private val loading = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(Color.BLACK)
        addView(ProgressBar(context), LinearLayout.LayoutParams(dp(40), dp(40)))
        addView(TextView(context).apply {
            text = "Opening PDF…"
            textSize = 14f
            setTextColor(Color.rgb(165, 165, 175))
            setPadding(dp(16), dp(14), dp(16), 0)
        })
    }

    private val nightFilter = ColorMatrixColorFilter(floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f
    ))

    val pageCount: Int get() = totalPages
    val currentPageIndex: Int get() = currentPage

    init {
        setBackgroundColor(Color.BLACK)
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(loading, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(navBar, LayoutParams(LayoutParams.MATCH_PARENT, dp(48), Gravity.BOTTOM))
        worker.execute {
            try {
                if (closed) return@execute
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                descriptor = pfd
                val pdfRenderer = PdfRenderer(pfd)
                renderer = pdfRenderer
                val count = pdfRenderer.pageCount
                require(count in 1..2000) { "PDF previews support 1 to 2,000 pages." }
                val ratios = FloatArray(count) { i ->
                    pdfRenderer.openPage(i).use { p ->
                        p.height.toFloat() / p.width.coerceAtLeast(1)
                    }
                }
                post {
                    if (!closed) {
                        pageRatios = ratios
                        totalPages = count
                        loading.visibility = View.GONE
                        configureNavBar()
                        recomputeLayout(surface.width, surface.height)
                        if (!restoredInitialPage && initialPage in 1 until count) {
                            restoredInitialPage = true
                            goToPage(initialPage)
                        } else {
                            restoredInitialPage = true
                            updateCurrentPage()
                            requestVisiblePages()
                        }
                        surface.invalidate()
                    }
                }
            } catch (e: Exception) {
                post {
                    if (!closed) {
                        failed = true
                        loading.visibility = View.GONE
                        report(e.message ?: "Unable to open PDF. It may be encrypted or damaged.")
                    }
                }
            }
        }
    }

    private fun dp(value: Int) = (value * density).roundToInt()

    private fun navButton(label: String, description: String, action: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 28f
        gravity = Gravity.CENTER
        setTextColor(ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(Color.rgb(80, 80, 80), Color.WHITE)
        ))
        contentDescription = description
        isClickable = true
        isFocusable = true
        minHeight = dp(48)
        setOnClickListener { action() }
        val attrs = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        foreground = attrs.getDrawable(0)
        attrs.recycle()
    }

    private fun configureNavBar() {
        val visible = totalPages > 1
        navBar.visibility = if (visible) View.VISIBLE else View.GONE
        val bottom = if (visible) dp(48) else 0
        (surface.layoutParams as LayoutParams).apply { bottomMargin = bottom; surface.layoutParams = this }
        (loading.layoutParams as LayoutParams).apply { bottomMargin = bottom; loading.layoutParams = this }
        updateNavBar()
    }

    private fun updateNavBar() {
        previousBtn.isEnabled = !closed && !failed && currentPage > 0
        nextBtn.isEnabled = !closed && !failed && currentPage + 1 < totalPages
        pageCounter.isEnabled = !closed && !failed && totalPages > 1
        pageCounter.text = "Page ${currentPage + 1} of $totalPages  ▾"
        pageCounter.contentDescription = "Page ${currentPage + 1} of $totalPages. Choose a page."
    }

    fun setChromeVisible(visible: Boolean) {
        if (totalPages > 1) {
            navBar.visibility = if (visible) View.VISIBLE else View.GONE
            val bottom = if (visible) dp(48) else 0
            (surface.layoutParams as LayoutParams).apply { bottomMargin = bottom; surface.layoutParams = this }
        }
    }

    fun showPageChooser() {
        if (closed || totalPages <= 1) return
        val labels = Array(totalPages) { "Page ${it + 1}" }
        AlertDialog.Builder(context).setTitle("Go to page")
            .setSingleChoiceItems(labels, currentPage) { dialog, index ->
                goToPage(index)
                dialog.dismiss()
            }.setNegativeButton("Close", null).show()
    }

    fun goToPage(index: Int) {
        if (closed || totalPages == 0) return
        val target = index.coerceIn(0, totalPages - 1)
        if (target >= pageTops.size) return
        scroller.abortAnimation()
        panY = (pageTops[target] - labelHeight).coerceAtLeast(0f)
        clampScroll()
        updateCurrentPage()
        requestVisiblePages()
        surface.invalidate()
    }

    fun nextPage() { if (currentPage + 1 < totalPages) goToPage(currentPage + 1) }
    fun previousPage() { if (currentPage > 0) goToPage(currentPage - 1) }
    fun resetZoom() {
        scroller.abortAnimation()
        val oldScale = scale
        scale = 1f
        if (oldScale > 0f) {
            panY = panY / oldScale
        }
        panX = 0f
        clampScroll()
        requestVisiblePages()
        surface.invalidate()
    }

    fun setNightMode(enabled: Boolean) {
        nightMode = enabled
        surface.updateNightMode()
    }

    /** Render the current page at crisp resolution for PNG sharing. */
    fun exportCurrentPageBitmap(onResult: (Bitmap?) -> Unit) {
        val pageIdx = currentPage
        worker.execute {
            val bmp = try {
                val r = renderer ?: run { post { onResult(null) }; return@execute }
                if (closed || pageIdx !in 0 until totalPages) null
                else r.openPage(pageIdx).use { p ->
                    val w = p.width.coerceIn(1080, 1800)
                    val h = (w.toFloat() * p.height / p.width.coerceAtLeast(1)).roundToInt().coerceIn(1, 3200)
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(Color.WHITE)
                        p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            } catch (_: Exception) { null }
            post { onResult(bmp) }
        }
    }

    private fun recomputeLayout(viewW: Int, viewH: Int) {
        if (pageRatios.isEmpty() || viewW <= 0) return
        val newBase = (viewW - sideMargin * 2f).coerceAtLeast(100f)
        val anchorRatio = if (totalContentHeight > 0f) panY / (totalContentHeight * scale) else 0f
        pageWidthBase = newBase
        pageTops = FloatArray(pageRatios.size)
        pageHeights = FloatArray(pageRatios.size)
        var y = pageGap
        for (i in pageRatios.indices) {
            y += labelHeight
            pageTops[i] = y
            val h = (pageWidthBase * pageRatios[i]).coerceIn(80f, 18000f)
            pageHeights[i] = h
            y += h + pageGap
        }
        totalContentHeight = y
        if (initializedLayout && viewH > 0) {
            panY = anchorRatio * totalContentHeight * scale
        }
        initializedLayout = true
        clampScroll()
    }

    private fun maxScrollX(): Float {
        val contentW = pageWidthBase * scale + sideMargin * 2f
        return (contentW - surface.width).coerceAtLeast(0f)
    }

    private fun maxScrollY(): Float {
        val contentH = totalContentHeight * scale
        return (contentH - surface.height).coerceAtLeast(0f)
    }

    private fun clampScroll() {
        panX = panX.coerceIn(0f, maxScrollX())
        panY = panY.coerceIn(0f, maxScrollY())
    }

    private fun visiblePageRange(): IntRange {
        if (pageTops.isEmpty() || surface.height <= 0) return 0 until 0
        val top = panY / scale
        val bottom = (panY + surface.height) / scale
        var first = pageTops.size - 1
        var last = 0
        for (i in pageTops.indices) {
            val pTop = pageTops[i]
            val pBot = pTop + pageHeights[i]
            if (pBot >= top && pTop <= bottom) {
                if (i < first) first = i
                if (i > last) last = i
            }
        }
        return if (first <= last) first..last else 0..0
    }

    private fun updateCurrentPage() {
        if (pageTops.isEmpty()) return
        val center = (panY + surface.height * 0.35f) / scale
        var found = 0
        for (i in pageTops.indices) {
            if (pageTops[i] <= center) found = i else break
        }
        if (found != currentPage) {
            currentPage = found
            updateNavBar()
            onPageChanged?.invoke(found)
        } else {
            updateNavBar()
        }
    }

    private fun desiredRenderWidth(): Int {
        val raw = (pageWidthBase * scale).roundToInt()
        return raw.coerceIn(480, 2048)
    }

    private fun requestVisiblePages() {
        if (closed || totalPages == 0 || pageTops.isEmpty() || surface.width <= 0) return
        val vis = visiblePageRange()
        if (vis.isEmpty()) return
        val prefetchStart = (vis.first - 1).coerceAtLeast(0)
        val prefetchEnd = (vis.last + 1).coerceAtMost(totalPages - 1)
        val targetWidth = desiredRenderWidth()

        // Evict oldest entries only when exceeding cache cap and not currently visible
        while (bitmaps.size > maxCacheEntries) {
            val iter = bitmaps.entries.iterator()
            var removed = false
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.key !in vis) {
                    iter.remove()
                    removed = true
                    break
                }
            }
            if (!removed) break
        }

        // Prioritize visible pages first, then adjacent buffer pages
        for (i in vis) enqueueIfNeeded(i, targetWidth)
        for (i in prefetchStart..prefetchEnd) {
            if (i !in vis) enqueueIfNeeded(i, targetWidth)
        }
    }

    private fun enqueueIfNeeded(index: Int, targetWidth: Int) {
        val cached = bitmaps[index]
        val needsRerender = cached == null ||
            (cached.renderWidth < targetWidth * 0.72f && cached.renderWidth < 2048)
        if (needsRerender && pending.add(index)) {
            render(index, targetWidth, generation)
        }
    }

    private fun render(index: Int, width: Int, expectedGeneration: Int) {
        worker.execute {
            var created: Bitmap? = null
            try {
                if (closed || expectedGeneration != generation) return@execute
                val r = renderer ?: return@execute
                val bitmap = r.openPage(index).use { page ->
                    val renderW = width.coerceIn(480, 2048)
                    val renderH = (renderW.toFloat() * page.height / page.width.coerceAtLeast(1))
                        .roundToInt().coerceIn(1, 4096)
                    Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(Color.WHITE)
                        page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
                created = bitmap
                post {
                    if (!closed && expectedGeneration == generation) {
                        bitmaps[index] = CachedBitmap(bitmap, width)
                        created = null
                        surface.invalidate()
                    } else {
                        bitmap.recycle()
                        created = null
                    }
                }
            } catch (e: Exception) {
                created?.recycle()
                post {
                    if (!closed && expectedGeneration == generation) {
                        report("Cannot render page ${index + 1}: ${e.message ?: "invalid PDF"}")
                    }
                }
            } finally {
                post {
                    pending.remove(index)
                }
            }
        }
    }

    private fun zoom(factor: Float, focusX: Float, focusY: Float) {
        if (closed || !factor.isFinite() || factor <= 0f || pageTops.isEmpty()) return
        val next = (scale * factor).coerceIn(1f, 5f)
        val ratio = next / scale
        if (abs(ratio - 1f) < 0.001f) return
        panX = (panX + focusX) * ratio - focusX
        panY = (panY + focusY) * ratio - focusY
        scale = next
        clampScroll()
        updateCurrentPage()
        requestVisiblePages()
        surface.invalidate()
    }

    override fun onDetachedFromWindow() {
        close()
        super.onDetachedFromWindow()
    }

    override fun close() {
        if (closed) return
        closed = true
        generation++
        scroller.abortAnimation()
        bitmaps.clear()
        pending.clear()
        worker.execute {
            try { renderer?.close() } catch (_: Exception) {}
            try { descriptor?.close() } catch (_: Exception) {}
            renderer = null
            descriptor = null
        }
        worker.shutdown()
    }

    private inner class PdfSurface : View(context) {
        private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val paperPaint = Paint().apply { color = Color.WHITE }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(155, 155, 165)
            textSize = 10f * density
        }
        private val hudBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(220, 0, 0, 0) }
        private val hudTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(215, 215, 224)
            textSize = 11f * density
        }
        private val dest = RectF()

        private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                scroller.abortAnimation()
                return true
            }
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom(detector.scaleFactor, detector.focusX, detector.focusY)
                return true
            }
            override fun onScaleEnd(detector: ScaleGestureDetector) {
                requestVisiblePages()
            }
        })

        private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                scroller.abortAnimation()
                return true
            }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (!pinch.isInProgress) {
                    panX += dx
                    panY += dy
                    clampScroll()
                    updateCurrentPage()
                    requestVisiblePages()
                    invalidate()
                }
                return true
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (!pinch.isInProgress && totalPages > 0) {
                    scroller.fling(
                        panX.roundToInt(), panY.roundToInt(),
                        (-vx).roundToInt(), (-vy).roundToInt(),
                        0, maxScrollX().roundToInt(),
                        0, maxScrollY().roundToInt()
                    )
                    postInvalidateOnAnimation()
                }
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (scale > 1.25f) resetZoom()
                else zoom(2.2f, e.x, e.y)
                return true
            }
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onToggleChrome?.invoke()
                performClick()
                return true
            }
        })

        init {
            isFocusable = true
            isClickable = true
            setBackgroundColor(Color.BLACK)
        }

        fun updateNightMode() {
            bitmapPaint.colorFilter = if (nightMode) nightFilter else null
            paperPaint.color = if (nightMode) Color.BLACK else Color.WHITE
            invalidate()
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (closed || failed) return false
            parent?.requestDisallowInterceptTouchEvent(
                event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL
            )
            pinch.onTouchEvent(event)
            gestures.onTouchEvent(event)
            return true
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (pageRatios.isNotEmpty() && w > 0 && h > 0) {
                recomputeLayout(w, h)
                updateCurrentPage()
                requestVisiblePages()
                invalidate()
            }
        }

        override fun computeScroll() {
            if (scroller.computeScrollOffset()) {
                panX = scroller.currX.toFloat()
                panY = scroller.currY.toFloat()
                clampScroll()
                updateCurrentPage()
                requestVisiblePages()
                postInvalidateOnAnimation()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (closed || failed || pageTops.isEmpty() || width <= 0 || height <= 0) return
            val vis = visiblePageRange()
            val left = sideMargin * scale - panX
            val right = left + pageWidthBase * scale
            for (i in vis) {
                val top = pageTops[i] * scale - panY
                val bottom = top + pageHeights[i] * scale
                // Page header label
                canvas.drawText(
                    "PAGE ${i + 1} / $totalPages",
                    max(left, sideMargin) + dp(2),
                    top - dp(6),
                    labelPaint
                )
                dest.set(left, top, right, bottom)
                canvas.drawRect(dest, paperPaint)
                val cached = bitmaps[i]
                if (cached != null && !cached.bitmap.isRecycled) {
                    canvas.drawBitmap(cached.bitmap, null, dest, bitmapPaint)
                }
            }
            // Corner zoom / page pill when zoomed
            if (scale > 1.05f || totalPages > 1) {
                val zoomPct = (scale * 100f).roundToInt()
                val text = if (totalPages > 1) "${currentPage + 1} / $totalPages  ·  $zoomPct%" else "$zoomPct%"
                val tw = hudTextPaint.measureText(text)
                val r = width - dp(8).toFloat()
                val b = height - dp(8).toFloat()
                canvas.drawRoundRect(RectF(r - tw - dp(16), b - dp(25), r, b), dp(6).toFloat(), dp(6).toFloat(), hudBgPaint)
                canvas.drawText(text, r - tw - dp(8), b - dp(8), hudTextPaint)
            }
        }
    }
}
