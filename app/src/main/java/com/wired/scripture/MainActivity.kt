package com.wired.scripture

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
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
import androidx.work.WorkManager
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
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
    private val bible by lazy { BibleDatabase(this) }
    private val journal by lazy { JournalStore(this) }
    private var selectedBook = 1
    private var selectedChapter = 1
    private var pendingJournal: Pair<String, String>? = null
    private var pendingLocation = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scheduleWidgetRefresh()
        renderShell()
        showTab("READ")
        WiredWidgetUpdater.updateAll(applicationContext)
    }

    private fun renderShell() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(22), dp(16), dp(16))
            setBackgroundColor(terminalBackground)
        }
        root.addView(label("WIRED_ // LAYER 01", 19f, lavender, true))
        root.addView(label("PERSONAL TERMINAL • OFFLINE ARCHIVE", 9f, muted).apply {
            setPadding(0, dp(5), 0, dp(16))
        })
        val tabs = listOf("READ", "FAVORITES", "chemandu.exe", "TERMINAL", "SETTINGS")
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabs.forEach { tab ->
            nav.addView(label(tab, 8f, violet, true).apply {
                setPadding(dp(4), dp(10), dp(4), dp(10))
                setOnClickListener { showTab(tab) }
            }, LinearLayout.LayoutParams(0, dp(42), 1f))
        }
        root.addView(nav)
        val line = View(this).apply { setBackgroundColor(Color.rgb(65, 48, 91)) }
        root.addView(line, LinearLayout.LayoutParams(-1, dp(1)))
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(20))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(content) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun showTab(tab: String) {
        currentTab = tab
        content.removeAllViews()
        when (tab) {
            "READ" -> showRead()
            "FAVORITES" -> showFavorites()
            "chemandu.exe" -> showJournal()
            "TERMINAL" -> showTerminal()
            else -> showSettings()
        }
    }

    private fun showRead() {
        content.addView(label("READ // OFFLINE SCRIPTURE", 13f, violet, true))
        val books = bible.books()
        if (books.isEmpty()) {
            content.addView(label("BIBLE DATABASE NOT READY", 12f, lavender))
            return
        }
        val current = books.firstOrNull { it.id == selectedBook } ?: books.first()
        content.addView(label("BOOK: ${current.name.uppercase()}", 15f, lavender, true).apply {
            setPadding(0, dp(18), 0, dp(8))
        })
        val bookPicker = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, books.map { it.name })
            setSelection((selectedBook - 1).coerceIn(0, books.lastIndex))
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    selectedBook = books[position].id
                    selectedChapter = 1
                    if (selectedBook != books[position].id && currentTab == "READ") showRead()
                }
            }
        }
        content.addView(bookPicker)
        content.addView(label("CHAPTER ${selectedChapter} / ${current.chapterCount}", 11f, violet, true).apply {
            setPadding(0, dp(12), 0, dp(6))
        })
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        controls.addView(actionButton("‹ PREVIOUS") {
            if (selectedChapter > 1) selectedChapter-- else {
                val idx = books.indexOfFirst { it.id == selectedBook }
                if (idx > 0) { selectedBook = books[idx - 1].id; selectedChapter = books[idx - 1].chapterCount }
            }
            showRead()
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        controls.addView(actionButton("NEXT ›") {
            if (selectedChapter < current.chapterCount) selectedChapter++ else {
                val idx = books.indexOfFirst { it.id == selectedBook }
                if (idx < books.lastIndex) { selectedBook = books[idx + 1].id; selectedChapter = 1 }
            }
            showRead()
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        content.addView(controls)
        val search = EditText(this).apply {
            hint = "SEARCH THE BIBLE..."
            setHintTextColor(muted); setTextColor(lavender); textSize = 12f
            typeface = plex; setSingleLine(true)
        }
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(search, LinearLayout.LayoutParams(-1, dp(48)))
        content.addView(actionButton("SEARCH") {
            results.removeAllViews()
            bible.search(search.text.toString()).forEach { results.addView(label(it, 10f, lavender).apply { gravity = Gravity.START; setPadding(0, dp(5), 0, dp(5)) }) }
        })
        content.addView(results)
        bible.verses(selectedBook, selectedChapter).forEach { verse ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
            row.addView(label("${verse.number}.", 10f, violet, true), LinearLayout.LayoutParams(dp(34), -2))
            row.addView(label(verse.text, 12f, lavender).apply { gravity = Gravity.START }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label("☆", 17f, green).apply {
                setPadding(dp(8), 0, 0, 0)
                setOnClickListener { addFavorite("${current.name} $selectedChapter:${verse.number}") }
            })
            row.setPadding(0, dp(8), 0, dp(8))
            content.addView(row)
        }
    }

    private fun addFavorite(reference: String) {
        val db = WiredDatabase(this)
        db.writableDatabase.execSQL(
            "INSERT OR IGNORE INTO favorites(verse_reference,created_at) VALUES(?,?)",
            arrayOf(reference, System.currentTimeMillis())
        )
        Toast.makeText(this, "SAVED TO FAVORITES", Toast.LENGTH_SHORT).show()
    }

    private fun showFavorites() {
        content.addView(label("FAVORITES // SAVED REFERENCES", 13f, green, true))
        val db = WiredDatabase(this)
        db.readableDatabase.rawQuery("SELECT verse_reference,created_at FROM favorites ORDER BY created_at DESC", null).use { c ->
            if (c.count == 0) content.addView(label("NO SAVED VERSES YET.", 11f, muted))
            while (c.moveToNext()) {
                val ref = c.getString(0)
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                row.addView(label("> $ref", 11f, green).apply { gravity = Gravity.START }, LinearLayout.LayoutParams(0, dp(48), 1f))
                row.addView(label("[X]", 10f, muted).apply { setOnClickListener {
                    db.writableDatabase.delete("favorites", "verse_reference=?", arrayOf(ref)); showFavorites()
                } })
                content.addView(row)
            }
        }
    }

    private fun showJournal() {
        content.addView(label("C:\\WIRED\\CHEMANDU> chemandu.exe", 10f, green, true))
        content.addView(label("PRIVATE MEMORY ARCHIVE", 12f, lavender, true).apply { setPadding(0, dp(12), 0, dp(4)) })
        content.addView(label("LOCAL ENCRYPTED STORAGE // NO CLOUD SYNC", 8f, muted))
        content.addView(actionButton("+ NEW ENTRY") { newJournalEntry() })
        content.addView(View(this).apply { setBackgroundColor(Color.rgb(65, 48, 91)) }, LinearLayout.LayoutParams(-1, dp(1)))
        journal.entries().forEach { entry ->
            val time = Instant.ofEpochMilli(entry.createdAt).atZone(ZoneId.of(entry.zone))
                .format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"))
            content.addView(label("$time  ${entry.title}", 10f, green, true).apply {
                gravity = Gravity.START; setPadding(0, dp(14), 0, dp(4))
            })
            content.addView(label(entry.body, 11f, lavender).apply { gravity = Gravity.START })
            if (!entry.location.isNullOrBlank()) content.addView(label("LOCATION: ${entry.location}", 8f, muted).apply { gravity = Gravity.START })
            val entryActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            entryActions.addView(actionButton("[ EDIT ]") { editJournalEntry(entry) }, LinearLayout.LayoutParams(0, dp(38), 1f))
            entryActions.addView(actionButton("[ DELETE ]") {
                AlertDialog.Builder(this).setMessage("Delete this private entry?")
                    .setNegativeButton("CANCEL", null).setPositiveButton("DELETE") { _, _ ->
                        journal.delete(entry.id); showJournal()
                    }.show()
            }, LinearLayout.LayoutParams(0, dp(38), 1f))
            content.addView(entryActions)
        }
        content.addView(label("C:\\WIRED\\CHEMANDU> _", 10f, green))
    }

    private fun editJournalEntry(entry: JournalEntry) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0) }
        val title = EditText(this).apply { setText(entry.title); hint = "TITLE"; setTextColor(lavender); setHintTextColor(muted) }
        val body = EditText(this).apply { setText(entry.body); minLines = 6; gravity = Gravity.TOP; setTextColor(lavender); setHintTextColor(muted) }
        box.addView(title); box.addView(body)
        AlertDialog.Builder(this).setTitle("chemandu.exe // edit entry").setView(box)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE") { _, _ ->
                if (!body.text.isNullOrBlank()) {
                    journal.save(title.text.toString(), body.text.toString(), entry.location, entry.id)
                    showJournal()
                }
            }.show()
    }

    private fun newJournalEntry() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0) }
        val title = EditText(this).apply { hint = "TITLE (OPTIONAL)"; setTextColor(lavender); setHintTextColor(muted) }
        val body = EditText(this).apply { hint = "Write what you want to remember..."; minLines = 6; gravity = Gravity.TOP; setTextColor(lavender); setHintTextColor(muted) }
        val includeLocation = CheckBox(this).apply { text = "Attach current location (optional)"; setTextColor(green) }
        box.addView(title); box.addView(body); box.addView(includeLocation)
        AlertDialog.Builder(this).setTitle("chemandu.exe // new entry").setView(box)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE", null).create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        if (body.text.isNullOrBlank()) { body.error = "Write something first"; return@setOnClickListener }
                        pendingJournal = title.text.toString() to body.text.toString()
                        pendingLocation = includeLocation.isChecked
                        if (pendingLocation && !hasLocationPermission()) {
                            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), LOCATION_REQUEST)
                        } else if (pendingLocation) {
                            dialog.dismiss(); captureLocationAndSave()
                        } else {
                            saveJournal(null); dialog.dismiss()
                        }
                    }
                }
                dialog.show()
            }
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

    private fun saveJournal(location: String?) {
        val item = pendingJournal ?: return
        try {
            journal.save(item.first, item.second, location)
            pendingJournal = null
            pendingLocation = false
            showJournal()
            Toast.makeText(this, "ENTRY ENCRYPTED AND SAVED", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not save entry: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == LOCATION_REQUEST) {
            if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) captureLocationAndSave()
            else saveJournal(null)
        }
    }

    private fun showTerminal() {
        content.addView(label("WIRED SYSTEM TERMINAL", 14f, green, true))
        content.addView(label("DATABASE: LOCAL", 10f, lavender))
        content.addView(label("SCRIPTURE: OFFLINE ACF / 66 BOOKS", 10f, lavender))
        content.addView(label("CHEMANDU: AES-256-GCM ENCRYPTED", 10f, lavender))
        content.addView(label("LOCATION: ONE-SHOT / USER PERMISSION", 10f, lavender))
        content.addView(label("WEATHER: NOT CONNECTED", 10f, muted))
        content.addView(label("C:\\WIRED> _", 11f, green).apply { setPadding(0, dp(20), 0, 0) })
    }

    private fun showSettings() {
        content.addView(label("SYSTEM SETTINGS", 13f, violet, true))
        content.addView(label("PASSAGE CYCLE", 12f, lavender, true).apply { setPadding(0, dp(16), 0, dp(8)) })
        val selected = prefs.getLong("refresh_minutes", 30L)
        val options = listOf(15L to "15 MIN", 30L to "30 MIN", 60L to "1 HOUR", 1440L to "DAILY")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        options.forEach { (minutes, title) -> row.addView(actionButton(title) {
            prefs.edit().putLong("refresh_minutes", minutes).apply(); scheduleWidgetRefresh()
        }, LinearLayout.LayoutParams(0, dp(42), 1f)) }
        content.addView(row)
        content.addView(label("PANEL OPACITY", 12f, violet, true).apply { setPadding(0, dp(24), 0, dp(8)) })
        val value = label("${prefs.getInt("panel_opacity", 50)}%", 14f, lavender, true)
        content.addView(value)
        content.addView(SeekBar(this).apply {
            max = 100; progress = prefs.getInt("panel_opacity", 50).coerceIn(0, 100)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    value.text = "$progress%"; prefs.edit().putInt("panel_opacity", progress).apply()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) { WiredWidgetUpdater.updateAll(applicationContext) }
            })
        })
        content.addView(label("CRITICAL: Journal entries remain local. Export/backup and app-lock controls are pending.", 9f, muted).apply {
            setPadding(0, dp(20), 0, 0)
        })
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            typeface = Typeface.create(plex, if (bold) Typeface.BOLD else Typeface.NORMAL)
            gravity = Gravity.CENTER
        }

    private fun actionButton(value: String, action: () -> Unit) = label(value, 9f, lavender, true).apply {
        setPadding(dp(6), dp(10), dp(6), dp(10))
        setBackgroundColor(Color.rgb(35, 29, 49))
        setOnClickListener { action() }
    }

    private fun scheduleWidgetRefresh() {
        val minutes = prefs.getLong("refresh_minutes", 30L).coerceAtLeast(15L)
        val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(minutes, TimeUnit.MINUTES).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "wired_widget_refresh", ExistingPeriodicWorkPolicy.UPDATE, request
        )
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    companion object { private const val LOCATION_REQUEST = 4102 }
}
