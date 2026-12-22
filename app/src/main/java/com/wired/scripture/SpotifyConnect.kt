package com.wired.scripture

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

data class SpotifyRecentTrack(val title: String, val artist: String, val playedAt: String, val url: String, val imageUrl: String, val uri: String = "")

/** PKCE connection for the app owner's personal Spotify account. Playback records are never persisted. */
object SpotifyConnect {
    private const val REDIRECT_URI = "wired://spotify-callback"
    private const val PREFS = "wired_spotify"

    fun begin(activity: Activity, clientId: String) {
        require(clientId.isNotBlank()) { "Ingresá el Client ID de tu aplicación personal de Spotify." }
        val random = SecureRandom()
        fun token(size: Int): String = ByteArray(size).also(random::nextBytes).let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP) }
        val state = token(24)
        val verifier = token(48)
        val challenge = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("state", state).putString("verifier", verifier).apply()
        val uri = Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId.trim()).appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI).appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge).appendQueryParameter("state", state)
            .appendQueryParameter("scope", listOf(
                "user-read-recently-played", "user-read-currently-playing", "user-read-playback-state",
                "user-top-read", "user-library-read", "playlist-read-private", "playlist-modify-private"
            ).joinToString(" ")).build()
        activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
    }

    fun handleRedirect(context: Context, intent: Intent?, onComplete: (Boolean, String) -> Unit): Boolean {
        val uri = intent?.data ?: return false
        if (uri.scheme != "wired" || uri.host != "spotify-callback") return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val expectedState = prefs.getString("state", null)
        val actualState = uri.getQueryParameter("state")
        val verifier = prefs.getString("verifier", null)
        prefs.edit().remove("state").remove("verifier").apply()
        if (uri.getQueryParameter("error") != null || expectedState == null || verifier == null || actualState == null ||
            !MessageDigest.isEqual(expectedState.toByteArray(), actualState.toByteArray())) {
            onComplete(false, "Spotify no pudo autorizar esta conexión.")
            return true
        }
        val code = uri.getQueryParameter("code") ?: run { onComplete(false, "Spotify no devolvió el código de acceso."); return true }
        val clientId = context.getSharedPreferences("wired_settings", Context.MODE_PRIVATE).getString("spotify_client_id", "").orEmpty()
        Thread {
            try {
                val token = tokenRequest(mapOf("client_id" to clientId, "grant_type" to "authorization_code", "code" to code, "redirect_uri" to REDIRECT_URI, "code_verifier" to verifier))
                saveToken(context, token)
                android.os.Handler(context.mainLooper).post { onComplete(true, "Spotify quedó conectado para este dispositivo.") }
            } catch (e: Exception) {
                android.os.Handler(context.mainLooper).post { onComplete(false, e.message ?: "No se pudo conectar Spotify.") }
            }
        }.start()
        return true
    }

    fun recentTracks(context: Context): List<SpotifyRecentTrack> {
        return parseTracks(getJson(context, "me/player/recently-played?limit=50"), "track", "played_at")
    }

    fun currentlyPlaying(context: Context): List<SpotifyRecentTrack> {
        val response = getJson(context, "me/player/currently-playing") ?: return emptyList()
        val track = response.optJSONObject("item") ?: return emptyList()
        return parseTracks(JSONObject().put("items", JSONArray().put(JSONObject().put("item", track))), "item", "")
    }

    fun topTracks(context: Context): List<SpotifyRecentTrack> =
        parseTracks(getJson(context, "me/top/tracks?time_range=medium_term&limit=20"), "track", "")

    fun topArtists(context: Context): List<SpotifyRecentTrack> {
        val root = getJson(context, "me/top/artists?time_range=medium_term&limit=20") ?: return emptyList()
        val items = root.optJSONArray("items") ?: JSONArray()
        return (0 until items.length()).mapNotNull { index ->
            val artist = items.optJSONObject(index) ?: return@mapNotNull null
            val name = artist.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val genres = artist.optJSONArray("genres")
            val genreLabel = (0 until (genres?.length() ?: 0)).mapNotNull { genres?.optString(it)?.takeIf(String::isNotBlank) }.take(3).joinToString(" · ")
            val image = artist.optJSONArray("images")?.optJSONObject(0)?.optString("url").orEmpty()
            SpotifyRecentTrack(name, genreLabel.ifBlank { "ARTISTA" }, "", artist.optJSONObject("external_urls")?.optString("spotify").orEmpty(), image)
        }
    }

    fun savedTracks(context: Context): List<SpotifyRecentTrack> =
        parseTracks(getJson(context, "me/tracks?limit=50"), "track", "added_at")

    private fun parseTracks(root: JSONObject?, wrapper: String, dateField: String): List<SpotifyRecentTrack> {
        root ?: return emptyList()
        val items = root.optJSONArray("items") ?: JSONArray()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val track = item.optJSONObject(wrapper) ?: item.optJSONObject("track") ?: item.optJSONObject("item") ?: item
            val title = track.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val artists = track.optJSONArray("artists")
            val artistNames = (0 until (artists?.length() ?: 0)).mapNotNull { artists?.optJSONObject(it)?.optString("name")?.takeIf(String::isNotBlank) }
            val image = track.optJSONObject("album")?.optJSONArray("images")?.optJSONObject(0)?.optString("url").orEmpty()
            SpotifyRecentTrack(title, artistNames.joinToString(", "), item.optString(dateField), track.optJSONObject("external_urls")?.optString("spotify").orEmpty(), image, track.optString("uri"))
        }
    }

    private fun getJson(context: Context, path: String): JSONObject? {
        val conn = URL("https://api.spotify.com/v1/$path").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 12_000; conn.readTimeout = 18_000
            conn.setRequestProperty("Authorization", "Bearer ${accessToken(context)}")
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code == 204) return null
            if (code == 401) { disconnect(context); throw IllegalStateException("La conexión venció. Volvé a vincular Spotify.") }
            if (code == 403) throw IllegalStateException("Spotify no habilitó este permiso. Desconectá y volvé a vincular WIRED para aceptar los nuevos permisos.")
            if (code == 429) {
                val wait = conn.getHeaderField("Retry-After")?.toLongOrNull()?.coerceAtMost(60)
                throw IllegalStateException("Spotify pidió pausar las consultas${wait?.let { ". Probá de nuevo en $it segundos" }.orEmpty()}.")
            }
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("No se pudo consultar Spotify (HTTP $code).")
            return JSONObject(body)
        } finally { conn.disconnect() }
    }

    fun disconnect(context: Context) { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply() }
    fun isConnected(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).let {
        it.contains("token") && it.getInt("scope_version", 0) >= 3
    }

    /** Puts a selected song in a private Spotify playlist. Track metadata is not retained by WIRED. */
    fun addToWiredPlaylist(context: Context, spotifyUri: String) {
        require(spotifyUri.startsWith("spotify:track:")) { "Spotify no devolvió un identificador válido para esta canción." }
        val items = getJson(context, "me/playlists?limit=50")?.optJSONArray("items") ?: JSONArray()
        var playlistId: String? = null
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            if (item.optString("name") == "WIRED // Música") { playlistId = item.optString("id").takeIf(String::isNotBlank); break }
        }
        if (playlistId == null) {
            val created = postJson(context, "me/playlists", JSONObject()
                .put("name", "WIRED // Música")
                .put("description", "Selección personal guardada desde WIRED")
                .put("public", false))
            playlistId = created.optString("id").takeIf(String::isNotBlank)
                ?: throw IllegalStateException("Spotify no devolvió la playlist privada.")
        }
        postJson(context, "playlists/$playlistId/items", JSONObject().put("uris", JSONArray().put(spotifyUri)))
    }

    private fun postJson(context: Context, path: String, payload: JSONObject): JSONObject {
        val conn = URL("https://api.spotify.com/v1/$path").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 12_000; conn.readTimeout = 18_000; conn.requestMethod = "POST"; conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer ${accessToken(context)}")
            conn.setRequestProperty("Content-Type", "application/json"); conn.setRequestProperty("Accept", "application/json")
            conn.outputStream.use { it.write(payload.toString().toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 401) { disconnect(context); throw IllegalStateException("La conexión venció. Volvé a vincular Spotify.") }
            if (code == 403) throw IllegalStateException("Spotify no habilitó la edición de playlists. Volvé a vincular WIRED y aceptá los permisos nuevos.")
            if (code !in 200..299) throw IllegalStateException("No se pudo guardar la canción en Spotify (HTTP $code).")
            return if (body.isBlank()) JSONObject() else JSONObject(body)
        } finally { conn.disconnect() }
    }

    private fun accessToken(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val token = prefs.getString("token", null)?.let { JournalCrypto.decrypt(Base64.decode(it, Base64.NO_WRAP)) }
            ?: throw IllegalStateException("Conectá Spotify para ver reproducciones recientes.")
        val expiresAt = prefs.getLong("expires_at", 0L)
        if (System.currentTimeMillis() < expiresAt - 30_000L) return token
        val refresh = prefs.getString("refresh", null)?.let { JournalCrypto.decrypt(Base64.decode(it, Base64.NO_WRAP)) }
            ?: throw IllegalStateException("La conexión venció. Volvé a conectar Spotify.")
        val clientId = context.getSharedPreferences("wired_settings", Context.MODE_PRIVATE).getString("spotify_client_id", "").orEmpty()
        val refreshed = tokenRequest(mapOf("client_id" to clientId, "grant_type" to "refresh_token", "refresh_token" to refresh))
        saveToken(context, refreshed)
        return refreshed.getString("access_token")
    }

    private fun saveToken(context: Context, response: JSONObject) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val access = response.getString("access_token")
        val refresh = response.optString("refresh_token").ifBlank {
            prefs.getString("refresh", null)?.let { JournalCrypto.decrypt(Base64.decode(it, Base64.NO_WRAP)) }.orEmpty()
        }
        prefs.edit().putString("token", Base64.encodeToString(JournalCrypto.encrypt(access), Base64.NO_WRAP))
            .putString("refresh", Base64.encodeToString(JournalCrypto.encrypt(refresh), Base64.NO_WRAP))
            .putLong("expires_at", System.currentTimeMillis() + response.optLong("expires_in", 3600L) * 1000L)
            .putInt("scope_version", 3).apply()
    }

    private fun tokenRequest(fields: Map<String, String>): JSONObject {
        val body = fields.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
        val conn = URL("https://accounts.spotify.com/api/token").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 12_000; conn.readTimeout = 18_000; conn.requestMethod = "POST"; conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Spotify rechazó la autorización (HTTP $code). Revisá el Client ID y la URI wired://spotify-callback.")
            return JSONObject(text)
        } finally { conn.disconnect() }
    }

    private fun enc(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
}
