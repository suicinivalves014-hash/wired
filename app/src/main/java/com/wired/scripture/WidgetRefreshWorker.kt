package com.wired.scripture

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class WidgetRefreshWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = try {
        WiredWidgetUpdater.updateAll(applicationContext)
        Result.success()
    } catch (_: Exception) {
        Result.retry()
    }
}
