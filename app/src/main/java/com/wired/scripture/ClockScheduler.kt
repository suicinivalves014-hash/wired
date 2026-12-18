package com.wired.scripture

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object ClockScheduler {
    private const val ACTION_CLOCK_TICK = "com.wired.scripture.CLOCK_TICK"
    private const val REQUEST_CODE = 7319
    private const val MINUTE_MS = 60_000L

    fun schedule(context: Context) {
        val app = context.applicationContext
        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(app, ClockTickReceiver::class.java).setAction(ACTION_CLOCK_TICK)
        val pending = PendingIntent.getBroadcast(
            app, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val now = System.currentTimeMillis()
        val firstTick = now - (now % MINUTE_MS) + MINUTE_MS
        // Repeating alarms are inexact; Android can batch them to preserve battery.
        alarmManager.setRepeating(AlarmManager.RTC, firstTick, MINUTE_MS, pending)
    }

    suspend fun updateNow(context: Context) {
        WiredDailyWidget().updateAll(context.applicationContext)
    }

    fun refreshFromActivity(context: Context) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { updateNow(app) }
        }
    }
}

class ClockTickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "com.wired.scripture.CLOCK_TICK") return
        val pendingResult = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ClockScheduler.updateNow(app)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class RescheduleClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ClockScheduler.schedule(context)
        val pendingResult = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ClockScheduler.updateNow(app)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
