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

    private fun weatherBitmap(context: Context, code: Int, temp: Float, place: String): Bitmap {
        val width = dp(context, 150f)
        val height = dp(context, 42f)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val green = Color.parseColor("#39FF14")
        val violet = Color.parseColor("#B58AE8")
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = green
            style = Paint.Style.STROKE
            strokeWidth = dp(context, 1.5f).toFloat()
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val cx = dp(context, 15f).toFloat()
        val cy = dp(context, 18f).toFloat()
        when {
            code == 0 || code == 1 -> {
                canvas.drawCircle(cx, cy, dp(context, 6f).toFloat(), p)
                for (i in 0..7) {
                    val a = Math.PI * i / 4.0
                    val x1 = cx + kotlin.math.cos(a).toFloat() * dp(context, 9f)
                    val y1 = cy + kotlin.math.sin(a).toFloat() * dp(context, 9f)
                    val x2 = cx + kotlin.math.cos(a).toFloat() * dp(context, 12f)
                    val y2 = cy + kotlin.math.sin(a).toFloat() * dp(context, 12f)
                    canvas.drawLine(x1, y1, x2, y2, p)
                }
            }
            code in 51..67 || code in 80..82 || code >= 95 -> {
                canvas.drawArc(cx - dp(context, 9f), cy - dp(context, 5f), cx + dp(context, 8f), cy + dp(context, 8f), 180f, 180f, false, p)
                canvas.drawRoundRect(cx - dp(context, 12f), cy, cx + dp(context, 12f), cy + dp(context, 7f), dp(context, 4f).toFloat(), dp(context, 4f).toFloat(), p)
                if (code >= 95) {
                    canvas.drawLine(cx + dp(context, 2f), cy + dp(context, 8f), cx - dp(context, 2f), cy + dp(context, 14f), p)
                    canvas.drawLine(cx - dp(context, 2f), cy + dp(context, 14f), cx + dp(context, 2f), cy + dp(context, 14f), p)
                } else {
                    canvas.drawLine(cx - dp(context, 6f), cy + dp(context, 9f), cx - dp(context, 8f), cy + dp(context, 13f), p)
                    canvas.drawLine(cx + dp(context, 4f), cy + dp(context, 9f), cx + dp(context, 2f), cy + dp(context, 13f), p)
                }
            }
            else -> {
                canvas.drawArc(cx - dp(context, 9f), cy - dp(context, 5f), cx + dp(context, 8f), cy + dp(context, 8f), 180f, 180f, false, p)
                canvas.drawRoundRect(cx - dp(context, 12f), cy, cx + dp(context, 12f), cy + dp(context, 7f), dp(context, 4f).toFloat(), dp(context, 4f).toFloat(), p)
            }
        }
        val typeface = context.resources.getFont(R.font.ibm_plex_mono)
        val tempPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = violet
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, context.resources.displayMetrics)
            this.typeface = Typeface.create(typeface, Typeface.BOLD)
        }
        val placePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(COLOR_MUTED)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 7f, context.resources.displayMetrics)
            this.typeface = typeface
        }
        canvas.drawText(String.format(java.util.Locale("pt", "BR"), "%.1f°C", temp), dp(context, 34f).toFloat(), dp(context, 18f).toFloat(), tempPaint)
        val shortPlace = place.uppercase(java.util.Locale("pt", "BR")).take(17)
        canvas.drawText(shortPlace, dp(context, 34f).toFloat(), dp(context, 31f).toFloat(), placePaint)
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
                    textBitmap(context, date, dp(context, 180f), 11.5f, COLOR_MUTED)
                )
                setImageViewBitmap(
                    R.id.widget_day,
                    textBitmap(context, slotLabel, dp(context, 240f), 9f, COLOR_ACCENT, true)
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
