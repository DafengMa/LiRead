package com.liread.app.reader

import android.content.Context
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint

/**
 * 分页器：用 StaticLayout 按「一屏能放多少行」把整本书切成若干页。
 * 与阅读页里 TextView 使用同一套 Paint / 行距参数，保证显示与分页一致。
 */
object Paginator {

    private const val CHUNK = 20000

    fun paginateAll(
        text: String,
        width: Int,
        height: Int,
        paint: TextPaint,
        lineSpacing: Float
    ): List<IntRange> {
        val pages = ArrayList<IntRange>()
        if (text.isEmpty() || width <= 16 || height <= 16) return pages

        var start = 0
        while (start < text.length) {
            var end = (start + CHUNK).coerceAtMost(text.length)
            if (end < text.length) {
                // 尽量在段落边界断开，避免一句话被拆到两个 chunk
                val nl = text.indexOf('\n', end)
                if (nl in end until (end + 3000).coerceAtMost(text.length)) end = nl + 1
            }
            pages.addAll(paginateChunk(text, start, end, width, height, paint, lineSpacing))
            start = end
        }
        return pages
    }

    private fun paginateChunk(
        text: String,
        start: Int,
        end: Int,
        width: Int,
        height: Int,
        paint: TextPaint,
        lineSpacing: Float
    ): List<IntRange> {
        val result = ArrayList<IntRange>()
        val layout = try {
            StaticLayout.Builder.obtain(text, start, end, paint, width)
                .setLineSpacing(0f, lineSpacing)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .build()
        } catch (e: Exception) {
            return result
        }

        val lineCount = layout.lineCount
        var line = 0
        while (line < lineCount) {
            val top = layout.getLineTop(line)
            var next = line
            while (next < lineCount && layout.getLineBottom(next) - top <= height) {
                next++
            }
            if (next == line) next = line + 1
            val pageStart = if (line == 0) start else layout.getLineStart(line)
            val pageEnd = if (next >= lineCount) end else layout.getLineStart(next)
            if (pageEnd > pageStart) result.add(pageStart until pageEnd)
            line = next
        }
        return result
    }

    fun buildPaint(context: Context, settings: ReaderSettings): TextPaint {
        return TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            textSize = settings.textSizePx(context)
            typeface = settings.typeface() as Typeface
            color = settings.textColor
        }
    }
}