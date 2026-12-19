package app.foliodock

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * Lazy-rendering visual thumbnail grid modal sheet for PDFs, PowerPoint slides, and Word pages.
 * Keeps a bounded in-memory LRU cache and cancels pending requests automatically on dismiss.
 */
object ThumbnailGridSheet {
    private val nightFilter = ColorMatrixColorFilter(floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f
    ))

    fun show(
        activity: Activity,
        title: String,
        subtitle: String,
        labels: List<String>,
        currentIndex: Int,
        aspectRatio: Float, // height / width (e.g. 0.56 for 16:9 slide, 1.33 for portrait page)
        nightMode: Boolean,
        bookmarked: Set<Int> = emptySet(),
        blurTarget: View? = null,
        onShowList: (() -> Unit)? = null,
        loadThumbnail: (index: Int, isCancelled: () -> Boolean, callback: (Bitmap?) -> Unit) -> Unit,
        onSelect: (Int) -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed || labels.isEmpty()) return
        fun dp(n: Int) = AppTheme.dp(activity, n)
        val density = activity.resources.displayMetrics.density

        var dismissed = false
        val cancelledAll = AtomicBoolean(false)
        val visibleIndices = AtomicReference<Set<Int>>(emptySet())
        val cache = LinkedHashMap<Int, Bitmap>(32, 0.75f, true)
        val pending = mutableSetOf<Int>()
        val maxCache = 56
        val imageViews = Array<ImageView?>(labels.size) { null }
        val rowViews = mutableListOf<Pair<View, IntRange>>()

        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val scrim = FrameLayout(activity).apply {
            setBackgroundColor(AppTheme.scrim)
            setOnClickListener { dialog.dismiss() }
        }

        val maxSheetHeight = (activity.resources.displayMetrics.heightPixels * 0.84f).toInt()
        val sheet = object : LinearLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val capped = MeasureSpec.makeMeasureSpec(maxSheetHeight, MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, capped)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = AppTheme.sheetBackground(activity)
            isClickable = true
            isFocusable = true
        }

        // Handle bar
        val handle = View(activity).apply {
            background = GradientDrawable().apply {
                setColor(if (AppTheme.isGlass) Color.argb(95, 255, 255, 255) else Color.rgb(68, 68, 76))
                cornerRadius = AppTheme.dpf(activity, 3f)
            }
        }
        sheet.addView(handle, LinearLayout.LayoutParams(dp(38), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setMargins(0, dp(10), 0, dp(6))
        })

        // Header row
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(16), dp(10))
        }
        val titleCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(activity).apply {
            text = title
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(AppTheme.ink)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        if (subtitle.isNotBlank()) {
            titleCol.addView(TextView(activity).apply {
                text = subtitle
                textSize = 12f
                setTextColor(AppTheme.muted)
                setSingleLine()
            })
        }
        header.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))
        if (onShowList != null) {
            val listBtn = TextView(activity).apply {
                text = "List"
                textSize = 13.5f
                setTextColor(AppTheme.ink)
                background = AppTheme.pill(activity, active = false, radiusDp = 16)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    onShowList()
                }
            }
            AppTheme.attachPressEffect(listBtn)
            header.addView(listBtn, LinearLayout.LayoutParams(-2, -2).apply { setMargins(0, 0, dp(8), 0) })
        }
        val doneBtn = TextView(activity).apply {
            text = "Done"
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(AppTheme.ink)
            background = AppTheme.pill(activity, active = false, radiusDp = 16)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            isClickable = true
            isFocusable = true
            setOnClickListener { dialog.dismiss() }
        }
        AppTheme.attachPressEffect(doneBtn)
        header.addView(doneBtn)
        sheet.addView(header)

        // Responsive columns: 2 columns for wide slides, 3 columns for portrait pages
        val isLandscape = aspectRatio < 0.85f
        val screenW = activity.resources.displayMetrics.widthPixels
        val cols = when {
            isLandscape -> if (screenW >= dp(600)) 3 else 2
            else -> if (screenW >= dp(680)) 4 else 3
        }
        val outerPad = dp(14)
        val cellGap = dp(8)
        val availableW = (screenW - outerPad * 2 - cellGap * (cols - 1)).coerceAtLeast(dp(180))
        val cellW = availableW / cols
        val clampedRatio = aspectRatio.coerceIn(0.45f, 1.65f)
        val thumbH = ((cellW - dp(8)) * clampedRatio).roundToInt().coerceIn(dp(64), dp(220))

        val scroll = ScrollView(activity).apply { isVerticalScrollBarEnabled = true }
        val grid = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(outerPad, dp(4), outerPad, dp(22))
        }

        var currentRowView: View? = null
        var rowStart = 0
        while (rowStart < labels.size) {
            val rowEnd = (rowStart + cols - 1).coerceAtMost(labels.size - 1)
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (offset in 0 until cols) {
                val idx = rowStart + offset
                val cellParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                    setMargins(if (offset == 0) 0 else cellGap / 2, 0, if (offset == cols - 1) 0 else cellGap / 2, cellGap)
                }
                if (idx > rowEnd) {
                    row.addView(View(activity), cellParams)
                    continue
                }
                val isCurrent = idx == currentIndex
                val card = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(4), dp(4), dp(4), dp(6))
                    background = GradientDrawable().apply {
                        setColor(if (AppTheme.isGlass) Color.argb(24, 255, 255, 255) else Color.rgb(18, 18, 22))
                        cornerRadius = 10f * density
                        setStroke(
                            if (isCurrent) dp(2) else dp(1),
                            if (isCurrent) AppTheme.accentBlue else AppTheme.cardStroke
                        )
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        AppTheme.hapticTick(this)
                        dialog.dismiss()
                        onSelect(idx)
                    }
                }
                AppTheme.attachPressEffect(card)

                val frame = FrameLayout(activity).apply {
                    background = GradientDrawable().apply {
                        setColor(if (nightMode) Color.rgb(16, 16, 20) else Color.rgb(246, 246, 248))
                        cornerRadius = 7f * density
                    }
                    clipToOutline = true
                }
                val iv = ImageView(activity).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    colorFilter = if (nightMode) nightFilter else null
                    contentDescription = labels[idx]
                }
                imageViews[idx] = iv
                frame.addView(iv, FrameLayout.LayoutParams(-1, -1))
                // Small bookmark accent dot in top-right corner
                if (idx in bookmarked) {
                    val dot = View(activity).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(AppTheme.accentBlue)
                            setStroke(dp(1), Color.BLACK)
                        }
                    }
                    frame.addView(dot, FrameLayout.LayoutParams(dp(9), dp(9), Gravity.TOP or Gravity.END).apply {
                        setMargins(0, dp(5), dp(5), 0)
                    })
                }
                card.addView(frame, LinearLayout.LayoutParams(-1, thumbH))

                val caption = TextView(activity).apply {
                    text = labels[idx]
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(if (isCurrent) AppTheme.accentBlue else AppTheme.muted)
                    setTypeface(Typeface.DEFAULT, if (isCurrent) Typeface.BOLD else Typeface.NORMAL)
                    setPadding(dp(2), dp(5), dp(2), 0)
                }
                card.addView(caption, LinearLayout.LayoutParams(-1, -2))
                row.addView(card, cellParams)
                if (isCurrent) currentRowView = row
            }
            grid.addView(row, LinearLayout.LayoutParams(-1, -2))
            rowViews += row to (rowStart..rowEnd)
            rowStart += cols
        }

        scroll.addView(grid)
        sheet.addView(scroll, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        scrim.addView(sheet, FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        fun requestVisible() {
            if (dismissed || activity.isDestroyed) return
            val viewTop = scroll.scrollY - thumbH * 2
            val viewBottom = scroll.scrollY + scroll.height + thumbH * 2
            val wanted = mutableListOf<Int>()
            for ((rowView, range) in rowViews) {
                val top = rowView.top + grid.top
                val bot = rowView.bottom + grid.top
                if (bot >= viewTop && top <= viewBottom) {
                    for (i in range) wanted += i
                }
            }
            val wantedSet = wanted.toSet()
            visibleIndices.set(wantedSet)
            // Evict oldest offscreen cached thumbnails beyond cap
            while (cache.size > maxCache) {
                val iter = cache.entries.iterator()
                var evicted = false
                while (iter.hasNext()) {
                    val entry = iter.next()
                    if (entry.key !in wantedSet) {
                        imageViews.getOrNull(entry.key)?.setImageDrawable(null)
                        iter.remove()
                        evicted = true
                        break
                    }
                }
                if (!evicted) break
            }
            for (idx in wanted) {
                val existing = cache[idx]
                if (existing != null && !existing.isRecycled) {
                    val iv = imageViews.getOrNull(idx)
                    if (iv != null && iv.drawable == null) iv.setImageBitmap(existing)
                    continue
                }
                if (pending.add(idx)) {
                    loadThumbnail(idx, { cancelledAll.get() || idx !in visibleIndices.get() }) { bmp ->
                        pending.remove(idx)
                        if (dismissed || activity.isDestroyed) {
                            return@loadThumbnail
                        }
                        if (bmp != null && !bmp.isRecycled) {
                            cache[idx] = bmp
                            imageViews.getOrNull(idx)?.setImageBitmap(bmp)
                        }
                    }
                }
            }
        }

        scroll.viewTreeObserver.addOnScrollChangedListener { requestVisible() }

        dialog.setContentView(scrim)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0f)
        }
        dialog.setOnShowListener {
            AppTheme.setBackdropBlur(blurTarget, true)
            sheet.translationY = 140f
            sheet.alpha = 0f
            sheet.animate().translationY(0f).alpha(1f)
                .setDuration(230L).setInterpolator(DecelerateInterpolator()).start()
            scroll.post {
                val targetRow = currentRowView
                if (targetRow != null && currentIndex > 0) {
                    val y = (targetRow.top + grid.top - dp(24)).coerceAtLeast(0)
                    scroll.scrollTo(0, y)
                }
                requestVisible()
            }
        }
        dialog.setOnDismissListener {
            dismissed = true
            cancelledAll.set(true)
            visibleIndices.set(emptySet())
            AppTheme.setBackdropBlur(blurTarget, false)
            imageViews.forEach { it?.setImageDrawable(null) }
            cache.clear()
            pending.clear()
        }
        dialog.show()
    }
}
