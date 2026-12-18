package com.wired.scripture

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("wired_settings", MODE_PRIVATE) }
    private val phosphor = Color.rgb(140, 255, 178)
    private val softGreen = Color.rgb(79, 173, 114)
    private val pale = Color.rgb(217, 255, 227)
    private val terminalBackground = Color.rgb(0, 10, 7)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scheduleWidgetRefresh()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(30), dp(24), dp(24))
            setBackgroundColor(terminalBackground)
        }
        fun label(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
            TextView(this).apply {
                text = value; textSize = size; setTextColor(color)
                typeface = Typeface.create("monospace", if (bold) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
            }
        root.addView(label("WIRED // DAILY SCRIPTURE", 19f, phosphor, true))
        root.addView(label("PERSONAL TERMINAL  •  OFFLINE ARCHIVE", 10f, softGreen).apply {
            setPadding(0, dp(8), 0, dp(28))
        })
        root.addView(label("PASSAGE CYCLE", 12f, phosphor, true))
        root.addView(label("Escolha quando a passagem será atualizada.", 12f, pale).apply {
            setPadding(0, dp(8), 0, dp(14))
        })
        val selected = prefs.getLong("refresh_minutes", 30L)
        val options = listOf(15L to "15 MIN", 30L to "30 MIN", 60L to "1 HOUR", 1440L to "DAILY")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        options.forEach { (minutes, title) ->
            val button = label(title, 10f, if (selected == minutes) terminalBackground else phosphor, true).apply {
                setPadding(dp(9), dp(12), dp(9), dp(12))
                setBackgroundColor(if (selected == minutes) phosphor else Color.rgb(0, 32, 20))
                setOnClickListener {
                    prefs.edit().putLong("refresh_minutes", minutes).apply()
                    scheduleWidgetRefresh()
                    recreate()
                }
            }
            row.addView(button, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        }
        root.addView(row)
        root.addView(label("MANUAL CONTROL", 12f, phosphor, true).apply {
            setPadding(0, dp(30), 0, dp(10))
        })
        val next = label("[  NEXT PASSAGE  ]", 13f, phosphor, true).apply {
            setPadding(dp(22), dp(14), dp(22), dp(14))
            setBackgroundColor(Color.rgb(0, 32, 20))
            setOnClickListener {
                val current = prefs.getLong("manual_offset", 0L)
                prefs.edit().putLong("manual_offset", current + 1L).apply()
                WiredWidgetUpdater.updateAll(applicationContext)
                text = "[  PASSAGE UPDATED  ]"
                postDelayed({ text = "[  NEXT PASSAGE  ]" }, 1200)
            }
        }
        root.addView(next)
        root.addView(label(
            "Novo Testamento • BLT\nWidget 3 × 2 • atualização offline\n\nO Android pode atrasar atualizações em segundo plano\npara economizar bateria.",
            11f, softGreen
        ).apply { setPadding(0, dp(30), 0, 0) })
        setContentView(root)
        WiredWidgetUpdater.updateAll(applicationContext)
    }

    private fun scheduleWidgetRefresh() {
        val minutes = prefs.getLong("refresh_minutes", 30L).coerceAtLeast(15L)
        val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(minutes, TimeUnit.MINUTES).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "wired_widget_refresh", ExistingPeriodicWorkPolicy.UPDATE, request
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
