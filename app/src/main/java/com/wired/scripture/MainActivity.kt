package com.wired.scripture

import android.Manifest
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.text.Normalizer

class MainActivity : FragmentActivity() {
    private val prefs by lazy { getSharedPreferences("wired_settings", MODE_PRIVATE) }
    private val lavender = Color.rgb(216, 197, 242)
    private val violet = Color.rgb(181, 138, 232)
    private val muted = Color.rgb(130, 116, 159)
    private val green = Color.rgb(57, 255, 20)
    private val terminalBackground = Color.rgb(8, 8, 18)
    private val plex by lazy { resources.getFont(R.font.ibm_plex_mono) }
    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private var currentTab = "READ"
    private val navigationButtons = linkedMapOf<String, TextView>()
    private var chemanduAuthenticated = false
    private var biometricPromptInFlight = false
    private var pendingNotificationPrompt: String? = null
    private val bible by lazy { BibleDatabase(this) }
    private val journal by lazy { JournalStore(this) }
    private val babel by lazy { BabelStore(this) }
    private val archive by lazy { ArchiveStore(this) }
    private val terminalHistory = mutableListOf<String>()
    private val archiveTabRequest = 4204
    private val backupExportRequest = 4205
    private val backupRestoreRequest = 4206
    private var pendingBackupPassphrase: CharArray? = null
    private var pendingRestoreUri: Uri? = null
    private var activeLibrarySection = "BOOKS"
    private var activeResearchType = "works"
    private var activeArchiveSection = "SOUND"
    private var activeSoundType = "musicbrainz"
    private var activeSoundArea = "SEARCH"
    private var activeSpotifyMode = "RECENT"
    private var pendingBabelCover: ByteArray? = null
    private var babelCoverPreview: ImageView? = null
    private val babelCoverRequest = 4202
    private var selectedBook = 1
    private var selectedChapter = 1
    private var pendingWidgetReference: String? = null
    private fun isFavorite(reference: String): Boolean {
        val db = WiredDatabase(this)
        return db.readableDatabase.rawQuery("SELECT 1 FROM favorites WHERE verse_reference=?", arrayOf(reference)).use { it.moveToFirst() }
    }
    private var pendingJournal: Pair<String, String>? = null
    private var pendingLocation = false
    private var pendingPrompt: String? = null
    private var pendingMusic: String = ""
    private var pendingPhotos: List<String> = emptyList()
    private var activePhotoSelection: MutableList<String>? = null
    private var activePhotoStrip: LinearLayout? = null
    private var activePhotoOriginals: Set<String> = emptySet()
    private var activeJournalDialog: AlertDialog? = null
    private val photoPickerRequest = 4201
    private var pendingFeelings: Map<String, String> = emptyMap()
    private var pendingTags: List<String> = emptyList()
    private var activeJournalTagFilter: String? = null
    private var activeJournalSearch: String = ""
    private val selectedFavoriteVerses = linkedMapOf<String, String>()
    private val selectedVerses = linkedMapOf<String, String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scheduleWidgetRefresh()
        ChemanduNotificationScheduler.ensureScheduled(applicationContext)
        consumeWidgetPassage(intent)
        renderShell()
        if (intent?.data?.scheme == "wired") {
            SpotifyConnect.handleRedirect(this, intent) { ok, message ->
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                showTab(if (ok) "ARCHIVE" else "HOME")
            }
        } else showTab(widgetDestination(intent))
        handleChemanduPromptIntent(intent)
        if (Build.VERSION.SDK_INT >= 33 && prefs.getBoolean("chemandu_daily_enabled", true) && ContextCompat.checkSelfPermission(this, POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            content.post { ActivityCompat.requestPermissions(this, arrayOf(POST_NOTIFICATIONS), CHEMANDU_NOTIFICATION_REQUEST) }
        }
        WiredWidgetUpdater.updateAll(applicationContext)
    }

