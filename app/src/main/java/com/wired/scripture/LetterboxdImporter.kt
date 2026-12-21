package com.wired.scripture

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream

data class LetterboxdImportReport(val added: Int, val duplicates: Int, val conflicts: Int, val filesRead: Int)

private fun normalizeColumn(value: String) = value.trim().removePrefix("\uFEFF").lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")

/** Reads the user's official export only; no profile scraping or remote import is performed. */
class LetterboxdImporter(private val archive: ArchiveStore) {
    private data class Row(val headers: Map<String, String>, val values: Map<String, String>) {
        fun get(vararg names: String): String = names.firstNotNullOfOrNull { values[normalizeColumn(it)] }?.trim().orEmpty()
    }

    fun importZip(input: InputStream): LetterboxdImportReport {
        var total = 0L
        var filesRead = 0
        var added = 0
        var duplicates = 0
        var conflicts = 0
        val seen = mutableSetOf<String>()
        val listEntities = mutableMapOf<String, String>()
        val maxArchiveBytes = 150L * 1024 * 1024
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val path = entry.name.replace('\\', '/').lowercase(Locale.ROOT)
                if (entry.isDirectory || !path.endsWith(".csv")) continue
                val baseName = path.substringAfterLast('/')
                val isList = path.startsWith("lists/")
                val isLikes = path.startsWith("likes/")
                val isWatchlist = baseName == "watchlist.csv"
                if (!isList && !isLikes && baseName !in setOf("diary.csv", "watched.csv", "reviews.csv", "ratings.csv", "watchlist.csv")) continue
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var entryBytes = 0L
                while (true) {
                    val read = zip.read(buffer)
                    if (read < 0) break
                    entryBytes += read; total += read
                    require(entryBytes <= maxArchiveBytes && total <= maxArchiveBytes) { "El archivo de Letterboxd supera el tamaño permitido (150 MB)." }
                    output.write(buffer, 0, read)
                }
                val bytes = output.toByteArray()
                filesRead++
                val rows = parseCsv(bytes.inputStream())
                val listId = if (isList) listEntities.getOrPut(path) {
                    val listName = entry.name.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim()
                    archive.saveEntity("LETTERBOXD_LIST", listName.ifBlank { "Lista importada" }, source = "letterboxd-export", externalId = path, sourceUrl = "https://letterboxd.com/lists/")
                } else null
                rows.forEach { row ->
                    val title = row.get("Name", "Film")
                    if (title.isBlank()) return@forEach
                    val uri = row.get("Letterboxd URI", "URI")
                    val year = row.get("Year").toIntOrNull()
                    val watchedAt = row.get("Watched Date", "Date")
                    val external = uri.ifBlank { "$title:${year ?: 0}" }
                    val key = "$external|$watchedAt"
                    if (!seen.add("$path|$key")) { duplicates++; return@forEach }
                    val review = row.get("Review")
                    val rating = row.get("Rating").toDoubleOrNull()?.takeIf { it in 0.0..5.0 }
                    val record = ArchivedFilm(
                        entityId = "", title = title, year = year, rating = rating,
                        liked = isLikes || row.get("Liked").equals("yes", true) || row.get("Liked").equals("true", true),
                        rewatch = row.get("Rewatch").equals("yes", true) || row.get("Rewatch").equals("true", true),
                        watchedAt = watchedAt, review = review, tags = row.get("Tags"), uri = uri
                    )
                    val filmAdded = archive.saveFilm(record)
                    val filmId = "letterboxd:${uri.ifBlank { "$title:${year ?: 0}" }}"
                    if (filmAdded) added++ else duplicates++
                    if (listId != null) archive.addRelation(listId, filmId, "EN LISTA", "LETTERBOXD_IMPORT")
                    if (isWatchlist) archive.saveActivity("letterboxd-watchlist", external, filmId, "WATCHLIST", details = row.get("Notes"))
                    if (row.get("Rating").isNotBlank() && rating == null) conflicts++
                }
            }
        }
        require(filesRead > 0) { "No se encontraron diary.csv, watched.csv ni reviews.csv en el archivo." }
        archive.batch("letterboxd-export", added, duplicates, conflicts)
        return LetterboxdImportReport(added, duplicates, conflicts, filesRead)
    }

    fun importCsv(input: InputStream, name: String = "diary.csv"): LetterboxdImportReport {
        require(name.substringAfterLast('/').lowercase(Locale.ROOT) in setOf("diary.csv", "watched.csv", "reviews.csv"))
        var added = 0
        var duplicates = 0
        var conflicts = 0
        parseCsv(input).forEach { row ->
            val title = row.get("Name", "Film")
            if (title.isBlank()) return@forEach
            val ratingValue = row.get("Rating")
            val rating = ratingValue.toDoubleOrNull()?.takeIf { it in 0.0..5.0 }
            if (ratingValue.isNotBlank() && rating == null) conflicts++
            val addedNow = archive.saveFilm(ArchivedFilm(
                entityId = "", title = title, year = row.get("Year").toIntOrNull(), rating = rating,
                liked = row.get("Liked").equals("yes", true), rewatch = row.get("Rewatch").equals("yes", true),
                watchedAt = row.get("Watched Date", "Date"), review = row.get("Review"), tags = row.get("Tags"),
                uri = row.get("Letterboxd URI", "URI")
            ))
            if (addedNow) added++ else duplicates++
        }
        archive.batch("letterboxd-csv", added, duplicates, conflicts)
        return LetterboxdImportReport(added, duplicates, conflicts, 1)
    }

    private fun parseCsv(input: InputStream): List<Row> = BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { reader ->
        val records = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var firstChar = true
        while (true) {
            val n = reader.read()
            if (n < 0) {
                require(!quoted) { "El CSV termina dentro de un campo entrecomillado." }
                row.add(field.toString()); records.add(row)
                break
            }
            val ch = n.toChar()
            if (firstChar && ch == '\uFEFF') { firstChar = false; continue }
            firstChar = false
            when {
                ch == '\\' && quoted -> {
                    reader.mark(1)
                    if (reader.read() == '"'.code) field.append('"') else { field.append('\\'); reader.reset() }
                }
                ch == '"' && quoted -> {
                    reader.mark(1)
                    if (reader.read() == '"'.code) field.append('"') else { quoted = false; reader.reset() }
                }
                ch == '"' && field.isEmpty() -> quoted = true
                ch == ',' && !quoted -> { row.add(field.toString()); field.setLength(0) }
                (ch == '\n' || ch == '\r') && !quoted -> {
                    if (ch == '\r') { reader.mark(1); if (reader.read() != '\n'.code) reader.reset() }
                    row.add(field.toString()); field.setLength(0)
                    if (row.any { it.isNotBlank() }) records.add(row)
                    row = mutableListOf()
                }
                else -> field.append(ch)
            }
        }
        val header = records.firstOrNull()?.map(::normalizeColumn) ?: return@use emptyList()
        if (header.isEmpty()) return@use emptyList()
        records.drop(1).map { values ->
            Row(header.indices.associate { header[it] to values.getOrElse(it) { "" } }, emptyMap())
                .let { Row(emptyMap(), it.headers) }
        }
    }
}

