package com.liread.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 一本书。
 *
 * [textPath] 指向解析后的纯文本缓存文件，所有阅读、分页、搜索都基于它，
 * 这样 txt / epub / pdf / md / html 在阅读器里可以走同一套逻辑。
 */
@Entity(tableName = "books")
data class Book(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val author: String = "",
    val format: String = "txt",
    val filePath: String = "",
    val textPath: String = "",
    val totalLength: Int = 0,
    val chaptersJson: String = "[]",
    val addedAt: Long = System.currentTimeMillis(),
    val lastOffset: Int = 0,
    val lastProgress: Float = 0f,
    val lastReadAt: Long = 0L
)

/**
 * 阅读笔记：可以是「划重点」（[TYPE_HIGHLIGHT]，带颜色底纹），
 * 也可以是「写感想」（[TYPE_THOUGHT]，带正文）。
 */
@Entity(tableName = "notes", indices = [Index("bookId")])
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val bookId: Long,
    val type: String = TYPE_HIGHLIGHT,
    val startOffset: Int = 0,
    val endOffset: Int = 0,
    val quote: String = "",
    val content: String = "",
    val color: Int = HIGHLIGHT_YELLOW,
    val createdAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val TYPE_HIGHLIGHT = "highlight"
        const val TYPE_THOUGHT = "thought"

        const val HIGHLIGHT_YELLOW = 0xFFFFE082.toInt()
        const val HIGHLIGHT_GREEN = 0xFFC8E6C9.toInt()
        const val HIGHLIGHT_BLUE = 0xFFB3E5FC.toInt()
        const val HIGHLIGHT_PINK = 0xFFF8BBD0.toInt()

        val HIGHLIGHT_COLORS = listOf(HIGHLIGHT_YELLOW, HIGHLIGHT_GREEN, HIGHLIGHT_BLUE, HIGHLIGHT_PINK)
    }
}