    private fun renderShell() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(12))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(5, 7, 12), Color.rgb(12, 10, 20), Color.rgb(5, 9, 12))
            )
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("WIRED", 27f, lavender, true).apply {
                gravity = Gravity.START
                letterSpacing = 0.20f
                setOnClickListener { showTab("HOME") }
            })
            addView(label("PRESENT DAY... PRESENT TIME.", 8f, green, true).apply {
                gravity = Gravity.START
                letterSpacing = 0.12f
                setOnClickListener { showTab("HOME") }
            })
        }, LinearLayout.LayoutParams(0, dp(52), 1f))
        header.addView(label(">_", 15f, green, true).apply {
            contentDescription = "TERMINAL"
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener { showTab("TERMINAL") }
        })
        header.addView(label("≋", 21f, violet, true).apply {
            contentDescription = "Configuración"
            setPadding(dp(14), dp(8), dp(4), dp(8))
            setOnClickListener { showTab("SETTINGS") }
        })
        root.addView(header)
        val identityLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(12))
        }
        identityLine.addView(label("NO HAY DISTANCIA ENTRE LA RED Y VOS  //  LAYER 01", 8f, muted, true).apply {
            gravity = Gravity.START
            letterSpacing = 0.04f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        identityLine.addView(label("it ain't 2009 no more", 8f, violet, true).apply {
            gravity = Gravity.END
            letterSpacing = 0.01f
        })
        root.addView(identityLine)
        root.addView(View(this).apply {
            setBackgroundColor(Color.argb(80, 181, 138, 232))
        }, LinearLayout.LayoutParams(-1, dp(1)))
        val navItems = listOf("READ" to "la_palabra.txt", "chemandu.exe" to "chemandu'a.exe", "LIBRARY" to "BABEL", "ARCHIVE" to "ARCHIVE", "MEMORY" to "MEMORY")
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        navigationButtons.clear()
        navItems.forEach { (tab, caption) ->
            val selected = currentTab == tab || (tab == "LIBRARY" && currentTab == "BABEL")
            val button = label(caption, 8.5f, if (selected) green else muted, true).apply {
                gravity = Gravity.CENTER
                letterSpacing = 0.01f
                setPadding(dp(8), dp(12), dp(8), dp(12))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (selected) Color.rgb(16, 27, 23) else Color.TRANSPARENT)
                    setStroke(dp(1), if (selected) Color.argb(150, 57, 255, 20) else Color.rgb(43, 42, 54))
                }
                setOnClickListener { showTab(tab) }
            }
            navigationButtons[tab] = button
            nav.addView(button, LinearLayout.LayoutParams(-2, dp(42)).apply { marginEnd = dp(5) })
        }
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(nav)
        }, LinearLayout.LayoutParams(-1, dp(46)))
        root.addView(View(this).apply { setBackgroundColor(green); alpha = 0.42f }, LinearLayout.LayoutParams(-1, dp(1)))
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(18), 0, dp(24))
            clipToPadding = false
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(content) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun showTab(tab: String) {
        if (tab == "chemandu.exe" && !chemanduAuthenticated) { authenticateChemandu(); return }
        if (tab != "chemandu.exe") chemanduAuthenticated = false
        currentTab = tab
        content.removeAllViews()
        when (tab) {
            "HOME" -> showHome()
            "READ" -> showRead()
            "FAVORITES" -> showFavorites()
            "chemandu.exe" -> showJournal()
            "BABEL", "LIBRARY" -> showLibrary()
            "RESEARCH" -> showResearch()
            "PUBLIC_DOMAIN" -> showPublicDomain()
            "ARCHIVE" -> showArchive()
            "MEMORY" -> showMemory()
            "TERMINAL" -> showTerminal()
            else -> showSettings()
        }
        refreshNavigationSelection()
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            content.alpha = 0.94f
            content.translationY = dp(5).toFloat()
            content.animate().alpha(1f).translationY(0f).setDuration(170L).start()
        } else {
            content.alpha = 1f
            content.translationY = 0f
        }
    }

    private fun refreshNavigationSelection() {
        navigationButtons.forEach { (tab, button) ->
            val selected = currentTab == tab || (tab == "READ" && currentTab == "FAVORITES") ||
                (tab == "LIBRARY" && currentTab == "BABEL")
            button.setTextColor(if (selected) green else muted)
            button.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (selected) Color.rgb(16, 27, 23) else Color.TRANSPARENT)
                setStroke(dp(1), if (selected) Color.argb(150, 57, 255, 20) else Color.rgb(43, 42, 54))
            }
            button.contentDescription = "${button.text}, ${if (selected) "área abierta" else "abrir área"}"
        }
    }

    private fun showHome() {
        content.addView(label("01  /  ENTORNO PERSONAL", 9f, green, true).apply {
            gravity = Gravity.START; letterSpacing = 0.12f
        })
        content.addView(label("WIRED", 42f, lavender, true).apply {
            gravity = Gravity.START; setPadding(0, dp(18), 0, dp(0)); letterSpacing = 0.10f
        })
        content.addView(label("PRESENT DAY... PRESENT TIME.", 11f, green, true).apply {
            gravity = Gravity.START; setPadding(0, dp(2), 0, dp(2)); letterSpacing = 0.08f
        })
        content.addView(label("it ain't 2009 no more", 10f, violet, true).apply {
            gravity = Gravity.START; setPadding(0, dp(2), 0, dp(18)); letterSpacing = 0.02f
        })
        val line = View(this).apply { setBackgroundColor(Color.argb(170, 57, 255, 20)) }
        content.addView(line, LinearLayout.LayoutParams(dp(48), dp(2)).apply { bottomMargin = dp(17) })
        content.addView(TextView(this).apply {
            text = "Una biblioteca de lo que leés, escuchás, mirás y recordás."
            textSize = 18f; setTextColor(lavender); typeface = Typeface.create("serif", Typeface.NORMAL)
            gravity = Gravity.START; setLineSpacing(dp(4).toFloat(), 1.08f)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })

        val journalCount = runCatching { journal.entries().size }.getOrDefault(0)
        val savedCount = runCatching { archive.entities().size }.getOrDefault(0)
        val status = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(11), dp(10), dp(11)); background = terminalPanel(Color.rgb(10, 15, 14), green)
        }
        status.addView(label("ARCHIVO LOCAL", 8f, muted, true).apply { gravity = Gravity.START }, LinearLayout.LayoutParams(0, -2, 1f))
        status.addView(label("$savedCount NODOS  /  $journalCount RECUERDOS", 8f, green, true).apply { gravity = Gravity.END })
        content.addView(status, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })

        listOf(
            Triple("READ", "01", "Biblia ACF · lectura sin conexión"),
            Triple("chemandu.exe", "02", "chemandu'a.exe  /  recuerdos privados"),
            Triple("LIBRARY", "03", "Biblioteca de Babel  /  libros y búsqueda"),
            Triple("ARCHIVE", "04", "ARCHIVE  /  sonido y cine"),
            Triple("MEMORY", "05", "MEMORY  /  conexiones propias")
        ).forEach { (tab, number, description) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(12), dp(2), dp(12))
                background = terminalPanel(Color.rgb(10, 11, 17), if (tab == "MEMORY") violet else green)
                setOnClickListener { showTab(tab) }
            }
            row.addView(label(number, 9f, violet, true).apply { gravity = Gravity.START }, LinearLayout.LayoutParams(dp(37), -2))
            row.addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(when (tab) { "READ" -> "la_palabra.txt"; "LIBRARY" -> "Biblioteca de Babel"; "chemandu.exe" -> "chemandu'a.exe"; else -> tab }, 11f, lavender, true).apply { gravity = Gravity.START })
                addView(label(description, 8.5f, muted).apply { gravity = Gravity.START; setPadding(0, dp(3), 0, 0) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label("↗", 13f, green, true))
            content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
        content.addView(label("C:\\WIRED>  PRIVATE ARCHIVE // SIN CUENTA REMOTA", 8f, muted, true).apply {
            gravity = Gravity.START; setPadding(0, dp(14), 0, 0); letterSpacing = 0.04f
        })
    }

    private fun libraryNavigation(selected: String) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("BOOKS" to "LIBROS", "RESEARCH" to "INVESTIGACIÓN", "PUBLIC_DOMAIN" to "DOMINIO PÚBLICO").forEach { (key, title) ->
            row.addView(actionButton(if (selected == key) "◆ $title" else title) {
                when (key) { "BOOKS" -> showTab("LIBRARY"); "RESEARCH" -> showTab("RESEARCH"); else -> showTab("PUBLIC_DOMAIN") }
            }.apply { textSize = 8f; setTextColor(if (selected == key) green else muted) }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) })
        }
        content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(13) })
    }

    private fun showLibrary() { activeLibrarySection = "BOOKS"; showBabel() }

    private fun showResearch(initialQuery: String = "") {
        currentTab = "LIBRARY"; activeLibrarySection = "RESEARCH"; content.removeAllViews()
        refreshNavigationSelection()
        content.addView(sectionHeading("BIBLIOTECA DE BABEL  /  FUENTES CITADAS", "INVESTIGACIÓN", "Artículos y autores · resultados con procedencia visible.", violet))
        libraryNavigation("RESEARCH")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("works" to "ARTÍCULOS", "authors" to "AUTORES", "institutions" to "INSTITUCIONES").forEach { (type, caption) ->
            row.addView(actionButton(if (activeResearchType == type) "◆ $caption" else caption) {
                activeResearchType = type; showResearch(initialQuery)
            }.apply { textSize = 7.5f; setTextColor(if (activeResearchType == type) green else muted) }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) })
        }
        content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        val service = when (activeResearchType) { "authors" -> "openalex_authors"; "institutions" -> "openalex_institutions"; else -> "openalex" }
        val label = when (activeResearchType) { "authors" -> "BUSCAR AUTORES"; "institutions" -> "BUSCAR INSTITUCIONES"; else -> "BUSCAR ARTÍCULOS" }
        addCatalogSearch(service, label, "OpenAlex · la búsqueda académica sale del dispositivo; el diario no.", initialQuery)
    }

    private fun showPublicDomain() {
        currentTab = "LIBRARY"; activeLibrarySection = "PUBLIC_DOMAIN"; content.removeAllViews()
        refreshNavigationSelection()
        content.addView(sectionHeading("BIBLIOTECA DE BABEL  /  CATÁLOGO EXTERNO", "DOMINIO PÚBLICO", "Catálogo Gutendex · revisá las condiciones de acceso de cada obra.", green))
        libraryNavigation("PUBLIC_DOMAIN")
        content.addView(label("Los catálogos de Project Gutenberg no determinan por sí solos la situación legal de una obra en tu país.", 9f, muted).apply {
            gravity = Gravity.START; setPadding(0, 0, 0, dp(12))
        })
        content.addView(label("La búsqueda integrada de dominio público se quitó. Podés explorar el catálogo de Project Gutenberg; verificá la disponibilidad de cada título según tu país.", 9f, muted).apply {
            gravity = Gravity.START; setLineSpacing(dp(3).toFloat(), 1f); setPadding(0, 0, 0, dp(14))
        })
        content.addView(actionButton("ABRIR CATÁLOGO DE PROJECT GUTENBERG") {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.gutenberg.org/ebooks/"))) }
                .onFailure { Toast.makeText(this, "No se pudo abrir el catálogo.", Toast.LENGTH_SHORT).show() }
        })
    }

    private fun addCatalogSearch(service: String, buttonText: String, helper: String, initialQuery: String = "") {
        val field = terminalInput("Buscá por título, autor o tema", initialQuery)
        content.addView(field)
        content.addView(label(helper, 9f, muted).apply { gravity = Gravity.START; setPadding(0, dp(5), 0, dp(8)) })
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(actionButton("⌕  $buttonText") {
            val query = field.text?.toString().orEmpty().trim()
            if (query.isBlank()) { field.error = "Escribí qué querés buscar."; return@actionButton }
            results.removeAllViews(); results.addView(label("CONSULTANDO CATÁLOGO…", 9f, green, true))
            Thread {
                val outcome = runCatching { CatalogIntegrations.search(archive, service, query) }
                runOnUiThread {
                    results.removeAllViews()
                    outcome.onSuccess { hits ->
                        if (hits.isEmpty()) results.addView(label("NO SE ENCONTRARON RESULTADOS.", 9f, muted))
                        hits.forEach { hit ->
                            val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(11), dp(11), dp(11), dp(11)); background = terminalPanel(Color.rgb(12, 13, 20), violet) }
                            panel.addView(label(hit.title, 12f, lavender, true).apply { gravity = Gravity.START })
                            if (hit.subtitle.isNotBlank()) panel.addView(label(hit.subtitle, 9f, muted).apply { gravity = Gravity.START; setPadding(0, dp(3), 0, 0) })
                            val metadata = listOf(hit.year.takeIf { it.isNotBlank() }, hit.source.uppercase(), hit.externalId).filterNotNull().joinToString("  /  ")
                            panel.addView(label(metadata, 7.5f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(6), 0, dp(5)) })
                            if (hit.abstractText.isNotBlank()) panel.addView(label(hit.abstractText.take(360), 9f, lavender).apply { gravity = Gravity.START })
                            panel.addView(actionButton("GUARDÁ EN EL ARCHIVO") {
                                runCatching { CatalogIntegrations.save(archive, hit) }
                                    .onSuccess { Toast.makeText(this@MainActivity, "GUARDADO EN EL ARCHIVO LOCAL", Toast.LENGTH_SHORT).show(); showTab("MEMORY") }
                                    .onFailure { Toast.makeText(this@MainActivity, it.message ?: "No se pudo guardar.", Toast.LENGTH_LONG).show() }
                            })
                            content.let { results.addView(panel, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }) }
                        }
                    }.onFailure { results.addView(label(it.message ?: "NO SE PUDO CONSULTAR EL CATÁLOGO.", 9f, violet)) }
                }
            }.start()
        })
        content.addView(results)
    }

    private fun archiveNavigation(selected: String) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("SOUND" to "SONIDO", "CINEMA" to "CINE").forEach { (key, title) ->
            row.addView(actionButton(if (selected == key) "◆ $title" else title) {
                activeArchiveSection = key; showTab("ARCHIVE")
            }.apply { setTextColor(if (selected == key) green else muted) }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(6) })
        }
        content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(13) })
    }

    private fun showArchive() {
        content.addView(sectionHeading("WIRED  /  ARCHIVO PERSONAL", "ARCHIVE", "Una historia cultural elegida por vos; queda en este dispositivo.", violet))
        archiveNavigation(activeArchiveSection)
        if (activeArchiveSection == "CINEMA") { showCinemaArchive(); return }
        val musicSections = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("SEARCH" to "BUSCAR", "FOLDER" to "MI MÚSICA", "DISCOVER" to "DESCUBRIR").forEach { (key, title) ->
            musicSections.addView(actionButton(if (activeSoundArea == key) "◆ $title" else title) {
                activeSoundArea = key; showTab("ARCHIVE")
            }.apply { textSize = 8f; setTextColor(if (activeSoundArea == key) green else muted) },
                LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(5) })
        }
        content.addView(musicSections, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        if (activeSoundArea == "FOLDER") {
            content.addView(label("CARPETA MUSICAL  /  GUARDADA EN ESTE DISPOSITIVO", 9f, green, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(8)) })
            content.addView(label("Las selecciones de MusicBrainz quedan en tu archivo local. Las canciones de Spotify se guardan en una playlist privada de Spotify.", 8.5f, muted).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(10)) })
            val saved = archive.musicFolder()
            if (saved.isEmpty()) content.addView(label("Todavía no guardaste música de MusicBrainz. Buscá artistas, álbumes o grabaciones para empezar.", 9f, muted).apply { gravity = Gravity.START })
            saved.forEach { item ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(9), dp(10), dp(9)); background = terminalPanel(Color.rgb(12, 13, 19), green) }
                row.addView(label(item.name, 11f, lavender, true).apply { gravity = Gravity.START })
                row.addView(label("${item.kind}  /  ${item.subtitle}  /  MUSICBRAINZ", 8f, muted).apply { gravity = Gravity.START; setPadding(0, dp(3), 0, 0) })
                row.addView(actionButton("QUITAR DE MI CARPETA") { archive.removeFromMusicFolder(item.id); showTab("ARCHIVE") })
                content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
            }
            return
        }
        if (activeSoundArea == "DISCOVER") {
            content.addView(label("DESCUBRIR MÚSICA  /  A PARTIR DE TU CARPETA", 9f, violet, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(5)) })
            content.addView(label("Elegí un artista de MusicBrainz que ya guardaste. WIRED busca relaciones musicales publicadas en MusicBrainz y vos decidís qué sumar. No se analizan tus escuchas de Spotify.", 8.5f, muted).apply { gravity = Gravity.START; setLineSpacing(dp(2).toFloat(), 1f); setPadding(0, 0, 0, dp(9)) })
            val artists = archive.musicFolder().filter { it.kind == "ARTIST" && it.source == "musicbrainz" }
            if (artists.isEmpty()) {
                content.addView(label("Guardá primero algún artista desde la búsqueda de MusicBrainz.", 9f, muted).apply { gravity = Gravity.START })
                return
            }
            val selector = Spinner(this).apply { adapter = terminalSpinnerAdapter(artists.map { it.name }) }
            content.addView(selector)
            val discoveryResults = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            content.addView(actionButton("ENCONTRAR ARTISTAS RELACIONADOS") {
                val seed = artists[selector.selectedItemPosition.coerceIn(0, artists.lastIndex)]
                discoveryResults.removeAllViews(); discoveryResults.addView(label("CONSULTANDO RELACIONES DE MUSICBRAINZ…", 9f, green))
                Thread { val result = runCatching { CatalogIntegrations.relatedMusicBrainzArtists(seed) }; runOnUiThread {
                    discoveryResults.removeAllViews()
                    result.onSuccess { hits ->
                        if (hits.isEmpty()) discoveryResults.addView(label("NO HAY RELACIONES PUBLICADAS PARA ESTE ARTISTA.", 9f, muted))
                        hits.forEach { hit ->
                            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(9), dp(8), dp(9), dp(8)); background = terminalPanel(Color.rgb(12, 13, 19), violet) }
                            row.addView(label(hit.title, 10.5f, lavender, true).apply { gravity = Gravity.START })
                            row.addView(label(hit.subtitle, 8f, muted).apply { gravity = Gravity.START })
                            row.addView(actionButton("＋ SUMAR A MI CARPETA") { CatalogIntegrations.save(archive, hit); Toast.makeText(this@MainActivity, "ARTISTA GUARDADO EN TU CARPETA MUSICAL", Toast.LENGTH_SHORT).show(); showTab("ARCHIVE") })
                            discoveryResults.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
                        }
                    }.onFailure { discoveryResults.addView(label(it.message ?: "NO SE PUDIERON CARGAR LAS RELACIONES.", 8.5f, violet)) }
                } }.start()
            })
            content.addView(discoveryResults)
            return
        }
        content.addView(label("MUSICBRAINZ  /  IDENTIFICACIÓN MUSICAL", 9f, green, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(8)) })
        val soundModes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("musicbrainz" to "ARTISTAS", "musicbrainz_release" to "ÁLBUMES", "musicbrainz_recording" to "GRABACIONES").forEach { (type, caption) ->
            soundModes.addView(actionButton(if (activeSoundType == type) "◆ $caption" else caption) {
                activeSoundType = type; showTab("ARCHIVE")
            }.apply { textSize = 7.5f; setTextColor(if (activeSoundType == type) green else muted) }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(4) })
        }
        content.addView(soundModes, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        val query = terminalInput("Artista, álbum o grabación")
        content.addView(query)
        val resultBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val soundSearchLabel = when (activeSoundType) { "musicbrainz_release" -> "BUSCAR ÁLBUMES"; "musicbrainz_recording" -> "BUSCAR GRABACIONES"; else -> "BUSCAR ARTISTAS" }
        content.addView(actionButton("⌕  $soundSearchLabel EN MUSICBRAINZ") {
            if (query.text.isNullOrBlank()) { query.error = "Escribí el nombre de un artista."; return@actionButton }
            resultBox.removeAllViews(); resultBox.addView(label("CONSULTANDO MUSICBRAINZ…", 9f, green))
            Thread { val result = runCatching { CatalogIntegrations.search(archive, activeSoundType, query.text.toString()) }; runOnUiThread {
                resultBox.removeAllViews(); result.onSuccess { hits ->
                    hits.forEach { hit ->
                        val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(9), dp(10), dp(9)); background = terminalPanel(Color.rgb(12, 13, 19), green) }
                        row.addView(label(hit.title, 11f, lavender, true).apply { gravity = Gravity.START })
                        row.addView(label("${hit.subtitle}  /  MUSICBRAINZ", 8f, muted).apply { gravity = Gravity.START })
                        val savedLabel = when (hit.kind) { "ALBUM" -> "ÁLBUM"; "RECORDING" -> "GRABACIÓN"; else -> "ARTISTA" }
                        row.addView(actionButton("GUARDÁ $savedLabel") {
                            CatalogIntegrations.save(archive, hit)
                            Toast.makeText(this@MainActivity, "$savedLabel GUARDADO EN TU CARPETA MUSICAL", Toast.LENGTH_SHORT).show()
                        })
                        resultBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
                    }
                    if (hits.isEmpty()) resultBox.addView(label("NO SE ENCONTRARON RESULTADOS PARA ${soundSearchLabel.removePrefix("BUSCAR ")}.", 9f, muted))
                }.onFailure { resultBox.addView(label(it.message ?: "NO SE PUDO CONSULTAR MUSICBRAINZ.", 9f, violet)) }
            } }.start()
        })
        content.addView(resultBox)
        content.addView(View(this).apply { setBackgroundColor(Color.rgb(45, 43, 59)) }, LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(16); bottomMargin = dp(14) })
        content.addView(label("SPOTIFY  /  BIBLIOTECA VIVA", 9f, violet, true).apply { gravity = Gravity.START })
        content.addView(label("Consultá lo que escuchás, tus temas y artistas principales y tu biblioteca guardada. Se muestra en pantalla y no se copia al archivo local.", 8.5f, muted).apply { gravity = Gravity.START; setPadding(0, dp(4), 0, dp(8)) })
        val spotifyModes = listOf(
            "RECENT" to "RECIENTES", "NOW" to "AHORA", "TOP_TRACKS" to "TOP TEMAS",
            "TOP_ARTISTS" to "TOP ARTISTAS", "SAVED" to "GUARDADOS"
        )
        val spotifyModeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        spotifyModes.forEach { (mode, caption) ->
            spotifyModeRow.addView(actionButton(if (activeSpotifyMode == mode) "◆ $caption" else caption) {
                activeSpotifyMode = mode
                showTab("ARCHIVE")
            }.apply { textSize = 7.5f; setTextColor(if (activeSpotifyMode == mode) green else muted) },
                LinearLayout.LayoutParams(-2, dp(38)).apply { marginEnd = dp(5) })
        }
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(spotifyModeRow)
        }, LinearLayout.LayoutParams(-1, dp(42)))
        val spotifyResults = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val modeName = spotifyModes.firstOrNull { it.first == activeSpotifyMode }?.second ?: "RECIENTES"
        content.addView(actionButton(if (SpotifyConnect.isConnected(this)) "↻  CARGAR $modeName" else "VINCULAR SPOTIFY PERSONAL") {
            if (!SpotifyConnect.isConnected(this)) {
                val id = prefs.getString("spotify_client_id", "").orEmpty()
                if (id.isBlank()) { Toast.makeText(this, "Guardá tu Client ID en Ajustes > Conexiones.", Toast.LENGTH_LONG).show(); showTab("SETTINGS"); return@actionButton }
                runCatching { SpotifyConnect.begin(this, id) }.onFailure { Toast.makeText(this, it.message ?: "No se pudo abrir Spotify.", Toast.LENGTH_LONG).show() }
            } else {
                spotifyResults.removeAllViews()
                spotifyResults.addView(label("CONSULTANDO SPOTIFY…", 9f, green))
                Thread {
                    val items = runCatching { when (activeSpotifyMode) {
                        "NOW" -> SpotifyConnect.currentlyPlaying(this)
                        "TOP_TRACKS" -> SpotifyConnect.topTracks(this)
                        "TOP_ARTISTS" -> SpotifyConnect.topArtists(this)
                        "SAVED" -> SpotifyConnect.savedTracks(this)
                        else -> SpotifyConnect.recentTracks(this)
                    } }
                    runOnUiThread {
                        spotifyResults.removeAllViews()
                        items.onSuccess { tracks ->
                            if (tracks.isEmpty()) spotifyResults.addView(label(
                                if (activeSpotifyMode == "NOW") "NO HAY NINGUNA REPRODUCCIÓN ACTIVA." else "SPOTIFY NO DEVOLVIÓ RESULTADOS PARA ESTA SECCIÓN.",
                                9f, muted
                            ))
                            tracks.forEach { track ->
                                val detail = listOf(track.artist, track.playedAt.takeIf { it.isNotBlank() }).filterNotNull().filter { it.isNotBlank() }.joinToString("  /  ")
                                val trackRow = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(9)); background = terminalPanel(Color.rgb(12, 12, 20), green) }
                                trackRow.addView(label(track.title, 10.5f, lavender, true).apply { gravity = Gravity.START })
                                if (detail.isNotBlank()) trackRow.addView(label(detail, 8f, muted).apply { gravity = Gravity.START; setPadding(0, dp(2), 0, dp(4)) })
                                trackRow.addView(actionButton("ABRIR EN SPOTIFY") {
                                    track.url.takeIf { it.startsWith("https://open.spotify.com/") }?.let { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) } }
                                })
                                if (track.uri.startsWith("spotify:track:")) trackRow.addView(actionButton("＋ AÑADIR A PLAYLIST PRIVADA WIRED // MÚSICA") {
                                    Toast.makeText(this@MainActivity, "GUARDANDO EN SPOTIFY…", Toast.LENGTH_SHORT).show()
                                    Thread { val outcome = runCatching { SpotifyConnect.addToWiredPlaylist(this@MainActivity, track.uri) }; runOnUiThread {
                                        outcome.onSuccess { Toast.makeText(this@MainActivity, "SUMADA A LA PLAYLIST PRIVADA WIRED // MÚSICA", Toast.LENGTH_LONG).show() }
                                            .onFailure { Toast.makeText(this@MainActivity, it.message ?: "No se pudo guardar la canción.", Toast.LENGTH_LONG).show() }
                                    } }.start()
                                })
                                trackRow.contentDescription = "${track.title}, ${track.artist}. Spotify."
                                spotifyResults.addView(trackRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
                            }
                        }.onFailure { spotifyResults.addView(label(it.message ?: "NO SE PUDO CONSULTAR SPOTIFY.", 9f, violet)) }
                    }
                }.start()
            }
        })
        content.addView(spotifyResults)
    }

    private fun showCinemaArchive() {
        content.addView(label("LETTERBOXD  /  EXPORTACIÓN OFICIAL", 9f, green, true).apply { gravity = Gravity.START })
        content.addView(label("Importá el ZIP o un CSV oficial. La importación es local, incremental y no pisa tus anotaciones.", 8.5f, muted).apply { gravity = Gravity.START; setPadding(0, dp(4), 0, dp(8)) })
        content.addView(actionButton("IMPORTAR ZIP / CSV DE LETTERBOXD") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"; putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "text/csv", "text/comma-separated-values")) }, archiveTabRequest)
        })
        val rss = terminalInput("RSS público de Letterboxd (opcional)", prefs.getString("letterboxd_rss_url", "").orEmpty())
        content.addView(rss)
        content.addView(actionButton("ACTUALIZAR ACTIVIDAD RECIENTE POR RSS") {
            val url = rss.text.toString().trim()
            if (!url.startsWith("https://")) { rss.error = "Pegá la URL RSS pública https://…"; return@actionButton }
            prefs.edit().putString("letterboxd_rss_url", url).apply()
            Thread { val result = runCatching { LetterboxdRss.sync(archive, url) }; runOnUiThread {
                result.onSuccess { Toast.makeText(this, "$it ACTIVIDADES NUEVAS · EL RSS NO REEMPLAZA EL HISTORIAL COMPLETO", Toast.LENGTH_LONG).show(); showTab("ARCHIVE") }
                    .onFailure { Toast.makeText(this, it.message ?: "No se pudo actualizar el RSS.", Toast.LENGTH_LONG).show() }
            } }.start()
        })
        val films = archive.films()
        val watched = films.filter { it.watchedAt.isNotBlank() }
        val rated = films.mapNotNull { it.rating }
        val year = java.time.LocalDate.now().year.toString()
        val watchedThisYear = archive.cinemaTimeline().count { it.second.startsWith(year) }
        content.addView(label("${films.size} PELÍCULAS  /  ${watched.size} CON FECHA  /  $watchedThisYear VISTAS EN $year  /  ${if (rated.isEmpty()) "SIN PUNTUACIONES" else "PROMEDIO ${"%.1f".format(rated.average())}"}", 8.5f, violet, true).apply { gravity = Gravity.START; setPadding(0, dp(13), 0, dp(9)) })
        if (rated.isNotEmpty()) {
            content.addView(label("DISTRIBUCIÓN DE PUNTUACIONES", 8f, green, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(4)) })
            (1..10).forEach { halfStars ->
                val score = halfStars / 2.0
                val count = rated.count { it == score }
                if (count > 0) content.addView(label("${"%.1f".format(score)}  ${"▮".repeat(count.coerceAtMost(20))}  $count", 8f, muted).apply { gravity = Gravity.START })
            }
        }
        val timeline = archive.cinemaTimeline()
        if (timeline.isNotEmpty()) {
            content.addView(label("LÍNEA DE TIEMPO  /  ACTIVIDAD IMPORTADA", 8f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(12), 0, dp(4)) })
            timeline.take(8).forEach { (title, date) -> content.addView(label("$date  /  $title", 8f, muted).apply { gravity = Gravity.START; setPadding(0, dp(2), 0, dp(2)) }) }
        }
        if (films.isEmpty()) content.addView(label("EL ARCHIVO DE CINE ESTÁ VACÍO. IMPORTÁ TU EXPORTACIÓN OFICIAL DE LETTERBOXD.", 9f, muted).apply { gravity = Gravity.START })
        films.forEach { film ->
            val item = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(10), dp(10), dp(10)); background = terminalPanel(Color.rgb(13, 13, 22), violet) }
            item.addView(label(film.title + (film.year?.let { "  ($it)" } ?: ""), 11f, lavender, true).apply { gravity = Gravity.START })
            item.addView(label(listOf(film.watchedAt, film.rating?.let { "★ $it" }, if (film.rewatch) "REVISITA" else null).filterNotNull().filter { it.isNotBlank() }.joinToString("  /  "), 8f, green).apply { gravity = Gravity.START })
            if (film.review.isNotBlank()) item.addView(label(film.review, 9f, lavender).apply { gravity = Gravity.START; setPadding(0, dp(5), 0, 0) })
            item.addView(actionButton(if (archive.isFilmInMemory(film.entityId)) "YA ESTÁ EN MEMORY" else "＋ AGREGAR A MEMORY") {
                archive.includeFilmInMemory(film.entityId); Toast.makeText(this, "PELÍCULA AGREGADA A MEMORY", Toast.LENGTH_SHORT).show(); showTab("ARCHIVE")
            }.apply { isEnabled = !archive.isFilmInMemory(film.entityId); alpha = if (isEnabled) 1f else 0.65f })
            content.addView(item, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
    }

    private fun showMemory(initialQuery: String = "") {
        content.addView(sectionHeading("WIRED  /  NODOS ELEGIDOS POR VOS", "MEMORY", "Conexiones personales entre libros, ideas, música, cine y recuerdos.", violet))
        content.addView(label("Las relaciones externas se muestran como referencias. Las conexiones de este mapa las confirmás vos.", 9f, muted).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(10)) })
        val graphNodes = runCatching { archive.memoryEntities().take(24) }.getOrDefault(emptyList())
        val graphIds = graphNodes.map { it.id }.toSet()
        val edges = graphNodes.flatMap { node -> runCatching { archive.relations(node.id).map { it.first.fromId to it.first.toId } }.getOrDefault(emptyList()) }
            .filter { it.first in graphIds && it.second in graphIds }.distinct()
        content.addView(label("MAPA LOCAL  /  TOCÁ UN NODO · DESLIZÁ PARA MOVER · PINZÁ PARA ACERCAR", 7.5f, green, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(5)) })
        content.addView(MemoryGraphView(this, graphNodes, edges, ::showEntityDetail), LinearLayout.LayoutParams(-1, dp(245)).apply { bottomMargin = dp(12) })
        content.addView(label("ÍNDICE ACCESIBLE", 8f, violet, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(6)) })
        val search = terminalInput("Buscar en tu archivo local", initialQuery)
        content.addView(search)
        val resultBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val externalSearch = terminalInput("Buscá una persona, obra o lugar")
        content.addView(externalSearch)
        val externalResults = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(actionButton("CONSULTAR WIKIDATA · ELEGÍ QUÉ GUARDAR") {
            val query = externalSearch.text?.toString().orEmpty().trim()
            if (query.isBlank()) { externalSearch.error = "Escribí un nombre o tema."; return@actionButton }
            externalResults.removeAllViews(); externalResults.addView(label("CONSULTANDO WIKIDATA…", 9f, green))
            Thread { val result = runCatching { CatalogIntegrations.search(archive, "wikidata", query) }; runOnUiThread {
                externalResults.removeAllViews()
                result.onSuccess { hits -> hits.forEach { hit ->
                    val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(9), dp(8), dp(9), dp(8)); background = terminalPanel(Color.rgb(13, 12, 21), violet) }
                    row.addView(label(hit.title, 10f, lavender, true).apply { gravity = Gravity.START })
                    row.addView(label("${hit.subtitle}  /  ${hit.externalId}", 8f, muted).apply { gravity = Gravity.START })
                    row.addView(actionButton("GUARDÁ ESTE NODO") { CatalogIntegrations.save(archive, hit); Toast.makeText(this@MainActivity, "NODO LOCAL AGREGADO · LAS CONEXIONES LAS ELEGÍS VOS", Toast.LENGTH_SHORT).show(); showTab("MEMORY") })
                    externalResults.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
                } }.onFailure { externalResults.addView(label(it.message ?: "NO SE PUDO CONSULTAR WIKIDATA.", 8.5f, violet)) }
            } }.start()
        })
        content.addView(externalResults)
        fun render(query: String = "") {
            resultBox.removeAllViews()
            val entities = runCatching { archive.memorySearch(query) }.getOrDefault(emptyList())
            if (entities.isEmpty()) resultBox.addView(label("NO HAY NODOS TODAVÍA. LAS PELÍCULAS SE AGREGAN A MEMORY UNA POR UNA DESDE ARCHIVE.", 9f, muted).apply { gravity = Gravity.START })
            entities.take(100).forEach { entity ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(9), dp(10), dp(9)); background = terminalPanel(Color.rgb(11, 13, 19), if (entity.kind == "ENTITY") violet else green) }
                row.addView(label(entity.name, 11f, lavender, true).apply { gravity = Gravity.START })
                row.addView(label("${entity.kind}  /  ${entity.subtitle}  /  ${entity.source.uppercase()}", 8f, muted).apply { gravity = Gravity.START; setPadding(0, dp(3), 0, 0) })
                val connected = archive.relations(entity.id)
                if (connected.isNotEmpty()) row.addView(label(connected.joinToString("  ·  ") { "${it.first.relation} → ${it.second.name}" }, 8f, violet).apply { gravity = Gravity.START; setPadding(0, dp(5), 0, 0) })
                row.setOnClickListener { showEntityDetail(entity) }
                resultBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            }
        }
        content.addView(actionButton("⌕  BUSCAR EN MEMORY") { render(search.text?.toString().orEmpty()) })
        content.addView(actionButton("＋  AGREGAR NODO PERSONAL") { addPersonalNode() })
        content.addView(resultBox)
        render()
    }

    private fun showEntityDetail(entity: ArchiveEntity) {
        val related = archive.relations(entity.id)
        val note = terminalInput("Nota privada cifrada", archive.privateNotes(entity.id).firstOrNull()?.second.orEmpty(), true)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), 0) }
        body.addView(label("${entity.kind}  /  ${entity.source.uppercase()}", 8f, green, true).apply { gravity = Gravity.START })
        body.addView(label(entity.sourceUrl, 8f, muted).apply { gravity = Gravity.START; setPadding(0, dp(3), 0, dp(8)) })
        body.addView(label("CONEXIONES CONFIRMADAS POR VOS", 8f, violet, true).apply { gravity = Gravity.START })
        if (related.isEmpty()) body.addView(label("Todavía no hay conexiones.", 9f, muted).apply { gravity = Gravity.START; setPadding(0, dp(4), 0, dp(6)) })
        related.forEach { (relation, target) -> body.addView(actionButton("${relation.relation}  →  ${target.name}  ×") { archive.removeRelation(relation.id); showEntityDetail(entity) }) }
        body.addView(actionButton("＋ CONECTAR CON OTRO NODO") { createRelation(entity) })
        body.addView(label("CITAS PERSONALES  /  CIFRADAS", 8f, violet, true).apply { gravity = Gravity.START; setPadding(0, dp(10), 0, dp(4)) })
        val quotes = archive.privateQuotes(entity.id)
        if (quotes.isEmpty()) body.addView(label("Todavía no guardaste citas.", 8.5f, muted).apply { gravity = Gravity.START })
        quotes.forEach { (_, quote) -> body.addView(label("“$quote”", 9f, lavender).apply { gravity = Gravity.START; setPadding(0, dp(3), 0, dp(3)) }) }
        body.addView(actionButton("＋ AGREGAR CITA") { addPrivateQuote(entity) })
        body.addView(label("NOTA PERSONAL  /  CIFRADA EN ESTE DISPOSITIVO", 8f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(11), 0, dp(4)) })
        body.addView(note)
        AlertDialog.Builder(this).setTitle(entity.name).setView(ScrollView(this).apply { addView(body) })
            .setNegativeButton("CERRAR", null).setPositiveButton("GUARDÁ NOTA") { _, _ ->
                val text = note.text?.toString().orEmpty(); if (text.isNotBlank()) archive.savePrivateNote(entity.id, text)
            }.show().also(::styleJournalDialog)
    }

    private fun addPersonalNode() {
        val title = terminalInput("Nombre del nodo")
        val type = Spinner(this).apply { adapter = terminalSpinnerAdapter(listOf("IDEA", "PERSON", "PLACE", "EVENT", "SUBJECT", "QUOTE")) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(title); addView(type) }
        AlertDialog.Builder(this).setTitle("MEMORY // NUEVO NODO").setView(box).setNegativeButton("CANCELÁ", null)
            .setPositiveButton("GUARDÁ") { _, _ ->
                if (title.text.isNullOrBlank()) return@setPositiveButton
                archive.saveEntity(type.selectedItem.toString(), title.text.toString(), source = "personal")
                showTab("MEMORY")
            }.show().also(::styleJournalDialog)
    }

    private fun createRelation(from: ArchiveEntity) {
        val candidates = archive.entities().filter { it.id != from.id }
        if (candidates.isEmpty()) { Toast.makeText(this, "Guardá otro nodo antes de crear una conexión.", Toast.LENGTH_SHORT).show(); return }
        val relation = terminalInput("Tipo de conexión", "relacionado con")
        val chooser = Spinner(this).apply { adapter = terminalSpinnerAdapter(candidates.map { "${it.name}  /  ${it.kind}" }) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(12), 0); addView(relation); addView(chooser) }
        AlertDialog.Builder(this).setTitle("MEMORY // CONEXIÓN PERSONAL").setView(box).setNegativeButton("CANCELÁ", null)
            .setPositiveButton("CONECTÁ") { _, _ ->
                val target = candidates[chooser.selectedItemPosition]
                archive.addRelation(from.id, target.id, relation.text.toString())
                showEntityDetail(from)
            }.show().also(::styleJournalDialog)
    }

    private fun addPrivateQuote(entity: ArchiveEntity) {
        val quote = terminalInput("Texto citado", multiline = true)
        val locator = terminalInput("Página, capítulo o momento (opcional)")
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(14), 0); addView(quote); addView(locator) }
        AlertDialog.Builder(this).setTitle("CITA LOCAL // ${entity.name}").setView(box).setNegativeButton("CANCELÁ", null)
            .setPositiveButton("GUARDÁ CITA") { _, _ ->
                runCatching { archive.savePrivateQuote(entity.id, quote.text.toString(), locator.text.toString()) }
                    .onSuccess { Toast.makeText(this, "CITA CIFRADA Y GUARDADA", Toast.LENGTH_SHORT).show(); showEntityDetail(entity) }
                    .onFailure { Toast.makeText(this, it.message ?: "No se pudo guardar la cita.", Toast.LENGTH_LONG).show() }
            }.show().also(::styleJournalDialog)
    }

    private fun sectionHeading(kicker: String, title: String, detail: String, accent: Int): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(18))
            addView(label(kicker.uppercase(), 8f, accent, true).apply {
                gravity = Gravity.START
                letterSpacing = 0.10f
            })
            addView(label(title, 21f, lavender, true).apply {
                gravity = Gravity.START
                setPadding(0, dp(4), 0, dp(2))
                letterSpacing = 0.01f
            })
            addView(label(detail, 9f, muted).apply {
                gravity = Gravity.START
                setPadding(0, dp(2), 0, dp(10))
            })
            addView(View(this@MainActivity).apply {
                setBackgroundColor(Color.argb(110, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }, LinearLayout.LayoutParams(-1, dp(1)))
        }

    private fun showRead() {
        content.addView(sectionHeading("BIBLIA ACF  /  SIN CONEXIÓN", "LECTURA", "Elegí un libro y seguí por capítulo.", green))
        val books = bible.books()
        if (books.isEmpty()) {
            content.addView(label("LA BIBLIA TODAVÍA NO ESTÁ LISTA", 14f, lavender))
            return
        }
        val selectedIndex = books.indexOfFirst { it.id == selectedBook }.let { if (it >= 0) it else 0 }
        val current = books[selectedIndex]
        selectedBook = current.id
        selectedChapter = selectedChapter.coerceIn(1, current.chapterCount)
        content.addView(label("LIBRO: ${current.name.uppercase()}", 20f, lavender, true).apply {
            setPadding(0, dp(18), 0, dp(10))
        })
        val bookPicker = Spinner(this).apply {
            adapter = terminalSpinnerAdapter(books.map { it.name })
            setSelection(selectedIndex, false)
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val newBookId = books[position].id
                    if (newBookId != selectedBook) {
                        selectedBook = newBookId
                        selectedChapter = 1
                        showTab("READ")
                    }
                }
            }
        }
        content.addView(bookPicker, LinearLayout.LayoutParams(-1, dp(58)))
        val chapterRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
        chapterRow.addView(label("CAPÍTULO $selectedChapter / ${current.chapterCount}", 14f, violet, true), LinearLayout.LayoutParams(0, dp(48), 1f))
        val chapterPicker = Spinner(this).apply {
            adapter = terminalSpinnerAdapter((1..current.chapterCount).map { "CAPÍTULO $it" })
            setSelection(selectedChapter - 1, false)
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val nextChapter = position + 1
                    if (nextChapter != selectedChapter) { selectedChapter = nextChapter; showTab("READ") }
                }
            }
        }
        chapterRow.addView(chapterPicker, LinearLayout.LayoutParams(0, dp(52), 1f))
        content.addView(chapterRow)
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; }
        controls.addView(actionButton("‹ ANTERIOR") {
            if (selectedChapter > 1) selectedChapter-- else if (selectedIndex > 0) {
                selectedBook = books[selectedIndex - 1].id; selectedChapter = books[selectedIndex - 1].chapterCount
            }
            showTab("READ")
        }, LinearLayout.LayoutParams(0, dp(50), 1f))
        controls.addView(actionButton("SIGUIENTE ›") {
            if (selectedChapter < current.chapterCount) selectedChapter++ else if (selectedIndex < books.lastIndex) {
                selectedBook = books[selectedIndex + 1].id; selectedChapter = 1
            }
            showTab("READ")
        }, LinearLayout.LayoutParams(0, dp(50), 1f))
        content.addView(controls)
        val search = EditText(this).apply {
            hint = "BUSCÁ EN LA BIBLIA..."
            setHintTextColor(muted); setTextColor(lavender); textSize = 14f
            typeface = plex; setSingleLine(true); setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(search, LinearLayout.LayoutParams(-1, dp(58)))
        content.addView(actionButton("BUSCAR") {
            results.removeAllViews()
            bible.search(search.text.toString()).forEach { result ->
                results.addView(label(result, 14f, lavender).apply { gravity = Gravity.START; setPadding(dp(8), dp(10), dp(8), dp(10)) })
            }
        })
        content.addView(results)
        content.addView(label("TOCÁ UN VERSÍCULO PARA MARCARLO O QUITAR LA MARCA", 9f, muted).apply {
            gravity = Gravity.START; setPadding(0, dp(14), 0, dp(8))
        })
        bible.verses(selectedBook, selectedChapter).forEach { verse ->
            val reference = "${current.name} $selectedChapter:${verse.number}"
            val highlighted = isFavorite(reference)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                if (highlighted) background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.argb(42, 57, 255, 20))
                    cornerRadius = dp(5).toFloat()
                    setStroke(dp(1), Color.argb(75, 57, 255, 20))
                }
                setOnClickListener { toggleFavorite(reference); showTab("READ") }
            }
            card.addView(label(String.format("%02d", verse.number), 10f, green, true).apply {
                gravity = Gravity.START; setPadding(0, 0, 0, dp(5))
            })
            card.addView(TextView(this).apply {
                text = verse.text; textSize = 18f; setTextColor(lavender)
                typeface = Typeface.create("serif", Typeface.NORMAL)
                gravity = Gravity.START; includeFontPadding = true
                setLineSpacing(dp(7).toFloat(), 1.12f)
            }, LinearLayout.LayoutParams(-1, -2))
            card.tag = reference
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            revealTerminal(card, verse.number)
        }
        pendingWidgetReference?.let { reference ->
            content.post {
                val target = (0 until content.childCount).map { content.getChildAt(it) }.firstOrNull { it.tag == reference }
                if (target != null) (content.parent as? ScrollView)?.smoothScrollTo(0, target.top)
                pendingWidgetReference = null
            }
        }
    }

    private fun consumeWidgetPassage(source: Intent?) {
        if (source?.getStringExtra("wired_widget_mode") == "QUOTE") return
        val reference = source?.getStringExtra("wired_widget_reference") ?: return
        val split = reference.lastIndexOf(' ')
        if (split <= 0) return
        val bookName = source.getStringExtra("wired_widget_book")?.takeIf { it.isNotBlank() }
            ?: reference.substring(0, split)
        val parts = reference.substring(split + 1).split(':')
        if (parts.size < 2) return
        val bookId = bible.resolveBookId(bookName) ?: return
        val book = bible.books().firstOrNull { it.id == bookId } ?: return
        selectedBook = book.id
        selectedChapter = (parts[0].toIntOrNull() ?: 1).coerceIn(1, book.chapterCount)
        pendingWidgetReference = book.name + " " + selectedChapter + ":" + (parts[1].takeWhile { it.isDigit() }.toIntOrNull() ?: 1)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (SpotifyConnect.handleRedirect(this, intent) { ok, message ->
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                showTab(if (ok) "ARCHIVE" else "HOME")
            }) return
        consumeWidgetPassage(intent)
        showTab(widgetDestination(intent))
        handleChemanduPromptIntent(intent)
    }

    private fun widgetDestination(source: Intent?): String = when {
        source?.getStringExtra("wired_widget_mode") == "QUOTE" -> "MEMORY"
        source?.getStringExtra("wired_widget_reference") != null -> "READ"
        else -> "HOME"
    }

    private fun toggleFavorite(reference: String) {
        val db = WiredDatabase(this)
        val exists = db.readableDatabase.rawQuery("SELECT 1 FROM favorites WHERE verse_reference=?", arrayOf(reference)).use { it.moveToFirst() }
        if (exists) db.writableDatabase.delete("favorites", "verse_reference=?", arrayOf(reference))
        else db.writableDatabase.execSQL(
            "INSERT OR IGNORE INTO favorites(verse_reference,created_at) VALUES(?,?)",
            arrayOf(reference, System.currentTimeMillis())
        )
        db.close()
        Toast.makeText(this, if (exists) "SE QUITÓ DE MARCADOS" else "SE GUARDÓ EN MARCADOS", Toast.LENGTH_SHORT).show()
    }

    private fun addFavorite(reference: String) {
        val db = WiredDatabase(this)
        db.writableDatabase.execSQL(
            "INSERT OR IGNORE INTO favorites(verse_reference,created_at) VALUES(?,?)",
            arrayOf(reference, System.currentTimeMillis())
        )
        Toast.makeText(this, "SE GUARDÓ EN MARCADOS", Toast.LENGTH_SHORT).show()
    }

    private fun resolveFavoriteVerse(reference: String): String? {
        val match = Regex("^(.+?)\\s+(\\d+):(\\d+)$").find(reference.trim()) ?: return null
        val rawBookName = match.groupValues[1].trim()
        val chapter = match.groupValues[2].toIntOrNull() ?: return null
        val verseNumber = match.groupValues[3].toIntOrNull() ?: return null
        fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").lowercase().replace(Regex("[^a-z0-9]"), "")
        val wanted = normalize(rawBookName)
        val bookId = bible.resolveBookId(rawBookName) ?: return null
        return bible.verses(bookId, chapter).firstOrNull { it.number == verseNumber }?.text
    }

    private fun favoriteOrder(reference: String): Triple<Int, Int, Int> {
        val match = Regex("^(.+?)\\s+(\\d+):(\\d+)$").find(reference.trim())
            ?: return Triple(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)
        val name = Normalizer.normalize(match.groupValues[1], Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").lowercase()
        val bookId = bible.resolveBookId(match.groupValues[1]) ?: Int.MAX_VALUE
        return Triple(bookId, match.groupValues[2].toIntOrNull() ?: Int.MAX_VALUE,
            match.groupValues[3].toIntOrNull() ?: Int.MAX_VALUE)
    }

    private fun showFavorites() {
        content.addView(sectionHeading("COLECCIÓN PERSONAL", "RESALTADOS", "Mantené presionado un versículo para empezar a elegir.", green))
        val shareButton = actionButton("COMPARTIR") {
            if (selectedFavoriteVerses.isEmpty()) {
                Toast.makeText(this, "MANTENÉ PRESIONADO UN VERSÍCULO PARA ELEGIR", Toast.LENGTH_SHORT).show()
            } else {
                val ordered = selectedFavoriteVerses.entries.sortedWith(compareBy<Map.Entry<String, String>> { favoriteOrder(it.key).first }.thenBy { favoriteOrder(it.key).second }.thenBy { favoriteOrder(it.key).third })
                val body = ordered.joinToString("\n\n") { (reference, verse) -> "$verse\n$reference" }
                val message = "$body\n\n— WIRED"
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, message)
                    setPackage("com.whatsapp")
                }
                try { startActivity(send) } catch (_: Exception) {
                    val fallback = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, message)
                    }
                    startActivity(Intent.createChooser(fallback, "COMPARTIR"))
                }
            }
        }
        shareButton.text = if (selectedFavoriteVerses.isEmpty()) "ARMAR MENSAJE" else "ARMAR MENSAJE · " + selectedFavoriteVerses.size
        shareButton.visibility = if (selectedFavoriteVerses.isEmpty()) View.GONE else View.VISIBLE
        content.addView(shareButton)
        val db = WiredDatabase(this)
        val refs = db.readableDatabase.rawQuery("SELECT verse_reference FROM favorites", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }.sortedWith(compareBy<String> { favoriteOrder(it).first }.thenBy { favoriteOrder(it).second }.thenBy { favoriteOrder(it).third })
        refs.forEach { ref ->
            val fullText = resolveFavoriteVerse(ref)
            val selected = selectedFavoriteVerses.containsKey(ref)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (selected) Color.argb(35, 57, 255, 20) else Color.TRANSPARENT)
                    cornerRadius = dp(4).toFloat()
                    if (selected) setStroke(dp(1), Color.argb(95, 57, 255, 20))
                }
                isClickable = true
                isLongClickable = true
                setOnLongClickListener {
                    if (fullText != null) {
                        selectedFavoriteVerses[ref] = fullText
                        showTab("FAVORITES")
                    }
                    true
                }
                setOnClickListener {
                    if (selectedFavoriteVerses.isNotEmpty() && fullText != null) {
                        if (selectedFavoriteVerses.containsKey(ref)) selectedFavoriteVerses.remove(ref)
                        else selectedFavoriteVerses[ref] = fullText
                        showTab("FAVORITES")
                    }
                }
            }
            card.addView(label(ref, 11f, green, true).apply { gravity = Gravity.START })
            card.addView(TextView(this).apply {
                text = fullText ?: "NO SE PUDO RECUPERAR ESTE VERSÍCULO."
                textSize = 16f
                setTextColor(lavender)
                typeface = Typeface.create("serif", Typeface.NORMAL)
                gravity = Gravity.START
                includeFontPadding = true
                setLineSpacing(dp(4).toFloat(), 1.08f)
            })
            if (selected) card.addView(label("SELECCIONADO", 9f, green, true).apply { gravity = Gravity.END })
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
            revealTerminal(card, refs.indexOf(ref))
        }
        db.close()
        if (selectedFavoriteVerses.isNotEmpty()) {
            content.addView(label(selectedFavoriteVerses.size.toString() + " SELECCIONADO(S) · TOCÁ PARA SUMAR O QUITAR", 9f, muted))
        }
    }
    private fun showJournal() {
        content.addView(sectionHeading("C:\\WIRED\\CHEMANDU>  /  ARCHIVO LOCAL", "chemandu'a.exe", "Who is it? Who's me?  ·  Íntimo · Cifrado · Sin conexión", green))
        val allEntries = journal.entries()
        val filter = activeJournalTagFilter
        val query = activeJournalSearch.trim()
        val entries = allEntries.filter { entry ->
            (filter == null || entry.tags.any { it.equals(filter, true) }) &&
                (query.isBlank() || listOf(entry.title, entry.body, entry.music, entry.location.orEmpty(), entry.tags.joinToString(" "), entry.feelings.keys.joinToString(" ")).any { it.contains(query, true) })
        }
        val search = terminalInput("Buscar por texto, etiqueta, ánimo o música", query)
        content.addView(search)
        content.addView(actionButton("⌕  BUSCAR EN RECUERDOS") { activeJournalSearch = search.text?.toString().orEmpty(); showJournal() })
        content.addView(actionButton(if (filter == null) "⌕  ÍNDICE DE ETIQUETAS" else "×  FILTRO: $filter  (LIMPIAR)") {
            if (activeJournalTagFilter != null) { activeJournalTagFilter = null; showJournal() } else showTagIndex()
        })
        val memoryTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("↶  RECUERDO AL AZAR" to { openRandomMemory() }, "◷  CÁPSULAS" to { showTimeCapsules() }).forEach { (caption, action) ->
            memoryTools.addView(actionButton(caption, action).apply { textSize = 8.5f }, LinearLayout.LayoutParams(0, dp(43), 1f).apply { marginEnd = dp(5) })
        }
        content.addView(memoryTools, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        val summaries = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("↗  LÍNEA EMOCIONAL" to { showEmotionalTimeline() }, "▤  CIERRE DEL MES" to { showMonthlyRetrospective() }).forEach { (caption, action) ->
            summaries.addView(actionButton(caption, action).apply { textSize = 8f; setTextColor(violet) }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(5) })
        }
        content.addView(summaries)
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = terminalPanel(Color.rgb(15, 18, 25), green)
            addView(label("ARCHIVO DE MEMORIA / " + entries.size.toString().padStart(3, '0') + " FRAGMENTOS", 9f, green, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(label("● LOCAL", 8f, muted, true))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14); bottomMargin = dp(10) })
        content.addView(actionButton("✳  OTRA PREGUNTA") {
            newJournalEntry(ChemanduPrompts.next(this))
        }.apply {
            setTextColor(green)
            background = terminalPanel(Color.rgb(15, 24, 20), green)
        })
        content.addView(actionButton("＋  ESCRIBIR UN FRAGMENTO") { newJournalEntry() }.apply {
            setTextColor(green); background = terminalPanel(Color.rgb(19, 28, 27), green)
            setPadding(dp(12), dp(15), dp(12), dp(15))
        })
        content.addView(label("────────────────────────────────", 10f, violet).apply { gravity = Gravity.START; setPadding(0, dp(13), 0, dp(5)) })
        if (entries.isEmpty()) {
            content.addView(label("NO SE ENCONTRARON RECUERDOS.", 12f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(22), 0, dp(4)) })
            content.addView(label("El espacio está vacío. Quizás sea hora de guardar algo.", 11f, muted).apply { gravity = Gravity.START })
        }
        entries.forEachIndexed { index, entry ->
            val time = Instant.ofEpochMilli(entry.createdAt).atZone(ZoneId.of(entry.zone))
                .format(DateTimeFormatter.ofPattern("dd MMM yyyy  //  HH:mm", java.util.Locale("es", "AR")))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(13), dp(12), dp(13), dp(12))
                background = terminalPanel(Color.rgb(13, 13, 24), if (index == 0) violet else Color.rgb(65, 48, 91))
            }
            card.addView(label("FRAGMENTO_" + (entries.size - index).toString().padStart(3, '0') + "  //  " + time, 9f, muted, true).apply { gravity = Gravity.START; letterSpacing = 0.04f })
            if (!entry.prompt.isNullOrBlank()) card.addView(label("PREGUNTA DEL DÍA // " + entry.prompt, 10f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(8), 0, dp(6)) })
            if (entry.music.isNotBlank()) card.addView(label("¿QUÉ ESTUVISTE ESCUCHANDO? // " + entry.music, 9f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(8), 0, dp(4)) })
            if (entry.photos.isNotEmpty()) card.addView(photoStrip(entry.photos.toMutableList(), false))
            if (entry.title.isNotBlank()) card.addView(label(entry.title.uppercase(), 12f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(8), 0, dp(6)) })
            card.addView(TextView(this).apply {
                text = entry.body; textSize = 17f; setTextColor(lavender); typeface = Typeface.create("serif", Typeface.NORMAL)
                gravity = Gravity.START; includeFontPadding = true; setLineSpacing(dp(5).toFloat(), 1.08f)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (entry.title.isBlank()) dp(8) else 0 })
            if (entry.feelings.isNotEmpty()) card.addView(label("ÁNIMO.LOG / " + entry.feelings.keys.joinToString(" · ") { JournalMoods.displayName(it) } + entry.feelings.filterValues { it == "avassalador" }.keys.joinToString("") { "  ◆ " + JournalMoods.displayName(it).uppercase() }, 8f, violet).apply { gravity = Gravity.START; setPadding(0, dp(10), 0, dp(2)) })
            if (entry.tags.isNotEmpty()) card.addView(label("ETIQUETAS.LOG / " + entry.tags.joinToString("  ·  ") { "#$it" }, 9f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(8), 0, dp(2)) })
            if (!entry.location.isNullOrBlank()) card.addView(label("UBICACIÓN // " + entry.location, 8f, muted).apply { gravity = Gravity.START; setPadding(0, dp(5), 0, 0) })
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
            actions.addView(actionButton("↗ EDITAR") { editJournalEntry(entry) }.apply { setTextColor(lavender) }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) })
            actions.addView(actionButton("× BORRAR") {
                AlertDialog.Builder(this)
                    .setTitle("chemandu'a.exe // PROTOCOLO DE MEMORIA")
                    .setMessage("Hay recuerdos que escribimos para no perderlos. ¿De verdad querés dejar ir este?")
                    .setNegativeButton("CANCELAR", null)
                    .setPositiveButton("BORRAR") { _, _ -> journal.delete(entry.id); showJournal() }
                    .show()
            }.apply { setTextColor(violet) }, LinearLayout.LayoutParams(0, dp(36), 1f))
            card.addView(actions)
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(11) })
            revealTerminal(card, index)
        }
        content.addView(label("C:\\WIRED\\CHEMANDU> _", 9f, green).apply { gravity = Gravity.START; setPadding(0, dp(12), 0, 0) })

    }


    private fun openRandomMemory() {
        val previous = journal.entries()
        if (previous.isEmpty()) { Toast.makeText(this, "Todavía no hay recuerdos guardados.", Toast.LENGTH_SHORT).show(); return }
        val entry = previous.random()
        val whenCreated = Instant.ofEpochMilli(entry.createdAt).atZone(ZoneId.of(entry.zone))
            .format(DateTimeFormatter.ofPattern("dd MMM yyyy · HH:mm", java.util.Locale("es", "AR")))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), 0) }
        body.addView(label(whenCreated, 9f, green, true).apply { gravity = Gravity.START })
        if (entry.title.isNotBlank()) body.addView(label(entry.title, 14f, lavender, true).apply { gravity = Gravity.START; setPadding(0, dp(9), 0, dp(4)) })
        body.addView(TextView(this).apply { text = entry.body; textSize = 16f; setTextColor(lavender); typeface = Typeface.create("serif", Typeface.NORMAL); gravity = Gravity.START; setLineSpacing(dp(4).toFloat(), 1.06f) })
        if (entry.music.isNotBlank()) body.addView(label("¿Qué estuviste escuchando?  /  ${entry.music}", 9f, green).apply { gravity = Gravity.START; setPadding(0, dp(8), 0, 0) })
        AlertDialog.Builder(this).setTitle("MEMORIA RECUPERADA").setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("VOLVÉ AL ARCHIVO") { _, _ -> showJournal() }.show().also(::styleJournalDialog)
    }

    private fun showTimeCapsules() {
        content.removeAllViews()
        content.addView(sectionHeading("chemandu'a.exe  /  FUTURO PRIVADO", "CÁPSULAS DEL TIEMPO", "Los mensajes quedan cifrados y no se muestran antes de su fecha.", violet))
        content.addView(actionButton("＋  ESCRIBIR UNA CÁPSULA") {
            val message = terminalInput("Un mensaje para tu yo del futuro", multiline = true)
            AlertDialog.Builder(this).setTitle("NUEVA CÁPSULA").setView(message).setNegativeButton("CANCELÁ", null)
                .setPositiveButton("ELEGÍ CUÁNDO ABRIRLA") { _, _ ->
                    val calendar = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, 1) }
                    android.app.DatePickerDialog(this, { _, year, month, day ->
                        android.app.TimePickerDialog(this, { _, hour, minute ->
                            calendar.set(year, month, day, hour, minute, 0); calendar.set(java.util.Calendar.MILLISECOND, 0)
                            runCatching { archive.createTimeCapsule(message.text.toString(), calendar.timeInMillis) }
                                .onSuccess { Toast.makeText(this, "CÁPSULA CIFRADA Y GUARDADA", Toast.LENGTH_SHORT).show(); showTimeCapsules() }
                                .onFailure { Toast.makeText(this, it.message ?: "No se pudo guardar.", Toast.LENGTH_LONG).show() }
                        }, 18, 18, true).show()
                    }, calendar.get(java.util.Calendar.YEAR), calendar.get(java.util.Calendar.MONTH), calendar.get(java.util.Calendar.DAY_OF_MONTH)).apply {
                        datePicker.minDate = System.currentTimeMillis() + 86_400_000L
                    }.show()
                }.show().also(::styleJournalDialog)
        })
        archive.timeCapsules(includeLocked = true).forEach { (id, unlockAt, text) ->
            val date = Instant.ofEpochMilli(unlockAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd MMM yyyy · HH:mm", java.util.Locale("es", "AR")))
            val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(12), dp(12), dp(12)); background = terminalPanel(Color.rgb(13, 12, 22), violet) }
            panel.addView(label(if (text == null) "CÁPSULA CERRADA  /  $date" else "DISPONIBLE  /  $date", 9f, if (text == null) muted else green, true).apply { gravity = Gravity.START })
            if (text != null) panel.addView(label(text, 14f, lavender).apply { gravity = Gravity.START; setPadding(0, dp(7), 0, 0) })
            content.addView(panel, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
        content.addView(actionButton("← VOLVÉ A chemandu'a.exe") { showTab("chemandu.exe") })
    }

    private fun showEmotionalTimeline() {
        val entries = journal.entries().filter { it.createdAt >= System.currentTimeMillis() - 90L * 86_400_000L }
        val counts = entries.flatMap { it.feelings.keys }.groupingBy { if (it == "Con nostalgia") "Nostálgico" else it }.eachCount().toList().sortedByDescending { it.second }
        val weeks = entries.groupBy { java.time.LocalDate.ofInstant(Instant.ofEpochMilli(it.createdAt), ZoneId.of(it.zone)).with(java.time.DayOfWeek.MONDAY) }.toSortedMap()
        val text = buildString {
            append("ÚLTIMOS 90 DÍAS  /  ${entries.size} FRAGMENTOS\n\n")
            weeks.toList().takeLast(13).forEach { (week, values) ->
                val moodCount = values.flatMap { it.feelings.keys }.size
                append("${week.format(DateTimeFormatter.ofPattern("dd MMM", java.util.Locale("es", "AR")))}  ")
                append("▮".repeat(values.size.coerceAtMost(12)))
                append("  ${values.size} recuerdos · $moodCount etiquetas de ánimo\n")
            }
            append("\nETIQUETAS MÁS USADAS\n")
            if (counts.isEmpty()) append("Todavía no elegiste estados de ánimo. Está bien dejar el espacio vacío.\n")
            counts.take(8).forEach { (name, count) -> append("$name  /  $count\n") }
            append("\nEsto describe tus registros; no es una evaluación de salud.")
        }
        AlertDialog.Builder(this).setTitle("LÍNEA EMOCIONAL · LOCAL").setMessage(text)
            .setPositiveButton("CERRAR", null).show().also(::styleJournalDialog)
    }

    private fun showMonthlyRetrospective() {
        val now = java.time.YearMonth.now()
        val entries = journal.entries().filter { java.time.YearMonth.from(java.time.LocalDate.ofInstant(Instant.ofEpochMilli(it.createdAt), ZoneId.of(it.zone))) == now }
        val moods = entries.flatMap { it.feelings.keys }.groupingBy { it }.eachCount().toList().sortedByDescending { it.second }.take(5)
        val tags = entries.flatMap { it.tags }.groupingBy { it }.eachCount().toList().sortedByDescending { it.second }.take(8)
        val music = entries.map { it.music }.filter { it.isNotBlank() }.distinct()
        val text = buildString {
            append("${now.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale("es", "AR")).uppercase()} ${now.year}\n")
            append("${entries.size} fragmentos guardados en este dispositivo.\n\n")
            append("ESTADOS QUE ELEGISTE\n")
            if (moods.isEmpty()) append("Sin etiquetas de ánimo este mes.\n") else moods.forEach { append("${it.first} · ${it.second}\n") }
            append("\nETIQUETAS\n")
            append(if (tags.isEmpty()) "Sin etiquetas." else tags.joinToString(" · ") { "#${it.first}" })
            append("\n\nMÚSICA\n")
            append(if (music.isEmpty()) "Sin registros musicales." else music.joinToString("\n"))
            append("\n\nResumen local de tus propios registros; no contiene interpretación automática.")
        }
        AlertDialog.Builder(this).setTitle("RETROSPECTIVA · $now").setMessage(text)
            .setPositiveButton("CERRAR", null).show().also(::styleJournalDialog)
    }

    private fun showTagIndex() {
        content.removeAllViews()
        content.addView(label("chemandu'a.exe // ÍNDICE DE ETIQUETAS", 16f, green, true))
        val entries = journal.entries()
        val counts = entries.flatMap { entry -> entry.tags.map { it } }
            .groupingBy { it }.eachCount().toList().sortedByDescending { it.second }
        content.addView(label("ETIQUETAS MANUALES // ${counts.size} CATEGORIAS", 9f, muted).apply { gravity = Gravity.START; setPadding(0, dp(8), 0, dp(12)) })
        if (counts.isEmpty()) content.addView(label("TODAVÍA NO HAY ETIQUETAS. SUMALAS CUANDO ESCRIBAS UN FRAGMENTO.", 10f, muted).apply { gravity = Gravity.START })
        counts.forEach { (tag, count) ->
            content.addView(actionButton("#$tag  //  $count REGISTRO(S)") {
                activeJournalTagFilter = tag
                showJournal()
            })
        }
        content.addView(actionButton("← VOLVÉ AL ARCHIVO") { showJournal() })
    }

    private fun addFeelingPicker(container: LinearLayout, initial: Map<String, String>): MutableMap<String, String> {
        val selected = initial.toMutableMap()
        val feelings = JournalMoods.categories
        container.addView(label("ÁNIMO // ¿CÓMO TE SENTISTE?", 12f, violet, true).apply {
            gravity = Gravity.START
            setPadding(0, dp(14), 0, dp(5))
        })
        container.addView(label("Elegí los estados de ánimo que te sirvan. Mantené presionado para marcar intensidad alta.", 9f, muted).apply {
            gravity = Gravity.START
            setPadding(0, 0, 0, dp(7))
        })
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val rows = feelings.chunked(2)
        fun refresh() {
            grid.removeAllViews()
            rows.forEach { pair ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                pair.forEach { feeling ->
                    val legacyNostalgia = feeling == "Nostálgico" && selected.containsKey("Con nostalgia")
                    val intensity = selected[feeling] ?: if (legacyNostalgia) selected["Con nostalgia"] else null
                    val chip = label(
                        (if (intensity == null) "＋  " else if (intensity == "avassalador") "◆  " else "•  ") + feeling,
                        11f,
                        if (intensity == "avassalador") green else if (intensity != null) lavender else muted,
                        intensity != null
                    ).apply {
                        gravity = Gravity.CENTER
                        contentDescription = "$feeling · " + when {
                            intensity == null -> "sin seleccionar"
                            intensity == "avassalador" -> "intensidad alta"
                            else -> "seleccionado"
                        }
                        setPadding(dp(5), dp(10), dp(5), dp(10))
                        background = android.graphics.drawable.GradientDrawable().apply {
                            setColor(if (intensity == "avassalador") Color.rgb(17, 39, 31) else if (intensity != null) Color.rgb(34, 25, 49) else Color.rgb(16, 15, 27))
                            cornerRadius = dp(2).toFloat()
                            setStroke(dp(1), if (intensity == "avassalador") green else if (intensity != null) violet else Color.rgb(66, 57, 88))
                        }
                        isLongClickable = true
                        setOnClickListener {
                            val wasSelected = selected.containsKey(feeling) || legacyNostalgia
                            selected.remove(feeling)
                            if (feeling == "Nostálgico") selected.remove("Con nostalgia")
                            if (!wasSelected) selected[feeling] = "normal"
                            refresh()
                        }
                        setOnLongClickListener {
                            if (feeling == "Nostálgico") selected.remove("Con nostalgia")
                            selected[feeling] = "avassalador"
                            refresh()
                            Toast.makeText(this@MainActivity, "Intensidad destacada: $feeling", Toast.LENGTH_SHORT).show()
                            true
                        }
                    }
                    row.addView(chip, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                        marginEnd = dp(5)
                        bottomMargin = dp(5)
                    })
                }
                if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, dp(42), 1f))
                grid.addView(row)
            }
        }
        refresh()
        container.addView(grid)
        return selected
    }

    private fun settingsSection(
        title: String,
        subtitle: String,
        accent: Int,
        contentBuilder: LinearLayout.() -> Unit
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(13), dp(13), dp(13), dp(13))
        background = terminalPanel(Color.rgb(13, 13, 22), accent)
        addView(label(title, 10f, accent, true).apply {
            gravity = Gravity.START
            letterSpacing = 0.08f
        })
        addView(label(subtitle, 8f, muted, true).apply {
            gravity = Gravity.START
            letterSpacing = 0.06f
            setPadding(0, dp(4), 0, dp(11))
        })
        val body = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        addView(body)
        body.contentBuilder()
    }

    private fun settingsSectionParams() = LinearLayout.LayoutParams(-1, -2).apply {
        bottomMargin = dp(12)
    }

    private fun terminalSectionPanel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(13), dp(13), dp(13), dp(13))
        background = terminalPanel(Color.rgb(11, 13, 19), green)
    }

    private fun terminalPanel(fill: Int, edge: Int): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(3).toFloat()
            setStroke(dp(1), Color.argb(115, Color.red(edge), Color.green(edge), Color.blue(edge)))
        }

    private fun terminalInput(hintText: String, initial: String = "", multiline: Boolean = false) = EditText(this).apply {
        hint = hintText
        setText(initial)
        setTextColor(lavender)
        setHintTextColor(muted)
        textSize = 13f
        typeface = plex
        setPadding(dp(11), dp(11), dp(11), dp(11))
        background = terminalPanel(Color.rgb(10, 11, 20), violet)
        if (multiline) { minLines = 5; gravity = Gravity.TOP; setLineSpacing(dp(4).toFloat(), 1.05f) }
        else setSingleLine(true)
    }

    private fun editJournalEntry(entry: JournalEntry) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0) }
        val title = terminalInput("Título del fragmento", entry.title)
        val body = terminalInput("Descripción", entry.body, true)
        val music = terminalInput("¿Qué estuviste escuchando?", entry.music)
        val tags = terminalInput("Etiquetas (separadas por comas)", entry.tags.joinToString(", "))
        val photos = entry.photos.toMutableList()
        activePhotoSelection = photos
        activePhotoOriginals = entry.photos.toSet()
        if (!entry.prompt.isNullOrBlank()) {
            box.addView(label("FRAGMENTO DEL DÍA // chemandu'a.exe", 9f, green, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(8)) })
            box.addView(label(entry.prompt, 16f, lavender, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(12)) })
        }
        box.addView(title); box.addView(body)
        box.addView(label("ETIQUETAS.LOG // CLASIFICÁ ESTA IDEA", 10f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(14), 0, dp(5)) })
        box.addView(tags)
        box.addView(label("MUSIC.LOG // QUÉ ESTUVISTE ESCUCHANDO HOY", 10f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(14), 0, dp(5)) })
        box.addView(music)
        box.addView(actionButton("＋ AGREGAR FOTOS") { openPhotoPicker() })
        val photoPreview = photoStrip(photos, true)
        activePhotoStrip = photoPreview
        box.addView(photoPreview)
        val feelings = addFeelingPicker(box, entry.feelings)
        var editSaved = false
        val dialog = AlertDialog.Builder(this).setTitle("chemandu'a.exe // REESCRIBIR FRAGMENTO").setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("CANCELAR", null)
            .setPositiveButton("GUARDÁ") { _, _ ->
                if (body.text.isNullOrBlank()) {
                    body.error = "Escribí algo."
                } else {
                    try {
                        journal.save(
                            title.text.toString(), body.text.toString(), entry.location, entry.id,
                            feelings = feelings, tags = tags.text.toString().split(",").map { it.trim() }.filter { it.isNotBlank() }, prompt = entry.prompt, music = music.text.toString(), photos = photos.toList()
                        )
                        editSaved = true
                        activePhotoSelection = null
                        activePhotoStrip = null
                        activePhotoOriginals = emptySet()
                        showJournal()
                    } catch (e: Exception) {
                        Toast.makeText(this, "No se pudo guardar: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }.create()
        dialog.setOnDismissListener {
            if (!editSaved) journal.discardPhotos(photos.filterNot { it in activePhotoOriginals })
            activePhotoSelection = null
            activePhotoStrip = null
            activePhotoOriginals = emptySet()
        }
        dialog.show()
        styleJournalDialog(dialog)
    }

    private fun styleJournalDialog(dialog: AlertDialog) {
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels - dp(32)), (resources.displayMetrics.heightPixels * 0.84f).toInt())
        dialog.window?.setDimAmount(0.78f)
        dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialog.window?.decorView?.setBackgroundColor(Color.rgb(12, 11, 22))
        dialog.findViewById<View>(android.R.id.content)?.setBackgroundColor(Color.rgb(12, 11, 22))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(green)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(violet)
        dialog.setOnShowListener {
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                dialog.window?.decorView?.apply {
                    alpha = 0f
                    scaleX = 0.985f
                    scaleY = 0.985f
                    animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L).start()
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(green)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(violet)
        }
    }

    private fun handleChemanduPromptIntent(source: Intent?) {
        val prompt = source?.getStringExtra(ChemanduNotificationReceiver.EXTRA_PROMPT) ?: return
        source.removeExtra(ChemanduNotificationReceiver.EXTRA_PROMPT)
        pendingNotificationPrompt = prompt
        showTab("chemandu.exe")
    }

    private fun newJournalEntry(prompt: String? = null) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0) }
        val title = terminalInput("Título del fragmento")
        val body = terminalInput("Descripción", multiline = true)
        val music = terminalInput("¿Qué estuviste escuchando?");
        val tags = terminalInput("Tags (separadas por comas) — opcional")
        val photos = mutableListOf<String>()
        activePhotoSelection = photos
        activePhotoOriginals = emptySet()
        if (!prompt.isNullOrBlank()) {
            box.addView(label("FRAGMENTO DEL DÍA // chemandu'a.exe", 9f, green, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(8)) })
            box.addView(label(prompt, 16f, lavender, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(12)) })
        }
        val includeLocation = CheckBox(this).apply { text = "Adjuntar la ubicación actual (opcional)"; setTextColor(green) }
        box.addView(title); box.addView(body)
        box.addView(label("ETIQUETAS.LOG // CLASIFICÁ ESTA IDEA", 10f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(14), 0, dp(5)) })
        box.addView(tags)
        box.addView(label("MUSIC.LOG // QUÉ ESTUVISTE ESCUCHANDO HOY", 10f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(14), 0, dp(5)) })
        box.addView(music)
        box.addView(actionButton("＋ AGREGAR FOTOS") { openPhotoPicker() })
        val photoPreview = photoStrip(photos, true)
        activePhotoStrip = photoPreview
        box.addView(photoPreview)
        val feelings = addFeelingPicker(box, emptyMap())
        box.addView(includeLocation)
        var handingOffForSave = false
        AlertDialog.Builder(this).setTitle("chemandu'a.exe // nueva entrada").setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("CANCELAR", null)
            .setPositiveButton("GUARDÁ", null).create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        if (title.text.isNullOrBlank()) { title.error = "Poné un título para este fragmento."; return@setOnClickListener }
                        if (body.text.isNullOrBlank()) { body.error = "Escribí una descripción."; return@setOnClickListener }
                        if (music.text.isNullOrBlank()) { music.error = "Contá qué estuviste escuchando (o escribí: Nada hoy)."; return@setOnClickListener }
                                                pendingJournal = title.text.toString() to body.text.toString()
                        pendingPrompt = prompt
                        pendingMusic = music.text.toString().trim()
                        pendingPhotos = photos.toList()
                        pendingFeelings = feelings.toMap()
                        pendingTags = tags.text.toString().split(",").map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
                        pendingLocation = includeLocation.isChecked
                        handingOffForSave = true
                        if (pendingLocation && !hasLocationPermission()) {
                            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), LOCATION_REQUEST)
                        } else if (pendingLocation) {
                            dialog.dismiss(); captureLocationAndSave()
                        } else {
                            if (saveJournal(null)) dialog.dismiss() else handingOffForSave = false
                        }
                    }
                }
                activeJournalDialog = dialog
                dialog.setOnDismissListener {
                    if (activeJournalDialog === dialog) activeJournalDialog = null
                    if (!handingOffForSave) journal.discardPhotos(photos)
                    activePhotoSelection = null
                    activePhotoStrip = null
                    activePhotoOriginals = emptySet()
                }
                dialog.show()
                styleJournalDialog(dialog)
            }
    }

    private fun openPhotoPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, photoPickerRequest)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == backupExportRequest) {
            val passphrase = pendingBackupPassphrase
            pendingBackupPassphrase = null
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null && passphrase != null) {
                Toast.makeText(this, "PREPARANDO RESPALDO CIFRADO…", Toast.LENGTH_SHORT).show()
                Thread {
                    val result = runCatching {
                        val output = contentResolver.openOutputStream(uri) ?: throw IllegalStateException("No se pudo crear el archivo de respaldo.")
                        PortableBackup.export(this, output, passphrase)
                    }
                    passphrase.fill('\u0000')
                    runOnUiThread { result.onSuccess { Toast.makeText(this, "RESPALDO WIRED CIFRADO Y GUARDADO", Toast.LENGTH_LONG).show() }
                        .onFailure { Toast.makeText(this, it.message ?: "No se pudo crear el respaldo.", Toast.LENGTH_LONG).show() } }
                }.start()
            } else passphrase?.fill('\u0000')
            return
        }
        if (requestCode == backupRestoreRequest && resultCode == RESULT_OK && data?.data != null) {
            pendingRestoreUri = data.data
            promptBackupPassphrase("ABRIR RESPALDO WIRED") { passphrase ->
                val uri = pendingRestoreUri ?: return@promptBackupPassphrase
                pendingRestoreUri = null
                Toast.makeText(this, "VERIFICANDO CIFRADO Y PREPARANDO LA IMPORTACIÓN…", Toast.LENGTH_SHORT).show()
                Thread {
                    val result = runCatching {
                        val input = contentResolver.openInputStream(uri) ?: throw IllegalStateException("No se pudo leer el archivo elegido.")
                        PortableBackup.restore(this, input, passphrase)
                    }
                    passphrase.fill('\u0000')
                    runOnUiThread { result.onSuccess { report ->
                        Toast.makeText(this, "RESTAURADO · ${report.journalAdded} RECUERDOS · ${report.recordsAdded} REGISTROS · ${report.recordsSkipped} REPETIDOS", Toast.LENGTH_LONG).show()
                        showTab("HOME")
                    }.onFailure { Toast.makeText(this, it.message ?: "No se pudo abrir el respaldo.", Toast.LENGTH_LONG).show() } }
                }.start()
            }
            return
        }
        if (requestCode == archiveTabRequest && resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            val displayName = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else "import.zip"
            } ?: "import.zip"
            content.addView(label("IMPORTANDO ${displayName.uppercase()}…", 9f, green, true))
            Thread {
                val report = runCatching {
                    val input = contentResolver.openInputStream(uri) ?: throw IllegalStateException("No se pudo leer el archivo elegido.")
                    if (displayName.lowercase().endsWith(".csv")) LetterboxdImporter(archive).importCsv(input, displayName)
                    else LetterboxdImporter(archive).importZip(input)
                }
                runOnUiThread {
                    report.onSuccess {
                        Toast.makeText(this, "IMPORTACIÓN LOCAL · ${it.added} NUEVOS · ${it.duplicates} REPETIDOS · ${it.conflicts} CONFLICTOS", Toast.LENGTH_LONG).show()
                        activeArchiveSection = "CINEMA"; showTab("ARCHIVE")
                    }.onFailure { Toast.makeText(this, it.message ?: "No se pudo importar el archivo.", Toast.LENGTH_LONG).show(); showTab("ARCHIVE") }
                }
            }.start()
            return
        }
        if (requestCode == babelCoverRequest && resultCode == RESULT_OK && data?.data != null) {
            try {
                val bytes = contentResolver.openInputStream(data.data!!)?.use { it.readBytes() } ?: throw IllegalStateException("No se pudo leer la tapa.")
                require(bytes.size <= 12 * 1024 * 1024) { "La imagen debe pesar hasta 12 MB." }
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IllegalStateException("La imagen no es válida.")
                val scale = minOf(1f, 900f / maxOf(decoded.width, decoded.height).toFloat())
                val resized = android.graphics.Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
                val output = java.io.ByteArrayOutputStream(); resized.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, output)
                pendingBabelCover = output.toByteArray(); babelCoverPreview?.setImageBitmap(resized)
            } catch (e: Exception) { Toast.makeText(this, "No se pudo cargar la tapa.", Toast.LENGTH_LONG).show() }
            return
        }
        if (requestCode != photoPickerRequest || resultCode != RESULT_OK || data == null) return
        val selected = mutableListOf<Uri>()
        data.clipData?.let { clip -> for (i in 0 until clip.itemCount) selected.add(clip.getItemAt(i).uri) }
        data.data?.let { if (selected.isEmpty()) selected.add(it) }
        val stored = mutableListOf<String>()
        try {
            selected.forEach { uri -> contentResolver.openInputStream(uri)?.use { stored.add(journal.storePhoto(it)) } }
            val target = activePhotoSelection
            if (target != null) { target.addAll(stored); activePhotoStrip?.let { strip -> strip.removeAllViews(); strip.addView(photoStrip(target, true)) } }
            else pendingPhotos = (pendingPhotos + stored).distinct()
            Toast.makeText(this, "${stored.size} FOTO(S) AGREGADA(S)", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            journal.discardPhotos(stored)
            Toast.makeText(this, "No se pudo agregar la foto: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun photoStrip(names: MutableList<String>, editable: Boolean): LinearLayout {
        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, dp(8)) }
        names.toList().forEach { name ->
            val item = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(4), dp(4), dp(4)) }
            val bitmap = journal.photoBytes(name)?.let { bytes ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val targetPixels = dp(208)
                var sampleSize = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sampleSize * 2) >= targetPixels) {
                    sampleSize *= 2
                }
                BitmapFactory.decodeByteArray(
                    bytes, 0, bytes.size,
                    BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                    }
                )
            }
            if (bitmap != null) item.addView(ImageView(this).apply {
                setImageBitmap(bitmap); scaleType = ImageView.ScaleType.CENTER_CROP
            }, LinearLayout.LayoutParams(dp(104), dp(104)))
            if (editable) item.addView(actionButton("× QUITAR") {
                names.remove(name)
                strip.removeAllViews()
                strip.addView(photoStrip(names, true))
            })
            strip.addView(item)
        }
        return strip
    }

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun captureLocationAndSave() {
        val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasLocationPermission()) {
            try {
                manager.getCurrentLocation(LocationManager.NETWORK_PROVIDER, CancellationSignal(), mainExecutor as Executor) { location ->
                    saveJournal(location?.let { "${it.latitude}, ${it.longitude}" })
                }
            } catch (_: SecurityException) { saveJournal(null) }
        } else {
            val location = try {
                listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                    .firstNotNullOfOrNull { provider -> manager.getLastKnownLocation(provider) }
            } catch (_: Exception) { null }
            saveJournal(location?.let { "${it.latitude}, ${it.longitude}" })
        }
    }

    private fun saveJournal(location: String?): Boolean {
        val item = pendingJournal ?: return false
        try {
            journal.save(item.first, item.second, location, feelings = pendingFeelings, tags = pendingTags, prompt = pendingPrompt, music = pendingMusic, photos = pendingPhotos)
            pendingJournal = null
            pendingPrompt = null
            pendingMusic = ""
            pendingPhotos = emptyList()
            pendingTags = emptyList()
            activePhotoSelection = null
            activePhotoStrip = null
            activePhotoOriginals = emptySet()
            activeJournalDialog?.dismiss()
            activeJournalDialog = null
            pendingLocation = false
            showJournal()
            Toast.makeText(this, "ENTRADA CIFRADA Y GUARDADA", Toast.LENGTH_SHORT).show()
            return true
        } catch (e: Exception) {
            Toast.makeText(this, "No se pudo guardar la entrada: ${e.message}", Toast.LENGTH_LONG).show()
            return false
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == LOCATION_REQUEST) {
            if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
                if (pendingJournal != null) captureLocationAndSave()
                else {
                    WorkManager.getInstance(applicationContext).enqueue(OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build())
                    Toast.makeText(this, "UBICACIÓN DEL DISPOSITIVO ACTIVADA", Toast.LENGTH_SHORT).show()
                }
            } else if (pendingJournal != null) saveJournal(null)
        } else if (requestCode == CHEMANDU_NOTIFICATION_REQUEST) {
            if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) ChemanduNotificationScheduler.schedule(applicationContext)
            else Toast.makeText(this, "NOTIFICACIONES DE chemandu'a.exe DESACTIVADAS POR EL SISTEMA", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showBabel() {
        val year = java.time.LocalDate.now().year
        val books = babel.books()
        val completed = babel.completedInYear(year)
        content.addView(sectionHeading("LECTURAS  /  ARCHIVO PERSONAL", "Biblioteca de Babel", "Libros que terminaste, estás leyendo o querés empezar.", violet))
        libraryNavigation("BOOKS")
        content.addView(actionButton("⌕  BUSCAR EN OPEN LIBRARY") {
            content.removeAllViews()
            content.addView(sectionHeading("BIBLIOTECA DE BABEL  /  CATÁLOGO EXTERNO", "LIBROS", "Títulos, autores y ediciones · guardá solo lo que quieras sumar.", green))
            libraryNavigation("BOOKS")
            addCatalogSearch("openlibrary", "BUSCAR LIBROS", "La búsqueda sale del dispositivo; la importación es local y selectiva.")
        })
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(12), dp(12), dp(12)); background = terminalPanel(Color.rgb(12, 20, 17), green) }
        panel.addView(label("META ANUAL // " + year, 10f, green, true).apply { gravity = Gravity.START })
        panel.addView(label(completed.toString() + " / 12 LIBROS", 25f, lavender, true).apply { gravity = Gravity.START })
        panel.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 12; progress = completed.coerceAtMost(12); progressTintList = android.content.res.ColorStateList.valueOf(green) }, LinearLayout.LayoutParams(-1, dp(8)))
        panel.addView(label(if (completed < 12) "FALTAN " + (12 - completed) + " PARA LA META" else if (completed == 12) "META ALCANZADA" else "META SUPERADA // +" + (completed - 12), 9f, green, true))
        content.addView(panel)
        content.addView(actionButton("＋ SUMAR UN LIBRO") { editBabelBook(null) })
        books.forEach { book ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(8), dp(8), dp(8)); background = terminalPanel(Color.rgb(13, 13, 24), violet) }
            val image = ImageView(this).apply { if (book.cover != null) setImageBitmap(BitmapFactory.decodeByteArray(book.cover, 0, book.cover.size)) else setImageResource(android.R.drawable.ic_menu_gallery); scaleType = ImageView.ScaleType.CENTER_CROP }
            card.addView(image, LinearLayout.LayoutParams(dp(72), dp(108)).apply { marginEnd = dp(10) })
            val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            details.addView(label(book.title, 12f, lavender, true).apply { gravity = Gravity.START })
            details.addView(label(book.author, 9f, muted).apply { gravity = Gravity.START })
            details.addView(label(when (book.status) { "COMPLETED" -> "LEÍDO"; "READING" -> "LEYENDO"; else -> "EN ESPERA" }, 9f, green).apply { gravity = Gravity.START })
            if (book.rating > 0) details.addView(label("★".repeat(book.rating) + "☆".repeat(5 - book.rating), 10f, green).apply { gravity = Gravity.START })
            if (book.review.isNotBlank()) details.addView(label(book.review, 9f, lavender).apply { gravity = Gravity.START })
            details.addView(actionButton("EDITAR") { editBabelBook(book) })
            card.addView(details, LinearLayout.LayoutParams(0, -2, 1f)); content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        archive.entities("BOOK").filter { it.source != "legacy-babel" }.forEach { book ->
            val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(11), dp(10), dp(11), dp(10)); background = terminalPanel(Color.rgb(12, 13, 19), violet) }
            panel.addView(label(book.name, 11f, lavender, true).apply { gravity = Gravity.START })
            panel.addView(label("${book.subtitle}  /  ${book.source.uppercase()}  /  ${book.metadata.let { runCatching { org.json.JSONObject(it).optString("year") }.getOrDefault("") }}", 8f, muted).apply { gravity = Gravity.START; setPadding(0, dp(3), 0, 0) })
            content.addView(panel, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
        if (books.isEmpty()) content.addView(label("TODAVÍA NO HAY LIBROS EN LA BIBLIOTECA.", 10f, muted))
    }

    private fun editBabelBook(existing: BabelBook?) {
        pendingBabelCover = existing?.cover
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), 0) }
        val title = terminalInput("Título del libro", existing?.title.orEmpty())
        val author = terminalInput("Autor", existing?.author.orEmpty())
        val review = terminalInput("Reseña breve", existing?.review.orEmpty(), true)
        val cover = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; val b = existing?.cover; if (b != null) setImageBitmap(BitmapFactory.decodeByteArray(b, 0, b.size)) else setImageResource(android.R.drawable.ic_menu_gallery) }
        babelCoverPreview = cover
        box.addView(cover, LinearLayout.LayoutParams(dp(110), dp(155)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        box.addView(actionButton("ELEGÍ UNA TAPA") { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "image/*" }, babelCoverRequest) })
        box.addView(title); box.addView(author)
        val ratingTitle = label("PUNTUACIÓN // DISPONIBLE DESPUÉS DE LEER", 9f, green, true).apply { gravity = Gravity.START }
        val rating = SeekBar(this).apply { max = 5; progress = existing?.rating ?: 0 }
        val status = Spinner(this).apply { adapter = terminalSpinnerAdapter(listOf("EN ESPERA", "LEYENDO", "LEÍDO")); setSelection(when (existing?.status) { "READING" -> 1; "COMPLETED" -> 2; else -> 0 }) }
        fun updateEvaluationAvailability() {
            val canEvaluate = status.selectedItemPosition == 2
            ratingTitle.text = if (canEvaluate) "PUNTUACIÓN // DE 0 A 5 ESTRELLAS" else "PUNTUACIÓN BLOQUEADA // MARCALO COMO LEÍDO"
            rating.isEnabled = canEvaluate
            review.isEnabled = canEvaluate
            rating.alpha = if (canEvaluate) 1f else 0.35f
            review.alpha = if (canEvaluate) 1f else 0.35f
        }
        box.addView(status); box.addView(ratingTitle); box.addView(rating); box.addView(review)
        status.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) = updateEvaluationAvailability()
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        updateEvaluationAvailability()
        val dialog = AlertDialog.Builder(this).setTitle("BIBLIOTECA DE BABEL").setView(ScrollView(this).apply { addView(box) }).setNegativeButton("CANCELAR", null).setPositiveButton("GUARDÁ", null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (title.text.isNullOrBlank()) { title.error = "Ingresá el título."; return@setOnClickListener }
            val state = when (status.selectedItemPosition) { 1 -> "READING"; 2 -> "COMPLETED"; else -> "PLANNED" }
            val now = System.currentTimeMillis(); val finish = if (state == "COMPLETED") existing?.finishedAt ?: now else null
            val start = if (state == "READING" || state == "COMPLETED") existing?.startedAt ?: now else existing?.startedAt
            try { babel.save(BabelBook(existing?.id ?: java.util.UUID.randomUUID().toString(), title.text.toString(), author.text.toString(), if (state == "COMPLETED") rating.progress else 0, if (state == "COMPLETED") review.text.toString() else "", state, start, finish, pendingBabelCover)); dialog.dismiss(); showBabel() }
            catch (e: Exception) { Toast.makeText(this, "No se pudo guardar el libro.", Toast.LENGTH_LONG).show() }
        } }
        dialog.setOnDismissListener { pendingBabelCover = null; babelCoverPreview = null }; dialog.show(); styleJournalDialog(dialog)
    }

    private fun showTerminal() {
        content.addView(label("WIRED // TERMINAL", 16f, green, true).apply {
            gravity = Gravity.START
            letterSpacing = 0.12f
        })
        content.addView(label("PRESENT DAY... PRESENT TIME.", 9f, violet, true).apply {
            gravity = Gravity.START
            setPadding(0, dp(4), 0, dp(18))
            letterSpacing = 0.08f
        })

        val prompt = terminalInput("C:\\WIRED> escribí help")
        content.addView(prompt)
        val output = TextView(this).apply {
            text = terminalHistory.takeLast(8).joinToString("\n\n")
            textSize = 9f; setTextColor(green); typeface = plex; gravity = Gravity.START
            setPadding(dp(2), dp(10), dp(2), dp(10)); setLineSpacing(dp(3).toFloat(), 1f)
        }
        fun execute() {
            val command = prompt.text?.toString().orEmpty()
            if (command.isBlank()) return
            val result = TerminalCommands.dispatch(command)
            terminalHistory += "C:\\WIRED> $command\n${result.message}"
            output.text = terminalHistory.takeLast(8).joinToString("\n\n")
            prompt.setText("")
            when (result.route) {
                "READ", "chemandu.exe", "LIBRARY", "ARCHIVE", "MEMORY", "SETTINGS", "TERMINAL" -> showTab(result.route)
                "RESEARCH" -> showResearch(result.query)
                "SEARCH" -> showMemory(result.query)
                "RANDOM_MEMORY" -> openRandomMemory()
                "SOUND" -> { activeArchiveSection = "SOUND"; showTab("ARCHIVE") }
                "LETTERBOXD" -> { activeArchiveSection = "CINEMA"; showTab("ARCHIVE") }
                "STATUS" -> AlertDialog.Builder(this).setTitle("WIRED // ESTADO LOCAL").setMessage(
                    "BIBLIA: ${runCatching { bible.books().size }.getOrDefault(0)} libros\n" +
                        "RECUERDOS: ${runCatching { journal.entries().size }.getOrDefault(0)}\n" +
                        "NODOS: ${runCatching { archive.entities().size }.getOrDefault(0)}\n" +
                        "PELÍCULAS: ${runCatching { archive.films().size }.getOrDefault(0)}\n" +
                        "DATOS LOCALES · SIN CUENTA WIRED"
                ).setPositiveButton("CERRAR", null).show().also(::styleJournalDialog)
                "WEATHER" -> {
                    val weather = getSharedPreferences("wired_weather", MODE_PRIVATE).getString("label", null) ?: "Todavía no hay clima guardado."
                    AlertDialog.Builder(this).setTitle("WIRED // CLIMA").setMessage(weather).setPositiveButton("AJUSTES") { _, _ -> showTab("SETTINGS") }.setNegativeButton("CERRAR", null).show().also(::styleJournalDialog)
                }
            }
        }
        content.addView(actionButton("↵  EJECUTAR COMANDO") { execute() })
        content.addView(output)
        content.addView(label("HELP  /  OPEN  /  SEARCH  /  RANDOM MEMORY  /  SYSTEM STATUS", 7.5f, muted, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(14)) })

        val books = runCatching { bible.books() }.getOrDefault(emptyList())
        val fragments = runCatching { journal.entries().size }.getOrDefault(-1)
        val widgetCount = runCatching {
            android.appwidget.AppWidgetManager.getInstance(this)
                .getAppWidgetIds(android.content.ComponentName(this, WiredWidgetReceiver::class.java)).size
        }.getOrDefault(-1)
        val weather = getSharedPreferences("wired_weather", MODE_PRIVATE)
            .getString("label", null) ?: "CLIMA // SIN DATOS"
        val notifications = if (androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()) "ACTIVADAS" else "DESACTIVADAS"

        val statusPanel = terminalSectionPanel()
        statusPanel.addView(label("ESTADO DEL SISTEMA", 10f, green, true).apply {
            gravity = Gravity.START
            letterSpacing = 0.10f
            setPadding(0, 0, 0, dp(5))
        })
        fun status(key: String, value: String, healthy: Boolean = true) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            row.addView(label(key, 9f, muted, true).apply {
                gravity = Gravity.START
                letterSpacing = 0.04f
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label(value, 9f, if (healthy) lavender else violet, true).apply {
                gravity = Gravity.END
                maxWidth = dp(190)
            })
            statusPanel.addView(row)
            statusPanel.addView(View(this).apply {
                setBackgroundColor(Color.argb(35, 155, 145, 190))
            }, LinearLayout.LayoutParams(-1, dp(1)))
        }
        status("BASE BÍBLICA", if (books.isNotEmpty()) "LISTA · ${books.size} LIBROS" else "NO DISPONIBLE", books.isNotEmpty())
        status("ARCHIVO chemandu'a.exe", if (fragments >= 0) "LISTO · $fragments FRAGMENTOS" else "DESCONOCIDO", fragments >= 0)
        status("WIDGET DE INICIO", if (widgetCount > 0) "ACTIVO · $widgetCount" else if (widgetCount == 0) "NO INSTALADO" else "DESCONOCIDO", widgetCount >= 0)
        status("NOTIFICACIONES", notifications, notifications == "ACTIVADAS")
        status("CLIMA GUARDADO", weather.uppercase(), weather != "CLIMA // SIN DATOS")
        content.addView(statusPanel, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(22) })

        val accessPanel = terminalSectionPanel()
        accessPanel.addView(label("ACCESOS DIRECTOS", 10f, violet, true).apply {
            gravity = Gravity.START
            letterSpacing = 0.10f
            setPadding(0, 0, 0, dp(10))
        })
        accessPanel.addView(actionButton("01  /  ABRIR LA BIBLIA") { showTab("READ") })
        accessPanel.addView(actionButton("02  /  ABRIR chemandu'a.exe") { showTab("chemandu.exe") }.apply {
            setPadding(dp(10), dp(13), dp(10), dp(13))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        accessPanel.addView(actionButton("03  /  AJUSTES DEL SISTEMA") { showTab("SETTINGS") }, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
        })
        content.addView(accessPanel)

        content.addView(label("DATOS LOCALES // SIN SESIÓN REMOTA", 8f, muted).apply {
            gravity = Gravity.START
            setPadding(dp(2), dp(22), 0, 0)
            letterSpacing = 0.06f
        })
        content.addView(label("C:\\WIRED> _", 10f, green, true).apply {
            gravity = Gravity.START
            setPadding(dp(2), dp(12), 0, 0)
            letterSpacing = 0.04f
        })
        val signature = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(13), dp(13), dp(13))
            background = terminalPanel(Color.rgb(16, 13, 24), violet)
        }
        signature.addView(label("Why are you crying, Lain? Because you deleted yourself from everyone's memory?", 10f, lavender).apply {
            gravity = Gravity.START
            letterSpacing = 0.01f
        })
        content.addView(signature, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(24)
            bottomMargin = dp(8)
        })
    }

    private fun promptBackupPassphrase(title: String, onSubmit: (CharArray) -> Unit) {
        val field = EditText(this).apply {
            hint = "Frase de al menos 10 caracteres"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(lavender); setHintTextColor(muted); typeface = plex; textSize = 12f
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0); addView(field) }
        AlertDialog.Builder(this).setTitle(title).setMessage("La frase no se guarda en WIRED. Sin ella, este archivo no se puede recuperar.")
            .setView(box).setNegativeButton("CANCELÁ", null).setPositiveButton("SEGUÍ") { _, _ ->
                val phrase = field.text?.toString().orEmpty()
                if (phrase.length < 10) Toast.makeText(this, "Usá una frase de al menos 10 caracteres.", Toast.LENGTH_LONG).show()
                else onSubmit(phrase.toCharArray())
            }.show().also(::styleJournalDialog)
    }

    private fun authenticateChemandu() {
        if (biometricPromptInFlight) return
        val authenticators = if (Build.VERSION.SDK_INT >= 30) {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
        when (BiometricManager.from(this).canAuthenticate(authenticators)) {
            BiometricManager.BIOMETRIC_SUCCESS -> Unit
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                AlertDialog.Builder(this).setTitle("chemandu'a.exe // ACCESO")
                    .setMessage("Configurá una huella, reconocimiento facial o bloqueo de pantalla en Android para proteger tus recuerdos.")
                    .setPositiveButton("ENTENDIDO", null).show()
                return
            }
            else -> { Toast.makeText(this, "No hay un método de seguridad compatible disponible.", Toast.LENGTH_LONG).show(); return }
        }
        val prompt = BiometricPrompt(this, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                biometricPromptInFlight = false
                chemanduAuthenticated = true
                showTab("chemandu.exe")
                pendingNotificationPrompt?.let { prompt ->
                    pendingNotificationPrompt = null
                    content.post { newJournalEntry(prompt) }
                }
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                biometricPromptInFlight = false
                chemanduAuthenticated = false
                Toast.makeText(this@MainActivity, "chemandu'a.exe BLOQUEADO // $errString", Toast.LENGTH_SHORT).show()
            }
            override fun onAuthenticationFailed() { Toast.makeText(this@MainActivity, "No se pudo verificar tu identidad.", Toast.LENGTH_SHORT).show() }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("chemandu'a.exe // ACCESO RESTRINGIDO")
            .setSubtitle("Solo vos conocés el camino de regreso.")
            .setAllowedAuthenticators(authenticators).build()
        biometricPromptInFlight = true
        prompt.authenticate(info)
    }
    private fun showSettings() {
        content.addView(sectionHeading("WIRED  /  CONFIGURACIÓN LOCAL", "SETTINGS", "Conexiones opcionales, privacidad y ajustes del entorno.", violet))

        val spotifySection = settingsSection("01  /  ARCHIVO DE SONIDO", "SPOTIFY PERSONAL · PKCE · SIN CLIENT SECRET", violet) {
            val clientId = terminalInput("Developer Client ID", prefs.getString("spotify_client_id", "").orEmpty())
            addView(clientId)
            addView(label("Redirect URI: wired://spotify-callback. Spotify requiere volver a vincular después de ampliar permisos. WIRED consulta reproducción actual, recientes, top artistas/temas y temas guardados; no almacena esos datos.", 8.5f, muted).apply {
                gravity = Gravity.START; setPadding(0, dp(6), 0, dp(8))
            })
            addView(actionButton("GUARDÁ CLIENT ID") {
                prefs.edit().putString("spotify_client_id", clientId.text.toString().trim()).apply()
                Toast.makeText(this@MainActivity, "CLIENT ID GUARDADO EN ESTE DISPOSITIVO", Toast.LENGTH_SHORT).show()
            })
            if (SpotifyConnect.isConnected(this@MainActivity)) {
                addView(actionButton("DESCONECTAR Y BORRAR TOKENS") {
                    SpotifyConnect.disconnect(this@MainActivity)
                    Toast.makeText(this@MainActivity, "SPOTIFY DESCONECTADO · TOKENS BORRADOS", Toast.LENGTH_SHORT).show()
                    showTab("SETTINGS")
                }.apply { setTextColor(violet) })
            }
            addView(label("MusicBrainz, Open Library, OpenAlex, Wikidata y Gutendex funcionan sin iniciar sesión.", 8.5f, muted).apply {
                gravity = Gravity.START; setPadding(0, dp(8), 0, 0)
            })
        }
        content.addView(spotifySection, settingsSectionParams())

        val weatherSection = settingsSection("02  /  CLIMA", "UBICACIÓN OPCIONAL · OPEN-METEO", green) {
            val city = terminalInput("Ciudad y país (opcional)", getSharedPreferences("wired_weather", MODE_PRIVATE).getString("manual_place", "").orEmpty())
            addView(city)
            addView(actionButton("USAR CIUDAD MANUAL · SIN PERMISO DE UBICACIÓN") {
                val query = city.text?.toString().orEmpty().trim()
                if (query.isBlank()) { city.error = "Ingresá una ciudad."; return@actionButton }
                Thread {
                    val result = runCatching {
                        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
                        val conn = java.net.URL("https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=es&format=json").openConnection() as java.net.HttpURLConnection
                        try {
                            conn.connectTimeout = 10_000; conn.readTimeout = 12_000
                            val response = org.json.JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                            val place = response.optJSONArray("results")?.optJSONObject(0) ?: throw IllegalStateException("No encontramos esa ciudad.")
                            Triple(place.getDouble("latitude").toFloat(), place.getDouble("longitude").toFloat(), listOf(place.optString("name"), place.optString("country")).filter { it.isNotBlank() }.joinToString(", "))
                        } finally { conn.disconnect() }
                    }
                    runOnUiThread {
                        result.onSuccess { (lat, lon, name) ->
                            getSharedPreferences("wired_weather", MODE_PRIVATE).edit().putFloat("manual_latitude", lat).putFloat("manual_longitude", lon).putString("manual_place", name).apply()
                            WorkManager.getInstance(applicationContext).enqueue(OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build())
                            Toast.makeText(this@MainActivity, "CLIMA MANUAL CONFIGURADO · $name", Toast.LENGTH_LONG).show()
                        }.onFailure { Toast.makeText(this@MainActivity, it.message ?: "No se pudo buscar la ciudad.", Toast.LENGTH_LONG).show() }
                    }
                }.start()
            })
            addView(actionButton("ACTUALIZAR TEMPERATURA LOCAL") {
                val weatherPrefs = getSharedPreferences("wired_weather", MODE_PRIVATE)
                val manual = weatherPrefs.contains("manual_latitude") && weatherPrefs.contains("manual_longitude")
                if (manual || hasLocationPermission()) {
                    WorkManager.getInstance(applicationContext)
                        .enqueue(OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build())
                    Toast.makeText(this@MainActivity, "SE PIDIÓ ACTUALIZAR EL CLIMA", Toast.LENGTH_SHORT).show()
                } else {
                    ActivityCompat.requestPermissions(
                        this@MainActivity,
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        LOCATION_REQUEST
                    )
                }
            })
            addView(actionButton("VOLVER A UBICACIÓN DEL DISPOSITIVO") {
                getSharedPreferences("wired_weather", MODE_PRIVATE).edit().remove("manual_latitude").remove("manual_longitude").remove("manual_place").apply()
                Toast.makeText(this@MainActivity, "SE USARÁ EL CLIMA DEL DISPOSITIVO SI DAS PERMISO", Toast.LENGTH_SHORT).show()
            })
            addView(label("Podés elegir una ciudad sin habilitar ubicación. Si elegís el dispositivo, WIRED usa la última ubicación disponible y no hace seguimiento continuo.", 9f, muted).apply {
                gravity = Gravity.START
                setPadding(0, dp(9), 0, 0)
                setLineSpacing(dp(2).toFloat(), 1f)
            })
        }
        content.addView(weatherSection, settingsSectionParams())

        val frequencySection = settingsSection("03  /  ACTUALIZACIÓN DEL VERSÍCULO", "WIDGET · ACTUALIZACIÓN AUTOMÁTICA", green) {
            val selected = prefs.getLong("refresh_minutes", 30L)
            val options = listOf(15L to "15 MIN", 30L to "30 MIN", 60L to "1 H", 1440L to "24 H")
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            options.forEach { (minutes, title) ->
                val isSelected = selected == minutes
                val choice = actionButton((if (isSelected) "◆ " else "") + title) {
                    prefs.edit().putLong("refresh_minutes", minutes).apply()
                    scheduleWidgetRefresh()
                    WiredWidgetUpdater.updateAll(applicationContext)
                    showTab("SETTINGS")
                }.apply {
                    gravity = Gravity.CENTER
                    textSize = 10f
                    setTextColor(if (isSelected) green else lavender)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(if (isSelected) Color.argb(34, 57, 255, 20) else Color.rgb(18, 18, 29))
                        cornerRadius = dp(4).toFloat()
                        setStroke(dp(1), if (isSelected) Color.argb(170, 57, 255, 20) else Color.rgb(67, 59, 87))
                    }
                    setPadding(dp(2), dp(12), dp(2), dp(12))
                }
                row.addView(choice, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                    marginEnd = dp(6)
                })
            }
            addView(row)
            addView(label("La opción elegida se conserva aunque cierres la app.", 9f, muted).apply {
                gravity = Gravity.START
                setPadding(0, dp(8), 0, 0)
            })
        }
        content.addView(frequencySection, settingsSectionParams())

        val widgetModeSection = settingsSection("04  /  CONTENIDO DEL WIDGET", "BIBLIA, FAVORITO O CITA LITERARIA", green) {
            val modes = listOf("VERSE" to "BIBLIA · PASAJE DEL CICLO", "FAVORITE" to "UN VERSÍCULO FAVORITO", "QUOTE" to "CITA LITERARIA ALEATORIA")
            val spinner = Spinner(this@MainActivity).apply {
                adapter = terminalSpinnerAdapter(modes.map { it.second })
                setSelection(modes.indexOfFirst { it.first == prefs.getString("widget_content_mode", "VERSE") }.coerceAtLeast(0))
            }
            var selectedIndex = modes.indexOfFirst { it.first == prefs.getString("widget_content_mode", "VERSE") }.coerceAtLeast(0)
            spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (position == selectedIndex) return
                    selectedIndex = position
                    prefs.edit().putString("widget_content_mode", modes[position].first).apply()
                    WiredWidgetUpdater.updateAll(applicationContext)
                }
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            }
            addView(spinner)
            addView(label("El modo por defecto sigue mostrando la Biblia. Las citas aparecen solo si guardaste alguna en MEMORY; no se muestra el diario en el widget.", 8.5f, muted).apply { gravity = Gravity.START; setPadding(0, dp(6), 0, 0) })
        }
        content.addView(widgetModeSection, settingsSectionParams())

        val dailySection = settingsSection("05  /  chemandu'a.exe DIARIO", "DIARIO PRIVADO · FRAGMENTO DEL DÍA", violet) {
            val enabled = prefs.getBoolean("chemandu_daily_enabled", true)
            val dailyToggle = CheckBox(this@MainActivity).apply {
                text = "RECIBIR UNA PREGUNTA POR DÍA"
                textSize = 12f
                typeface = plex
                setTextColor(lavender)
                isChecked = enabled
                buttonTintList = android.content.res.ColorStateList.valueOf(green)
                setPadding(0, dp(4), 0, dp(4))
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean("chemandu_daily_enabled", checked).apply()
                    if (checked) {
                        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@MainActivity, POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            ActivityCompat.requestPermissions(this@MainActivity, arrayOf(POST_NOTIFICATIONS), CHEMANDU_NOTIFICATION_REQUEST)
                        }
                        ChemanduNotificationScheduler.schedule(applicationContext)
                    } else ChemanduNotificationScheduler.cancel(applicationContext)
                }
            }
            addView(dailyToggle)
            val dailyTime = prefs.getString("chemandu_daily_time", "18:18") ?: "18:18"
            addView(actionButton("PREGUNTA DIARIA  /  $dailyTime") {
                val parts = dailyTime.split(":")
                TimePickerDialog(this@MainActivity, { _, hour, minute ->
                    val value = String.format(java.util.Locale.ROOT, "%02d:%02d", hour, minute)
                    prefs.edit().putString("chemandu_daily_time", value).apply()
                    ChemanduNotificationScheduler.schedule(applicationContext)
                    showTab("SETTINGS")
                }, parts[0].toIntOrNull() ?: 18, parts[1].toIntOrNull() ?: 18, true).show()
            })
            addView(label("Una pregunta por día. Tocá la notificación para responder directo en el diario. El horario sigue la hora local.", 9f, muted).apply {
                gravity = Gravity.START
                setPadding(0, dp(9), 0, 0)
                setLineSpacing(dp(2).toFloat(), 1f)
            })
        }
        content.addView(dailySection, settingsSectionParams())

        val opacitySection = settingsSection("06  /  PANEL DEL WIDGET", "OPACIDAD DEL FONDO · 0—100%", violet) {
            val value = label("${prefs.getInt("panel_opacity", 50).coerceIn(0, 100)}%", 14f, lavender, true).apply {
                gravity = Gravity.START
                setPadding(0, 0, 0, dp(4))
            }
            addView(value)
            addView(SeekBar(this@MainActivity).apply {
                max = 100
                progress = prefs.getInt("panel_opacity", 50).coerceIn(0, 100)
                progressTintList = android.content.res.ColorStateList.valueOf(green)
                thumbTintList = android.content.res.ColorStateList.valueOf(violet)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        value.text = "$progress%"
                        prefs.edit().putInt("panel_opacity", progress).apply()
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {
                        WiredWidgetUpdater.updateAll(applicationContext)
                    }
                })
            })
            addView(label("La opacidad solo cambia el panel oscuro. El texto y los íconos se mantienen nítidos.", 9f, muted).apply {
                gravity = Gravity.START
                setPadding(0, dp(5), 0, 0)
            })
        }
        content.addView(opacitySection, settingsSectionParams())

        val backupSection = settingsSection("07  /  PORTABILIDAD PRIVADA", "RESPALDO CIFRADO CON FRASE PERSONAL", violet) {
            addView(label("Incluye recuerdos, fotos, conexiones, notas cifradas, biblioteca local y preferencias. Al restaurar se mezclan los datos y no se reemplazan los registros existentes. No incluye tokens de Spotify.", 9f, muted).apply {
                gravity = Gravity.START; setPadding(0, 0, 0, dp(9)); setLineSpacing(dp(2).toFloat(), 1f)
            })
            addView(actionButton("CREAR RESPALDO WIRED…") {
                promptBackupPassphrase("CREAR RESPALDO CIFRADO") { phrase ->
                    pendingBackupPassphrase = phrase
                    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE); type = "application/octet-stream"
                        putExtra(Intent.EXTRA_TITLE, "WIRED-3.0.wired")
                    }, backupExportRequest)
                }
            })
            addView(actionButton("RESTAURAR RESPALDO…") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "application/octet-stream"
                }, backupRestoreRequest)
            })
        }
        content.addView(backupSection, settingsSectionParams())

        content.addView(label("ALMACENAMIENTO // SOLO LOCAL", 9f, green, true).apply {
            gravity = Gravity.START
            setPadding(dp(2), dp(10), 0, dp(4))
            letterSpacing = 0.08f
        })
        content.addView(label("Los datos personales permanecen locales y cifrados. Guardá el archivo WIRED en un lugar privado y conservá la frase fuera del dispositivo.", 9f, muted).apply {
            gravity = Gravity.START
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(dp(2), 0, dp(2), dp(12))
        })
    }

    private fun revealTerminal(view: View, index: Int = 0) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return
        view.alpha = 0f
        view.translationY = dp(7).toFloat()
        view.animate().alpha(1f).translationY(0f)
            .setStartDelay(index.coerceIn(0, 8) * 22L)
            .setDuration(190L).start()
    }

    private fun terminalSpinnerAdapter(values: List<String>): ArrayAdapter<String> =
        object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, values) {
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View =
                super.getView(position, convertView, parent).apply {
                    (this as? TextView)?.apply {
                        setTextColor(lavender)
                        textSize = 11f
                        typeface = plex
                        setPadding(dp(10), dp(8), dp(10), dp(8))
                    }
                }

            override fun getDropDownView(position: Int, convertView: View?, parent: android.view.ViewGroup): View =
                super.getDropDownView(position, convertView, parent).apply {
                    setBackgroundColor(Color.rgb(18, 17, 28))
                    (this as? TextView)?.apply {
                        setTextColor(lavender)
                        textSize = 11f
                        typeface = plex
                        setPadding(dp(14), dp(12), dp(14), dp(12))
                    }
                }
        }.apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(color); includeFontPadding = true
            typeface = Typeface.create(plex, if (bold) Typeface.BOLD else Typeface.NORMAL)
            gravity = Gravity.CENTER
        }

    private fun actionButton(value: String, action: () -> Unit) = label(value, 11f, lavender, true).apply {
        setPadding(dp(10), dp(13), dp(10), dp(13))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.rgb(19, 18, 31))
            cornerRadius = dp(5).toFloat()
            setStroke(dp(1), Color.argb(150, 111, 88, 145))
        }
        isClickable = true
        isFocusable = true
        setOnClickListener {
            action()
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                animate().scaleX(0.985f).scaleY(0.985f).setDuration(65L).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
                }.start()
            }
        }
    }

    private fun scheduleWidgetRefresh() {
        val minutes = prefs.getLong("refresh_minutes", 30L).coerceAtLeast(15L)
        val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(minutes, TimeUnit.MINUTES).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "wired_widget_refresh", ExistingPeriodicWorkPolicy.UPDATE, request
        )
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    companion object { private const val LOCATION_REQUEST = 4102; private const val CHEMANDU_NOTIFICATION_REQUEST = 4103 }
}
