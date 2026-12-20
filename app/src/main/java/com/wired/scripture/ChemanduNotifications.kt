package com.wired.scripture

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

object ChemanduNotificationScheduler {
    const val CHANNEL_ID = "chemandu_daily_fragment"
    private const val REQUEST_CODE = 7341

    fun ensureScheduled(context: Context) {
        val prefs = context.getSharedPreferences("wired_settings", Context.MODE_PRIVATE)
        if (prefs.getBoolean("chemandu_daily_enabled", true)) schedule(context)
    }

    fun schedule(context: Context) {
        val prefs = context.getSharedPreferences("wired_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("chemandu_daily_enabled", true)) return
        createChannel(context)
        val parts = (prefs.getString("chemandu_daily_time", "23:00") ?: "23:00").split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 23
        val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val now = ZonedDateTime.now()
        var next = now.toLocalDate().atTime(hour, minute).atZone(ZoneId.systemDefault())
        if (!next.isAfter(now)) next = next.plusDays(1)
        val intent = Intent(context, ChemanduNotificationReceiver::class.java)
        val pending = PendingIntent.getBroadcast(context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), pending)
    }

    fun cancel(context: Context) {
        val intent = Intent(context, ChemanduNotificationReceiver::class.java)
        val pending = PendingIntent.getBroadcast(context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
    }

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(CHANNEL_ID, "Chemandu // Daily Fragment", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Uma pergunta diária para seu diário privado."
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
    }
}

class ChemanduNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val prefs = context.getSharedPreferences("wired_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("chemandu_daily_enabled", true)) return
        val today = LocalDate.now().toString()
        var prompt = prefs.getString("chemandu_last_prompt", null)
        val index = if (prompt == null || prefs.getString("chemandu_last_prompt_day", "") != today) {
            val last = prefs.getInt("chemandu_last_prompt_index", -1)
            val pool = ChemanduPrompts.all.indices.filter { it != last }
            val selected = pool[Random.nextInt(pool.size)]
            prefs.edit().putInt("chemandu_last_prompt_index", selected)
                .putString("chemandu_last_prompt", ChemanduPrompts.all[selected])
                .putString("chemandu_last_prompt_day", today).apply()
            ChemanduPrompts.all[selected]
        } else prompt
        prompt = prompt ?: ChemanduPrompts.all.first()
        ChemanduNotificationScheduler.createChannel(context)
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_PROMPT, prompt)
        }
        val pending = PendingIntent.getActivity(context, 7342, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(context, ChemanduNotificationScheduler.CHANNEL_ID)
            else @Suppress("DEPRECATION") android.app.Notification.Builder(context)
        val notification = builder.setSmallIcon(R.drawable.wired_icon)
            .setContentTitle("CHEMANDU // DAILY FRAGMENT")
            .setContentText(prompt)
            .setStyle(android.app.Notification.BigTextStyle().bigText(prompt))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            manager.notify(7341, notification)
        }
        ChemanduNotificationScheduler.schedule(context)
    }

    companion object { const val EXTRA_PROMPT = "chemandu_daily_prompt" }
}

class ChemanduBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        ChemanduNotificationScheduler.ensureScheduled(context)
    }
}
