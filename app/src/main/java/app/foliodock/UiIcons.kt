package app.foliodock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import kotlin.math.roundToInt

enum class IconKind {
    BACK, SEARCH, MORE, FILTER, SORT, SCAN, PLUS,
    FOLDER, CLOCK, SETTINGS, CHEVRON,
    MOON, FIT_WIDTH, BULB, ZOOM_IN, ZOOM_OUT,
    GO_TO, PREV, NEXT, TEXT_PREVIEW, INFO, DETAILS,
    SHARE, EXTERNAL, PRINT, MARKDOWN, CACHE, TRASH,
    LICENSE, STAR, PALETTE, CHECK, SHIELD,
    BOOKMARK, UPDATE, IMAGE_EXPORT, GRID, DROPLET
}

/**
 * Crisp 24x24 viewport vector-style line icon drawn directly on Canvas.
 * Matches the clean minimal stroke aesthetic of FolioDock 4.0.
 */
class LineIconView(
    context: Context,
    private val kind: IconKind,
    color: Int = AppTheme.ink,
    private val sizeDp: Int = 22,
    private val strokeDp: Float = 1.75f,
    private val filled: Boolean = false
) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = strokeDp * density
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }
    private val path = Path()
    private val rect = RectF()

    fun setTint(color: Int) {
        paint.color = color
        fillPaint.color = color
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val px = (sizeDp * density).roundToInt()
        setMeasuredDimension(px, px)
    }

    override fun onDraw(canvas: Canvas) {
        val u = width / 24f
        val v = height / 24f
        fun p(x: Float, y: Float) = x * u to y * v
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            canvas.drawLine(x1 * u, y1 * v, x2 * u, y2 * v, paint)
        }
        path.reset()
        when (kind) {
            IconKind.BACK -> {
                path.moveTo(15f * u, 5f * v)
                path.lineTo(8f * u, 12f * v)
                path.lineTo(15f * u, 19f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.CHEVRON -> {
                path.moveTo(9f * u, 6f * v)
                path.lineTo(15f * u, 12f * v)
                path.lineTo(9f * u, 18f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.MORE -> {
                val r = 1.6f * u
                canvas.drawCircle(12f * u, 5.5f * v, r, fillPaint)
                canvas.drawCircle(12f * u, 12f * v, r, fillPaint)
                canvas.drawCircle(12f * u, 18.5f * v, r, fillPaint)
            }
            IconKind.SEARCH -> {
                canvas.drawCircle(11f * u, 11f * v, 6.2f * u, paint)
                line(15.8f, 15.8f, 20f, 20f)
            }
            IconKind.FILTER -> {
                line(4f, 6f, 20f, 6f)
                line(7f, 12f, 17f, 12f)
                line(10f, 18f, 14f, 18f)
            }
            IconKind.SORT -> {
                line(8f, 5f, 8f, 19f)
                path.moveTo(4.5f * u, 8.5f * v); path.lineTo(8f * u, 5f * v); path.lineTo(11.5f * u, 8.5f * v)
                line(16f, 19f, 16f, 5f)
                path.moveTo(12.5f * u, 15.5f * v); path.lineTo(16f * u, 19f * v); path.lineTo(19.5f * u, 15.5f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.SCAN -> {
                path.moveTo(4f * u, 8.5f * v); path.lineTo(4f * u, 5.5f * v); path.lineTo(8.5f * u, 5.5f * v)
                path.moveTo(15.5f * u, 5.5f * v); path.lineTo(20f * u, 5.5f * v); path.lineTo(20f * u, 8.5f * v)
                path.moveTo(4f * u, 15.5f * v); path.lineTo(4f * u, 18.5f * v); path.lineTo(8.5f * u, 18.5f * v)
                path.moveTo(15.5f * u, 18.5f * v); path.lineTo(20f * u, 18.5f * v); path.lineTo(20f * u, 15.5f * v)
                canvas.drawPath(path, paint)
                line(4.5f, 12f, 19.5f, 12f)
            }
            IconKind.PLUS -> {
                line(12f, 5f, 12f, 19f)
                line(5f, 12f, 19f, 12f)
            }
            IconKind.FOLDER -> {
                if (filled) {
                    // Solid rounded iOS-style folder silhouette
                    val tab = Path().apply {
                        addRoundRect(RectF(2.5f * u, 5.2f * v, 10.8f * u, 11.5f * v), 2.2f * u, 2.2f * v, Path.Direction.CW)
                    }
                    val body = Path().apply {
                        addRoundRect(RectF(2.5f * u, 7.6f * v, 21.5f * u, 19.2f * v), 2.6f * u, 2.6f * v, Path.Direction.CW)
                    }
                    path.op(tab, body, Path.Op.UNION)
                    canvas.drawPath(path, fillPaint)
                } else {
                    path.moveTo(3f * u, 7f * v)
                    path.lineTo(9.5f * u, 7f * v)
                    path.lineTo(11.5f * u, 9.5f * v)
                    path.lineTo(21f * u, 9.5f * v)
                    path.lineTo(21f * u, 18.5f * v)
                    path.lineTo(3f * u, 18.5f * v)
                    path.close()
                    canvas.drawPath(path, paint)
                }
            }
            IconKind.CLOCK -> {
                if (filled) {
                    // Solid SF-style clock with true punched-out hands (Path.Op.DIFFERENCE)
                    val disc = Path().apply {
                        addCircle(12f * u, 12f * v, 8.8f * u, Path.Direction.CW)
                    }
                    val handsStroke = Path().apply {
                        moveTo(12f * u, 7.1f * v)
                        lineTo(12f * u, 12f * v)
                        lineTo(15.6f * u, 14.3f * v)
                    }
                    val cutPaint = Paint().apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 2.0f * u
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    }
                    val handsCut = Path()
                    cutPaint.getFillPath(handsStroke, handsCut)
                    path.op(disc, handsCut, Path.Op.DIFFERENCE)
                    canvas.drawPath(path, fillPaint)
                } else {
                    canvas.drawCircle(12f * u, 12f * v, 8.2f * u, paint)
                    line(12f, 7.5f, 12f, 12f)
                    line(12f, 12f, 15.5f, 14f)
                }
            }
            IconKind.SETTINGS -> {
                if (filled) {
                    // Solid SF-style gear with 8 rounded teeth and punched center hole
                    val outer = Path().apply {
                        addCircle(12f * u, 12f * v, 7.1f * u, Path.Direction.CW)
                    }
                    val toothPaint = Paint().apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 3.2f * u
                        strokeCap = Paint.Cap.ROUND
                    }
                    val teeth = Path()
                    for (i in 0 until 8) {
                        val angle = Math.toRadians(i * 45.0)
                        val sx = (12.0 + Math.cos(angle) * 5.8) * u
                        val sy = (12.0 + Math.sin(angle) * 5.8) * v
                        val ex = (12.0 + Math.cos(angle) * 8.3) * u
                        val ey = (12.0 + Math.sin(angle) * 8.3) * v
                        val seg = Path().apply {
                            moveTo(sx.toFloat(), sy.toFloat())
                            lineTo(ex.toFloat(), ey.toFloat())
                        }
                        val filledTooth = Path()
                        toothPaint.getFillPath(seg, filledTooth)
                        teeth.op(filledTooth, Path.Op.UNION)
                    }
                    outer.op(teeth, Path.Op.UNION)
                    val hole = Path().apply {
                        addCircle(12f * u, 12f * v, 3.3f * u, Path.Direction.CW)
                    }
                    path.op(outer, hole, Path.Op.DIFFERENCE)
                    canvas.drawPath(path, fillPaint)
                } else {
                    canvas.drawCircle(12f * u, 12f * v, 3.2f * u, paint)
                    canvas.drawCircle(12f * u, 12f * v, 6.8f * u, paint)
                    for (i in 0 until 8) {
                        val angle = Math.toRadians(i * 45.0)
                        val cx = 12f + (Math.cos(angle) * 6.8).toFloat()
                        val cy = 12f + (Math.sin(angle) * 6.8).toFloat()
                        val ox = 12f + (Math.cos(angle) * 9.5).toFloat()
                        val oy = 12f + (Math.sin(angle) * 9.5).toFloat()
                        line(cx, cy, ox, oy)
                    }
                }
            }
            IconKind.MOON -> {
                path.moveTo(18.5f * u, 14.5f * v)
                path.cubicTo(14.5f * u, 15.8f * v, 10.2f * u, 13.5f * v, 9.5f * u, 9.2f * v)
                path.cubicTo(9.1f * u, 7.1f * v, 9.9f * u, 5.1f * v, 11.4f * u, 3.8f * v)
                path.cubicTo(7.1f * u, 4.3f * v, 3.9f * u, 8.0f * v, 4.2f * u, 12.6f * v)
                path.cubicTo(4.6f * u, 17.3f * v, 8.8f * u, 20.6f * v, 13.5f * u, 20.0f * v)
                path.cubicTo(15.8f * u, 19.7f * v, 17.8f * u, 18.2f * v, 19.0f * u, 16.2f * v)
                path.close()
                canvas.drawPath(path, paint)
            }
            IconKind.FIT_WIDTH -> {
                rect.set(3.5f * u, 6.5f * v, 20.5f * u, 17.5f * v)
                canvas.drawRoundRect(rect, 2f * u, 2f * v, paint)
                line(6.5f, 12f, 17.5f, 12f)
                path.moveTo(9f * u, 9.5f * v); path.lineTo(6.5f * u, 12f * v); path.lineTo(9f * u, 14.5f * v)
                path.moveTo(15f * u, 9.5f * v); path.lineTo(17.5f * u, 12f * v); path.lineTo(15f * u, 14.5f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.BULB -> {
                path.moveTo(9.5f * u, 17f * v); path.lineTo(14.5f * u, 17f * v)
                path.moveTo(10.5f * u, 20f * v); path.lineTo(13.5f * u, 20f * v)
                canvas.drawPath(path, paint)
                canvas.drawArc(RectF(6.5f * u, 4f * v, 17.5f * u, 15f * v), 130f, 280f, false, paint)
                line(9.2f, 13.5f, 9.5f, 17f)
                line(14.8f, 13.5f, 14.5f, 17f)
            }
            IconKind.ZOOM_IN -> {
                canvas.drawCircle(11f * u, 11f * v, 6.2f * u, paint)
                line(15.8f, 15.8f, 20f, 20f)
                line(11f, 8.2f, 11f, 13.8f)
                line(8.2f, 11f, 13.8f, 11f)
            }
            IconKind.ZOOM_OUT -> {
                canvas.drawCircle(11f * u, 11f * v, 6.2f * u, paint)
                line(15.8f, 15.8f, 20f, 20f)
                line(8.2f, 11f, 13.8f, 11f)
            }
            IconKind.GO_TO -> {
                line(4f, 12f, 16f, 12f)
                path.moveTo(11.5f * u, 7.5f * v); path.lineTo(16f * u, 12f * v); path.lineTo(11.5f * u, 16.5f * v)
                canvas.drawPath(path, paint)
                line(19.5f, 5.5f, 19.5f, 18.5f)
            }
            IconKind.PREV -> {
                line(18f, 12f, 6f, 12f)
                path.moveTo(11f * u, 7f * v); path.lineTo(6f * u, 12f * v); path.lineTo(11f * u, 17f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.NEXT -> {
                line(6f, 12f, 18f, 12f)
                path.moveTo(13f * u, 7f * v); path.lineTo(18f * u, 12f * v); path.lineTo(13f * u, 17f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.TEXT_PREVIEW -> {
                line(4f, 7f, 13f, 7f)
                line(4f, 12f, 11f, 12f)
                line(4f, 17f, 10f, 17f)
                canvas.drawCircle(16f * u, 13f * v, 3.6f * u, paint)
                line(18.6f, 15.6f, 20.8f, 18f)
            }
            IconKind.INFO -> {
                canvas.drawCircle(12f * u, 12f * v, 8.2f * u, paint)
                line(12f, 11f, 12f, 16.2f)
                canvas.drawCircle(12f * u, 7.8f * v, 0.9f * u, fillPaint)
            }
            IconKind.DETAILS, IconKind.LICENSE -> {
                path.moveTo(6f * u, 4f * v)
                path.lineTo(14.5f * u, 4f * v)
                path.lineTo(18.5f * u, 8f * v)
                path.lineTo(18.5f * u, 20f * v)
                path.lineTo(6f * u, 20f * v)
                path.close()
                canvas.drawPath(path, paint)
                line(9f, 11f, 15.5f, 11f)
                line(9f, 14.5f, 15.5f, 14.5f)
                line(9f, 17.5f, 13f, 17.5f)
            }
            IconKind.SHARE -> {
                line(12f, 15f, 12f, 4.5f)
                path.moveTo(8f * u, 8.5f * v); path.lineTo(12f * u, 4.5f * v); path.lineTo(16f * u, 8.5f * v)
                path.moveTo(5f * u, 13f * v); path.lineTo(5f * u, 19f * v); path.lineTo(19f * u, 19f * v); path.lineTo(19f * u, 13f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.EXTERNAL -> {
                line(11f, 13f, 19.5f, 4.5f)
                path.moveTo(14f * u, 4.5f * v); path.lineTo(19.5f * u, 4.5f * v); path.lineTo(19.5f * u, 10f * v)
                path.moveTo(19f * u, 14f * v); path.lineTo(19f * u, 19f * v); path.lineTo(5f * u, 19f * v); path.lineTo(5f * u, 5f * v); path.lineTo(10f * u, 5f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.PRINT -> {
                path.moveTo(7f * u, 9f * v); path.lineTo(7f * u, 4.5f * v); path.lineTo(17f * u, 4.5f * v); path.lineTo(17f * u, 9f * v)
                canvas.drawPath(path, paint)
                rect.set(4f * u, 9f * v, 20f * u, 16f * v)
                canvas.drawRoundRect(rect, 1.6f * u, 1.6f * v, paint)
                rect.set(7.5f * u, 14f * v, 16.5f * u, 19.5f * v)
                canvas.drawRect(rect, paint)
            }
            IconKind.MARKDOWN -> {
                rect.set(3f * u, 6f * v, 21f * u, 18f * v)
                canvas.drawRoundRect(rect, 2f * u, 2f * v, paint)
                path.moveTo(6.2f * u, 15f * v); path.lineTo(6.2f * u, 9f * v); path.lineTo(8.8f * u, 12.2f * v); path.lineTo(11.4f * u, 9f * v); path.lineTo(11.4f * u, 15f * v)
                line(16f, 9f, 16f, 15f)
                path.moveTo(13.8f * u, 12.8f * v); path.lineTo(16f * u, 15f * v); path.lineTo(18.2f * u, 12.8f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.CACHE -> {
                canvas.drawOval(RectF(5f * u, 4.5f * v, 19f * u, 8.8f * v), paint)
                path.moveTo(5f * u, 6.6f * v); path.lineTo(5f * u, 17.5f * v)
                canvas.drawArc(RectF(5f * u, 15f * v, 19f * u, 19.5f * v), 0f, 180f, false, paint)
                path.moveTo(19f * u, 6.6f * v); path.lineTo(19f * u, 17.5f * v)
                canvas.drawArc(RectF(5f * u, 10f * v, 19f * u, 14.2f * v), 0f, 180f, false, paint)
                canvas.drawPath(path, paint)
            }
            IconKind.TRASH -> {
                line(4.5f, 7f, 19.5f, 7f)
                line(9f, 4.5f, 15f, 4.5f)
                path.moveTo(6.5f * u, 7f * v); path.lineTo(7.5f * u, 19.5f * v); path.lineTo(16.5f * u, 19.5f * v); path.lineTo(17.5f * u, 7f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.STAR -> {
                path.moveTo(12f * u, 4f * v)
                path.lineTo(14.5f * u, 9.2f * v)
                path.lineTo(20f * u, 10f * v)
                path.lineTo(16f * u, 14f * v)
                path.lineTo(17f * u, 19.5f * v)
                path.lineTo(12f * u, 16.8f * v)
                path.lineTo(7f * u, 19.5f * v)
                path.lineTo(8f * u, 14f * v)
                path.lineTo(4f * u, 10f * v)
                path.lineTo(9.5f * u, 9.2f * v)
                path.close()
                canvas.drawPath(path, paint)
            }
            IconKind.PALETTE -> {
                canvas.drawCircle(12f * u, 12f * v, 8.2f * u, paint)
                canvas.drawCircle(8.5f * u, 10.5f * v, 1.3f * u, fillPaint)
                canvas.drawCircle(12f * u, 7.8f * v, 1.3f * u, fillPaint)
                canvas.drawCircle(15.5f * u, 10.5f * v, 1.3f * u, fillPaint)
                canvas.drawCircle(13.8f * u, 15.2f * v, 1.6f * u, fillPaint)
            }
            IconKind.CHECK -> {
                path.moveTo(5.5f * u, 12.5f * v)
                path.lineTo(10f * u, 17f * v)
                path.lineTo(18.5f * u, 7.5f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.SHIELD -> {
                path.moveTo(12f * u, 3.8f * v)
                path.lineTo(19f * u, 6.8f * v)
                path.lineTo(19f * u, 12f * v)
                path.cubicTo(19f * u, 16.2f * v, 15.9f * u, 19.2f * v, 12f * u, 20.5f * v)
                path.cubicTo(8.1f * u, 19.2f * v, 5f * u, 16.2f * v, 5f * u, 12f * v)
                path.lineTo(5f * u, 6.8f * v)
                path.close()
                canvas.drawPath(path, paint)
            }
            IconKind.BOOKMARK -> {
                path.moveTo(6.5f * u, 4.5f * v)
                path.lineTo(17.5f * u, 4.5f * v)
                path.lineTo(17.5f * u, 20f * v)
                path.lineTo(12f * u, 15.5f * v)
                path.lineTo(6.5f * u, 20f * v)
                path.close()
                canvas.drawPath(path, paint)
            }
            IconKind.UPDATE -> {
                path.moveTo(12f * u, 4.5f * v)
                path.lineTo(12f * u, 15f * v)
                path.moveTo(8f * u, 11f * v)
                path.lineTo(12f * u, 15f * v)
                path.lineTo(16f * u, 11f * v)
                path.moveTo(5f * u, 18.5f * v)
                path.lineTo(19f * u, 18.5f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.IMAGE_EXPORT -> {
                rect.set(4f * u, 5f * v, 20f * u, 19f * v)
                canvas.drawRoundRect(rect, 2f * u, 2f * v, paint)
                canvas.drawCircle(9f * u, 10f * v, 1.5f * u, fillPaint)
                path.moveTo(5f * u, 17f * v)
                path.lineTo(10f * u, 12.5f * v)
                path.lineTo(13.5f * u, 15.5f * v)
                path.lineTo(16.5f * u, 12f * v)
                path.lineTo(19.5f * u, 16f * v)
                canvas.drawPath(path, paint)
            }
            IconKind.GRID -> {
                val r = 1.6f * u
                rect.set(4f * u, 4f * v, 10.4f * u, 10.4f * v)
                canvas.drawRoundRect(rect, r, r, paint)
                rect.set(13.6f * u, 4f * v, 20f * u, 10.4f * v)
                canvas.drawRoundRect(rect, r, r, paint)
                rect.set(4f * u, 13.6f * v, 10.4f * u, 20f * v)
                canvas.drawRoundRect(rect, r, r, paint)
                rect.set(13.6f * u, 13.6f * v, 20f * u, 20f * v)
                canvas.drawRoundRect(rect, r, r, paint)
            }
            IconKind.DROPLET -> {
                path.moveTo(12f * u, 3.8f * v)
                path.cubicTo(12f * u, 3.8f * v, 5.5f * u, 10.5f * v, 5.5f * u, 14.5f * v)
                path.cubicTo(5.5f * u, 18.2f * v, 8.4f * u, 20.5f * v, 12f * u, 20.5f * v)
                path.cubicTo(15.6f * u, 20.5f * v, 18.5f * u, 18.2f * v, 18.5f * u, 14.5f * v)
                path.cubicTo(18.5f * u, 10.5f * v, 12f * u, 3.8f * v, 12f * u, 3.8f * v)
                path.close()
                canvas.drawPath(path, paint)
            }
        }
    }
}

/**
 * Rounded folded-corner file-type badge matching Photo 2:
 * Blue (Word), Red (PDF), Orange (PowerPoint), Green (Excel), Slate (Text/Data).
 */
class DocBadgeView(
    context: Context,
    extension: String,
    private val sizeDp: Int = 46,
    private val withTile: Boolean = true,
    private val compactLabel: Boolean = false
) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val ext = extension.lowercase().trim()
    private val label = when {
        compactLabel && ext in setOf("doc", "docx", "docm", "odt", "rtf", "word") -> "W"
        compactLabel && ext in setOf("xls", "xlsx", "xlsm", "xlsb", "ods", "excel") -> "X"
        compactLabel && ext in setOf("ppt", "pptx", "pptm", "ppsx", "odp", "powerpoint") -> "P"
        compactLabel && ext == "pdf" -> "PDF"
        else -> ext.uppercase().take(4).ifBlank { "FILE" }
    }
    private val palette = badgeColors(ext)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val foldPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val path = Path()

    init {
        if (withTile) {
            background = GradientDrawable().apply {
                setColor(palette.tileBg)
                cornerRadius = 12f * density
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val px = (sizeDp * density).roundToInt()
        setMeasuredDimension(px, px)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val padX = if (withTile) w * 0.24f else w * 0.12f
        val padY = if (withTile) h * 0.18f else h * 0.08f
        val left = padX
        val top = padY
        val right = w - padX
        val bottom = h - padY
        val fold = (right - left) * 0.28f
        val r = (right - left) * 0.12f

        path.reset()
        path.moveTo(left + r, top)
        path.lineTo(right - fold, top)
        path.lineTo(right, top + fold)
        path.lineTo(right, bottom - r)
        path.quadTo(right, bottom, right - r, bottom)
        path.lineTo(left + r, bottom)
        path.quadTo(left, bottom, left, bottom - r)
        path.lineTo(left, top + r)
        path.quadTo(left, top, left + r, top)
        path.close()

        fillPaint.color = palette.docFill
        canvas.drawPath(path, fillPaint)

        // Corner fold highlight
        path.reset()
        path.moveTo(right - fold, top)
        path.lineTo(right, top + fold)
        path.lineTo(right - fold, top + fold)
        path.close()
        foldPaint.color = palette.foldFill
        canvas.drawPath(path, foldPaint)

        // Centered ext label
        val docW = right - left
        textPaint.textSize = when {
            label.length == 1 -> docW * 0.48f
            label.length <= 3 -> docW * 0.34f
            else -> docW * 0.28f
        }
        val textY = (top + bottom) / 2f + fold * 0.18f + (textPaint.descent() - textPaint.ascent()) / 2f - textPaint.descent()
        canvas.drawText(label, (left + right) / 2f, textY, textPaint)
    }

    private data class BadgePalette(val docFill: Int, val foldFill: Int, val tileBg: Int)

    companion object {
        private fun badgeColors(ext: String): BadgePalette = when (ext) {
            "pdf" -> BadgePalette(
                Color.rgb(218, 62, 62), Color.rgb(245, 130, 130), Color.argb(46, 218, 62, 62)
            )
            "doc", "docx", "docm", "dot", "dotx", "dotm", "odt", "ott", "fodt", "rtf", "word" -> BadgePalette(
                Color.rgb(52, 118, 224), Color.rgb(122, 170, 248), Color.argb(46, 52, 118, 224)
            )
            "xls", "xlsx", "xlsm", "xlt", "xltx", "xltm", "xlsb", "ods", "ots", "fods", "excel", "csv", "tsv" -> BadgePalette(
                Color.rgb(42, 152, 92), Color.rgb(112, 204, 150), Color.argb(46, 42, 152, 92)
            )
            "ppt", "pptx", "pptm", "pps", "ppsx", "ppsm", "pot", "potx", "potm", "odp", "otp", "fodp", "powerpoint" -> BadgePalette(
                Color.rgb(220, 108, 48), Color.rgb(246, 162, 112), Color.argb(46, 220, 108, 48)
            )
            "odg", "otg", "fodg" -> BadgePalette(
                Color.rgb(142, 92, 218), Color.rgb(188, 152, 244), Color.argb(46, 142, 92, 218)
            )
            else -> BadgePalette(
                Color.rgb(108, 118, 134), Color.rgb(164, 172, 188), Color.argb(44, 140, 150, 170)
            )
        }
    }
}
