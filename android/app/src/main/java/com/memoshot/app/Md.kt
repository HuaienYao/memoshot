package com.memoshot.app

import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.QuoteSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan

/** Mini Markdown -> Spannable renderer mirroring the web renderer (headings, lists,
 *  quotes, code, tables as monospace lines, bold/italic/strike/links inline). */
object Md {
    private val CODE_BG = Color.rgb(238, 242, 255)

    fun strip(src: String): String = src
        .replace(Regex("(?m)^#{1,6}\\s+"), "")
        .replace(Regex("(?m)^>\\s?"), "")
        .replace(Regex("(?m)^\\s*[-*+]\\s+"), "• ")
        .replace("**", "").replace("`", "")
        .replace(Regex("\\[([^]]+)\\]\\([^)]+\\)"), "$1")
        .trim()

    fun render(src: String): SpannableStringBuilder {
        val out = SpannableStringBuilder()
        val lines = src.split("\n")
        var i = 0
        while (i < lines.size) {
            val ln = lines[i]
            when {
                ln.startsWith("```") -> {
                    val buf = StringBuilder(); i++
                    while (i < lines.size && !lines[i].startsWith("```")) { buf.append(lines[i]).append("\n"); i++ }
                    i++
                    val start = out.length
                    out.append(buf.toString().trimEnd('\n'))
                    out.setSpan(TypefaceSpan("monospace"), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(BackgroundColorSpan(Color.rgb(243, 244, 246)), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.append("\n\n")
                }
                ln.matches(Regex("#{1,6}\\s+.*")) -> {
                    val level = ln.takeWhile { it == '#' }.length
                    val start = out.length
                    inlineInto(out, ln.drop(level).trim())
                    out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(RelativeSizeSpan(when (level) { 1 -> 1.45f; 2 -> 1.3f; 3 -> 1.18f; else -> 1.08f }), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.append("\n\n"); i++
                }
                ln.startsWith(">") -> {
                    val start = out.length
                    inlineInto(out, ln.removePrefix(">").trim())
                    out.setSpan(QuoteSpan(Color.rgb(165, 180, 252)), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(ForegroundColorSpan(Color.rgb(107, 114, 128)), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.append("\n"); i++
                }
                ln.matches(Regex("\\s*[-*+]\\s+.*")) -> {
                    val item = ln.replace(Regex("^\\s*[-*+]\\s+"), "")
                    out.append("•  ")
                    val txt = item.replace(Regex("^\\[x]\\s+", RegexOption.IGNORE_CASE), "☑ ")
                        .replace(Regex("^\\[ ]\\s+"), "☐ ")
                    inlineInto(out, txt)
                    out.append("\n"); i++
                }
                ln.matches(Regex("\\s*\\d+[.)]\\s+.*")) -> {
                    val num = ln.trim().takeWhile { it.isDigit() || it == '.' || it == ')' }
                    out.append("$num  ")
                    inlineInto(out, ln.replace(Regex("^\\s*\\d+[.)]\\s+"), ""))
                    out.append("\n"); i++
                }
                ln.matches(Regex("\\s*(-{3,}|\\*{3,})\\s*")) -> { out.append("─".repeat(24)).append("\n\n"); i++ }
                ln.startsWith("|") && ln.endsWith("|") -> {
                    val start = out.length
                    while (i < lines.size && lines[i].startsWith("|")) {
                        val row = lines[i]
                        if (!row.contains("---")) {
                            out.append(row.trim('|').split("|").joinToString("  │  ") { it.trim() }).append("\n")
                        }
                        i++
                    }
                    out.setSpan(TypefaceSpan("monospace"), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.append("\n")
                }
                ln.isBlank() -> { out.append("\n"); i++ }
                else -> { inlineInto(out, ln); out.append("\n"); i++ }
            }
        }
        while (out.isNotEmpty() && out[out.length - 1] == '\n') out.delete(out.length - 1, out.length)
        return out
    }

    private val TOKEN = Regex("`([^`]+)`|\\*\\*([^*]+)\\*\\*|__([^_]+)__|~~([^~]+)~~|\\*([^*]+)\\*|\\[([^]]+)\\]\\((https?://[^)\\s]+)\\)")

    private fun inlineInto(out: SpannableStringBuilder, text: String) {
        var pos = 0
        for (m in TOKEN.findAll(text)) {
            if (m.range.first > pos) out.append(text.substring(pos, m.range.first))
            val start = out.length
            when {
                m.groupValues[1].isNotEmpty() -> {
                    out.append(m.groupValues[1])
                    out.setSpan(TypefaceSpan("monospace"), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(BackgroundColorSpan(CODE_BG), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                m.groupValues[2].isNotEmpty() || m.groupValues[3].isNotEmpty() -> {
                    out.append(m.groupValues[2].ifEmpty { m.groupValues[3] })
                    out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                m.groupValues[4].isNotEmpty() -> {
                    out.append(m.groupValues[4])
                    out.setSpan(StrikethroughSpan(), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                m.groupValues[5].isNotEmpty() -> {
                    out.append(m.groupValues[5])
                    out.setSpan(StyleSpan(Typeface.ITALIC), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                m.groupValues[6].isNotEmpty() -> {
                    out.append(m.groupValues[6])
                    out.setSpan(URLSpan(m.groupValues[7]), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(ForegroundColorSpan(Color.rgb(79, 70, 229)), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            pos = m.range.last + 1
        }
        if (pos < text.length) out.append(text.substring(pos))
    }
}
