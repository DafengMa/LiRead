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
        // 先把整本按「章节 → 段落」重新组织：跨页的同一段在这里接起来，
        // 再按字数切成若干个 xhtml 文件（不再一页一个文件，否则每页边界都强制断段）。
        val chapters = buildChapters(pages)
        val chunks = buildChunks(chapters)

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

            chunks.forEach { chunk ->
                zip.putNextEntry(ZipEntry("OEBPS/${chunk.fileName}"))
                zip.write(pageXhtml(chunk, bookTitle).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            zip.putNextEntry(ZipEntry("OEBPS/nav.xhtml"))
            zip.write(navXhtml(chunks, bookTitle).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("OEBPS/content.opf"))
            zip.write(opf(bookTitle, chunks).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    /** 一章（或一整本没有章节标题时的「无标题」段）的段落集合 */
    private class ChapterBlock(val title: String?, val paragraphs: List<String>)

    /** 写到 EPUB 里的一个 xhtml 文件 */
    private class Chunk(
        val fileName: String,
        val heading: String?,
        val paragraphs: List<String>,
        val withHeading: Boolean
    )

    /**
     * 逐页文字 → 章节 + 段落。
     *
     * 两件事：
     * 1. 把和章节标题重复的首段去掉（标题已经单独写成 h1 了，正文不必再说一遍）；
     * 2. **跨页续段拼接**：上一页最后一段没有句末标点，就说明这段被翻页切开了，
     *    直接接上这一页开头，不再另起一段（断行就是这么来的）。
     */
    private fun buildChapters(pages: List<OcrPage>): List<ChapterBlock> {
        val chapters = ArrayList<ChapterBlock>()
        var currentTitle: String? = null
        var currentParas = ArrayList<String>()

        fun close() {
            if (currentParas.isNotEmpty() || currentTitle != null) {
                chapters.add(ChapterBlock(currentTitle, currentParas))
            }
            currentParas = ArrayList()
        }

        pages.forEach { page ->
            val title = guessChapterTitle(page)
            val blocks = page.text.split(Regex("\\n{2,}"))
                .map { it.trim().replace(Regex("\\n+"), " ") }
                .filter { it.isNotEmpty() }
                .toMutableList()

            if (title != null && blocks.isNotEmpty()) {
                val first = blocks.first()
                if (first.startsWith(title)) {
                    val rest = first.removePrefix(title).trim()
                    blocks.removeAt(0)
                    if (rest.isNotEmpty()) blocks.add(0, rest)
                }
            }

            if (title != null) {
                close()                 // 上一章收尾
                currentTitle = title    // 开新的一章
            }

            blocks.forEachIndexed { index, block ->
                val last = currentParas.lastOrNull()
                if (index == 0 && last != null && last.length >= 8 && !endsParagraph(last)) {
                    // 这段是上一页没写完的，接着写
                    currentParas[currentParas.lastIndex] = last + block
                } else {
                    currentParas.add(block)
                }
            }
        }
        close()
        return chapters
    }

    /** 段落是否已经写完（有句末标点 / 结尾是右引号右括号） */
    private fun endsParagraph(text: String): Boolean {
        val t = text.trimEnd()
        if (t.isEmpty()) return true
        val last = t.last()
        // 句号、问号、叹号、省略号、右引号右括号、句点：这句说完了
        if (last in "。！？!?….…”’」』）)》】") return true
        // 结尾是数字（年份、编号、页码）基本也到头了
        if (last.isDigit()) return true
        // 结尾是拉丁字母：英文句子可能被页切开，当作没说完
        if (last in 'a'..'z' || last in 'A'..'Z') return false
        // 逗号、顿号、分号、冒号……都是话没说完
        return false
    }

    /** 按字数把章节切成文件；目录只认每章的第一个文件 */
    private fun buildChunks(chapters: List<ChapterBlock>): List<Chunk> {
        val chunks = ArrayList<Chunk>()
        var seq = 0
        chapters.forEach { chapter ->
            var buffer = ArrayList<String>()
            var size = 0
            var first = true

            fun flush() {
                seq += 1
                chunks.add(
                    Chunk(
                        fileName = String.format(Locale.US, "chapter_%04d.xhtml", seq),
                        heading = chapter.title,
                        paragraphs = buffer.toList(),
                        withHeading = first && chapter.title != null
                    )
                )
                buffer = ArrayList()
                size = 0
                first = false
            }

            chapter.paragraphs.forEach { p ->
                buffer.add(p)
                size += p.length
                if (size >= MAX_CHUNK_CHARS) flush()
            }
            if (buffer.isNotEmpty() || first) flush()
        }
        if (chunks.isEmpty()) {
            chunks.add(Chunk("chapter_0001.xhtml", null, emptyList(), false))
        }
        return chunks
    }

    private fun guessChapterTitle(page: OcrPage): String? {
        page.heading?.let { return it }
        val firstLine = page.text.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: return null
        if (firstLine.length > 40) return null
        return if (HEADING_REGEX.containsMatchIn(firstLine)) firstLine else null
    }

    private fun pageXhtml(chunk: Chunk, bookTitle: String): String {
        val paragraphs = chunk.paragraphs

        // 段与段之间只用 <br/> 单换行，不再每段包一个 <p>：
        // <p> 在解析回纯文本时会前后各留一个空行，段距就变成两倍行距了。
        // 每段开头加两个全角空格做缩进，中文版式更接近纸书，也不依赖阅读器支持 CSS。
        // 注意这里不能写成 "<br/>\n"：<br/> 后面再跟一个换行字符，解析回纯文本时会变成两个换行 = 一个空行
        val body = paragraphs.joinToString("<br/>") { "　　${escape(it)}" }

        return buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
            append("<html xmlns=\"http://www.w3.org/1999/xhtml\">\n<head>\n")
            append("<meta charset=\"utf-8\"/>\n")
            append("<title>${escape(bookTitle)}</title>\n")
            append("<style>\n")
            append("body{line-height:1.6;margin:0 0.8em;}\n")
            append("h1{font-size:1.15em;margin:0.9em 0 0.5em;text-align:center;}\n")
            append("p{margin:0;line-height:1.6;}\n")
            append("</style>\n")
            append("</head>\n<body>\n")
            if (chunk.withHeading && !chunk.heading.isNullOrBlank()) {
                append("<h1>${escape(chunk.heading)}</h1>\n")
            }
            append("<p>").append(body).append("</p>\n")
            append("</body>\n</html>")
        }
    }

    private fun navXhtml(
        chunks: List<Chunk>,
        bookTitle: String
    ): String = buildString {
        // 目录只收真正的章节标题；整本都没标题时，用书名当唯一一条，
        // 不要造「正文」「第 N 页」这种假章节名——那会直接显示在阅读界面的标题位上
        val entries = ArrayList<Pair<String, String>>()
        chunks.filter { it.withHeading && !it.heading.isNullOrBlank() }
            .forEach { entries.add(it.fileName to it.heading!!) }
        if (entries.isEmpty()) {
            entries.add(chunks.first().fileName to bookTitle)
        }
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        append("<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\">\n")
        append("<head><title>目录</title></head>\n<body>\n")
        append("<nav epub:type=\"toc\" id=\"toc\"><h1>目录</h1><ol>\n")
        entries.forEach { (file, title) ->
            append("<li><a href=\"$file\">${escape(title)}</a></li>\n")
        }
        append("</ol></nav>\n</body>\n</html>")
    }

    private fun opf(bookTitle: String, chunks: List<Chunk>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        append("<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"bookid\">\n")
        append("<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">\n")
        append("<dc:title>${escape(bookTitle)}</dc:title>\n")
        append("<dc:language>zh</dc:language>\n")
        append("<dc:identifier id=\"bookid\">urn:liread:ocr:${System.currentTimeMillis()}</dc:identifier>\n")
        append("<dc:description>由 LiRead OCR 从 PDF 转换生成</dc:description>\n")
        append("</metadata>\n<manifest>\n")
        append("<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>\n")
        chunks.forEachIndexed { index, chunk ->
            append("<item id=\"p$index\" href=\"${chunk.fileName}\" media-type=\"application/xhtml+xml\"/>\n")
        }
        append("</manifest>\n<spine>\n")
        chunks.indices.forEach { append("<itemref idref=\"p$it\"/>\n") }
        append("</spine>\n</package>")
    }

    private fun escape(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    /** 单个 xhtml 文件放多少字就切下一个，避免一章太大的书解析吃内存 */
    private const val MAX_CHUNK_CHARS = 20000

    private const val CONTAINER_XML = """<?xml version="1.0" encoding="utf-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"""
}