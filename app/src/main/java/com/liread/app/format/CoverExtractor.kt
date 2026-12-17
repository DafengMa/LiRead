package com.liread.app.format

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * 提取 PDF 的第一页作为书库封面。
 * 图存在 App 私有目录 covers/<bookId>.png，靠 id 关联，不需要改数据库表结构。
 */
object CoverExtractor {

    fun coverFile(context: Context, bookFilePath: String): File {
        val key = Integer.toHexString(bookFilePath.hashCode()) + "-" + bookFilePath.length
        return File(File(context.filesDir, "covers").apply { mkdirs() }, "$key.png")
    }

    fun pdfCover(context: Context, pdf: File, out: File, width: Int = 360): Boolean {
        if (!pdf.exists()) return false
        var descriptor: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        return try {
            descriptor = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(descriptor)
            if (renderer.pageCount <= 0) return false
            page = renderer.openPage(0)

            val w = width.coerceAtLeast(120)
            val h = (w * page.height.toFloat() / page.width.toFloat()).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

            out.parentFile?.mkdirs()
            out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
            bitmap.recycle()
            out.exists() && out.length() > 0
        } catch (e: Exception) {
            false
        } finally {
            runCatching { page?.close() }
            runCatching { renderer?.close() }
            runCatching { descriptor?.close() }
        }
    }

    /** 把一本 PDF 的封面复制给它的衍生书（例如 OCR 出来的 EPUB） */
    fun copyCover(context: Context, fromPath: String, toPath: String): Boolean {
        val from = coverFile(context, fromPath)
        if (!from.exists()) return false
        return runCatching {
            from.copyTo(coverFile(context, toPath), overwrite = true)
            true
        }.getOrDefault(false)
    }
}