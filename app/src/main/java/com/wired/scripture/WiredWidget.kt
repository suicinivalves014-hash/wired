package com.wired.scripture

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Intent
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.TextPaint
import android.text.StaticLayout
import android.text.TextUtils
import android.util.TypedValue
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The clock remains Android's native TextClock so it can tick every minute
 * inside the launcher. All other widget copy is rasterized with the bundled
 * IBM Plex Mono font: RemoteViews receives pixels, not a font-family request.
 */
class WiredWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                WiredWidgetUpdater.update(app, appWidgetIds)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

object WiredWidgetUpdater {
    private const val COLOR_TEXT = "#D8C5F2"
    private const val COLOR_MUTED = "#82749F"
    private const val COLOR_ACCENT = "#B58AE8"

    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val component = ComponentName(context, WiredWidgetReceiver::class.java)
        update(context, manager.getAppWidgetIds(component))
    }

    private fun dp(context: Context, value: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics
        ).toInt().coerceAtLeast(1)

    private fun textBitmap(
        context: Context,
        value: String,
        widthPx: Int,
        sizeSp: Float,
        color: String,
        bold: Boolean = false,
        align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
        maxLines: Int = 1
    ): Bitmap {
        val base = context.resources.getFont(R.font.ibm_plex_mono)
        val typeface = if (bold) Typeface.create(base, Typeface.BOLD) else base
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = typeface
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                sizeSp,
                context.resources.displayMetrics
            )
            this.color = Color.parseColor(color)
        }
        val safeText = value.ifEmpty { " " }
        val layout = StaticLayout.Builder
            .obtain(safeText, 0, safeText.length, paint, widthPx.coerceAtLeast(1))
            .setAlignment(align)
            .setIncludePad(false)
            .setLineSpacing(dp(context, 1f).toFloat(), 1f)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        val bitmap = Bitmap.createBitmap(
            widthPx.coerceAtLeast(1),
            layout.height.coerceAtLeast(dp(context, sizeSp * 1.4f)),
            Bitmap.Config.ARGB_8888
        )
        Canvas(bitmap).apply { layout.draw(this) }
        return bitmap
    }

    /**
     * Small custom pixel/terminal weather insignia.
     * The icon family uses hard-edged cells, scanline accents and the WIRED
     * phosphor palette instead of platform emoji or generic Material symbols.
     */
    private fun weatherBitmap(context: Context, code: Int, temp: Float, place: String): Bitmap {
        val width = dp(context, 124f)
        val height = dp(context, 52f)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val phosphor = Color.parseColor("#39FF14")
        val dim = Color.parseColor("#245A20")
        val cell = dp(context, 3.1f).toFloat()
        val ox = dp(context, 4f).toFloat()
        val oy = dp(context, 4f).toFloat()
        val pixel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = phosphor; style = Paint.Style.FILL }
        val faint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dim; style = Paint.Style.FILL }
        fun px(x: Int, y: Int, paint: Paint = pixel, sx: Int = 1, sy: Int = 1) {
            canvas.drawRect(ox + x * cell, oy + y * cell, ox + (x + sx) * cell, oy + (y + sy) * cell, paint)
        }
        fun horizontal(y: Int, x1: Int, x2: Int, paint: Paint = pixel) {
            for (x in x1..x2) px(x, y, paint)
        }
        when (code) {
            0, 1 -> { // SIGNAL / clear sky
                px(5, 4, faint, 3, 3); px(6, 3); px(6, 8); px(3, 5); px(9, 5)
                px(4, 3); px(8, 3); px(4, 7); px(8, 7)
                px(6, 5, pixel, 1, 1)
            }
            2, 3, 45, 48 -> { // CLOUD / overcast and fog
                horizontal(6, 3, 9); horizontal(5, 4, 8); horizontal(4, 5, 7)
                px(2, 6); px(10, 6); horizontal(7, 4, 8)
                if (code == 45 || code == 48) {
                    horizontal(10, 2, 10, faint); horizontal(12, 3, 9)
                } else {
                    px(2, 4, faint); px(10, 4, faint)
                }
            }
            in 51..67, in 80..82 -> { // RAIN / precipitation
                horizontal(5, 4, 8); horizontal(4, 5, 7); px(3, 6); px(9, 6)
                horizontal(7, 4, 8)
                px(4, 9); px(7, 10); px(10, 9)
                px(4, 10, faint); px(7, 11, faint); px(10, 10, faint)
            }
            in 95..99 -> { // ELECTRICAL / storm
                horizontal(4, 5, 8); horizontal(5, 4, 9); px(3, 6); px(10, 6)
                horizontal(7, 4, 9)
                px(7, 8); px(6, 9); px(7, 9); px(6, 10); px(5, 11); px(6, 11)
            }
            else -> { // UNKNOWN / offline signal
                px(3, 3, faint, 7, 1); px(3, 9, faint, 7, 1)
                px(3, 4); px(9, 4); px(5, 6); px(7, 6); px(6, 7); px(6, 8)
            }
        }
        // Tiny terminal registration marks frame the glyph.
        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dim; strokeWidth = cell }
        canvas.drawLine(ox - cell, oy, ox + cell, oy, frame)
        canvas.drawLine(ox - cell, oy, ox - cell, oy + dp(context, 3f), frame)
        canvas.drawLine(ox + dp(context, 24f), oy + dp(context, 15f), ox + dp(context, 26f), oy + dp(context, 15f), frame)

        val typeface = context.resources.getFont(R.font.ibm_plex_mono)
        val tempPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = phosphor
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, context.resources.displayMetrics)
            this.typeface = Typeface.create(typeface, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = phosphor
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 6.5f, context.resources.displayMetrics)
            this.typeface = typeface
        }
        val state = when (code) {
            0 -> "DESPEJADO // 00"
            1, 2 -> "NUBES // 01"
            3 -> "NUBLADO // 02"
            45, 48 -> "NIEBLA // 03"
            in 51..67 -> "LLUVIA // 04"
            in 80..82 -> "CHAPARRÓN // 05"
            in 95..99 -> "TORMENTA // 06"
            else -> "CLIMA // SIN SEÑAL"
        }
        canvas.drawText(String.format(java.util.Locale("es", "AR"), "%.1f°C", temp), dp(context, 38f).toFloat(), dp(context, 18f).toFloat(), tempPaint)
        canvas.drawText(state, dp(context, 42f).toFloat(), dp(context, 30f).toFloat(), metaPaint)
        val shortPlace = place.uppercase(java.util.Locale("es", "AR")).take(12)
        canvas.drawText(shortPlace, dp(context, 42f).toFloat(), dp(context, 41f).toFloat(), metaPaint)
        return bitmap
    }

    fun update(context: Context, widgetIds: IntArray) {
        if (widgetIds.isEmpty()) return
        val now = java.time.LocalDateTime.now()
        val date = now.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))
        val prefs = context.getSharedPreferences("wired_settings", Context.MODE_PRIVATE)
        val widgetMode = prefs.getString("widget_content_mode", "VERSE") ?: "VERSE"
        val verse = widgetContent(context, widgetMode)
        val interval = prefs.getLong("refresh_minutes", 30L)
        val panelOpacity = prefs.getInt("panel_opacity", 50).coerceIn(0, 100)
        val cycleLabel = when (interval) {
            15L -> "15 MIN"
            30L -> "30 MIN"
            60L -> "1 HORA"
            else -> "DIARIO"
        }
        val slotLabel = when (widgetMode) {
            "FAVORITE" -> "VERSÍCULO GUARDADO"
            "QUOTE" -> "CITA ALEATORIA"
            else -> "PASAJES // $cycleLabel"
        }
        val manager = AppWidgetManager.getInstance(context)
        val contentWidthPx = dp(context, 256f)

        widgetIds.forEach { id ->
            val openPassage = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("wired_widget_mode", widgetMode)
                putExtra("wired_widget_reference", verse.reference)
                putExtra("wired_widget_book", verse.book)
            }
            val passageIntent = PendingIntent.getActivity(context, id, openPassage,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val views = RemoteViews(context.packageName, R.layout.wired_widget).apply {
                val panelColor = Color.argb(
                    (panelOpacity * 255 / 100),
                    8, 8, 18
                )
                setInt(R.id.widget_root, "setBackgroundColor", panelColor)
                setImageViewBitmap(
                    R.id.widget_header,
                    textBitmap(context, "WIRED ▪", dp(context, 140f), 10f, COLOR_TEXT, true)
                )
                setImageViewBitmap(
                    R.id.widget_online,
                    textBitmap(
                        context, "● EN LÍNEA", dp(context, 116f), 8f, COLOR_MUTED,
                        align = Layout.Alignment.ALIGN_OPPOSITE
                    )
                )
                setImageViewBitmap(
                    R.id.widget_date,
                    textBitmap(context, date, dp(context, 180f), 10.5f, COLOR_MUTED)
                )
                setImageViewBitmap(
                    R.id.widget_day,
                    textBitmap(context, slotLabel, dp(context, 240f), 8f, COLOR_ACCENT, true)
                )
                val weatherPrefs = context.getSharedPreferences("wired_weather", Context.MODE_PRIVATE)
                val weatherTemp = weatherPrefs.getFloat("temperature", 0f)
                val weatherCode = weatherPrefs.getInt("weather_code", -1)
                val weatherPlace = weatherPrefs.getString("place", "LOCAL") ?: "LOCAL"
                setImageViewBitmap(
                    R.id.widget_weather,
                    weatherBitmap(context, weatherCode, weatherTemp, weatherPlace)
                )
                setImageViewBitmap(
                    R.id.widget_verse,
                    textBitmap(
                        context, verse.text, contentWidthPx, 10.8f, COLOR_TEXT,
                        maxLines = 18
                    )
                )
                setImageViewBitmap(
                    R.id.widget_reference,
                    textBitmap(
                        context, verse.reference, contentWidthPx, 9.5f, COLOR_ACCENT, true
                    )
                )
                // Every visible widget region opens the exact passage currently displayed.
                setOnClickPendingIntent(R.id.widget_root, passageIntent)
                setOnClickPendingIntent(R.id.widget_header, passageIntent)
                setOnClickPendingIntent(R.id.widget_online, passageIntent)
                setOnClickPendingIntent(R.id.widget_clock, passageIntent)
                setOnClickPendingIntent(R.id.widget_date, passageIntent)
                setOnClickPendingIntent(R.id.widget_day, passageIntent)
                setOnClickPendingIntent(R.id.widget_weather, passageIntent)
                setOnClickPendingIntent(R.id.widget_verse, passageIntent)
                setOnClickPendingIntent(R.id.widget_reference, passageIntent)
            }
            manager.updateAppWidget(id, views)
        }
    }

    private fun widgetContent(context: Context, mode: String): Verse {
        val daily = DailyVerse.forCurrentSlot(context)
        return when (mode) {
            "FAVORITE" -> runCatching {
                val reference = WiredDatabase(context).readableDatabase.rawQuery(
                    "SELECT verse_reference FROM favorites ORDER BY RANDOM() LIMIT 1", null
                ).use { if (it.moveToFirst()) it.getString(0) else null } ?: return daily
                val match = Regex("^(.+)\\s+(\\d+):(\\d+)$").matchEntire(reference) ?: return daily
                val bible = BibleDatabase(context)
                val bookId = bible.resolveBookId(match.groupValues[1]) ?: return daily
                val verseNumber = match.groupValues[3].toIntOrNull() ?: return daily
                val text = bible.verses(bookId, match.groupValues[2].toInt()).firstOrNull { it.number == verseNumber }?.text ?: return daily
                val bookName = bible.books().firstOrNull { it.id == bookId }?.name ?: match.groupValues[1]
                Verse(text, reference, bookName, "favorite")
            }.getOrDefault(daily)
            "QUOTE" -> runCatching {
                val quote = ArchiveStore(context).randomQuote() ?: return daily
                Verse(quote.first, "CITA · ${quote.second}", quote.second, "quote")
            }.getOrDefault(daily)
            else -> daily
        }
    }
}

