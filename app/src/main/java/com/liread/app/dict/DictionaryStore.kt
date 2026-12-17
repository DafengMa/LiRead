package com.liread.app.dict

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.liread.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.zip.GZIPInputStream

/**
 * 内置离线词典：CC-CEDICT（中英双向，约 12.5 万词条，CC BY-SA 3.0）。
 *
 * 首次查词时把 APK 里打包的 cedict_gz 导入到 SQLite，之后纯本地查询、完全离线。
 * - 中文词 → 英释
 * - 英文词 → 通过反向索引找到含该义项的中文词条
 */
class DictionaryStore private constructor(private val context: Context) {

    data class Entry(val simplified: String, val traditional: String, val pinyin: String, val defs: List<String>)

    @Volatile
    var ready: Boolean = false
        private set

    private val lock = Any()

    private val helper = object : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE entry(_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "simp TEXT NOT NULL, trad TEXT NOT NULL, pinyin TEXT NOT NULL, defs TEXT NOT NULL)"
            )
            db.execSQL("CREATE INDEX idx_entry_simp ON entry(simp)")
            db.execSQL("CREATE TABLE en(word TEXT NOT NULL, eid INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX idx_en_word ON en(word)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS entry")
            db.execSQL("DROP TABLE IF EXISTS en")
            onCreate(db)
        }
    }

    /** 数据库是否已建好（用于设置页展示状态） */
    fun isBuilt(): Boolean = context.getDatabasePath(DB_NAME).let { it.exists() && it.length() > 1024 * 1024 }

    fun entryCount(): Int = runCatching {
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM entry", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
    }.getOrDefault(0)

    suspend fun ensureReady(onProgress: (Int) -> Unit = {}) = withContext(Dispatchers.IO) {
        if (ready) return@withContext
        synchronized(lock) {
            if (ready) return@synchronized
            val db = helper.writableDatabase
            val count = runCatching {
                db.rawQuery("SELECT COUNT(*) FROM entry", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
            }.getOrDefault(0)
            if (count < 1000) {
                importFromRaw(db, onProgress)
            }
            ready = true
        }
        Unit
    }

    private fun importFromRaw(db: SQLiteDatabase, onProgress: (Int) -> Unit) {
        db.beginTransaction()
        try {
            db.delete("entry", null, null)
            db.delete("en", null, null)
            val insertEntry = db.compileStatement(
                "INSERT INTO entry(simp, trad, pinyin, defs) VALUES(?, ?, ?, ?)"
            )
            val insertEn = db.compileStatement("INSERT INTO en(word, eid) VALUES(?, ?)")

            var imported = 0
            context.resources.openRawResource(R.raw.cedict_gz).use { raw ->
                GZIPInputStream(raw, 1 shl 16).bufferedReader(Charsets.UTF_8).use { reader ->
                    reader.forEachLine { line ->
                        if (line.isEmpty() || line[0] == '#') return@forEachLine
                        val parsed = parseLine(line) ?: return@forEachLine

                        insertEntry.clearBindings()
                        insertEntry.bindString(1, parsed.simplified)
                        insertEntry.bindString(2, parsed.traditional)
                        insertEntry.bindString(3, parsed.pinyin)
                        insertEntry.bindString(4, parsed.defs.joinToString("/"))
                        val id = insertEntry.executeInsert()

                        parsed.defs.take(3).forEach { def ->
                            englishTokens(def).forEach { token ->
                                insertEn.clearBindings()
                                insertEn.bindString(1, token)
                                insertEn.bindLong(2, id)
                                insertEn.executeInsert()
                            }
                        }

                        imported++
                        if (imported % 10000 == 0) onProgress(imported)
                    }
                }
            }
            db.setTransactionSuccessful()
            onProgress(imported)
        } finally {
            db.endTransaction()
        }
    }

    private fun parseLine(line: String): Entry? {
        val match = LINE_REGEX.find(line) ?: return null
        val traditional = match.groupValues[1]
        val simplified = match.groupValues[2]
        val pinyin = match.groupValues[3]
        val defs = match.groupValues[4].split('/').map { it.trim() }.filter { it.isNotEmpty() }
        if (simplified.isEmpty() || defs.isEmpty()) return null
        return Entry(simplified, traditional, pinyin, defs)
    }

    private fun englishTokens(def: String): List<String> {
        val cleaned = def
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("[^A-Za-z\\- ]"), " ")
            .lowercase()
        return cleaned.split(' ')
            .map { it.trim('-') }
            .filter { it.length in 3..24 && it !in STOP_WORDS }
            .distinct()
            .take(6)
    }

    suspend fun lookup(query: String, onProgress: (Int) -> Unit = {}): List<Entry> = withContext(Dispatchers.IO) {
        val raw = query.trim().replace('\u3000', ' ').take(30)
        if (raw.isEmpty()) return@withContext emptyList()
        ensureReady(onProgress)

        val db = helper.readableDatabase
        val result = LinkedHashMap<String, Entry>()

        if (CONTAINS_CJK.containsMatchIn(raw)) {
            // 1. 整词精确
            queryCjk(db, "SELECT simp, trad, pinyin, defs FROM entry WHERE simp = ? OR trad = ? LIMIT 30", arrayOf(raw, raw), result)
            // 2. 前缀（输入「的」可以出「的确」等）
            if (result.isEmpty() && raw.length <= 6) {
                queryCjk(db, "SELECT simp, trad, pinyin, defs FROM entry WHERE simp LIKE ? LIMIT 40", arrayOf("$raw%"), result)
            }
            // 3. 长句子：取最长可查前缀 + 后缀
            if (result.isEmpty() && raw.length > 3) {
                for (len in minOf(raw.length - 1, 8) downTo 2) {
                    queryCjk(db, "SELECT simp, trad, pinyin, defs FROM entry WHERE simp = ? LIMIT 5", arrayOf(raw.take(len)), result)
                    if (result.isNotEmpty()) break
                }
                if (result.isEmpty()) {
                    for (len in minOf(raw.length - 1, 8) downTo 2) {
                        queryCjk(db, "SELECT simp, trad, pinyin, defs FROM entry WHERE simp = ? LIMIT 5", arrayOf(raw.takeLast(len)), result)
                        if (result.isNotEmpty()) break
                    }
                }
            }
        } else {
            val word = raw.lowercase().trim { it !in 'a'..'z' && it != '-' && it != ' ' }
            if (word.isNotEmpty()) {
                // 英文 → 中文：先整词，再词首匹配
                db.rawQuery(
                    "SELECT e.simp, e.trad, e.pinyin, e.defs FROM en JOIN entry e ON e._id = en.eid " +
                        "WHERE en.word = ? AND en.eid IN (SELECT MIN(eid) FROM en WHERE word = ? GROUP BY eid) LIMIT 30",
                    arrayOf(word, word)
                ).use { c -> readRows(c, result) }
                if (result.isEmpty()) {
                    db.rawQuery(
                        "SELECT e.simp, e.trad, e.pinyin, e.defs FROM en JOIN entry e ON e._id = en.eid " +
                            "WHERE en.word LIKE ? LIMIT 30",
                        arrayOf("$word%")
                    ).use { c -> readRows(c, result) }
                }
            }
        }
        result.values.toList()
    }

    private fun queryCjk(db: SQLiteDatabase, sql: String, args: Array<String>, into: LinkedHashMap<String, Entry>) {
        db.rawQuery(sql, args).use { readRows(it, into) }
    }

    private fun readRows(cursor: android.database.Cursor, into: LinkedHashMap<String, Entry>) {
        while (cursor.moveToNext() && into.size < 40) {
            val simp = cursor.getString(0)
            val key = simp + "|" + cursor.getString(2)
            if (into.containsKey(key)) continue
            into[key] = Entry(
                simplified = simp,
                traditional = cursor.getString(1),
                pinyin = cursor.getString(2),
                defs = cursor.getString(3).split('/').filter { it.isNotBlank() }
            )
        }
    }

    companion object {
        private const val DB_NAME = "liread_dict.db"
        private const val DB_VERSION = 1

        private val LINE_REGEX = Regex("^(\\S+)\\s+(\\S+)\\s+\\[([^\\]]*)]\\s+/(.*)/\\s*$")
        private val CONTAINS_CJK = Regex("[\\u3400-\\u9FFF\\uF900-\\uFAFF]")

        private val STOP_WORDS = setOf(
            "the", "and", "for", "with", "that", "this", "from", "you", "your", "his", "her", "its",
            "they", "them", "their", "have", "has", "had", "was", "were", "are", "not", "but", "all",
            "one", "two", "can", "will", "would", "should", "may", "might", "also", "used", "into",
            "out", "over", "upon", "who", "what", "when", "where", "which", "how", "老", "very",
            "see", "e.g", "etc", "such", "some", "any", "more", "most", "than", "then", "there"
        )

        @Volatile
        private var instance: DictionaryStore? = null

        fun get(context: Context): DictionaryStore =
            instance ?: synchronized(this) {
                instance ?: DictionaryStore(context.applicationContext).also { instance = it }
            }
    }
}