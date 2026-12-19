package app.foliodock

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.min

/**
 * Self-contained reader view for TXT, Markdown, CSV/TSV tables, and Office text previews.
 * Supports rendered Markdown toggling, paginated tables (40 rows/page), and in-document search.
 */
class TextReaderView(
    private val activity: Activity,
    val document: ParsedDocument,
    private val fileName: String,
    initialSection: Int = 0,
    initialRowStart: Int = 0,
    initialQuery: String = "",
    var renderMarkdown: Boolean = true,
    var textSizeSp: Float = 17f,
    private val blurTarget: View? = null
) : LinearLayout(activity) {

    private data class Match(val section: Int, val row: Int = 0)

    var sectionIndex: Int = initialSection.coerceIn(0, (document.sections.size - 1).coerceAtLeast(0))
        private set
    var rowStart: Int = initialRowStart.coerceAtLeast(0)
        private set
    var query: String = initialQuery
        private set

    private var searchKey: String = ""
    private var searchResult: Int = -1
    private var matches: List<Match> = emptyList()
    private var resultLabel: TextView = TextView(activity).apply {
        textSize = 12f
        setTextColor(AppTheme.muted)
    }

    init {
        orientation = VERTICAL
        render()
    }

    private fun dp(n: Int) = AppTheme.dp(activity, n)

    private fun label(value: String, size: Float = 16f, color: Int = AppTheme.ink, bold: Boolean = false) =
        TextView(activity).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setLineSpacing(dp(3).toFloat(), 1f)
        }

    private fun iconButton(icon: IconKind, description: String, sizeDp: Int = 20, action: () -> Unit) =
        FrameLayout(activity).apply {
            contentDescription = description
            isClickable = true
            isFocusable = true
            addView(
                LineIconView(activity, icon, AppTheme.ink, sizeDp = sizeDp, strokeDp = 1.8f),
                FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp), Gravity.CENTER)
            )
            AppTheme.attachPressEffect(this)
            setOnClickListener { action() }
        }

    fun render() {
        removeAllViews()
        val sections = document.sections
        if (sections.isEmpty()) {
            addView(label("No readable content was found.", 17f).apply {
                setPadding(dp(24), dp(24), dp(24), dp(24))
            })
            return
        }
        sectionIndex = sectionIndex.coerceIn(0, sections.lastIndex)
        val section = sections[sectionIndex]
        val scroll = ScrollView(activity)
        addView(scroll, LayoutParams(-1, 0, 1f))

        if (section.rows.isNotEmpty()) {
            val horizontal = HorizontalScrollView(activity)
            val table = LinearLayout(activity).apply {
                orientation = VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(24))
            }
            horizontal.addView(table)
            scroll.addView(horizontal)
            val cols = section.rows.maxOfOrNull { it.size } ?: 0
            val heading = LinearLayout(activity).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for (col in -1 until cols) {
                heading.addView(
                    cell(if (col < 0) "#" else columnLabel(col), true),
                    LayoutParams(dp(if (col < 0) 48 else 150), dp(42))
                )
            }
            table.addView(heading)
            rowStart = rowStart.coerceIn(0, (section.rows.size - 1).coerceAtLeast(0))
            for (r in rowStart until min(rowStart + 40, section.rows.size)) {
                val line = LinearLayout(activity).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                line.addView(cell("${r + 1}", true), LayoutParams(dp(48), -2))
                for (c in 0 until cols) {
                    line.addView(cell(section.rows[r].getOrNull(c) ?: "", r % 2 == 1), LayoutParams(dp(150), -2))
                }
                table.addView(line)
            }
            if (section.rows.size > 40) {
                val pages = LinearLayout(activity).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), 0, dp(8), 0)
                }
                pages.addView(iconButton(IconKind.BACK, "Earlier rows") {
                    rowStart = (rowStart - 40).coerceAtLeast(0)
                    render()
                }, LayoutParams(dp(48), dp(48)))
                pages.addView(
                    label("${rowStart + 1}–${min(rowStart + 40, section.rows.size)} / ${section.rows.size}", 12f, AppTheme.muted).apply {
                        gravity = Gravity.CENTER
                    },
                    LayoutParams(0, -2, 1f)
                )
                pages.addView(iconButton(IconKind.CHEVRON, "More rows") {
                    if (rowStart + 40 < section.rows.size) {
                        rowStart += 40
                        render()
                    }
                }, LayoutParams(dp(48), dp(48)))
                addView(pages, LayoutParams(-1, dp(48)))
            }
        } else {
            val useMarkdown = DocumentParser.extension(fileName) == "md" && renderMarkdown && query.isBlank()
            val text = label("", textSizeSp).apply {
                this.text = if (useMarkdown) MarkdownFormatter.format(section.text.ifBlank { "No readable text in this section." })
                else highlighted(section.text.ifBlank { "No readable text in this section." })
                setTextIsSelectable(true)
                setPadding(dp(18), dp(16), dp(18), dp(28))
                setLineSpacing(dp(4).toFloat(), 1.08f)
                setBackgroundColor(Color.TRANSPARENT)
            }
            scroll.addView(text)
        }
    }

    fun goToSection(index: Int) {
        if (index in document.sections.indices) {
            sectionIndex = index
            rowStart = 0
            render()
        }
    }

    fun previousSection() = goToSection(sectionIndex - 1)
    fun nextSection() = goToSection(sectionIndex + 1)

    fun showSectionPicker() {
        val sections = document.sections
        if (sections.size <= 1) return
        val items = sections.mapIndexed { idx, s ->
            SettingsSheet.Item.Action(
                icon = IconKind.DETAILS,
                title = s.title,
                checked = (idx == sectionIndex)
            ) { goToSection(idx) }
        }
        SettingsSheet.showSheet(
            activity, "Go to section", "${sections.size} sections",
            listOf(SettingsSheet.Group("Sections", items)),
            blurTarget = blurTarget ?: this
        )
    }

    fun showTextSizePicker() {
        val sizes = listOf("Small · 14" to 14f, "Default · 17" to 17f, "Large · 20" to 20f, "Extra large · 24" to 24f)
        val items = sizes.map { (name, value) ->
            SettingsSheet.Item.Action(
                icon = IconKind.PALETTE,
                title = name,
                checked = (textSizeSp == value)
            ) {
                textSizeSp = value
                render()
            }
        }
        SettingsSheet.showSheet(
            activity, "Text size", "Adjust reading text scale",
            listOf(SettingsSheet.Group("Size", items)),
            blurTarget = blurTarget ?: this
        )
    }

    fun showFindDialog() {
        val input = EditText(activity).apply {
            hint = "Find text"
            setSingleLine()
            setText(query)
            textSize = 16f
            setTextColor(AppTheme.ink)
            setHintTextColor(AppTheme.muted)
            contentDescription = "Find text in document"
            background = AppTheme.pill(activity, active = false, radiusDp = 14)
            setPadding(dp(14), 0, dp(14), 0)
        }
        resultLabel = label("", 12.5f, AppTheme.muted)

        val panel = LinearLayout(activity).apply {
            orientation = VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
            addView(input, LayoutParams(-1, dp(46)))
            addView(resultLabel, LayoutParams(-1, -2).apply { setMargins(dp(4), dp(8), dp(4), dp(14)) })
        }

        val btnRow = LinearLayout(activity).apply {
            orientation = HORIZONTAL
            gravity = Gravity.END
        }
        val clearBtn = TextView(activity).apply {
            text = "Clear"
            textSize = 14f
            setTextColor(AppTheme.ink)
            background = AppTheme.pill(activity, active = false, radiusDp = 18)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            setOnClickListener { input.setText(""); performSearch("") }
        }
        val findBtn = TextView(activity).apply {
            text = "Find next"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(AppTheme.pillActiveInk)
            background = AppTheme.pill(activity, active = true, radiusDp = 18)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            setOnClickListener { performSearch(input.text.toString()) }
        }
        AppTheme.attachPressEffect(clearBtn)
        AppTheme.attachPressEffect(findBtn)
        btnRow.addView(clearBtn, LayoutParams(-2, -2).apply { setMargins(0, 0, dp(10), 0) })
        btnRow.addView(findBtn)
        panel.addView(btnRow, LayoutParams(-1, -2))

        input.setOnEditorActionListener { _, _, _ ->
            performSearch(input.text.toString())
            true
        }

        SettingsSheet.showCustomSheet(
            activity,
            title = "Find in document",
            subtitle = fileName,
            content = panel,
            blurTarget = blurTarget ?: this
        )
    }

    private fun performSearch(value: String) {
        query = value.trim().take(200)
        if (query.isBlank()) {
            matches = emptyList()
            searchResult = -1
            searchKey = ""
            resultLabel.text = ""
            render()
            return
        }
        if (query != searchKey) {
            searchKey = query
            val results = mutableListOf<Match>()
            document.sections.forEachIndexed { index, section ->
                if (section.rows.isNotEmpty()) {
                    section.rows.forEachIndexed { r, cells ->
                        if (cells.any { it.contains(query, true) }) results.add(Match(index, r))
                    }
                } else if (section.text.contains(query, true)) {
                    results.add(Match(index))
                }
            }
            matches = results
            searchResult = -1
        }
        if (matches.isEmpty()) {
            resultLabel.text = "No matches for “$query”"
            render()
            return
        }
        searchResult = (searchResult + 1) % matches.size
        val match = matches[searchResult]
        sectionIndex = match.section
        rowStart = match.row / 40 * 40
        resultLabel.text = "Match ${searchResult + 1} of ${matches.size} · tap Find next"
        render()
    }

    private fun cell(value: String, shaded: Boolean) = label("", 14f).apply {
        text = highlighted(value.take(10_000))
        setTextIsSelectable(true)
        setPadding(dp(10), dp(12), dp(10), dp(12))
        background = GradientDrawable().apply {
            setColor(if (shaded) AppTheme.cardFill else Color.TRANSPARENT)
            setStroke(dp(1), AppTheme.divider)
        }
        minHeight = dp(46)
    }

    private fun columnLabel(index: Int): String {
        var n = index + 1
        var s = ""
        while (n > 0) {
            n--
            s = ('A' + n % 26) + s
            n /= 26
        }
        return s
    }

    private fun highlighted(text: String): CharSequence {
        if (query.isBlank()) return text
        return SpannableString(text).apply {
            var from = 0
            var count = 0
            while (from < text.length && count++ < 2000) {
                val found = text.indexOf(query, from, true)
                if (found < 0) break
                setSpan(BackgroundColorSpan(Color.rgb(91, 67, 12)), found, found + query.length, 0)
                from = found + query.length
            }
        }
    }
}
