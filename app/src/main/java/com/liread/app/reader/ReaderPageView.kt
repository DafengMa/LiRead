package com.liread.app.reader

import android.content.Context
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.util.TypedValue
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.widget.TextView
import com.liread.app.data.Note

/** 选中文中词句后可执行的动作 */
enum class SelectionAction {
    LOOKUP,     // 查中英文词典
    WEB_SEARCH, // 上网搜索
    HIGHLIGHT,  // 划重点
    THOUGHT,    // 写感想
    SPEAK       // 朗读选段
}

/**
 * 阅读页视图：直接使用系统 TextView，好处是长按选中、选择手柄、浮动菜单
 * 都是系统原生体验。我们在原生浮动菜单里追加「查词 / 搜索 / 划重点 / 写感想 / 朗读」。
 */
class ReaderPageView(context: Context) : TextView(context) {

    var onAction: ((SelectionAction, Int, Int, String) -> Unit)? = null
    var onSelectionActive: ((Boolean) -> Unit)? = null

    private var pageStart = 0
    private var lastKey: String? = null

    private val idLookup = 0x4C520001
    private val idSearch = 0x4C520002
    private val idHighlight = 0x4C520003
    private val idThought = 0x4C520004
    private val idSpeak = 0x4C520005

    init {
        includeFontPadding = false
        setLineSpacing(0f, 1.7f)
        setTextIsSelectable(true)
        isVerticalScrollBarEnabled = false
        setPadding(0, 0, 0, 0)
        setTextColor(0xFF232323.toInt())
        customSelectionActionModeCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                menu.add(0, idLookup, 0, "查词")
                menu.add(0, idSearch, 1, "搜索")
                menu.add(0, idHighlight, 2, "划重点")
                menu.add(0, idThought, 3, "写感想")
                menu.add(0, idSpeak, 4, "朗读")
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                val start = selectionStart
                val end = selectionEnd
                if (start < 0 || end <= start) return false
                val quote = text.subSequence(start, end).toString()
                val action = when (item.itemId) {
                    idLookup -> SelectionAction.LOOKUP
                    idSearch -> SelectionAction.WEB_SEARCH
                    idHighlight -> SelectionAction.HIGHLIGHT
                    idThought -> SelectionAction.THOUGHT
                    idSpeak -> SelectionAction.SPEAK
                    else -> return false
                }
                onAction?.invoke(action, pageStart + start, pageStart + end, quote)
                mode.finish()
                return true
            }

            override fun onDestroyActionMode(mode: ActionMode) = Unit
        }
    }

    /**
     * 选中状态变化时通知外层：有选中文本时临时关闭 Pager 的横向滑动，
     * 否则拖动选择手柄会被翻页手势抢走。
     */
    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        onSelectionActive?.invoke(selStart != selEnd)
    }

    fun bind(
        pageText: String,
        pageStartOffset: Int,
        settings: ReaderSettings,
        highlights: List<Note>,
        speakingRange: IntRange? = null
    ) {
        pageStart = pageStartOffset
        val key = buildString {
            append(pageStartOffset).append('|').append(pageText.length).append('|')
            append(settings.fontSize).append(settings.fontKey).append(settings.textColor)
            append(settings.lineSpacing)
            highlights.forEach { append(it.id).append(it.startOffset).append(it.endOffset) }
        }
        val contentChanged = key != lastKey
        if (contentChanged) {
            lastKey = key
            cachedText = pageText
            cachedHighlights = highlights

            setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.fontSize)
            typeface = settings.typeface() as Typeface
            setTextColor(settings.textColor)
            setLineSpacing(0f, settings.lineSpacing)
        }

        // 朗读进度只换底色，不重排文字
        if (contentChanged || speakingRange != currentSpeaking) {
            currentSpeaking = speakingRange
            if (contentChanged) rebuildText() else updateSpeakingSpan()
        }
    }

    private var cachedText: String = ""
    private var cachedHighlights: List<Note> = emptyList()
    private var currentSpeaking: IntRange? = null

    private var spannable: SpannableString? = null
    private var speakingSpan: BackgroundColorSpan? = null

    /** 重建整页文字（只在内容/设置变化时做） */
    private fun rebuildText() {
        val text = SpannableString(cachedText)
        val pageEndOffset = pageStart + cachedText.length

        cachedHighlights.forEach { note ->
            val s = (note.startOffset - pageStart).coerceIn(0, cachedText.length)
            val e = (note.endOffset - pageStart).coerceIn(0, cachedText.length)
            if (note.startOffset < pageEndOffset && note.endOffset > pageStart && s < e) {
                text.setSpan(
                    BackgroundColorSpan(note.color),
                    s, e,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }

        spannable = text
        speakingSpan = null
        setText(text)
        updateSpeakingSpan()
    }

    /**
     * 只替换朗读高亮这一段 span（逐字推进时每 90ms 调一次），
     * 不动整页文字，所以不会重排、不会丢选中。
     */
    private fun updateSpeakingSpan() {
        val text = spannable ?: return
        speakingSpan?.let { text.removeSpan(it) }
        speakingSpan = null

        val range = currentSpeaking
        if (range != null) {
            val from = range.first.coerceIn(0, cachedText.length)
            val to = (range.last + 1).coerceIn(0, cachedText.length)
            if (from < to) {
                val span = BackgroundColorSpan(SPEAKING_BACKGROUND)
                text.setSpan(span, from, to, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                speakingSpan = span
            }
        }
        invalidate()
    }

    private companion object {
        /** 朗读中的句子底色：淡绿，与用户划重点的黄色区分 */
        const val SPEAKING_BACKGROUND = 0xFFCDEBC4.toInt()
    }
}