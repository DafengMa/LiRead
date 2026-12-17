package com.liread.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [Book::class, Note::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun noteDao(): NoteDao
}

/**
 * 极简依赖容器，避免引入额外的 DI 框架。
 */
object Graph {

    lateinit var db: AppDatabase
        private set

    lateinit var repo: BookRepository
        private set

    fun init(context: Context) {
        if (::repo.isInitialized) return
        db = Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "liread.db")
            .fallbackToDestructiveMigration()
            .build()
        repo = BookRepository(context.applicationContext, db.bookDao(), db.noteDao())
    }
}