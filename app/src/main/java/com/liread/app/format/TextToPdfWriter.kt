package com.liread.app.format

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File

/**
 * 纯文本 → PDF（A4，72dpi 版面）。
 * 用于「EPUB / 其他书 → 转回 PDF」：按页排版、绘制文字、带页码，产出标准 PDF。
 */
object TextToPdfWriter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 52
    private const val FONT_SIZE = 12f
    private const val LINE_SPACING = 1.55f
    private const val CHUNK = 8000

    fun write(text: String, outFile: File, onProgress: (pageCount: Int) -> Unit = {}) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = FONT_SIZE
            typeface = Typeface.SERIF
            color = Color.BLACK
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9f
            color = Color.GRAY
            textAlign = Paint.Align.CENTER
        }
        val bodyWidth = PAGE_WIDTH - MARGIN * 2
        val bodyHeight = PAGE_HEIGHT - MARGIN * 2

        val document = PdfDocument()
        var pageNumber = 1
        var start = 0

        try {
            while (start < text.length) {
                var chunkEnd = (start + CHUNK).coerceAtMost(text.length)
                if (chunkEnd < text.length) {
                    val newline = text.indexOf('\n', chunkEnd)
                    if (newline in chunkEnd until (chunkEnd + 2000).coerceAtMost(text.length)) {
                        chunkEnd = newline + 1
                    }
                }

                val layout = StaticLayout.Builder.obtain(text, start, chunkEnd, paint, bodyWidth)
                    .setLineSpacing(0f, LINE_SPACING)
                    .setIncludePad(false)
                    .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                    .build()

                var line = 0
                while (line < layout.lineCount) {
                    var next = line
                    while (next < layout.lineCount &&
                        layout.getLineBottom(next) - layout.getLineTop(line) <= bodyHeight
                    ) {
                        next++
                    }
                    if (next == line) next = line + 1

                    val page = document.startPage(
                        PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                    )
                    val canvas = page.canvas
                    canvas.save()
                    canvas.clipRect(
                        MARGIN.toFloat(),
                        MARGIN.toFloat(),
                        (PAGE_WIDTH - MARGIN).toFloat(),
                        (PAGE_HEIGHT - MARGIN).toFloat()
                    )
                    canvas.translate(MARGIN.toFloat(), MARGIN.toFloat() - layout.getLineTop(line))
                    layout.draw(canvas)
                    canvas.restore()
                    canvas.drawText(
                        pageNumber.toString(),
                        PAGE_WIDTH / 2f,
                        PAGE_HEIGHT - MARGIN / 2f,
                        footerPaint
                    )
                    document.finishPage(page)

                    pageNumber++
                    line = next
                    onProgress(pageNumber)
                }
                start = chunkEnd
            }

            if (pageNumber == 1) {
                val page = document.startPage(
                    PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
                )
                document.finishPage(page)
            }

            outFile.parentFile?.mkdirs()
            outFile.outputStream().use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }
}