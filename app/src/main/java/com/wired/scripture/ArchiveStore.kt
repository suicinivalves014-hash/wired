package com.wired.scripture

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject
import java.util.UUID
import java.time.ZoneId

data class ArchiveEntity(
    val id: String,
    val kind: String,
    val name: String,
    val subtitle: String,
    val source: String,
    val externalId: String,
    val sourceUrl: String,
    val metadata: String
)

data class ArchiveRelation(
    val id: String,
    val fromId: String,
    val toId: String,
    val relation: String,
    val origin: String,
    val sourceUrl: String
)

data class ArchivedFilm(
    val entityId: String,
    val title: String,
    val year: Int?,
    val rating: Double?,
    val liked: Boolean,
    val rewatch: Boolean,
    val watchedAt: String,
    val review: String,
    val tags: String,
    val uri: String
)

/** One local index for imported and personal archive records. Journal text remains in JournalStore. */
class ArchiveStore(context: Context) {
    private val appContext = context.applicationContext
    private val database = WiredDatabase(appContext).writableDatabase

    init { if (appContext.getDatabasePath("babel_library.db").isFile) importLegacyBooks() }

    private fun importLegacyBooks() {
        val legacy = BabelStoreHolder.open(appContext.getDatabasePath("babel_library.db").absolutePath)
        try {
            val rows = legacy.rawQuery("SELECT id,title,author,rating,review,status,started_at,finished_at,cover FROM books", null)
            database.beginTransaction()
            try {
                rows.use { c -> while (c.moveToNext()) {
                    val id = c.getString(0)
                    val entity = ContentValues().apply {
                        put("id", "legacy-book:$id"); put("kind", "BOOK"); put("name", c.getString(1))
                        put("subtitle", c.getString(2)); put("source", "legacy-babel"); put("external_id", id)
                        put("source_url", ""); put("metadata_json", "{}"); put("created_at", System.currentTimeMillis()); put("updated_at", System.currentTimeMillis())
                    }
                    database.insertWithOnConflict("archive_entities", null, entity, SQLiteDatabase.CONFLICT_IGNORE)
                    val book = ContentValues().apply {
                        put("entity_id", "legacy-book:$id"); put("author", c.getString(2)); put("rating", c.getInt(3))
                        put("review", c.getString(4)); put("reading_status", c.getString(5))
                        if (c.isNull(6)) putNull("started_at") else put("started_at", c.getLong(6))
                        if (c.isNull(7)) putNull("finished_at") else put("finished_at", c.getLong(7))
                        if (c.isNull(8)) putNull("cover") else put("cover", c.getBlob(8))
                    }
                    database.insertWithOnConflict("archive_books", null, book, SQLiteDatabase.CONFLICT_IGNORE)
                } }
                database.setTransactionSuccessful()
            } finally { database.endTransaction() }
        } finally { legacy.close() }
    }

    fun saveEntity(
        kind: String, name: String, subtitle: String = "", source: String = "personal",
        externalId: String = "", sourceUrl: String = "", metadata: JSONObject = JSONObject(), id: String? = null
    ): String {
        require(name.isNotBlank()) { "Poné un nombre para guardar este registro." }
        val stableExternalId = externalId.ifBlank { id ?: UUID.randomUUID().toString() }
        val entityId = id ?: "$source:$stableExternalId"
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("id", entityId); put("kind", kind); put("name", name.trim()); put("subtitle", subtitle.trim())
            put("source", source); put("external_id", stableExternalId); put("source_url", sourceUrl)
            put("metadata_json", metadata.toString()); put("created_at", now); put("updated_at", now)
        }
        val inserted = database.insertWithOnConflict("archive_entities", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        if (inserted == -1L) {
            database.update("archive_entities", ContentValues().apply {
                put("kind", kind); put("name", name.trim()); put("subtitle", subtitle.trim())
                put("source_url", sourceUrl); put("metadata_json", metadata.toString()); put("updated_at", now)
            }, "id=?", arrayOf(entityId))
        }
        return entityId
    }

