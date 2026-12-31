package com.liread.app.reader

import com.liread.app.format.TextCleanup
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File

/**
 * PDF 的文字层：给「原版页朗读」提供文字。
 *
 * PDF 阅读页显示的是位图，屏幕上没有可选文字，但 PDF 文件本身可能带文字层；
 * 这里用 PDFBox 按页抽取文字（并去掉页码），朗读直接读这份文字。
 * 扫描版 PDF 抽不出文字，会返回空串，调用方据此提示用户先 OCR。
 */
class PdfTextSource(private val path: String) {

    private var doc: PDDocument? = null
    private var failed = false
    private val cache = LinkedHashMap<Int, String>(CACHE_SIZE, 0.75f, true)

    /** 延迟加载：第一次真正取文字时才打开文档，避免进页面就卡主线程 */
    private fun document(): PDDocument? {
        if (failed) return null
        doc?.let { return it }
        return try {
            val loaded = PDDocument.load(File(path))
            doc = loaded
            loaded
        } catch (e: Exception) {
            failed = true
            null
        }
    }

    /** index 从 0 开始；没有文字层时返回空串 */
    @Synchronized
    fun text(index: Int): String {
        cache[index]?.let { return it }
        val document = document() ?: return ""
        if (index < 0 || index >= document.numberOfPages) return ""
        val raw = try {
            val stripper = PDFTextStripper().apply {
                lineSeparator = "\n"
                startPage = index + 1
                endPage = index + 1
            }
            stripper.getText(document)
        } catch (e: Exception) {
            ""
        }
        val cleaned = TextCleanup.cleanPageText(raw)
        while (cache.size >= CACHE_SIZE) {
            cache.keys.firstOrNull()?.let { cache.remove(it) } ?: break
        }
        cache[index] = cleaned
        return cleaned
    }

    @Synchronized
    fun close() {
        cache.clear()
        runCatching { doc?.close() }
        doc = null
    }

    private companion object {
        const val CACHE_SIZE = 8
    }
}
