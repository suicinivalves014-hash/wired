package com.wired.scripture

import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale

data class CatalogHit(
    val source: String,
    val kind: String,
    val externalId: String,
    val title: String,
    val subtitle: String,
    val year: String = "",
    val url: String,
    val abstractText: String = ""
)

/** Small, cached catalog adapters. Call from a worker thread, never from the UI thread. */
object CatalogIntegrations {
    private val rateLock = Any()
    private val lastRequest = mutableMapOf<String, Long>()
    private const val USER_AGENT = "WIRED/3.0.2 (https://github.com/suicinivalves014-hash/wired)"

    fun search(store: ArchiveStore, service: String, query: String): List<CatalogHit> {
        require(query.isNotBlank()) { "Escribí algo para buscar." }
        val normalized = service.lowercase(Locale.ROOT)
        require(normalized in setOf("openlibrary", "openalex", "openalex_authors", "openalex_institutions", "gutendex", "wikidata", "musicbrainz", "musicbrainz_release", "musicbrainz_recording"))
        val cacheKey = "search:$normalized:${query.trim().lowercase(Locale.ROOT)}"
        val raw = store.cached(cacheKey)?.let(::JSONObject) ?: run {
            val response = request(normalized, query.trim())
            store.cache(cacheKey, response.toString())
            response
        }
        return when (normalized) {
            "openlibrary" -> openLibrary(raw)
            "openalex" -> openAlex(raw)
            "openalex_authors", "openalex_institutions" -> openAlexPeople(raw, normalized)
            "gutendex" -> gutendex(raw)
            "wikidata" -> wikidata(raw)
            "musicbrainz_release", "musicbrainz_recording" -> musicBrainzRecords(raw, normalized)
            else -> musicBrainz(raw)
        }
    }

    fun save(store: ArchiveStore, hit: CatalogHit): String {
        val metadata = JSONObject().put("year", hit.year).put("abstract", hit.abstractText)
        val id = store.saveEntity(hit.kind, hit.title, hit.subtitle, hit.source, hit.externalId, hit.url, metadata)
        if (hit.kind == "BOOK") store.ensureBook(id, hit.subtitle)
        if (hit.kind in setOf("ARTIST", "ALBUM", "RECORDING")) {
            store.saveMusic(id, if (hit.kind == "ARTIST") hit.title else hit.subtitle, if (hit.kind == "ARTIST") "" else hit.title, hit.year)
        }
        return id
    }

    /** Discover artist connections from the user's saved MusicBrainz artists (never Spotify listening data). */
    fun relatedMusicBrainzArtists(seed: ArchiveEntity): List<CatalogHit> {
        require(seed.kind == "ARTIST" && seed.source == "musicbrainz") { "Elegí un artista guardado de MusicBrainz." }
        val id = seed.externalId
        require(id.matches(Regex("[0-9a-fA-F-]{36}"))) { "El identificador de MusicBrainz no es válido." }
        val root = requestUrl("musicbrainz", "https://musicbrainz.org/ws/2/artist/$id?inc=artist-rels&fmt=json")
        val relations = root.optJSONArray("relations") ?: JSONArray()
        val seen = mutableSetOf<String>()
        return (0 until relations.length()).mapNotNull { i ->
            val relation = relations.optJSONObject(i) ?: return@mapNotNull null
            val artist = relation.optJSONObject("artist") ?: return@mapNotNull null
            val artistId = artist.optString("id"); val name = artist.optString("name")
            if (artistId.isBlank() || name.isBlank() || artistId == id || !seen.add(artistId)) null else {
                val type = relation.optString("type").ifBlank { "RELACIÓN MUSICAL" }
                CatalogHit("musicbrainz", "ARTIST", artistId, name, "${type.replaceFirstChar { it.uppercase() }} · relacionado con ${seed.name}", "", "https://musicbrainz.org/artist/$artistId")
            }
        }.take(30)
    }

    private fun request(service: String, query: String): JSONObject {
        val endpoint = searchUrl(service, query)
        return requestUrl(service, endpoint)
    }

