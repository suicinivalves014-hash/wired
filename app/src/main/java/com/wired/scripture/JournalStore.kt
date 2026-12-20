package com.wired.scripture

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.io.File
import java.io.InputStream

data class JournalEntry(val id: String, val createdAt: Long, val zone: String, val title: String, val body: String, val location: String?, val feelings: Map<String, String> = emptyMap(), val prompt: String? = null, val music: String = "", val photos: List<String> = emptyList())

class JournalStore(context: Context) : SQLiteOpenHelper(context.applicationContext, "chemandu.db", null, 1) {
    private val appContext = context.applicationContext
    private val mediaDir = File(appContext.filesDir, "chemandu_media").apply { mkdirs() }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE entries(id TEXT PRIMARY KEY, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, timezone_id TEXT NOT NULL, encrypted_payload BLOB NOT NULL)")
        db.execSQL("CREATE INDEX idx_entries_date ON entries(created_at DESC)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) { }
    fun save(title: String, body: String, location: String? = null, id: String? = null, feelings: Map<String, String> = emptyMap(), prompt: String? = null, music: String, photos: List<String> = emptyList()): String {
        require(body.isNotBlank()) { "A reflexão não pode estar vazia." }
        require(music.isNotBlank()) { "Responda o que você estava ouvindo (ou escreva: Nada hoje)." }
        val now = System.currentTimeMillis()
        val entryId = id ?: UUID.randomUUID().toString()
        val previousPhotos = if (id != null) entries().firstOrNull { it.id == id }?.photos.orEmpty() else emptyList()
        val zone = ZoneId.systemDefault().id
        val payload = JSONObject().put("title", title).put("body", body)
            .put("location", location).put("feelings", JSONObject(feelings)).put("prompt", prompt).put("music", music).put("photos", org.json.JSONArray(photos)).toString()
        val encrypted = JournalCrypto.encrypt(payload)
        writableDatabase.execSQL(
            "INSERT OR REPLACE INTO entries(id,created_at,updated_at,timezone_id,encrypted_payload) VALUES(?,?,?,?,?)",
            arrayOf(entryId, now, now, zone, encrypted)
        )
        (previousPhotos - photos.toSet()).forEach { name -> File(mediaDir, name).delete() }
        return entryId
    }
    fun entries(): List<JournalEntry> = readableDatabase.rawQuery(
        "SELECT id,created_at,timezone_id,encrypted_payload FROM entries ORDER BY created_at DESC", null
    ).use { c -> buildList {
        while (c.moveToNext()) {
            val json = JSONObject(JournalCrypto.decrypt(c.getBlob(3)))
            add(JournalEntry(c.getString(0), c.getLong(1), c.getString(2),
                json.optString("title"), json.optString("body"), json.optString("location").takeIf { it.isNotBlank() && it != "null" },
                json.optJSONObject("feelings")?.let { obj -> buildMap { val keys = obj.keys(); while (keys.hasNext()) { val key = keys.next(); put(key, obj.optString(key)) } } } ?: emptyMap(),
                json.optString("prompt").takeIf { it.isNotBlank() && it != "null" }, json.optString("music", ""), json.optJSONArray("photos")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } } ?: emptyList()))
        }
    } }
    fun storePhoto(input: InputStream): String {
        val name = UUID.randomUUID().toString() + ".bin"
        val bytes = input.use { it.readBytes() }
        require(bytes.isNotEmpty()) { "A fotografia está vazia." }
        require(bytes.size <= 20 * 1024 * 1024) { "Cada fotografia deve ter até 20 MB." }
        File(mediaDir, name).writeBytes(JournalCrypto.encryptBytes(bytes))
        return name
    }
    fun photoBytes(name: String): ByteArray? = try {
        val file = File(mediaDir, name)
        if (file.isFile && file.parentFile == mediaDir) JournalCrypto.decryptBytes(file.readBytes()) else null
    } catch (_: Exception) { null }
    fun delete(id: String) {
        val entry = entries().firstOrNull { it.id == id }
        entry?.photos?.forEach { name -> File(mediaDir, name).delete() }
        writableDatabase.delete("entries", "id=?", arrayOf(id))
    }
}
