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

    fun update(context: Context, widgetIds: IntArray) {
        if (widgetIds.isEmpty()) return
        val now = java.time.LocalDateTime.now()
        val verse = DailyVerse.forCurrentSlot(context)
        val date = now.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))
        val prefs = context.getSharedPreferences("wired_settings", Context.MODE_PRIVATE)
        val interval = prefs.getLong("refresh_minutes", 30L)
        val panelOpacity = prefs.getInt("panel_opacity", 50).coerceIn(0, 100)
        val cycleLabel = when (interval) {
            15L -> "15 MIN"
            30L -> "30 MIN"
            60L -> "1 HORA"
            else -> "DIARIO"
        }
        val slotLabel = "PASAJES // $cycleLabel"
        val manager = AppWidgetManager.getInstance(context)
        val contentWidthPx = dp(context, 256f)

        widgetIds.forEach { id ->
            val openPassage = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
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
                    textBitmap(context, "THE WIRED ▪", dp(context, 140f), 11f, COLOR_TEXT, true)
                )
                setImageViewBitmap(
                    R.id.widget_online,
                    textBitmap(
                        context, "● EN LÍNEA", dp(context, 116f), 9f, COLOR_MUTED,
                        align = Layout.Alignment.ALIGN_OPPOSITE
                    )
                )
                setImageViewBitmap(
                    R.id.widget_date,
                    textBitmap(context, date, dp(context, 140f), 10f, COLOR_MUTED)
                )
                setImageViewBitmap(
                    R.id.widget_day,
                    textBitmap(context, slotLabel, dp(context, 240f), 9f, COLOR_ACCENT, true)
                )
                val weatherLabel = context.getSharedPreferences("wired_weather", Context.MODE_PRIVATE)
                    .getString("label", "CLIMA // ACTIVÁ LA UBICACIÓN") ?: "CLIMA // NO DISPONIBLE"
                setImageViewBitmap(
                    R.id.widget_weather,
                    textBitmap(context, weatherLabel, dp(context, 240f), 10f, "#39FF14", true)
                )
                setImageViewBitmap(
                    R.id.widget_verse,
                    textBitmap(
                        context, verse.text, contentWidthPx, 12f, COLOR_TEXT,
                        maxLines = 18
                    )
                )
                setImageViewBitmap(
                    R.id.widget_reference,
                    textBitmap(
                        context, verse.reference, contentWidthPx, 10.5f, COLOR_ACCENT, true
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
}
