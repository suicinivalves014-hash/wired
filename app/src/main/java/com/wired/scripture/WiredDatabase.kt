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
        createArchiveSchema(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createArchiveSchema(db)
        if (oldVersion < 3) createMemoryMembershipSchema(db)
    }

    private fun createArchiveSchema(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS archive_entities(
            id TEXT PRIMARY KEY NOT NULL,
            kind TEXT NOT NULL,
            name TEXT NOT NULL,
            subtitle TEXT NOT NULL DEFAULT '',
            source TEXT NOT NULL,
            external_id TEXT NOT NULL DEFAULT '',
            source_url TEXT NOT NULL DEFAULT '',
            metadata_json TEXT NOT NULL DEFAULT '{}',
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL,
            UNIQUE(source, external_id)
        )""".trimIndent())
        db.execSQL("""CREATE TABLE IF NOT EXISTS archive_books(
            entity_id TEXT PRIMARY KEY NOT NULL,
            author TEXT NOT NULL DEFAULT '',
            publisher TEXT NOT NULL DEFAULT '',
            edition TEXT NOT NULL DEFAULT '',
            publication_date TEXT NOT NULL DEFAULT '',
            reading_status TEXT NOT NULL DEFAULT 'PLANNED',
            rating INTEGER NOT NULL DEFAULT 0,
            review TEXT NOT NULL DEFAULT '',
            started_at INTEGER,
            finished_at INTEGER,
            cover BLOB,
            FOREIGN KEY(entity_id) REFERENCES archive_entities(id) ON DELETE CASCADE
        )""".trimIndent())
        db.execSQL("""CREATE TABLE IF NOT EXISTS archive_films(
            entity_id TEXT PRIMARY KEY NOT NULL,
            film_year INTEGER,
            rating REAL,
            liked INTEGER NOT NULL DEFAULT 0,
            rewatch INTEGER NOT NULL DEFAULT 0,
            watched_at TEXT NOT NULL DEFAULT '',
            review TEXT NOT NULL DEFAULT '',
            tags TEXT NOT NULL DEFAULT '',
            FOREIGN KEY(entity_id) REFERENCES archive_entities(id) ON DELETE CASCADE
        )""".trimIndent())
        db.execSQL("""CREATE TABLE IF NOT EXISTS archive_music(
            entity_id TEXT PRIMARY KEY NOT NULL,
            artist TEXT NOT NULL DEFAULT '',
            release_title TEXT NOT NULL DEFAULT '',
            released TEXT NOT NULL DEFAULT '',
            FOREIGN KEY(entity_id) REFERENCES archive_entities(id) ON DELETE CASCADE
        )""".trimIndent())
        db.execSQL("""CREATE TABLE IF NOT EXISTS archive_relations(
            id TEXT PRIMARY KEY NOT NULL,
            from_entity TEXT NOT NULL,
            to_entity TEXT NOT NULL,
            relation TEXT NOT NULL,
            origin TEXT NOT NULL DEFAULT 'PERSONAL',
            source_url TEXT NOT NULL DEFAULT '',
            created_at INTEGER NOT NULL,
            UNIQUE(from_entity,to_entity,relation),
            FOREIGN KEY(from_entity) REFERENCES archive_entities(id) ON DELETE CASCADE,
            FOREIGN KEY(to_entity) REFERENCES archive_entities(id) ON DELETE CASCADE
        )""".trimIndent())
        db.execSQL("""CREATE TABLE IF NOT EXISTS archive_notes(
            id TEXT PRIMARY KEY NOT NULL,
            entity_id TEXT NOT NULL,
            encrypted_payload BLOB NOT NULL,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL,
            FOREIGN KEY(entity_id) REFERENCES archive_entities(id) ON DELETE CASCADE
        )""".trimIndent())
        db.execSQL("""CREATE TABLE IF NOT EXISTS archive_quotes(
            id TEXT PRIMARY KEY NOT NULL,
            entity_id TEXT NOT NULL,
            encrypted_payload BLOB NOT NULL,
            locator TEXT NOT NULL DEFAULT '',
            created_at INTEGER NOT NULL,
            FOREIGN KEY(entity_id) REFERENCES archive_entities(id) ON DELETE CASCADE
        )""".trimIndent())
        db.execSQL("""CREATE TABLE IF NOT EXISTS archive_activity(
            id TEXT PRIMARY KEY NOT NULL,
            source TEXT NOT NULL,
            external_id TEXT NOT NULL,
            entity_id TEXT,
            activity_type TEXT NOT NULL,
            happened_at TEXT NOT NULL DEFAULT '',
            details TEXT NOT NULL DEFAULT '',
            imported_at INTEGER NOT NULL,
            UNIQUE(source, external_id),
            FOREIGN KEY(entity_id) REFERENCES archive_entities(id) ON DELETE SET NULL
        )""".trimIndent())
        db.execSQL("""CREATE TABLE IF NOT EXISTS archive_import_batches(
            id TEXT PRIMARY KEY NOT NULL,
            source TEXT NOT NULL,
            imported_at INTEGER NOT NULL,
            added_count INTEGER NOT NULL DEFAULT 0,
            duplicate_count INTEGER NOT NULL DEFAULT 0,
            conflict_count INTEGER NOT NULL DEFAULT 0,
            report_json TEXT NOT NULL DEFAULT '{}'
        )""".trimIndent())
        db.execSQL("""CREATE TABLE IF NOT EXISTS archive_sync_state(
            source TEXT PRIMARY KEY NOT NULL,
            last_synced_at INTEGER,
            cursor TEXT NOT NULL DEFAULT '',
            status TEXT NOT NULL DEFAULT 'IDLE',
            message TEXT NOT NULL DEFAULT ''
        )""".trimIndent())
        db.execSQL("""CREATE TABLE IF NOT EXISTS archive_cache(
            cache_key TEXT PRIMARY KEY NOT NULL,
            payload TEXT NOT NULL,
            fetched_at INTEGER NOT NULL
        )""".trimIndent())
        db.execSQL("""CREATE TABLE IF NOT EXISTS journal_time_capsules(
            id TEXT PRIMARY KEY NOT NULL,
            created_at INTEGER NOT NULL,
            unlock_at INTEGER NOT NULL,
            timezone_id TEXT NOT NULL,
            encrypted_payload BLOB NOT NULL
        )""".trimIndent())
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_archive_entity_name ON archive_entities(name COLLATE NOCASE)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_archive_relation_from ON archive_relations(from_entity)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_archive_relation_to ON archive_relations(to_entity)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_archive_activity_date ON archive_activity(happened_at)")
        createMemoryMembershipSchema(db)
    }

    private fun createMemoryMembershipSchema(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS archive_memory_nodes(
            entity_id TEXT PRIMARY KEY NOT NULL,
            added_at INTEGER NOT NULL,
            FOREIGN KEY(entity_id) REFERENCES archive_entities(id) ON DELETE CASCADE
        )""".trimIndent())
    }

    companion object {
        const val DATABASE_NAME = "wired_v2.db"
        const val DATABASE_VERSION = 3
    }
}
