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
    private var chemanduAuthenticated = false
    private var biometricPromptInFlight = false
    private var pendingNotificationPrompt: String? = null
    private val bible by lazy { BibleDatabase(this) }
    private val journal by lazy { JournalStore(this) }
    private val babel by lazy { BabelStore(this) }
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
    private val selectedFavoriteVerses = linkedMapOf<String, String>()
    private val selectedVerses = linkedMapOf<String, String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scheduleWidgetRefresh()
        ChemanduNotificationScheduler.ensureScheduled(applicationContext)
        consumeWidgetPassage(intent)
        renderShell()
        showTab("READ")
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
            })
            addView(label("PRESENT DAY... PRESENT TIME.", 8f, green, true).apply {
                gravity = Gravity.START
                letterSpacing = 0.12f
            })
        }, LinearLayout.LayoutParams(0, dp(52), 1f))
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
        val nav = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val primary = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("READ", "FAVORITES").forEach { tab ->
            primary.addView(label(if (tab == "READ") "LECTURA" else "RESALTADOS", 11f, if (currentTab == tab) lavender else violet, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), dp(10))
                setBackgroundColor(if (currentTab == tab) Color.rgb(35, 27, 49) else Color.TRANSPARENT)
                setOnClickListener { showTab(tab) }
            }, LinearLayout.LayoutParams(0, dp(42), 1f))
        }
        nav.addView(primary)
        val secondary = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf("chemandu.exe" to "chemandu'a.exe", "BABEL" to "BABEL", "TERMINAL" to "TERMINAL").forEach { (tab, caption) ->
            secondary.addView(label(caption, 10f, if (currentTab == tab) lavender else muted, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(7), dp(14), dp(7))
                setOnClickListener { showTab(tab) }
            })
        }
        nav.addView(secondary)
        root.addView(nav)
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
            "READ" -> showRead()
            "FAVORITES" -> showFavorites()
            "chemandu.exe" -> showJournal()
            "BABEL" -> showBabel()
            "TERMINAL" -> showTerminal()
            else -> showSettings()
        }
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            content.alpha = 0.94f
            content.translationY = dp(5).toFloat()
            content.animate().alpha(1f).translationY(0f).setDuration(170L).start()
        } else {
            content.alpha = 1f
            content.translationY = 0f
        }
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
        consumeWidgetPassage(intent)
        showTab("READ")
        handleChemanduPromptIntent(intent)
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
        val entries = if (filter == null) allEntries else allEntries.filter { entry -> entry.tags.any { it.equals(filter, true) } }
        content.addView(actionButton(if (filter == null) "⌕  ÍNDICE DE ETIQUETAS" else "×  FILTRO: $filter  (LIMPIAR)") {
            if (activeJournalTagFilter != null) { activeJournalTagFilter = null; showJournal() } else showTagIndex()
        })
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
            if (entry.feelings.isNotEmpty()) card.addView(label("ÁNIMO.LOG / " + entry.feelings.keys.joinToString(" · ") { if (it == "Con nostalgia") "Nostálgico" else it } + entry.feelings.filterValues { it == "avassalador" }.keys.joinToString("") { "  ◆ " + it.uppercase() }, 8f, violet).apply { gravity = Gravity.START; setPadding(0, dp(10), 0, dp(2)) })
            if (entry.tags.isNotEmpty()) card.addView(label("ETIQUETAS.LOG / " + entry.tags.joinToString("  ·  ") { "#$it" }, 9f, green, true).apply { gravity = Gravity.START; setPadding(0, dp(8), 0, dp(2)) })
            if (!entry.location.isNullOrBlank()) card.addView(label("UBICACIÓN // " + entry.location, 8f, muted).apply { gravity = Gravity.START; setPadding(0, dp(5), 0, 0) })
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
            actions.addView(actionButton("↗ EDITAR") { editJournalEntry(entry) }.apply { setTextColor(lavender) }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) })
            actions.addView(actionButton("× BORRAR") {
                AlertDialog.Builder(this)
                    .setTitle("CHEMANDU // PROTOCOLO DE MEMORIA")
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


    private fun showTagIndex() {
        content.removeAllViews()
        content.addView(label("CHEMANDU // TAG INDEX", 16f, green, true))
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
        val feelings = listOf(
            "Alegría", "Tristeza", "Ansiedad", "Calma",
            "Soledad", "Enojo", "Confusión", "Vacío",
            "Esperanza", "Cansancio", "Amor", "Melancolía",
            "Nostálgico"
        )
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
            box.addView(label("FRAGMENTO DEL DÍA // CHEMANDU", 9f, green, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(8)) })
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
        val dialog = AlertDialog.Builder(this).setTitle("CHEMANDU // REESCRIBIR FRAGMENTO").setView(ScrollView(this).apply { addView(box) })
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
            box.addView(label("FRAGMENTO DEL DÍA // CHEMANDU", 9f, green, true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(8)) })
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
        AlertDialog.Builder(this).setTitle("chemandu.exe // nueva entrada").setView(ScrollView(this).apply { addView(box) })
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
            else Toast.makeText(this, "NOTIFICACIONES DE CHEMANDU DESACTIVADAS POR EL SISTEMA", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showBabel() {
        val year = java.time.LocalDate.now().year
        val books = babel.books()
        val completed = babel.completedInYear(year)
        content.addView(sectionHeading("LECTURAS  /  ARCHIVO PERSONAL", "Biblioteca de Babel", "Libros que terminaste, estás leyendo o querés empezar.", violet))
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
        status("ARCHIVO CHEMANDU", if (fragments >= 0) "LISTO · $fragments FRAGMENTOS" else "DESCONOCIDO", fragments >= 0)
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
        accessPanel.addView(actionButton("02  /  ABRIR CHEMANDU") { showTab("chemandu.exe") }.apply {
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
                AlertDialog.Builder(this).setTitle("CHEMANDU // ACCESO")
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
                Toast.makeText(this@MainActivity, "CHEMANDU BLOQUEADO // $errString", Toast.LENGTH_SHORT).show()
            }
            override fun onAuthenticationFailed() { Toast.makeText(this@MainActivity, "No se pudo verificar tu identidad.", Toast.LENGTH_SHORT).show() }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("CHEMANDU // ACCESO RESTRINGIDO")
            .setSubtitle("Solo vos conocés el camino de regreso.")
            .setAllowedAuthenticators(authenticators).build()
        biometricPromptInFlight = true
        prompt.authenticate(info)
    }
    private fun showSettings() {
        content.addView(sectionHeading("WIRED  /  CONFIGURACIÓN LOCAL", "AJUSTES", "Ajustes del clima, el widget y el diario.", violet))

        val weatherSection = settingsSection("01  /  CLIMA", "UBICACIÓN DEL DISPOSITIVO · OPEN-METEO", green) {
            addView(actionButton("ACTUALIZAR TEMPERATURA LOCAL") {
                if (hasLocationPermission()) {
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
            addView(label("La ubicación se usa para actualizar el clima desde Open-Meteo. No hay seguimiento continuo.", 9f, muted).apply {
                gravity = Gravity.START
                setPadding(0, dp(9), 0, 0)
                setLineSpacing(dp(2).toFloat(), 1f)
            })
        }
        content.addView(weatherSection, settingsSectionParams())

        val frequencySection = settingsSection("02  /  ACTUALIZACIÓN DEL VERSÍCULO", "WIDGET · ACTUALIZACIÓN AUTOMÁTICA", green) {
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

        val dailySection = settingsSection("03  /  CHEMANDU DIARIO", "DIARIO PRIVADO · FRAGMENTO DEL DÍA", violet) {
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

        val opacitySection = settingsSection("04  /  PANEL DEL WIDGET", "OPACIDAD DEL FONDO · 0—100%", violet) {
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

        content.addView(label("ALMACENAMIENTO // SOLO LOCAL", 9f, green, true).apply {
            gravity = Gravity.START
            setPadding(dp(2), dp(10), 0, dp(4))
            letterSpacing = 0.08f
        })
        content.addView(label("Las entradas del diario quedan en este dispositivo y están protegidas con cifrado. Todavía no hay opciones para exportarlas o restaurarlas. Evitá desinstalar WIRED si querés conservar tus datos.", 9f, muted).apply {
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
