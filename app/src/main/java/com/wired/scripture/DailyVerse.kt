package com.wired.scripture

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray

data class Verse(val text: String, val reference: String, val book: String, val theme: String)

private class VerseDatabase(context: Context) : SQLiteOpenHelper(context.applicationContext, "wired_scripture.db", null, 3) {
    private val appContext = context.applicationContext

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE verses (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            book TEXT NOT NULL, chapter INTEGER NOT NULL, verse INTEGER NOT NULL,
            text TEXT NOT NULL, translation TEXT NOT NULL, theme TEXT NOT NULL,
            UNIQUE(book, chapter, verse, translation)
        )""".trimIndent())
        db.execSQL("CREATE INDEX idx_verses_theme ON verses(theme)")
        createPassageTable(db)
        insertBundledVerses(db)
        insertBundledPassages(db)
    }

    private fun createPassageTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS passages (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            book TEXT NOT NULL, chapter INTEGER NOT NULL,
            start_verse INTEGER NOT NULL, end_verse INTEGER NOT NULL,
            reference TEXT NOT NULL, text TEXT NOT NULL,
            title TEXT NOT NULL, theme TEXT NOT NULL
        )""".trimIndent())
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_passages_theme ON passages(theme)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createPassageTable(db)
        }
        if (oldVersion < 3) {
            // Add bundled material without removing any rows already on the device.
            insertBundledVerses(db)
            val existingPassages = db.rawQuery("SELECT COUNT(*) FROM passages", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
            if (existingPassages == 0) insertBundledPassages(db)
        }
    }

    private fun insertBundledVerses(db: SQLiteDatabase) {
        db.beginTransaction()
        try {
            val json = appContext.assets.open("verses.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val rows = JSONArray(json)
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                db.execSQL(
                    "INSERT OR IGNORE INTO verses(book, chapter, verse, text, translation, theme) VALUES(?, ?, ?, ?, ?, ?)",
                    arrayOf(row.getString("book"), row.getInt("chapter"), row.getInt("verse"),
                        row.getString("text"), row.optString("translation", "ACF"), row.optString("theme", "reflexão"))
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun insertBundledPassages(db: SQLiteDatabase) {
        db.beginTransaction()
        try {
            val json = appContext.assets.open("passages.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val rows = JSONArray(json)
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                db.execSQL(
                    """INSERT INTO passages(book, chapter, start_verse, end_verse, reference, text, title, theme)
                       VALUES(?, ?, ?, ?, ?, ?, ?, ?)""".trimIndent(),
                    arrayOf(row.getString("book"), row.getInt("chapter"), row.getInt("start_verse"),
                        row.getInt("end_verse"), row.getString("reference"), row.getString("text"),
                        row.optString("title", ""), row.optString("theme", "reflexão"))
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun passageForSlot(slot: Long): Verse? {
        readableDatabase.use { db ->
            val themes = listOf("amor", "fé", "esperança", "sabedoria", "sofrimento", "paz", "perdão", "justiça", "reflexão")
            val preferred = themes[Math.floorMod(slot, themes.size.toLong()).toInt()]
            val themedCount = db.rawQuery(
                "SELECT COUNT(*) FROM passages WHERE theme=?",
                arrayOf(preferred)
            ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            val selection = if (themedCount > 0) "theme=?" else "1=1"
            val countArgs = if (themedCount > 0) arrayOf(preferred) else null
            val count = db.rawQuery("SELECT COUNT(*) FROM passages WHERE $selection", countArgs)
                .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            if (count == 0) return null
            val index = Math.floorMod(slot * 7919L + slot / 48L * 104729L, count.toLong()).toInt()
            val queryArgs = if (themedCount > 0) arrayOf(preferred, index.toString()) else arrayOf(index.toString())
            db.rawQuery(
                "SELECT text, reference, book, theme FROM passages WHERE $selection ORDER BY id LIMIT 1 OFFSET ?",
                queryArgs
            ).use { c ->
                if (!c.moveToFirst()) return null
                return Verse(c.getString(0), c.getString(1), c.getString(2), c.getString(3))
            }
        }
    }
}

object DailyVerse {
    @Volatile private var database: VerseDatabase? = null

    fun forCurrentSlot(context: Context): Verse {
        val db = database ?: synchronized(this) { database ?: VerseDatabase(context).also { database = it } }
        val prefs = context.getSharedPreferences("wired_settings", Context.MODE_PRIVATE)
        val intervalMinutes = prefs.getLong("refresh_minutes", 30L).coerceAtLeast(15L)
        val slot = System.currentTimeMillis() / (intervalMinutes * 60_000L)
        val manualOffset = prefs.getLong("manual_offset", 0L)
        return db.passageForSlot(slot + manualOffset)
            ?: Verse("As passagens estão sendo preparadas. Tente novamente em instantes.", "WIRED // PASSAGE INDEX", "WIRED", "system")
    }
}
