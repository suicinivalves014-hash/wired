package com.wired.scripture

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local foundation for WIRED 2.0.
 *
 * Journal and personal-note bodies are stored as encrypted blobs only.
 * Do not write plaintext journal text or coordinates to this database.
 * The encryption/key-management layer must be completed before exposing
 * journal write operations in the UI.
 */
class WiredDatabase(context: Context) : SQLiteOpenHelper(
    context,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE favorites (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                verse_reference TEXT NOT NULL UNIQUE,
                created_at INTEGER NOT NULL,
                collection_id INTEGER,
                FOREIGN KEY(collection_id) REFERENCES favorite_collections(id)
                    ON DELETE SET NULL
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE favorite_collections (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE journal_entries (
                id TEXT PRIMARY KEY NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                timezone_id TEXT NOT NULL,
                encrypted_payload BLOB NOT NULL
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE personal_notes (
                id TEXT PRIMARY KEY NOT NULL,
                verse_reference TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                encrypted_payload BLOB NOT NULL
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE reading_progress (
                book_id INTEGER PRIMARY KEY NOT NULL,
                chapter_number INTEGER NOT NULL,
                verse_number INTEGER NOT NULL DEFAULT 1,
                updated_at INTEGER NOT NULL
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE reading_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                book_id INTEGER NOT NULL,
                chapter_number INTEGER NOT NULL,
                opened_at INTEGER NOT NULL
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE reading_plans (
                id TEXT PRIMARY KEY NOT NULL,
                title TEXT NOT NULL,
                started_at INTEGER NOT NULL,
                completed_at INTEGER
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE reading_plan_days (
                plan_id TEXT NOT NULL,
                day_number INTEGER NOT NULL,
                passages TEXT NOT NULL,
                completed_at INTEGER,
                PRIMARY KEY(plan_id, day_number),
                FOREIGN KEY(plan_id) REFERENCES reading_plans(id) ON DELETE CASCADE
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX idx_journal_created ON journal_entries(created_at DESC)")
        db.execSQL("CREATE INDEX idx_history_opened ON reading_history(opened_at DESC)")
        db.execSQL("CREATE INDEX idx_notes_reference ON personal_notes(verse_reference)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future schema changes must use additive, data-preserving migrations.
        // Never drop user data as an upgrade shortcut.
    }

    companion object {
        const val DATABASE_NAME = "wired_v2.db"
        const val DATABASE_VERSION = 1
    }
}
