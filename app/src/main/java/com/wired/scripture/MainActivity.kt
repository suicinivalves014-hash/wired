package com.wired.scripture

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("wired_settings", MODE_PRIVATE) }
    private val lavender = Color.rgb(216, 197, 242)
    private val violet = Color.rgb(181, 138, 232)
    private val muted = Color.rgb(130, 116, 159)
    private val terminalBackground = Color.rgb(8, 8, 18)
    private val plex by lazy { resources.getFont(R.font.ibm_plex_mono) }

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
                typeface = Typeface.create(plex, if (bold) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
            }
        root.addView(label("THE WIRED // LAYER 01", 19f, lavender, true))
        root.addView(label("PERSONAL TERMINAL  •  OFFLINE ARCHIVE", 10f, muted).apply {
            setPadding(0, dp(8), 0, dp(28))
        })
        root.addView(label("PASSAGE CYCLE", 12f, violet, true))
        root.addView(label("Escolha quando a passagem será atualizada.", 12f, lavender).apply {
            setPadding(0, dp(8), 0, dp(14))
        })
        val selected = prefs.getLong("refresh_minutes", 30L)
        val options = listOf(15L to "15 MIN", 30L to "30 MIN", 60L to "1 HOUR", 1440L to "DAILY")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        options.forEach { (minutes, title) ->
            val button = label(title, 10f, if (selected == minutes) terminalBackground else lavender, true).apply {
                setPadding(dp(9), dp(12), dp(9), dp(12))
                setBackgroundColor(if (selected == minutes) violet else Color.rgb(35, 29, 49))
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

        root.addView(label("PANEL OPACITY", 12f, violet, true).apply {
            setPadding(0, dp(30), 0, dp(8))
        })
        root.addView(label("Ajuste a opacidade do fundo do widget.", 11f, lavender).apply {
            setPadding(0, 0, 0, dp(12))
        })
        val initialOpacity = prefs.getInt("panel_opacity", 50).coerceIn(0, 100)
        val opacityValue = label("$initialOpacity%", 14f, lavender, true)
        root.addView(opacityValue)
        val opacitySlider = SeekBar(this).apply {
            max = 100
            progress = initialOpacity
            progressTintList = android.content.res.ColorStateList.valueOf(violet)
            thumbTintList = android.content.res.ColorStateList.valueOf(lavender)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    opacityValue.text = "$progress%"
                    prefs.edit().putInt("panel_opacity", progress).apply()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    WiredWidgetUpdater.updateAll(applicationContext)
                }
            })
        }
        root.addView(opacitySlider, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(42)
        ))

        root.addView(label("MANUAL CONTROL", 12f, violet, true).apply {
            setPadding(0, dp(26), 0, dp(10))
        })
        val next = label("[  NEXT PASSAGE  ]", 13f, lavender, true).apply {
            setPadding(dp(22), dp(14), dp(22), dp(14))
            setBackgroundColor(Color.rgb(35, 29, 49))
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
            "Bíblia completa • ACF\n66 livros • 760 referências • offline\n\nO Android pode atrasar atualizações em segundo plano\npara economizar bateria.",
            11f, muted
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
