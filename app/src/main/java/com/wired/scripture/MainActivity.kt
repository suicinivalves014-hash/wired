package com.wired.scripture

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClockScheduler.schedule(applicationContext)
        ClockScheduler.refreshFromActivity(applicationContext)
        scheduleWidgetRefresh()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
            setBackgroundColor(Color.rgb(5, 10, 9))
        }
        val title = TextView(this).apply {
            text = "THE WIRED"
            textSize = 24f
            setTextColor(Color.rgb(139, 222, 181))
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        val info = TextView(this).apply {
            text = "Daily Scripture\n\nNovo Testamento completo disponível offline.\n27 livros • 7.942 versículos\n\nWidget 3 × 2 com relógio e passagem diária.\nAtualização de relógio a cada minuto (sujeita às regras de economia de bateria do Android).\n\nAdicione o widget à tela inicial:\nsegure um espaço vazio → Widgets → WIRED.\n\nTradução: Bíblia Livre Para Todos (BLT).\n© 2022 Free Bible Ministry, Inc.\nLicença CC BY-SA 4.0.\neBible.org/bible/details.php?id=porblt"
            textSize = 15f
            setTextColor(Color.rgb(220, 238, 228))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 0)
        }
        root.addView(title)
        root.addView(info)
        setContentView(root)
    }

    private fun scheduleWidgetRefresh() {
        val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "wired_widget_refresh", ExistingPeriodicWorkPolicy.UPDATE, request
        )
    }
}
