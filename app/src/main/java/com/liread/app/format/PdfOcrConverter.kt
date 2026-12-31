package com.liread.app.format

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** OCR 出的一页文字 */
data class OcrPage(val number: Int, val text: String, val heading: String? = null)

/**
 * PDF → EPUB（OCR）。
 *
 * 思路：
 * 1. 用系统 [PdfRenderer] 把 PDF 每一页渲染成位图（扫描件也能渲染）；
 * 2. 交给 ML Kit 中文文字识别（离线模型，中英文混排都能识别）；
 * 3. 把逐页文字写成一个标准 EPUB 3 文件（mimetype / container.xml / content.opf / nav.xhtml / 每页一个 xhtml）。
 *
 * 产出的 EPUB 可以直接用 LiRead 打开，也可以导入 Kindle、多看、Apple Books 等阅读器。
 */
object PdfOcrConverter {

    private const val MAX_RENDER_WIDTH = 1700f
    private const val MAX_RENDER_HEIGHT = 2600f

    /** 首页首行像「第X章」之类的标题时，拿来做目录标题 */
    private val HEADING_REGEX = Regex(
        "^\\s*(第[0-9０-９一二三四五六七八九十百千万零〇两]{1,8}[章节回卷集部篇][^\\n]{0,30}|chapter\\s+\\d+.*)$",
        RegexOption.IGNORE_CASE
    )

    /**
     * @param onProgress (已完成页数, 总页数)，会在后台线程回调，UI 侧注意线程
     * @return 生成的 .epub 文件
     */
    suspend fun convert(
        context: Context,
        source: File,
        title: String,
        targetDir: File,
        onProgress: (done: Int, total: Int) -> Unit
    ): File = withContext(Dispatchers.Default) {
        if (!source.exists()) throw IllegalStateException("找不到原 PDF 文件")
        targetDir.mkdirs()

        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        val rawPages = ArrayList<Pair<Int, String>>()
        var totalPages = 0

        try {
            ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                val renderer = PdfRenderer(pfd)
                try {
                    totalPages = renderer.pageCount
                    for (index in 0 until totalPages) {
                        val page = renderer.openPage(index)
                        val bitmap = try {
                            renderPage(page)
                        } finally {
                            page.close()
                        }
                        onProgress(index, totalPages)
                        val text = try {
                            recognize(recognizer, bitmap)
                        } finally {
                            bitmap.recycle()
                        }
                        rawPages.add((index + 1) to text)
                    }
                    onProgress(totalPages, totalPages)
                } finally {
                    renderer.close()
                }
            }
        } catch (e: SecurityException) {
            throw IllegalStateException("这个 PDF 有密码或权限限制，无法渲染页面")
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("PDF 渲染失败：${e.message ?: e.javaClass.simpleName}")
        }

        // 先去掉页码、页眉页脚（跨页重复的短行），再决定留哪些页
        val headings = rawPages.associate { (number, text) ->
            number to text.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
        }
        val pages = TextCleanup.cleanPages(rawPages).map { page ->
            val first = headings[page.number]
            page.copy(heading = if (first != null && first.length <= 40 && HEADING_REGEX.containsMatchIn(first)) first else null)
        }

        if (pages.isEmpty()) {
            throw IllegalStateException("没有识别出文字，可能是纯图片且画质过低")
        }

