package com.wired.scripture

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.UUID

data class BabelBook(
    val id: String,
    val title: String,
    val author: String,
    val rating: Int,
    val review: String,
    val status: String,
    val startedAt: Long?,
    val finishedAt: Long?,
    val cover: ByteArray?
)

class BabelStore(context: Context) : SQLiteOpenHelper(context.applicationContext, "babel_library.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE books(
            id TEXT PRIMARY KEY NOT NULL,
            title TEXT NOT NULL,
            author TEXT NOT NULL DEFAULT '',
            rating INTEGER NOT NULL DEFAULT 0,
            review TEXT NOT NULL DEFAULT '',
            status TEXT NOT NULL DEFAULT 'PLANNED',
            started_at INTEGER,
            finished_at INTEGER,
            cover BLOB
        )""".trimIndent())
        db.execSQL("CREATE INDEX idx_babel_finished ON books(finished_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Keep the personal reading archive intact; future migrations must be additive.
    }

    fun books(): List<BabelBook> = readableDatabase.rawQuery(
        "SELECT id,title,author,rating,review,status,started_at,finished_at,cover FROM books ORDER BY COALESCE(finished_at,started_at) DESC,title COLLATE NOCASE",
        null
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(BabelBook(
                c.getString(0), c.getString(1), c.getString(2), c.getInt(3), c.getString(4),
                c.getString(5), if (c.isNull(6)) null else c.getLong(6),
                if (c.isNull(7)) null else c.getLong(7), if (c.isNull(8)) null else c.getBlob(8)
            ))
        }
    }

    fun save(book: BabelBook) {
        require(book.title.isNotBlank()) { "Poné un título para el libro." }
        require(book.rating in 0..5) { "La puntuación tiene que estar entre 0 y 5." }
        require(book.status == "COMPLETED" || (book.rating == 0 && book.review.isBlank())) { "Solo podés puntuar y reseñar libros marcados como leídos." }
        val values = ContentValues().apply {
            put("id", book.id.ifBlank { UUID.randomUUID().toString() })
            put("title", book.title.trim())
            put("author", book.author.trim())
            put("rating", book.rating)
            put("review", book.review.trim())
            put("status", book.status)
            if (book.startedAt == null) putNull("started_at") else put("started_at", book.startedAt)
            if (book.finishedAt == null) putNull("finished_at") else put("finished_at", book.finishedAt)
            if (book.cover == null) putNull("cover") else put("cover", book.cover)
        }
        writableDatabase.insertWithOnConflict("books", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun delete(id: String) {
        writableDatabase.delete("books", "id=?", arrayOf(id))
    }

    fun completedInYear(year: Int): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM books WHERE finished_at IS NOT NULL AND strftime('%Y', finished_at / 1000, 'unixepoch', 'localtime')=?",
        arrayOf(year.toString())
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
}
