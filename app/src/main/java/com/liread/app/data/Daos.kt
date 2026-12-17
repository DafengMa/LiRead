package com.liread.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {

    @Insert
    suspend fun insert(book: Book): Long

    @Update
    suspend fun update(book: Book)

    @Delete
    suspend fun delete(book: Book)

    @Query("SELECT * FROM books ORDER BY lastReadAt DESC, addedAt DESC")
    fun observeAll(): Flow<List<Book>>

    @Query("SELECT * FROM books ORDER BY lastReadAt DESC, addedAt DESC")
    suspend fun allOnce(): List<Book>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun byId(id: Long): Book?

    @Query("SELECT * FROM books WHERE id = :id")
    fun observeById(id: Long): Flow<Book?>

    @Query("UPDATE books SET lastOffset = :offset, lastProgress = :progress, lastReadAt = :time WHERE id = :id")
    suspend fun saveProgress(id: Long, offset: Int, progress: Float, time: Long)
}

@Dao
interface NoteDao {

    @Insert
    suspend fun insert(note: Note): Long

    @Update
    suspend fun update(note: Note)

    @Delete
    suspend fun delete(note: Note)

    @Query("SELECT * FROM notes WHERE bookId = :bookId ORDER BY startOffset ASC")
    fun observeByBook(bookId: Long): Flow<List<Note>>

    @Query("SELECT * FROM notes ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<Note>>

    @Query("SELECT * FROM notes WHERE bookId = :bookId ORDER BY createdAt DESC")
    suspend fun byBookOnce(bookId: Long): List<Note>

    @Query("SELECT * FROM notes WHERE content LIKE '%' || :q || '%' OR quote LIKE '%' || :q || '%' ORDER BY createdAt DESC LIMIT 100")
    suspend fun search(q: String): List<Note>
}