    private fun requestUrl(service: String, endpoint: String): JSONObject {
        val rateKey = if (service.startsWith("musicbrainz")) "musicbrainz" else service
        if (service.startsWith("musicbrainz") || service == "openlibrary") synchronized(rateLock) {
            val previous = lastRequest[rateKey] ?: 0L
            val wait = 1_050L - (System.currentTimeMillis() - previous)
            if (wait > 0) Thread.sleep(wait)
            lastRequest[rateKey] = System.currentTimeMillis()
        }
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 12_000
            connection.readTimeout = 18_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", USER_AGENT)
            val code = connection.responseCode
            if (code == 429 || (service.startsWith("musicbrainz") && code == 503)) {
                val waitSeconds = connection.getHeaderField("Retry-After")?.toLongOrNull()
                val retryMessage = waitSeconds?.let { " Esperá ${it.coerceAtMost(60)} segundos." }.orEmpty()
                throw IllegalStateException("${if (service.startsWith("musicbrainz")) "MusicBrainz" else "El catálogo"} está limitando consultas.$retryMessage Probá de nuevo en un rato.")
            }
            if (code !in 200..299) throw IllegalStateException("No se pudo consultar $service (HTTP $code).")
            val body = BufferedReader(InputStreamReader(connection.inputStream, StandardCharsets.UTF_8)).use { it.readText() }
            return JSONObject(body)
        } finally { connection.disconnect() }
    }

    internal fun encodeQuery(query: String): String =
        URLEncoder.encode(query, StandardCharsets.UTF_8.name()).replace("+", "%20")

    internal fun searchUrl(service: String, query: String): String {
        val q = encodeQuery(query)
        return when (service) {
            "openlibrary" -> "https://openlibrary.org/search.json?q=$q&limit=20"
            "openalex" -> "https://api.openalex.org/works?search=$q&per-page=20&select=id,doi,title,publication_year,authorships,primary_location,biblio"
            "openalex_authors" -> "https://api.openalex.org/authors?search=$q&per-page=20&select=id,display_name,orcid,works_count,last_known_institutions"
            "openalex_institutions" -> "https://api.openalex.org/institutions?search=$q&per-page=20&select=id,display_name,country_code,type,works_count"
            "gutendex" -> "https://gutendex.com/books/?search=$q"
            "wikidata" -> "https://www.wikidata.org/w/api.php?action=wbsearchentities&search=$q&language=es&uselang=es&format=json&limit=20"
            "musicbrainz_release" -> "https://musicbrainz.org/ws/2/release/?query=$q&fmt=json&limit=20"
            "musicbrainz_recording" -> "https://musicbrainz.org/ws/2/recording/?query=$q&fmt=json&limit=20"
            "musicbrainz" -> "https://musicbrainz.org/ws/2/artist/?query=$q&fmt=json&limit=20"
            else -> throw IllegalArgumentException("Catálogo no reconocido: $service")
        }
    }

    private fun openLibrary(root: JSONObject): List<CatalogHit> {
        val docs = root.optJSONArray("docs") ?: JSONArray()
        return (0 until docs.length()).mapNotNull { i ->
            val d = docs.optJSONObject(i) ?: return@mapNotNull null
            val title = d.optString("title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val key = d.optString("key")
            val authors = d.optJSONArray("author_name")?.strings().orEmpty().joinToString(", ")
            CatalogHit("openlibrary", "BOOK", key, title, authors, d.optString("first_publish_year"), "https://openlibrary.org$key")
        }
    }

    private fun openAlex(root: JSONObject): List<CatalogHit> {
        val results = root.optJSONArray("results") ?: JSONArray()
        return (0 until results.length()).mapNotNull { i ->
            val d = results.optJSONObject(i) ?: return@mapNotNull null
            val title = d.optString("title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val authors = d.optJSONArray("authorships")?.let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optJSONObject("author")?.optString("display_name") }.take(4).joinToString(", ")
            }.orEmpty()
            val doi = d.optString("doi")
            val id = d.optString("id")
            CatalogHit("openalex", "ARTICLE", id, title, authors, d.optString("publication_year"), doi.ifBlank { id }, abstract(d.optJSONObject("abstract_inverted_index")))
        }
    }

    private fun openAlexPeople(root: JSONObject, service: String): List<CatalogHit> {
        val results = root.optJSONArray("results") ?: JSONArray()
        val kind = if (service == "openalex_authors") "AUTHOR" else "INSTITUTION"
        return (0 until results.length()).mapNotNull { i ->
            val d = results.optJSONObject(i) ?: return@mapNotNull null
            val id = d.optString("id"); val name = d.optString("display_name")
            if (id.isBlank() || name.isBlank()) null else {
                val subtitle = if (kind == "AUTHOR") "${d.optInt("works_count")} trabajos · ${d.optString("orcid")}" else "${d.optString("country_code")} · ${d.optInt("works_count")} trabajos"
                CatalogHit("openalex", kind, id, name, subtitle, "", id)
            }
        }
    }

    private fun gutendex(root: JSONObject): List<CatalogHit> {
        val results = root.optJSONArray("results") ?: JSONArray()
        return (0 until results.length()).mapNotNull { i ->
            val d = results.optJSONObject(i) ?: return@mapNotNull null
            val title = d.optString("title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val authors = d.optJSONArray("authors")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name") }.joinToString(", ") }.orEmpty()
            val formats = d.optJSONObject("formats")
            val url = formats?.optString("text/html")?.takeIf { it.startsWith("http") }
                ?: formats?.optString("application/epub+zip")?.takeIf { it.startsWith("http") }
                ?: "https://www.gutenberg.org/ebooks/${d.optInt("id")}"
            CatalogHit("gutendex", "PUBLIC_DOMAIN_BOOK", d.optString("id"), title, authors, "", url)
        }
    }

    private fun wikidata(root: JSONObject): List<CatalogHit> {
        val results = root.optJSONArray("search") ?: JSONArray()
        return (0 until results.length()).mapNotNull { i ->
            val d = results.optJSONObject(i) ?: return@mapNotNull null
            val id = d.optString("id")
            val label = d.optString("label")
            if (id.isBlank() || label.isBlank()) null else CatalogHit("wikidata", "ENTITY", id, label, d.optString("description"), "", d.optString("concepturi").ifBlank { "https://www.wikidata.org/wiki/$id" })
        }
    }

    private fun musicBrainz(root: JSONObject): List<CatalogHit> {
        val artists = root.optJSONArray("artists") ?: JSONArray()
        return (0 until artists.length()).mapNotNull { i ->
            val d = artists.optJSONObject(i) ?: return@mapNotNull null
            val id = d.optString("id")
            val name = d.optString("name")
            if (id.isBlank() || name.isBlank()) null else {
                val detail = listOf(d.optString("type"), d.optString("country")).filter { it.isNotBlank() && it != "null" }.joinToString(" · ")
                CatalogHit("musicbrainz", "ARTIST", id, name, detail, d.optString("life-span").let { "" }, "https://musicbrainz.org/artist/$id")
            }
        }
    }

    private fun musicBrainzRecords(root: JSONObject, service: String): List<CatalogHit> {
        val field = if (service == "musicbrainz_release") "releases" else "recordings"
        val records = root.optJSONArray(field) ?: JSONArray()
        return (0 until records.length()).mapNotNull { i ->
            val d = records.optJSONObject(i) ?: return@mapNotNull null
            val id = d.optString("id"); val title = d.optString("title")
            if (id.isBlank() || title.isBlank()) null else {
                val artist = if (service == "musicbrainz_release") d.optJSONArray("artist-credit")?.optJSONObject(0)?.optJSONObject("artist")?.optString("name")
                    else d.optJSONArray("artist-credit")?.optJSONObject(0)?.optJSONObject("artist")?.optString("name")
                val kind = if (service == "musicbrainz_release") "ALBUM" else "RECORDING"
                val url = "https://musicbrainz.org/${if (kind == "ALBUM") "release" else "recording"}/$id"
                CatalogHit("musicbrainz", kind, id, title, artist.orEmpty(), d.optString("date"), url)
            }
        }
    }

    private fun JSONArray.strings(): List<String> = (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }

    private fun abstract(index: JSONObject?): String {
        if (index == null) return ""
        val words = sortedMapOf<Int, String>()
        index.keys().forEach { word -> index.optJSONArray(word)?.let { positions ->
            (0 until positions.length()).forEach { p -> words[positions.optInt(p)] = word }
        } }
        return words.values.take(650).joinToString(" ")
    }
}

