package com.wired.scripture

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

data class BackupRestoreReport(val journalAdded: Int, val journalDuplicates: Int, val recordsAdded: Int, val recordsSkipped: Int, val preferencesAdded: Int, val preferenceConflicts: Int)

/** Versioned passphrase envelope. Journal content and photo bytes exist in cleartext only inside the authenticated encrypted stream. */
object PortableBackup {
    private val magic = "WIRED3BK".toByteArray(Charsets.US_ASCII)
    private const val formatVersion = 1
    private const val iterations = 600_000
    private const val maxArchiveSize = 512L * 1024 * 1024
    private val tableOrder = listOf(
        "favorite_collections", "favorites", "journal_entries", "personal_notes", "reading_progress", "reading_history",
        "reading_plans", "reading_plan_days", "archive_entities", "archive_books", "archive_films", "archive_music",
        "archive_relations", "archive_memory_nodes", "archive_notes", "archive_quotes", "archive_activity", "archive_import_batches",
        "archive_sync_state", "journal_time_capsules"
    )
    private val wiredTables = tableOrder.toSet()

    fun export(context: Context, output: OutputStream, passphrase: CharArray) {
        require(passphrase.size >= 10) { "Usá una frase de al menos 10 caracteres." }
        val snapshot = snapshot(context)
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val key = derive(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val header = DataOutputStream(output)
        header.write(magic); header.writeInt(formatVersion); header.write(salt); header.write(cipher.iv); header.flush()
        val encrypted = CipherOutputStream(output, cipher)
        ZipOutputStream(encrypted).use { zip ->
            putText(zip, "WIRED.json", snapshot.wired.toString())
            putText(zip, "BABEL.json", snapshot.babel.toString())
            putText(zip, "JOURNAL.json", snapshot.journal.toString())
            putText(zip, "PREFS.json", snapshot.preferences.toString())
            snapshot.photos.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
            putText(zip, "MANIFEST.json", JSONObject().put("product", "WIRED").put("format", formatVersion).put("created_at", System.currentTimeMillis()).put("private_payloads", "AES-GCM inside passphrase envelope").toString())
        }
    }

    fun restore(context: Context, input: InputStream, passphrase: CharArray): BackupRestoreReport {
        require(passphrase.size >= 10) { "Usá la frase de al menos 10 caracteres." }
        val dir = File(context.cacheDir, "wired-restore-${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val source = DataInputStream(input)
            val observedMagic = ByteArray(magic.size); source.readFully(observedMagic)
            require(observedMagic.contentEquals(magic)) { "Este archivo no es un respaldo WIRED válido." }
            require(source.readInt() == formatVersion) { "La versión de este respaldo no es compatible." }
            val salt = ByteArray(16); source.readFully(salt)
            val iv = ByteArray(12); source.readFully(iv)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, derive(passphrase, salt), GCMParameterSpec(128, iv)) }
            val plainZip = File(dir, "bundle.zip")
            CipherInputStream(source, cipher).use { encrypted -> FileOutputStream(plainZip).use { out ->
                val buffer = ByteArray(32 * 1024); var total = 0L
                while (true) { val read = encrypted.read(buffer); if (read < 0) break; total += read; require(total <= maxArchiveSize) { "El respaldo supera el tamaño permitido." }; out.write(buffer, 0, read) }
            } }
            val files = extract(plainZip, dir)
            val manifest = JSONObject(files.getValue("MANIFEST.json").readText(Charsets.UTF_8))
            require(manifest.optString("product") == "WIRED" && manifest.optInt("format") == formatVersion) { "El manifiesto del respaldo no es compatible." }
            val wired = JSONObject(files.getValue("WIRED.json").readText(Charsets.UTF_8))
            val babel = JSONObject(files.getValue("BABEL.json").readText(Charsets.UTF_8))
            val journal = JSONObject(files.getValue("JOURNAL.json").readText(Charsets.UTF_8))
            val preferences = JSONObject(files.getValue("PREFS.json").readText(Charsets.UTF_8))
            val reports = restoreDatabases(context, wired, babel)
            val photoFiles = files.filterKeys { it.startsWith("photos/") }.mapKeys { it.key }
            val journalStore = JournalStore(context)
            var journalAdded = 0; var journalDuplicates = 0
            val entries = journal.optJSONArray("entries") ?: JSONArray()
            for (i in 0 until entries.length()) {
                val record = entries.getJSONObject(i)
                val photoBytes = mutableMapOf<String, ByteArray>()
                val refs = record.optJSONArray("photos") ?: JSONArray()
                for (p in 0 until refs.length()) {
                    val name = refs.getString(p)
                    val file = photoFiles[name] ?: throw IllegalStateException("Falta una fotografía del respaldo; no se completó la importación.")
                    require(file.length() <= 20L * 1024 * 1024) { "Una foto del respaldo supera 20 MB." }
                    photoBytes[name] = file.readBytes()
                }
                if (journalStore.importPortableEntry(record, photoBytes)) journalAdded++ else journalDuplicates++
            }
            val (preferencesAdded, preferenceConflicts) = mergePreferences(context, preferences)
            return BackupRestoreReport(journalAdded, journalDuplicates, reports.first, reports.second, preferencesAdded, preferenceConflicts)
        } finally { dir.deleteRecursively() }
    }

    private data class Snapshot(val wired: JSONObject, val babel: JSONObject, val journal: JSONObject, val preferences: JSONObject, val photos: Map<String, ByteArray>)

    private fun snapshot(context: Context): Snapshot {
        val wiredHelper = WiredDatabase(context)
        val wiredDb = wiredHelper.writableDatabase
        val wired = readTables(wiredDb, tableOrder.toSet())
        wiredHelper.close()

        val babelHelper = BabelStore(context)
        val babelDb = babelHelper.writableDatabase
        val babel = readTables(babelDb, setOf("books"))
        babelHelper.close()

        val journalStore = JournalStore(context)
        val rows = journalStore.readableDatabase.rawQuery("SELECT COUNT(*) FROM entries", null).use { it.moveToFirst(); it.getInt(0) }
        val entries = journalStore.entries()
        require(entries.size == rows) { "Hay recuerdos que no se pudieron descifrar. No se creó un respaldo incompleto." }
        val photos = linkedMapOf<String, ByteArray>()
        val entryJson = JSONArray()
        entries.forEach { entry ->
            val record = JSONObject().put("id", entry.id).put("created_at", entry.createdAt).put("timezone_id", entry.zone)
                .put("title", entry.title).put("body", entry.body).put("location", entry.location)
                .put("feelings", JSONObject(entry.feelings)).put("tags", JSONArray(entry.tags)).put("prompt", entry.prompt)
                .put("music", entry.music)
            val refs = JSONArray()
            entry.photos.forEachIndexed { index, oldName ->
                val bytes = journalStore.photoBytes(oldName) ?: throw IllegalStateException("No se pudo descifrar una foto. No se creó un respaldo incompleto.")
                val name = "photos/${entry.id}_$index.bin"
                photos[name] = bytes
                refs.put(name)
            }
            record.put("photos", refs); entryJson.put(record)
        }
        val prefs = JSONObject()
        listOf("wired_settings", "wired_weather", "chemandu_settings", "chemandu_prompts").forEach { name ->
            val values = context.getSharedPreferences(name, Context.MODE_PRIVATE).all
            val encoded = JSONObject()
            values.forEach { (key, value) ->
                if (value is String) encoded.put(key, JSONObject().put("type", "string").put("value", value))
                else if (value is Int || value is Long || value is Float || value is Boolean) encoded.put(key, JSONObject().put("type", value.javaClass.simpleName.lowercase()).put("value", value))
                else if (value is Set<*>) encoded.put(key, JSONObject().put("type", "set").put("value", JSONArray(value.filterIsInstance<String>())))
            }
            prefs.put(name, encoded)
        }
        return Snapshot(wired, babel, JSONObject().put("entries", entryJson), prefs, photos)
    }

    private fun readTables(db: SQLiteDatabase, allowed: Set<String>): JSONObject {
        val tableObject = JSONObject()
        allowed.forEach { table ->
            val exists = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { it.moveToFirst() }
            if (exists) {
                val rows = JSONArray()
                db.rawQuery("SELECT * FROM \"$table\"", null).use { cursor -> while (cursor.moveToNext()) {
                    val row = JSONObject()
                    cursor.columnNames.forEachIndexed { index, column -> row.put(column, encodeCell(cursor, index, column)) }
                    rows.put(row)
                } }
                tableObject.put(table, rows)
            }
        }
        return JSONObject().put("tables", tableObject)
    }

    private fun encodeCell(cursor: Cursor, index: Int, column: String): JSONObject = when (cursor.getType(index)) {
        Cursor.FIELD_TYPE_NULL -> JSONObject().put("type", "null")
        Cursor.FIELD_TYPE_INTEGER -> JSONObject().put("type", "long").put("value", cursor.getLong(index))
        Cursor.FIELD_TYPE_FLOAT -> JSONObject().put("type", "double").put("value", cursor.getDouble(index))
        Cursor.FIELD_TYPE_STRING -> JSONObject().put("type", "string").put("value", cursor.getString(index))
        Cursor.FIELD_TYPE_BLOB -> {
            val blob = cursor.getBlob(index)
            if (column == "encrypted_payload") JSONObject().put("type", "private").put("value", JournalCrypto.decrypt(blob))
            else JSONObject().put("type", "blob").put("value", Base64.encodeToString(blob, Base64.NO_WRAP))
        }
        else -> JSONObject().put("type", "null")
    }

    private fun restoreDatabases(context: Context, wired: JSONObject, babel: JSONObject): Pair<Int, Int> {
        val wiredHelper = WiredDatabase(context)
        val db = wiredHelper.writableDatabase
        var added = 0; var skipped = 0
        db.beginTransaction()
        try {
            val tables = wired.optJSONObject("tables") ?: JSONObject()
            tableOrder.forEach { table ->
                if (table !in wiredTables) return@forEach
                val rows = tables.optJSONArray(table) ?: return@forEach
                val columns = db.rawQuery("PRAGMA table_info(\"$table\")", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(1)) } }
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val values = ContentValues()
                    row.keys().forEach { column ->
                        if (column !in columns) return@forEach
                        val cell = row.getJSONObject(column)
                        when (cell.optString("type")) {
                            "null" -> values.putNull(column)
                            "long" -> values.put(column, cell.getLong("value"))
                            "double" -> values.put(column, cell.getDouble("value"))
                            "string" -> values.put(column, cell.getString("value"))
                            "blob" -> values.put(column, Base64.decode(cell.getString("value"), Base64.NO_WRAP))
                            "private" -> values.put(column, JournalCrypto.encrypt(cell.getString("value")))
                            else -> throw IllegalArgumentException("Tipo de dato inesperado en el respaldo.")
                        }
                    }
                    if (db.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_IGNORE) == -1L) skipped++ else added++
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction(); wiredHelper.close() }

        val babelHelper = BabelStore(context)
        val babelDb = babelHelper.writableDatabase
        babelDb.beginTransaction()
        try {
            val tables = babel.optJSONObject("tables") ?: JSONObject()
            val rows = tables.optJSONArray("books") ?: JSONArray()
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i); val values = ContentValues()
                row.keys().forEach { column ->
                    val cell = row.getJSONObject(column)
                    when (cell.optString("type")) {
                        "null" -> values.putNull(column)
                        "long" -> values.put(column, cell.getLong("value"))
                        "double" -> values.put(column, cell.getDouble("value"))
                        "string" -> values.put(column, cell.getString("value"))
                        "blob" -> values.put(column, Base64.decode(cell.getString("value"), Base64.NO_WRAP))
                    }
                }
                if (babelDb.insertWithOnConflict("books", null, values, SQLiteDatabase.CONFLICT_IGNORE) == -1L) skipped++ else added++
            }
            babelDb.setTransactionSuccessful()
        } finally { babelDb.endTransaction(); babelHelper.close() }
        return added to skipped
    }

    private fun mergePreferences(context: Context, root: JSONObject): Pair<Int, Int> {
        var added = 0; var conflicts = 0
        root.keys().forEach { prefName ->
            if (prefName == "wired_spotify") return@forEach
            val prefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
            val editor = prefs.edit()
            val values = root.optJSONObject(prefName) ?: return@forEach
            values.keys().forEach { key ->
                if (prefs.contains(key)) { conflicts++; return@forEach }
                val item = values.getJSONObject(key); val value = item.opt("value")
                when (item.optString("type")) {
                    "string" -> editor.putString(key, value as? String)
                    "integer" -> editor.putInt(key, (value as? Number)?.toInt() ?: 0)
                    "long" -> editor.putLong(key, (value as? Number)?.toLong() ?: 0L)
                    "float" -> editor.putFloat(key, (value as? Number)?.toFloat() ?: 0f)
                    "boolean" -> editor.putBoolean(key, value as? Boolean ?: false)
                    "set" -> editor.putStringSet(key, (value as? JSONArray)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet())
                    else -> return@forEach
                }
                added++
            }
            editor.apply()
        }
        return added to conflicts
    }

    private fun extract(zipFile: File, dir: File): Map<String, File> {
        val result = linkedMapOf<String, File>()
        var total = 0L
        ZipInputStream(FileInputStream(zipFile)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val name = entry.name
                val valid = name in setOf("WIRED.json", "BABEL.json", "JOURNAL.json", "PREFS.json", "MANIFEST.json") ||
                    name.matches(Regex("^photos/[0-9a-fA-F-]{36}_[0-9]+\\.bin$"))
                require(valid) { "El respaldo contiene un archivo inesperado." }
                val target = File(dir, name.replace('/', File.separatorChar))
                require(target.canonicalPath.startsWith(dir.canonicalPath + File.separator)) { "Ruta de archivo inválida en el respaldo." }
                target.parentFile?.mkdirs()
                FileOutputStream(target).use { out ->
                    val buffer = ByteArray(16 * 1024); var entryBytes = 0L
                    while (true) { val read = zip.read(buffer); if (read < 0) break; entryBytes += read; total += read
                        require(entryBytes <= 300L * 1024 * 1024 && total <= maxArchiveSize) { "El contenido del respaldo supera el tamaño permitido." }
                        out.write(buffer, 0, read)
                    }
                }
                result[name] = target
            }
        }
        return result
    }

    private fun putText(zip: ZipOutputStream, name: String, text: String) {
        zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray(Charsets.UTF_8)); zip.closeEntry()
    }

    private fun derive(passphrase: CharArray, salt: ByteArray): javax.crypto.SecretKey {
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        return try { javax.crypto.spec.SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES") }
        finally { spec.clearPassword() }
    }
}
