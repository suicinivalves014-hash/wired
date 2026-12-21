package com.wired.scripture

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import org.json.JSONArray
import android.util.Base64
import java.io.File
import java.io.InputStream
import java.io.ByteArrayInputStream
import java.time.ZoneId
import java.util.UUID

data class JournalEntry(
    val id: String,
    val createdAt: Long,
    val zone: String,
    val title: String,
    val body: String,
    val location: String?,
    val feelings: Map<String, String> = emptyMap(),
    val tags: List<String> = emptyList(),
    val prompt: String? = null,
    val music: String = "",
    val photos: List<String> = emptyList()
)

object JournalMoods {
    val categories = listOf(
        "Alegría", "Tristeza", "Ansiedad", "Calma", "Soledad", "Enojo", "Confusión",
        "Vacío", "Esperanza", "Cansancio", "Amor", "Melancolía", "Nostálgico"
    )

    fun displayName(stored: String): String = if (stored == "Con nostalgia") "Nostálgico" else stored
}

class JournalStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "chemandu.db", null, 1) {

    private val appContext = context.applicationContext
    private val mediaDir = File(appContext.filesDir, "chemandu_media").apply {
        if (!exists() && !mkdirs()) throw IllegalStateException("No se pudo preparar el almacenamiento de fotos.")
        if (!isDirectory) throw IllegalStateException("El almacenamiento de fotos no es una carpeta válida.")
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE entries(id TEXT PRIMARY KEY, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, timezone_id TEXT NOT NULL, encrypted_payload BLOB NOT NULL)")
        db.execSQL("CREATE INDEX idx_entries_date ON entries(created_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun validPhotoName(name: String): Boolean =
        name.matches(Regex("^[0-9a-fA-F-]{36}\\.bin$"))

    private fun photoFile(name: String): File? {
        if (!validPhotoName(name)) return null
        val file = File(mediaDir, name)
        val root = mediaDir.canonicalFile
        val candidate = file.canonicalFile
        return candidate.takeIf { it.parentFile == root }
    }

    private fun decodeEntry(id: String, createdAt: Long, zone: String, encrypted: ByteArray): JournalEntry {
        val json = JSONObject(JournalCrypto.decrypt(encrypted))
        val photos = json.optJSONArray("photos")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                array.optString(index).takeIf { validPhotoName(it) }
            }
        } ?: emptyList()
        val feelings = json.optJSONObject("feelings")?.let { obj ->
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, obj.optString(key))
                }
            }
        } ?: emptyMap()

        return JournalEntry(
            id = id,
            createdAt = createdAt,
            zone = zone,
            title = json.optString("title"),
            body = json.optString("body"),
            location = json.optString("location").takeIf { it.isNotBlank() && it != "null" },
            feelings = feelings,
            tags = json.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } } ?: emptyList(),
            prompt = json.optString("prompt").takeIf { it.isNotBlank() && it != "null" },
            music = json.optString("music", ""),
            photos = photos
        )
    }

    /**
     * Existing entries keep their original creation timestamp and timezone.
     * Music is required only for new entries; blank music on edit preserves a
     * legacy entry's existing value (including an intentionally empty value).
     */
    fun save(
        title: String,
        body: String,
        location: String? = null,
        id: String? = null,
        feelings: Map<String, String> = emptyMap(),
        tags: List<String> = emptyList(),
        prompt: String? = null,
        music: String,
        photos: List<String>? = null
    ): String {
        val db = writableDatabase
        val entryId = id ?: UUID.randomUUID().toString()
        val existing = if (id != null) findEntry(id) else null
        if (id != null && existing == null) {
            throw IllegalStateException("No se pudo leer la entrada original. Se conservó y no se va a sobrescribir.")
        }

        if (id == null) {
            require(title.isNotBlank()) { "Poné un título para este fragmento." }
            require(body.isNotBlank()) { "Escribí una descripción para este fragmento." }
            require(music.isNotBlank()) { "Contá qué estuviste escuchando (o escribí: Nada hoy)." }
        }

        // Retain legacy fields when an editor does not supply them.
        val finalMusic = if (existing != null && music.isBlank()) existing.music else music
        val finalPrompt = prompt ?: existing?.prompt
        val finalLocation = location
        // An empty selection is meaningful: users can clear all feelings while editing.
        val finalFeelings = feelings
        val finalPhotos = photos ?: existing?.photos.orEmpty()

        require(finalPhotos.all { validPhotoName(it) && photoFile(it)?.isFile == true }) {
            "Una o más fotos seleccionadas no están disponibles."
        }

        val payload = JSONObject()
            .put("title", title)
            .put("body", body)
            .put("location", finalLocation)
            .put("feelings", JSONObject(finalFeelings))
            .put("tags", org.json.JSONArray(tags.map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }))
            .put("prompt", finalPrompt)
            .put("music", finalMusic)
            .put("photos", org.json.JSONArray(finalPhotos))
            .toString()

        // Encrypt before opening the transaction; a crypto failure changes nothing.
        val encrypted = JournalCrypto.encrypt(payload)
        val now = System.currentTimeMillis()
        val createdAt = existing?.createdAt ?: now
        val zone = existing?.zone ?: ZoneId.systemDefault().id

        db.beginTransaction()
        try {
            db.execSQL(
                "INSERT OR REPLACE INTO entries(id,created_at,updated_at,timezone_id,encrypted_payload) VALUES(?,?,?,?,?)",
                arrayOf(entryId, createdAt, now, zone, encrypted)
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        // Remove obsolete encrypted files only after the database save commits.
        if (existing != null) {
            (existing.photos.toSet() - finalPhotos.toSet()).forEach { name ->
                photoFile(name)?.delete()
            }
        }
        return entryId
    }

    private fun findEntry(id: String): JournalEntry? =
        readableDatabase.rawQuery(
            "SELECT id,created_at,timezone_id,encrypted_payload FROM entries WHERE id=?",
            arrayOf(id)
        ).use { cursor ->
            if (!cursor.moveToFirst()) null
            else decodeEntry(cursor.getString(0), cursor.getLong(1), cursor.getString(2), cursor.getBlob(3))
        }

    /**
     * A corrupt entry is skipped rather than aborting the entire archive scan.
     * The row remains in SQLite for recovery; this method never deletes it.
     */
    fun entries(): List<JournalEntry> = readableDatabase.rawQuery(
        "SELECT id,created_at,timezone_id,encrypted_payload FROM entries ORDER BY created_at DESC",
        null
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                try {
                    add(decodeEntry(cursor.getString(0), cursor.getLong(1), cursor.getString(2), cursor.getBlob(3)))
                } catch (_: Exception) {
                    // Keep unreadable rows intact; continue listing recoverable entries.
                }
            }
        }
    }

    fun storePhoto(input: InputStream): String {
        val name = UUID.randomUUID().toString() + ".bin"
        val target = photoFile(name) ?: throw IllegalStateException("El nombre de la foto no es válido.")
        val maxBytes = 20 * 1024 * 1024
        val bytes = input.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                require(total <= maxBytes) { "Cada foto puede ocupar hasta 20 MB." }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
        require(bytes.isNotEmpty()) { "La foto está vacía." }
        val encrypted = JournalCrypto.encryptBytes(bytes)
        target.writeBytes(encrypted)
        return name
    }

    /** Remove only explicitly supplied photo files, used for cancelled/failed selections. */
    fun discardPhotos(names: Collection<String>) {
        names.distinct().forEach { name -> photoFile(name)?.delete() }
    }

    /** Import one passphrase-backup entry, keeping its stable ID and timestamps and re-encrypting for this device. */
    fun importPortableEntry(entry: JSONObject, photoBytes: Map<String, ByteArray>): Boolean {
        val id = entry.getString("id")
        val alreadyExists = readableDatabase.rawQuery("SELECT 1 FROM entries WHERE id=?", arrayOf(id)).use { it.moveToFirst() }
        if (alreadyExists) return false
        val storedPhotos = mutableListOf<String>()
        try {
            val photoRefs = entry.optJSONArray("photos") ?: JSONArray()
            for (i in 0 until photoRefs.length()) {
                val archiveName = photoRefs.getString(i)
                val bytes = photoBytes[archiveName] ?: throw IllegalStateException("Falta una foto del recuerdo; el respaldo no se importó completo.")
                storedPhotos += storePhoto(ByteArrayInputStream(bytes))
            }
            val payload = JSONObject()
                .put("title", entry.optString("title"))
                .put("body", entry.optString("body"))
                .put("location", entry.optString("location").takeIf { it.isNotBlank() })
                .put("feelings", entry.optJSONObject("feelings") ?: JSONObject())
                .put("tags", entry.optJSONArray("tags") ?: JSONArray())
                .put("prompt", entry.optString("prompt").takeIf { it.isNotBlank() })
                .put("music", entry.optString("music"))
                .put("photos", JSONArray(storedPhotos))
                .toString()
            val encrypted = JournalCrypto.encrypt(payload)
            val now = System.currentTimeMillis()
            writableDatabase.beginTransaction()
            try {
                writableDatabase.execSQL(
                    "INSERT OR IGNORE INTO entries(id,created_at,updated_at,timezone_id,encrypted_payload) VALUES(?,?,?,?,?)",
                    arrayOf(id, entry.getLong("created_at"), now, entry.optString("timezone_id", ZoneId.systemDefault().id), encrypted)
                )
                val inserted = writableDatabase.rawQuery("SELECT 1 FROM entries WHERE id=?", arrayOf(id)).use { it.moveToFirst() }
                writableDatabase.setTransactionSuccessful()
                if (!inserted) { discardPhotos(storedPhotos); return false }
            } finally { writableDatabase.endTransaction() }
            return true
        } catch (e: Exception) {
            discardPhotos(storedPhotos)
            throw e
        }
    }

    fun photoBytes(name: String): ByteArray? = try {
        val file = photoFile(name) ?: return null
        if (file.isFile) JournalCrypto.decryptBytes(file.readBytes()) else null
    } catch (_: Exception) {
        null
    }

    fun delete(id: String) {
        val rowExists = readableDatabase.rawQuery(
            "SELECT 1 FROM entries WHERE id=?", arrayOf(id)
        ).use { it.moveToFirst() }
        if (!rowExists) return

        // Never destroy an unreadable encrypted record: it may be recoverable later.
        val entry = try { findEntry(id) } catch (_: Exception) { null }
            ?: throw IllegalStateException("No se pudo leer esta entrada. Se conservó y no se va a borrar.")

        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("entries", "id=?", arrayOf(id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        entry.photos.distinct().forEach { name -> photoFile(name)?.delete() }
    }
}

