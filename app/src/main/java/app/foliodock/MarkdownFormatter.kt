package app.foliodock

import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan

/**
 * Zero-dependency lightweight Markdown renderer using Android SpannableStringBuilder.
 * Handles headings, bold, italic, inline code, bullet items, and blockquotes safely.
 */
object MarkdownFormatter {
    fun format(source: String): CharSequence {
        val out = SpannableStringBuilder()
        var inCodeBlock = false
        val lines = source.split('\n')
        lines.forEachIndexed { idx, raw ->
            val line = raw.trimEnd('\r')
            val start = out.length
            when {
                line.trimStart().startsWith("```") -> {
                    inCodeBlock = !inCodeBlock
                }
                inCodeBlock -> {
                    out.append(line)
                    out.setSpan(TypefaceSpan("monospace"), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(BackgroundColorSpan(Color.rgb(24, 24, 28)), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(ForegroundColorSpan(Color.rgb(220, 220, 230)), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                line.startsWith("### ") -> {
                    appendInline(out, line.removePrefix("### "))
                    out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(RelativeSizeSpan(1.12f), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                line.startsWith("## ") -> {
                    appendInline(out, line.removePrefix("## "))
                    out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(RelativeSizeSpan(1.25f), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                line.startsWith("# ") -> {
                    appendInline(out, line.removePrefix("# "))
                    out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(RelativeSizeSpan(1.42f), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                line.startsWith("> ") -> {
                    out.append("│ ")
                    out.setSpan(ForegroundColorSpan(Color.rgb(120, 120, 130)), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    val contentStart = out.length
                    appendInline(out, line.removePrefix("> "))
                    out.setSpan(StyleSpan(Typeface.ITALIC), contentStart, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(ForegroundColorSpan(Color.rgb(195, 195, 205)), contentStart, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                    val indent = line.takeWhile { it == ' ' || it == '\t' }
                    out.append(indent).append("• ")
                    appendInline(out, line.trimStart().drop(2))
                }
                else -> appendInline(out, line)
            }
            if (idx < lines.lastIndex && !(line.trimStart().startsWith("```") && !inCodeBlock)) {
                out.append('\n')
            } else if (idx < lines.lastIndex && line.trimStart().startsWith("```")) {
                out.append('\n')
            }
        }
        return out
    }

    private fun appendInline(out: SpannableStringBuilder, text: String) {
        var i = 0
        while (i < text.length) {
            if (text.startsWith("**", i)) {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    val start = out.length
                    out.append(text.substring(i + 2, end))
                    out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 2
                    continue
                }
            }
            if (text[i] == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    val start = out.length
                    out.append(text.substring(i + 1, end))
                    out.setSpan(TypefaceSpan("monospace"), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(BackgroundColorSpan(Color.rgb(28, 28, 34)), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 1
                    continue
                }
            }
            if (text[i] == '*' && (i + 1 < text.length && text[i + 1] != ' ')) {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    val start = out.length
                    out.append(text.substring(i + 1, end))
                    out.setSpan(StyleSpan(Typeface.ITALIC), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 1
                    continue
                }
            }
            out.append(text[i])
            i++
        }
    }
}
