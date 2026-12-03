package com.mikweb.healthchecksync.data

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val trigger = inputData.getString("trigger") ?: "periodic"
        val r = SyncEngine.run(applicationContext, trigger)
        return if (r.ok || r.code?.transient != true) Result.success() else Result.retry()
    }
}

object Scheduler {
    private const val PERIODIC = "hc-periodic"
    private const val MANUAL = "hc-manual"

    /** [replace] true after a settings change (restarts the timer); false at app start (keeps the running schedule). */
    fun schedule(ctx: Context, s: PrefsState, replace: Boolean = true) {
        val wm = WorkManager.getInstance(ctx)
        if (!s.paired) { wm.cancelUniqueWork(PERIODIC); return }
        val c = Constraints.Builder()
            .setRequiredNetworkType(if (s.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(s.batteryNotLow)
            .build()
        val req = PeriodicWorkRequestBuilder<SyncWorker>(s.intervalHours.toLong().coerceAtLeast(1), TimeUnit.HOURS)
            .setConstraints(c)
            .setInitialDelay(s.intervalHours.toLong().coerceAtLeast(1), TimeUnit.HOURS) // the first run is the manual one after pairing
            .setInputData(workDataOf("trigger" to "periodic"))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC, if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun syncNow(ctx: Context) {
        SyncEngine.markQueued()
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf("trigger" to "manual"))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(MANUAL, ExistingWorkPolicy.KEEP, req)
    }

    /** Next planned periodic run, when WorkManager knows it (epoch ms). */
    fun nextRunEstimate(s: PrefsState): Long? =
        s.lastSuccessMs?.plus(s.intervalHours * 3_600_000L) ?: s.log.firstOrNull()?.ts?.plus(s.intervalHours * 3_600_000L)
}