        val safeTitle = title.ifBlank { "OCR 书籍" }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val outFile = File(targetDir, "$safeTitle.epub")
        writeEpub(outFile, safeTitle, pages)
        outFile
    }

    // ---------- 1. 渲染 ----------

    private fun renderPage(page: PdfRenderer.Page): Bitmap {
        if (page.width <= 0 || page.height <= 0) {
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
        val scale = minOf(
            MAX_RENDER_WIDTH / page.width,
            MAX_RENDER_HEIGHT / page.height,
            2.2f
        ).coerceAtLeast(1f)
        val width = (page.width * scale).toInt().coerceAtLeast(1)
        val height = (page.height * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bitmap
    }

    // ---------- 2. 识别 ----------

    private suspend fun recognize(recognizer: TextRecognizer, bitmap: Bitmap): String =
        suspendCancellableCoroutine { continuation ->
            val image = InputImage.fromBitmap(bitmap, 0)
            val pageHeight = bitmap.height
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    val builder = StringBuilder()
                    for (block in result.textBlocks) {
                        // 先按行筛掉页码/页脚：ML Kit 给了每行的包围盒，落在页边且含数字的短行直接丢
                        val lines = ArrayList<String>()
                        for (line in block.lines) {
                            val raw = line.text.trim()
                            if (raw.isEmpty()) continue
                            if (TextCleanup.isArtifactLine(raw, line.boundingBox, pageHeight)) continue
                            lines.add(raw)
                        }
                        val blockText = lines.joinToString("\n")
                        if (blockText.isNotBlank()) {
                            if (builder.isNotEmpty()) builder.append("\n\n")
                            builder.append(blockText)
                        }
                    }
                    if (continuation.isActive) continuation.resume(builder.toString())
                }
                .addOnFailureListener { error ->
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
        }

    // ---------- 3. 生成 EPUB ----------

    private fun writeEpub(outFile: File, bookTitle: String, pages: List<OcrPage>) {
        val files = ArrayList<Pair<String, String>>() // 文件名 to 章节标题

        ZipOutputStream(outFile.outputStream().buffered()).use { zip ->
            // mimetype 必须是第一个条目且不压缩，这是 EPUB 规范的硬要求
            val mime = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val mimeEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mime.size.toLong()
                crc = CRC32().apply { update(mime) }.value
            }
            zip.putNextEntry(mimeEntry)
            zip.write(mime)
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("META-INF/container.xml"))
            zip.write(CONTAINER_XML.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            pages.forEachIndexed { index, page ->
                val fileName = String.format(Locale.US, "page_%04d.xhtml", index + 1)
                // 没有识别出章节标题的页，不要再编一个「第 N 页」当标题：
                // 那会被写成正文里的 <h1>，读起来每翻一页就冒出一行页码。
                val chapterTitle = guessChapterTitle(page)
                files.add(fileName to (chapterTitle ?: ""))
                zip.putNextEntry(ZipEntry("OEBPS/$fileName"))
                zip.write(pageXhtml(chapterTitle, page.text).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            zip.putNextEntry(ZipEntry("OEBPS/nav.xhtml"))
            zip.write(navXhtml(bookTitle, files).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("OEBPS/content.opf"))
            zip.write(opf(bookTitle, files).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    private fun guessChapterTitle(page: OcrPage): String? {
        page.heading?.let { return it }
        val firstLine = page.text.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: return null
        if (firstLine.length > 40) return null
        return if (HEADING_REGEX.containsMatchIn(firstLine)) firstLine else null
    }

    private fun pageXhtml(chapterTitle: String?, text: String): String {
        val paragraphs = text.split(Regex("\\n{2,}"))
            .map { it.trim().replace(Regex("\\n+"), " ") }
            .filter { it.isNotEmpty() }

        // 段与段之间只用 <br/> 单换行，不再每段包一个 <p>：
        // <p> 在解析回纯文本时会前后各留一个空行，段距就变成两倍行距了。
        // 每段开头加两个全角空格做缩进，中文版式更接近纸书，也不依赖阅读器支持 CSS。
        // 注意这里不能写成 "<br/>\n"：<br/> 后面再跟一个换行字符，解析回纯文本时会变成两个换行 = 一个空行
        val body = paragraphs.joinToString("<br/>") { "　　${escape(it)}" }

        return buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
            append("<html xmlns=\"http://www.w3.org/1999/xhtml\">\n<head>\n")
            append("<meta charset=\"utf-8\"/>\n")
            append("<title>${escape(chapterTitle ?: "正文")}</title>\n")
            append("<style>\n")
            append("body{line-height:1.6;margin:0 0.8em;}\n")
            append("h1{font-size:1.15em;margin:0.9em 0 0.5em;text-align:center;}\n")
            append("p{margin:0;line-height:1.6;}\n")
            append("</style>\n")
            append("</head>\n<body>\n")
            if (!chapterTitle.isNullOrBlank()) append("<h1>${escape(chapterTitle)}</h1>\n")
            append("<p>").append(body).append("</p>\n")
            append("</body>\n</html>")
        }
    }

    private fun navXhtml(bookTitle: String, files: List<Pair<String, String>>): String = buildString {
        // 目录只收真正识别到章节标题的页；一页一个「第 N 页」的目录等于把页码又抄了一遍
        val titled = files.filter { it.second.isNotBlank() }
        val entries = if (titled.isNotEmpty()) titled else listOf((files.first().first) to "正文")
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        append("<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\">\n")
        append("<head><title>目录</title></head>\n<body>\n")
        append("<nav epub:type=\"toc\" id=\"toc\"><h1>目录</h1><ol>\n")
        entries.forEach { (file, chapterTitle) ->
            append("<li><a href=\"$file\">${escape(chapterTitle)}</a></li>\n")
        }
        append("</ol></nav>\n</body>\n</html>")
    }

    private fun opf(bookTitle: String, files: List<Pair<String, String>>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        append("<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"bookid\">\n")
        append("<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">\n")
        append("<dc:title>${escape(bookTitle)}</dc:title>\n")
        append("<dc:language>zh</dc:language>\n")
        append("<dc:identifier id=\"bookid\">urn:liread:ocr:${System.currentTimeMillis()}</dc:identifier>\n")
        append("<dc:description>由 LiRead OCR 从 PDF 转换生成</dc:description>\n")
        append("</metadata>\n<manifest>\n")
        append("<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>\n")
        files.forEachIndexed { index, pair ->
            append("<item id=\"p$index\" href=\"${pair.first}\" media-type=\"application/xhtml+xml\"/>\n")
        }
        append("</manifest>\n<spine>\n")
        files.indices.forEach { append("<itemref idref=\"p$it\"/>\n") }
        append("</spine>\n</package>")
    }

    private fun escape(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private const val CONTAINER_XML = """<?xml version="1.0" encoding="utf-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"""
}