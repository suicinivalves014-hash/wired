package com.wired.scripture

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class WidgetRefreshWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = try {
        WiredDailyWidget().updateAll(applicationContext)
        Result.success()
    } catch (_: Exception) {
        Result.retry()
    }
}
