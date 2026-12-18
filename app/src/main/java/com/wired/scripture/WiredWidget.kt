package com.wired.scripture

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.TypefaceSpan
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The time is deliberately rendered by Android's native TextClock view in
 * wired_widget.xml. It ticks inside the launcher without periodic app alarms.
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
    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val component = ComponentName(context, WiredWidgetReceiver::class.java)
        update(context, manager.getAppWidgetIds(component))
    }

    fun update(context: Context, widgetIds: IntArray) {
        if (widgetIds.isEmpty()) return
        val now = java.time.LocalDateTime.now()
        val verse = DailyVerse.forCurrentSlot(context)
        val date = now.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))
        val interval = context.getSharedPreferences("wired_settings", Context.MODE_PRIVATE)
            .getLong("refresh_minutes", 30L)
        val cycleLabel = when (interval) {
            15L -> "15 MIN"
            30L -> "30 MIN"
            60L -> "1 HOUR"
            else -> "DAILY"
        }
        val slotLabel = "PASSAGE // $cycleLabel"
        val manager = AppWidgetManager.getInstance(context)
        val wiredTypeface = context.resources.getFont(R.font.ibm_plex_mono)
        fun mono(value: String): CharSequence {
            val styled = SpannableString(value)
            if (Build.VERSION.SDK_INT >= 28 && value.isNotEmpty()) {
                styled.setSpan(
                    TypefaceSpan(wiredTypeface),
                    0,
                    value.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            return styled
        }
        widgetIds.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.wired_widget).apply {
                setTextViewText(R.id.widget_date, mono(date))
                setTextViewText(R.id.widget_day, mono(slotLabel))
                setTextViewText(R.id.widget_verse, mono(verse.text))
                setTextViewText(R.id.widget_reference, mono(verse.reference))
            }
            manager.updateAppWidget(id, views)
        }
    }
}
