package com.liread.app.reader

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.liread.app.data.Book
import com.liread.app.data.ChaptersCodec
import com.liread.app.data.Graph
import com.liread.app.data.Note
import com.liread.app.format.Chapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ReaderViewModel(
    app: Application,
    private val bookId: Long,
    private val initialOffset: Int
) : AndroidViewModel(app) {

    private val repo = Graph.repo
    private val appContext = app

    var book by mutableStateOf<Book?>(null)
        private set
    var text by mutableStateOf("")
        private set
    var chapters by mutableStateOf<List<Chapter>>(emptyList())
        private set
    var pages by mutableStateOf<List<IntRange>>(emptyList())
        private set
    var pageIndex by mutableStateOf(0)
        private set
    var loading by mutableStateOf(true)
        private set
    var notes by mutableStateOf<List<Note>>(emptyList())
        private set
    var settings by mutableStateOf(ReaderSettings.load(app))
        private set

    /** 递增的跳转信号：阅读页据此把 Pager 滚到 [pageIndex] */
    var jumpToken by mutableStateOf(0)
        private set

    private var contentWidth = 0
    private var contentHeight = 0
    private var anchor = -1
    private var paginateJob: Job? = null

    init {
        viewModelScope.launch {
            val b = repo.bookById(bookId)
            if (b != null) {
                book = b
                text = repo.loadText(b)
                chapters = ChaptersCodec.decode(b.chaptersJson)
                anchor = if (initialOffset >= 0) initialOffset else b.lastOffset
                if (contentWidth > 0) repaginate(anchor)
            }
            loading = false
        }
        viewModelScope.launch {
            repo.observeNotes(bookId).collect { notes = it }
        }
    }

    fun onContentSizeChanged(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (width == contentWidth && height == contentHeight) return
        val keep = currentOffset()
        contentWidth = width
        contentHeight = height
        repaginate(keep)
    }

    fun repaginate(anchorOffset: Int) {
        if (contentWidth <= 0 || contentHeight <= 0 || text.isEmpty()) return
        paginateJob?.cancel()
        val snapshot = settings
        paginateJob = viewModelScope.launch {
            loading = true
            val paint = Paginator.buildPaint(appContext, snapshot)
            val result = withContext(Dispatchers.Default) {
                Paginator.paginateAll(text, contentWidth, contentHeight, paint, snapshot.lineSpacing)
            }
            pages = result
            pageIndex = result.indexOfLast { it.first <= anchorOffset }.coerceAtLeast(0)
            loading = false
        }
    }

    fun currentOffset(): Int = pages.getOrNull(pageIndex)?.first ?: anchor.coerceAtLeast(0)

    fun onPageChange(index: Int) {
        if (pages.isEmpty()) return
        val target = index.coerceIn(0, pages.lastIndex)
        if (target == pageIndex) return
        pageIndex = target
        persistProgress()
    }

    fun jumpToOffset(offset: Int) {
        if (pages.isEmpty()) {
            anchor = offset
            return
        }
        pageIndex = pages.indexOfLast { it.first <= offset }.coerceAtLeast(0)
        persistProgress()
        jumpToken++
    }

    fun nextPage(): Boolean {
        if (pageIndex >= pages.lastIndex) return false
        pageIndex++
        jumpToken++
        persistProgress()
        return true
    }

    private fun persistProgress() {
        val page = pages.getOrNull(pageIndex) ?: return
        val total = text.length.coerceAtLeast(1)
        viewModelScope.launch {
            repo.saveProgress(bookId, page.first, page.first.toFloat() / total)
        }
    }

    fun updateSettings(new: ReaderSettings) {
        settings = new
        new.save(appContext)
        repaginate(currentOffset())
    }

    fun updateTts(rate: Float? = null, volume: Float? = null) {
        val new = settings.copy(
            ttsRate = rate ?: settings.ttsRate,
            ttsVolume = volume ?: settings.ttsVolume
        )
        settings = new
        new.save(appContext)
    }

    fun addHighlight(start: Int, end: Int, quote: String, color: Int = Note.HIGHLIGHT_YELLOW) {
        if (end <= start || quote.isBlank()) return
        viewModelScope.launch { repo.addHighlight(bookId, start, end, quote, color) }
    }

    fun addThought(start: Int, end: Int, quote: String, content: String) {
        viewModelScope.launch {
            repo.addThought(bookId, start, end, quote, content.ifBlank { "（仅摘录）" })
        }
    }

    fun deleteNote(note: Note) {
        viewModelScope.launch { repo.deleteNote(note) }
    }

    suspend fun findInBook(query: String): List<Int> = withContext(Dispatchers.Default) {
        val q = query.trim()
        if (q.isEmpty() || text.isEmpty()) return@withContext emptyList<Int>()
        val hits = ArrayList<Int>()
        var from = 0
        while (hits.size < 200) {
            val index = text.indexOf(q, from, ignoreCase = true)
            if (index < 0) break
            hits.add(index)
            from = index + q.length
        }
        hits
    }

    fun snippetAt(offset: Int, length: Int = 30): String {
        if (text.isEmpty()) return ""
        val s = (offset - length).coerceAtLeast(0)
        val e = (offset + length).coerceAtMost(text.length)
        return text.substring(s, e).replace("\n", " ")
    }

    override fun onCleared() {
        persistProgress()
        super.onCleared()
    }

    companion object {
        fun factory(app: Application, bookId: Long, initialOffset: Int): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ReaderViewModel(app, bookId, initialOffset) as T
            }
    }
}