data class LetterboxdRssItem(val title: String, val url: String, val published: String, val guid: String)

object LetterboxdRss {
    fun parse(input: java.io.InputStream): List<LetterboxdRssItem> {
        val parser = Xml.newPullParser().apply { setInput(input, "UTF-8") }
        val out = mutableListOf<LetterboxdRssItem>()
        var event = parser.eventType
        var inItem = false
        var tag = ""
        var title = ""; var url = ""; var pubDate = ""; var guid = ""
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    tag = parser.name.lowercase(Locale.ROOT)
                    if (tag == "item") { inItem = true; title = ""; url = ""; pubDate = ""; guid = "" }
                }
                XmlPullParser.TEXT -> if (inItem) when (tag) {
                    "title" -> title += parser.text
                    "link" -> url += parser.text
                    "pubdate" -> pubDate += parser.text
                    "guid" -> guid += parser.text
                }
                XmlPullParser.END_TAG -> if (parser.name.equals("item", true)) {
                    val stable = guid.ifBlank { url }
                    if (stable.isNotBlank()) out += LetterboxdRssItem(title.trim(), url.trim(), pubDate.trim(), stable.trim())
                    inItem = false
                }
            }
            event = parser.next()
        }
        return out
    }

    fun sync(store: ArchiveStore, feedUrl: String): Int {
        require(feedUrl.startsWith("https://")) { "Usá la dirección RSS pública segura de Letterboxd." }
        val connection = URL(feedUrl).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 12_000; connection.readTimeout = 18_000
            connection.setRequestProperty("User-Agent", "WIRED/3.0 personal archive")
            if (connection.responseCode !in 200..299) throw IllegalStateException("No se pudo actualizar el RSS (HTTP ${connection.responseCode}).")
            val items = connection.inputStream.use(::parse)
            var added = 0
            items.forEach { item ->
                val id = store.saveEntity("LETTERBOXD_ACTIVITY", item.title, item.published, "letterboxd-rss", item.guid, item.url)
                if (store.saveActivity("letterboxd-rss", item.guid, id, "PUBLIC_ACTIVITY", item.published, item.url)) added++
            }
            store.recordSync("letterboxd-rss", "SUCCESS", "$added novedades")
            return added
        } catch (e: Exception) {
            store.recordSync("letterboxd-rss", "ERROR", e.message ?: "No se pudo actualizar")
            throw e
        } finally { connection.disconnect() }
    }

}
