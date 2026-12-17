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

        // 朗读进度：内容变了重建整页，只是进度变了就重挂一次带新底色的文字
        if (contentChanged || speakingRange != currentSpeaking) {
            currentSpeaking = speakingRange
            applyText()
        }
    }

    private var cachedText: String = ""
    private var cachedHighlights: List<Note> = emptyList()
    private var currentSpeaking: IntRange? = null

    /**
     * 生成「划重点 + 朗读高亮」叠加后的整页文字并挂给 TextView。
     *
     * 注意：TextView.setText 会把它复制成自己的 SpannedString，
     * 之后再对原来那个 Spannable 调 setSpan 是不会刷新到屏幕上的，
     * 所以每次朗读进度变化都必须重新 setText（只重挂 span，不改文字内容，
     * 因此不会重排换行）。
     */
    private fun applyText() {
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

        currentSpeaking?.let { range ->
            val from = range.first.coerceIn(0, cachedText.length)
            val to = (range.last + 1).coerceIn(0, cachedText.length)
            if (from < to) {
                text.setSpan(
                    BackgroundColorSpan(SPEAKING_BACKGROUND),
                    from, to,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }

        setText(text)
    }

    private companion object {
        /** 朗读中的句子底色：淡绿，与用户划重点的黄色区分 */
        const val SPEAKING_BACKGROUND = 0xFFBEE6AF.toInt()
    }
}