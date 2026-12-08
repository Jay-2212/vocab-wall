package com.jaybharti.vocabwall.sync

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

object SyncScheduler {
    const val PERIODIC_WORK = "vocab-sync"
    const val SYNC_NOW_WORK = "vocab-sync-now"

    /** Every 15 minutes on any network. KEEP: re-scheduling on app start doesn't reset the timer. */
    fun schedulePeriodic(context: Context) {
        val wm = workManager(context) ?: return
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /**
     * One immediate sync. Expedited on API 31+ (falls back to normal work when out of quota).
     * Not expedited below 31: that would require a foreground notification.
     */
    fun syncNow(context: Context) {
        val wm = workManager(context) ?: return
        val builder = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInputData(workDataOf(SyncWorker.KEY_MANUAL to true))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        }
        wm.enqueueUniqueWork(SYNC_NOW_WORK, ExistingWorkPolicy.REPLACE, builder.build())
    }

    /** true while the one-time sync is ENQUEUED, RUNNING or BLOCKED. */
    fun observeSyncNow(context: Context): Flow<Boolean> {
        val wm = workManager(context) ?: return emptyFlow()
        return wm.getWorkInfosForUniqueWorkFlow(SYNC_NOW_WORK)
            .map { infos -> infos.any { it.state in ACTIVE_STATES } }
            .distinctUntilChanged()
    }

    /** null if WorkManager isn't initialised (e.g. some unit-test environments). */
    private fun workManager(context: Context): WorkManager? =
        try {
            WorkManager.getInstance(context.applicationContext)
        } catch (e: IllegalStateException) {
            null
        }

    private val ACTIVE_STATES = setOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED)
}
