package com.liread.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.liread.app.format.BookParserFactory
import com.liread.app.format.Chapter
import com.liread.app.format.CoverExtractor
import com.liread.app.format.PdfOcrConverter
import com.liread.app.format.TextToPdfWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class SearchHit(
    val kind: String,
    val bookId: Long,
    val bookTitle: String,
    val offset: Int,
    val snippet: String
) {
    companion object {
        const val KIND_TEXT = "text"
        const val KIND_NOTE = "note"
    }
}

object ChaptersCodec {

    fun encode(chapters: List<Chapter>): String {
        val arr = JSONArray()
        chapters.forEach {
            arr.put(JSONObject().put("t", it.title).put("o", it.offset))
        }
        return arr.toString()
    }

    fun decode(json: String): List<Chapter> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Chapter(o.optString("t"), o.optInt("o"))
            }
        }.getOrDefault(emptyList())
    }
}

class BookRepository(
    private val context: Context,
    private val bookDao: BookDao,
    private val noteDao: NoteDao
) {

    fun observeBooks(): Flow<List<Book>> = bookDao.observeAll()
    fun observeBook(id: Long): Flow<Book?> = bookDao.observeById(id)
    fun observeNotes(bookId: Long): Flow<List<Note>> = noteDao.observeByBook(bookId)
    fun observeAllNotes(): Flow<List<Note>> = noteDao.observeAll()

    suspend fun bookById(id: Long): Book? = bookDao.byId(id)
    suspend fun booksOnce(): List<Book> = bookDao.allOnce()
    suspend fun notesByBook(bookId: Long): List<Note> = noteDao.byBookOnce(bookId)

    /** 导入本地书籍：复制进私有目录 → 解析成纯文本缓存 → 入库 */
    suspend fun importFromUri(uri: Uri): Book = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(uri) ?: "book_${System.currentTimeMillis()}.txt"
        val ext = displayName.substringAfterLast('.', "txt").lowercase(Locale.ROOT)
        val safeName = displayName.replace(Regex("[\\\\/:*?\"<>|]"), "_")

        val booksDir = File(context.filesDir, "books").apply { mkdirs() }
        val local = File(booksDir, "${System.currentTimeMillis()}_$safeName")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("无法读取该文件")
        input.use { ins -> local.outputStream().use { outs -> ins.copyTo(outs) } }

        registerFile(local, ext, displayName.substringBeforeLast('.'))
    }

    /** 导入一个已经落在本地磁盘上的书籍文件（下载得到的文件也走这里） */
    suspend fun importFromFile(file: File): Book = withContext(Dispatchers.IO) {
        val ext = file.extension.lowercase(Locale.ROOT).ifBlank { "txt" }
        registerFile(file, ext, file.nameWithoutExtension)
    }

    /** 判断一个 content Uri 是不是 PDF（用来决定要不要问「是否 OCR」） */
    fun isPdf(uri: Uri): Boolean {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        if (mime == "application/pdf") return true
        val name = queryDisplayName(uri)?.lowercase(Locale.ROOT) ?: return false
        return name.endsWith(".pdf")
    }

    private suspend fun registerFile(local: File, ext: String, fallbackTitle: String): Book {
        val parsed = BookParserFactory.parse(context, local, fallbackTitle)
        prepareCover(local, ext)
        val textDir = File(context.filesDir, "texts").apply { mkdirs() }
        val textFile = File(textDir, local.name + ".txt")
        textFile.writeText(parsed.text)

        val book = Book(
            title = parsed.title.ifBlank { fallbackTitle },
            author = parsed.author,
            format = ext,
            filePath = local.absolutePath,
            textPath = textFile.absolutePath,
            totalLength = parsed.text.length,
            chaptersJson = ChaptersCodec.encode(parsed.chapters),
            lastReadAt = System.currentTimeMillis()
        )
        return book.copy(id = bookDao.insert(book))
    }

    /** 给 PDF 生成首屏封面（书库列表用），失败不影响导入 */
    private fun prepareCover(local: File, ext: String) {
        if (ext != "pdf") return
        val cover = CoverExtractor.coverFile(context, local.absolutePath)
        if (cover.exists() && cover.length() > 0) return
        CoverExtractor.pdfCover(context, local, cover)
    }

    /** 老版本导入的书没有封面：进书库时补生成一次 */
    suspend fun ensureCover(book: Book): Boolean = withContext(Dispatchers.IO) {
        if (book.format != "pdf") return@withContext false
        val cover = CoverExtractor.coverFile(context, book.filePath)
        if (cover.exists() && cover.length() > 0) return@withContext false
        CoverExtractor.pdfCover(context, File(book.filePath), cover)
    }

    /** 把一本书反向导出成 PDF（EPUB/TXT 等 → PDF），并作为新书入库 */
    suspend fun bookToPdf(book: Book, onProgress: (Int) -> Unit = {}): Book =
        withContext(Dispatchers.IO) {
            val text = loadText(book)
            if (text.isBlank()) throw IllegalStateException("这本书没有可导出的文字内容")
            val booksDir = File(context.filesDir, "books").apply { mkdirs() }
            val safeTitle = "${book.title}（PDF）".replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val pdf = File(booksDir, "$safeTitle.pdf")
            TextToPdfWriter.write(text, pdf, onProgress)

            val textDir = File(context.filesDir, "texts").apply { mkdirs() }
            val textFile = File(textDir, pdf.name + ".txt")
            textFile.writeText(text)

            val newBook = Book(
                title = safeTitle,
                author = book.author,
                format = "pdf",
                filePath = pdf.absolutePath,
                textPath = textFile.absolutePath,
                totalLength = text.length,
                chaptersJson = book.chaptersJson,
                lastReadAt = System.currentTimeMillis()
            )
            val saved = newBook.copy(id = bookDao.insert(newBook))
            CoverExtractor.pdfCover(context, pdf, CoverExtractor.coverFile(context, pdf.absolutePath))
            saved
        }

    suspend fun loadText(book: Book): String = withContext(Dispatchers.IO) {
        runCatching { File(book.textPath).readText() }.getOrDefault("")
    }

    /**
     * 把 PDF 通过 OCR 转成 EPUB，并作为一本新书入库。
     * @param onProgress (已完成页数, 总页数)
     */
    suspend fun ocrPdfToEpub(book: Book, onProgress: (Int, Int) -> Unit): Book =
        withContext(Dispatchers.IO) {
            val source = File(book.filePath)
            if (!source.exists()) throw IllegalStateException("找不到原 PDF 文件")
            val targetDir = File(context.filesDir, "books").apply { mkdirs() }
            val targetTitle = "${book.title}（OCR 文字版）"

            val epub = PdfOcrConverter.convert(context, source, targetTitle, targetDir, onProgress)
            val parsed = BookParserFactory.parse(context, epub, targetTitle)

            val textDir = File(context.filesDir, "texts").apply { mkdirs() }
            val textFile = File(textDir, epub.name + ".txt")
            textFile.writeText(parsed.text)

            val newBook = Book(
                title = parsed.title.ifBlank { targetTitle },
                author = book.author,
                format = "epub",
                filePath = epub.absolutePath,
                textPath = textFile.absolutePath,
                totalLength = parsed.text.length,
                chaptersJson = ChaptersCodec.encode(parsed.chapters),
                lastReadAt = System.currentTimeMillis()
            )
            val saved = newBook.copy(id = bookDao.insert(newBook))
            // OCR 出来的 EPUB 沿用原 PDF 的封面，书库里一眼能认出是同一本书
            CoverExtractor.copyCover(context, book.filePath, epub.absolutePath)
            saved
        }

    suspend fun saveProgress(bookId: Long, offset: Int, progress: Float) = withContext(Dispatchers.IO) {
        bookDao.saveProgress(bookId, offset, progress, System.currentTimeMillis())
    }

    suspend fun addHighlight(bookId: Long, start: Int, end: Int, quote: String, color: Int) = withContext(Dispatchers.IO) {
        noteDao.insert(
            Note(
                bookId = bookId,
                type = Note.TYPE_HIGHLIGHT,
                startOffset = start,
                endOffset = end,
                quote = quote,
                color = color
            )
        )
    }

    suspend fun addThought(bookId: Long, start: Int, end: Int, quote: String, content: String) = withContext(Dispatchers.IO) {
        noteDao.insert(
            Note(
                bookId = bookId,
                type = Note.TYPE_THOUGHT,
                startOffset = start,
                endOffset = end,
                quote = quote,
                content = content,
                color = Note.HIGHLIGHT_YELLOW
            )
        )
    }

    suspend fun deleteNote(note: Note) = withContext(Dispatchers.IO) { noteDao.delete(note) }

    suspend fun deleteBook(book: Book) = withContext(Dispatchers.IO) {
        runCatching { File(book.filePath).delete() }
        runCatching { File(book.textPath).delete() }
        bookDao.delete(book)
    }

    /**
     * 全文搜索：同时搜「书正文」与「笔记正文 / 原文摘录」。
     */
    suspend fun searchAll(query: String): List<SearchHit> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()

        val hits = ArrayList<SearchHit>()
        val books = bookDao.allOnce()
        val titleMap = books.associate { it.id to it.title }

        noteDao.search(q).forEach { note ->
            hits.add(
                SearchHit(
                    kind = SearchHit.KIND_NOTE,
                    bookId = note.bookId,
                    bookTitle = titleMap[note.bookId] ?: "未知书籍",
                    offset = note.startOffset,
                    snippet = (note.content.ifBlank { note.quote }).replace("\n", " ")
                )
            )
        }

        for (book in books) {
            val text = runCatching { File(book.textPath).readText() }.getOrDefault("")
            if (text.isEmpty()) continue
            var from = 0
            var perBook = 0
            while (perBook < 20) {
                val index = text.indexOf(q, from, ignoreCase = true)
                if (index < 0) break
                val s = (index - 30).coerceAtLeast(0)
                val e = (index + q.length + 30).coerceAtMost(text.length)
                hits.add(
                    SearchHit(
                        kind = SearchHit.KIND_TEXT,
                        bookId = book.id,
                        bookTitle = book.title,
                        offset = index,
                        snippet = text.substring(s, e).replace("\n", " ")
                    )
                )
                from = index + q.length
                perBook++
            }
        }
        hits
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }
}