    fun saveBook(
        entityId: String, author: String, publisher: String = "", edition: String = "", publicationDate: String = "",
        status: String = "PLANNED", rating: Int = 0, review: String = "", startedAt: Long? = null,
        finishedAt: Long? = null, cover: ByteArray? = null
    ) {
        require(rating in 0..5)
        require(status in setOf("PLANNED", "READING", "COMPLETED"))
        val values = ContentValues().apply {
            put("entity_id", entityId); put("author", author); put("publisher", publisher); put("edition", edition)
            put("publication_date", publicationDate); put("reading_status", status); put("rating", rating); put("review", review)
            if (startedAt == null) putNull("started_at") else put("started_at", startedAt)
            if (finishedAt == null) putNull("finished_at") else put("finished_at", finishedAt)
            if (cover == null) putNull("cover") else put("cover", cover)
        }
        database.insertWithOnConflict("archive_books", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun ensureBook(entityId: String, author: String) {
        val values = ContentValues().apply { put("entity_id", entityId); put("author", author); put("reading_status", "PLANNED") }
        database.insertWithOnConflict("archive_books", null, values, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun saveMusic(entityId: String, artist: String, releaseTitle: String = "", released: String = "") {
        val values = ContentValues().apply { put("entity_id", entityId); put("artist", artist); put("release_title", releaseTitle); put("released", released) }
        database.insertWithOnConflict("archive_music", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun musicFolder(): List<ArchiveEntity> = database.rawQuery(
        "SELECT e.id,e.kind,e.name,e.subtitle,e.source,e.external_id,e.source_url,e.metadata_json FROM archive_entities e JOIN archive_music m ON m.entity_id=e.id ORDER BY e.name COLLATE NOCASE", null
    ).use { c -> buildList { while (c.moveToNext()) add(ArchiveEntity(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4),c.getString(5),c.getString(6),c.getString(7))) } }

    fun removeFromMusicFolder(entityId: String) { database.delete("archive_music", "entity_id=?", arrayOf(entityId)) }

    /** Films enter MEMORY only after an explicit user choice. Other saved archive records remain discoverable. */
    fun memoryEntities(): List<ArchiveEntity> = memoryQuery(null)
    fun memorySearch(query: String): List<ArchiveEntity> = memoryQuery(query)

    private fun memoryQuery(query: String?): List<ArchiveEntity> {
        val selection = if (query.isNullOrBlank()) "" else " AND (e.name LIKE ? OR e.subtitle LIKE ?)"
        val args = if (selection.isEmpty()) emptyArray() else arrayOf("%$query%", "%$query%")
        val sql = """SELECT e.id,e.kind,e.name,e.subtitle,e.source,e.external_id,e.source_url,e.metadata_json
            FROM archive_entities e LEFT JOIN archive_films f ON f.entity_id=e.id
            LEFT JOIN archive_memory_nodes n ON n.entity_id=e.id
            WHERE (f.entity_id IS NULL OR n.entity_id IS NOT NULL)$selection
            ORDER BY e.updated_at DESC,e.name COLLATE NOCASE LIMIT 250""".trimIndent()
        return database.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(ArchiveEntity(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4),c.getString(5),c.getString(6),c.getString(7))) } }
    }

    fun includeFilmInMemory(entityId: String) {
        require(database.rawQuery("SELECT 1 FROM archive_films WHERE entity_id=?", arrayOf(entityId)).use { it.moveToFirst() })
        database.insertWithOnConflict("archive_memory_nodes", null, ContentValues().apply {
            put("entity_id", entityId); put("added_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun isFilmInMemory(entityId: String): Boolean = database.rawQuery(
        "SELECT 1 FROM archive_memory_nodes WHERE entity_id=?", arrayOf(entityId)
    ).use { it.moveToFirst() }

    fun addRelation(fromId: String, toId: String, relation: String, origin: String = "PERSONAL", sourceUrl: String = ""): Boolean {
        require(fromId != toId && relation.isNotBlank())
        val values = ContentValues().apply {
            put("id", UUID.randomUUID().toString()); put("from_entity", fromId); put("to_entity", toId)
            put("relation", relation.trim()); put("origin", origin); put("source_url", sourceUrl); put("created_at", System.currentTimeMillis())
        }
        return database.insertWithOnConflict("archive_relations", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    fun removeRelation(id: String) { database.delete("archive_relations", "id=?", arrayOf(id)) }

    fun savePrivateNote(entityId: String, body: String, noteId: String? = null): String {
        require(body.isNotBlank())
        val id = noteId ?: UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("id", id); put("entity_id", entityId); put("encrypted_payload", JournalCrypto.encrypt(body))
            put("created_at", now); put("updated_at", now)
        }
        database.insertWithOnConflict("archive_notes", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        return id
    }

    fun privateNotes(entityId: String): List<Pair<String, String>> = database.rawQuery(
        "SELECT id,encrypted_payload FROM archive_notes WHERE entity_id=? ORDER BY updated_at DESC", arrayOf(entityId)
    ).use { c -> buildList { while (c.moveToNext()) try { add(c.getString(0) to JournalCrypto.decrypt(c.getBlob(1))) } catch (_: Exception) { } } }

    fun savePrivateQuote(entityId: String, quote: String, locator: String = ""): String {
        require(quote.isNotBlank())
        val id = UUID.randomUUID().toString()
        val values = ContentValues().apply { put("id", id); put("entity_id", entityId); put("encrypted_payload", JournalCrypto.encrypt(quote)); put("locator", locator); put("created_at", System.currentTimeMillis()) }
        database.insert("archive_quotes", null, values)
        return id
    }

    fun privateQuotes(entityId: String): List<Pair<String, String>> = database.rawQuery(
        "SELECT id,encrypted_payload FROM archive_quotes WHERE entity_id=? ORDER BY created_at DESC", arrayOf(entityId)
    ).use { c -> buildList { while (c.moveToNext()) try { add(c.getString(0) to JournalCrypto.decrypt(c.getBlob(1))) } catch (_: Exception) { } } }

    fun randomQuote(): Pair<String, String>? = database.rawQuery(
        "SELECT q.encrypted_payload,e.name FROM archive_quotes q JOIN archive_entities e ON e.id=q.entity_id ORDER BY RANDOM() LIMIT 1", null
    ).use { c -> if (!c.moveToFirst()) null else try { JournalCrypto.decrypt(c.getBlob(0)) to c.getString(1) } catch (_: Exception) { null } }

    fun createTimeCapsule(message: String, unlockAt: Long): String {
        require(message.isNotBlank())
        require(unlockAt > System.currentTimeMillis()) { "Elegí una fecha futura para abrir la cápsula." }
        val id = UUID.randomUUID().toString()
        val values = ContentValues().apply {
            put("id", id); put("created_at", System.currentTimeMillis()); put("unlock_at", unlockAt)
            put("timezone_id", ZoneId.systemDefault().id); put("encrypted_payload", JournalCrypto.encrypt(message))
        }
        database.insert("journal_time_capsules", null, values)
        return id
    }

    fun timeCapsules(includeLocked: Boolean = false): List<Triple<String, Long, String?>> {
        val now = System.currentTimeMillis()
        return database.rawQuery(
            "SELECT id,unlock_at,encrypted_payload FROM journal_time_capsules ${if (includeLocked) "" else "WHERE unlock_at<=?"} ORDER BY unlock_at",
            if (includeLocked) null else arrayOf(now.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getLong(1), if (c.getLong(1) <= now) try { JournalCrypto.decrypt(c.getBlob(2)) } catch (_: Exception) { null } else null)) } }
    }

    fun entities(kind: String? = null): List<ArchiveEntity> {
        val sql = "SELECT id,kind,name,subtitle,source,external_id,source_url,metadata_json FROM archive_entities" +
            (if (kind == null) "" else " WHERE kind=?") + " ORDER BY updated_at DESC,name COLLATE NOCASE"
        return database.rawQuery(sql, if (kind == null) null else arrayOf(kind)).use { c ->
            buildList { while (c.moveToNext()) add(ArchiveEntity(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5), c.getString(6), c.getString(7))) }
        }
    }

    fun search(query: String, kind: String? = null): List<ArchiveEntity> {
        if (query.isBlank()) return entities(kind)
        val clauses = mutableListOf("(name LIKE ? OR subtitle LIKE ?)")
        val args = mutableListOf("%$query%", "%$query%")
        if (kind != null) { clauses += "kind=?"; args += kind }
        return database.rawQuery(
            "SELECT id,kind,name,subtitle,source,external_id,source_url,metadata_json FROM archive_entities WHERE ${clauses.joinToString(" AND ")} ORDER BY name COLLATE NOCASE LIMIT 150",
            args.toTypedArray()
        ).use { c -> buildList { while (c.moveToNext()) add(ArchiveEntity(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5), c.getString(6), c.getString(7))) } }
    }

    fun relations(entityId: String): List<Pair<ArchiveRelation, ArchiveEntity>> = database.rawQuery(
        """SELECT r.id,r.from_entity,r.to_entity,r.relation,r.origin,r.source_url,
            e.id,e.kind,e.name,e.subtitle,e.source,e.external_id,e.source_url,e.metadata_json
            FROM archive_relations r JOIN archive_entities e ON e.id=CASE WHEN r.from_entity=? THEN r.to_entity ELSE r.from_entity END
            WHERE r.from_entity=? OR r.to_entity=? ORDER BY e.name COLLATE NOCASE""".trimIndent(),
        arrayOf(entityId, entityId, entityId)
    ).use { c -> buildList { while (c.moveToNext()) add(
        ArchiveRelation(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4),c.getString(5)) to
            ArchiveEntity(c.getString(6),c.getString(7),c.getString(8),c.getString(9),c.getString(10),c.getString(11),c.getString(12),c.getString(13))
    ) } }

    fun saveFilm(film: ArchivedFilm): Boolean {
        val externalId = film.uri.ifBlank { "${film.title}:${film.year ?: 0}" }
        val id = saveEntity("FILM", film.title, film.year?.toString().orEmpty(), "letterboxd", externalId, film.uri)
        val values = ContentValues().apply {
            put("entity_id", id); if (film.year == null) putNull("film_year") else put("film_year", film.year)
            if (film.rating == null) putNull("rating") else put("rating", film.rating)
            put("liked", if (film.liked) 1 else 0); put("rewatch", if (film.rewatch) 1 else 0)
            put("watched_at", film.watchedAt); put("review", film.review); put("tags", film.tags)
        }
        val filmAdded = database.insertWithOnConflict("archive_films", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
        if (!filmAdded) {
            val update = ContentValues()
            val existing = database.rawQuery("SELECT film_year,rating,liked,rewatch,review,tags FROM archive_films WHERE entity_id=?", arrayOf(id)).use { c ->
                if (!c.moveToFirst()) null else listOf(
                    if (c.isNull(0)) null else c.getInt(0), if (c.isNull(1)) null else c.getDouble(1),
                    c.getInt(2) != 0, c.getInt(3) != 0, c.getString(4), c.getString(5)
                )
            }
            if (existing != null) {
                if (existing[0] == null && film.year != null) update.put("film_year", film.year)
                if (existing[1] == null && film.rating != null) update.put("rating", film.rating)
                if (film.liked && existing[2] == false) update.put("liked", 1)
                if (film.rewatch && existing[3] == false) update.put("rewatch", 1)
                if ((existing[4] as String).isBlank() && film.review.isNotBlank()) update.put("review", film.review)
                if ((existing[5] as String).isBlank() && film.tags.isNotBlank()) update.put("tags", film.tags)
                if (update.size() > 0) database.update("archive_films", update, "entity_id=?", arrayOf(id))
            }
        }
        if (film.watchedAt.isNotBlank()) {
            val activity = ContentValues().apply {
                put("id", "letterboxd-watch:${externalId}:${film.watchedAt}"); put("source", "letterboxd-export")
                put("external_id", "${externalId}:${film.watchedAt}"); put("entity_id", id); put("activity_type", "WATCHED")
                put("happened_at", film.watchedAt); put("details", film.review); put("imported_at", System.currentTimeMillis())
            }
            val activityAdded = database.insertWithOnConflict("archive_activity", null, activity, SQLiteDatabase.CONFLICT_IGNORE) != -1L
            return filmAdded || activityAdded
        }
        return filmAdded
    }

    fun films(): List<ArchivedFilm> = database.rawQuery(
        """SELECT f.entity_id,e.name,f.film_year,f.rating,f.liked,f.rewatch,f.watched_at,f.review,f.tags,e.source_url
           FROM archive_films f JOIN archive_entities e ON e.id=f.entity_id ORDER BY f.watched_at DESC,e.name COLLATE NOCASE""".trimIndent(), null
    ).use { c -> buildList { while (c.moveToNext()) add(ArchivedFilm(c.getString(0),c.getString(1),if(c.isNull(2)) null else c.getInt(2),if(c.isNull(3)) null else c.getDouble(3),c.getInt(4)!=0,c.getInt(5)!=0,c.getString(6),c.getString(7),c.getString(8),c.getString(9))) } }

    fun cinemaTimeline(limit: Int = 100): List<Pair<String, String>> = database.rawQuery(
        """SELECT e.name,a.happened_at FROM archive_activity a JOIN archive_entities e ON e.id=a.entity_id
           WHERE a.source='letterboxd-export' AND a.activity_type='WATCHED' ORDER BY a.happened_at DESC LIMIT ?""".trimIndent(), arrayOf(limit.toString())
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) } }

    fun recordSync(source: String, status: String, message: String = "") {
        val values = ContentValues().apply { put("source", source); put("last_synced_at", System.currentTimeMillis()); put("status", status); put("message", message) }
        database.insertWithOnConflict("archive_sync_state", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun cached(key: String, maxAgeMillis: Long = 86_400_000L): String? = database.rawQuery(
        "SELECT payload,fetched_at FROM archive_cache WHERE cache_key=?", arrayOf(key)
    ).use { c -> if (c.moveToFirst() && System.currentTimeMillis() - c.getLong(1) <= maxAgeMillis) c.getString(0) else null }

    fun cache(key: String, payload: String) {
        val values = ContentValues().apply { put("cache_key", key); put("payload", payload); put("fetched_at", System.currentTimeMillis()) }
        database.insertWithOnConflict("archive_cache", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun batch(source: String, added: Int, duplicates: Int, conflicts: Int = 0) {
        val values = ContentValues().apply { put("id", UUID.randomUUID().toString()); put("source", source); put("imported_at", System.currentTimeMillis()); put("added_count", added); put("duplicate_count", duplicates); put("conflict_count", conflicts) }
        database.insert("archive_import_batches", null, values)
    }

    fun saveActivity(source: String, externalId: String, entityId: String?, type: String, happenedAt: String = "", details: String = ""): Boolean {
        val values = ContentValues().apply {
            put("id", "$source:$externalId"); put("source", source); put("external_id", externalId)
            if (entityId == null) putNull("entity_id") else put("entity_id", entityId)
            put("activity_type", type); put("happened_at", happenedAt); put("details", details); put("imported_at", System.currentTimeMillis())
        }
        return database.insertWithOnConflict("archive_activity", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    private object BabelStoreHolder { fun open(path: String) = SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY) }
}
