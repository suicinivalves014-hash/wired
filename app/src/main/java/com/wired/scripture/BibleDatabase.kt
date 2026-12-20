package com.wired.scripture

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray

data class BibleBook(val id: Int, val name: String, val testament: String, val chapterCount: Int)
data class BibleVerse(val number: Int, val text: String)

class BibleDatabase(context: Context) : SQLiteOpenHelper(context.applicationContext, "wired_bible.db", null, 1) {
    private val app = context.applicationContext
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE books(id INTEGER PRIMARY KEY, name TEXT NOT NULL, testament TEXT NOT NULL, chapter_count INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE bible_verses(book_id INTEGER NOT NULL, chapter INTEGER NOT NULL, verse INTEGER NOT NULL, text TEXT NOT NULL, PRIMARY KEY(book_id,chapter,verse), FOREIGN KEY(book_id) REFERENCES books(id))")
        db.execSQL("CREATE INDEX idx_bible_text ON bible_verses(text)")
        val data = JSONArray(app.assets.open("bible.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
        db.beginTransaction()
        try {
            for (i in 0 until data.length()) {
                val book = data.getJSONObject(i)
                val id = book.getInt("id")
                val chapters = book.getJSONArray("chapters")
                db.execSQL("INSERT INTO books VALUES(?,?,?,?)", arrayOf(id, book.getString("name"), book.getString("testament"), chapters.length()))
                for (c in 0 until chapters.length()) {
                    val verses = chapters.getJSONArray(c)
                    for (v in 0 until verses.length()) {
                        db.execSQL("INSERT INTO bible_verses VALUES(?,?,?,?)", arrayOf(id, c + 1, v + 1, verses.getString(v)))
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) { }
    fun books(): List<BibleBook> = readableDatabase.rawQuery("SELECT id,name,testament,chapter_count FROM books ORDER BY id", null).use { c ->
        buildList { while (c.moveToNext()) add(BibleBook(c.getInt(0), c.getString(1), c.getString(2), c.getInt(3))) }
    }

    /** Resolve Portuguese abbreviations without confusing João (Jo) and Jó (Jó). */
    fun resolveBookId(referenceName: String): Int? {
        val raw = referenceName.trim().lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ")
        val aliases = mapOf(
            "jo" to 43, "joão" to 43, "joao" to 43, "john" to 43,
            "jó" to 18, "job" to 18
        )
        aliases[raw]?.let { return it }
        fun normalize(value: String): String = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").lowercase(java.util.Locale.ROOT)
            .replace(Regex("[^a-z0-9]"), "")
        val wanted = normalize(raw)
        return books().firstOrNull { normalize(it.name) == wanted }?.id
    }

    fun verses(bookId: Int, chapter: Int): List<BibleVerse> = readableDatabase.rawQuery(
        "SELECT verse,text FROM bible_verses WHERE book_id=? AND chapter=? ORDER BY verse",
        arrayOf(bookId.toString(), chapter.toString())
    ).use { c -> buildList { while (c.moveToNext()) add(BibleVerse(c.getInt(0), c.getString(1))) } }
    fun search(query: String, limit: Int = 100): List<String> {
        if (query.isBlank()) return emptyList()
        return readableDatabase.rawQuery(
            "SELECT b.name || ' ' || v.chapter || ':' || v.verse || ' — ' || v.text FROM bible_verses v JOIN books b ON b.id=v.book_id WHERE v.text LIKE ? LIMIT ?",
            arrayOf("%$query%", limit.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
    }
}
