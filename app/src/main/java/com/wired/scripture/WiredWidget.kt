package com.wired.scripture

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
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
        widgetIds.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.wired_widget).apply {
                setTextViewText(R.id.widget_date, date)
                setTextViewText(R.id.widget_day, slotLabel)
                setTextViewText(R.id.widget_verse, verse.text)
                setTextViewText(R.id.widget_reference, verse.reference)
            }
            manager.updateAppWidget(id, views)
        }
    }
}
