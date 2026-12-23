package com.jaybharti.vocabwall.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.jaybharti.vocabwall.appGraph
import com.jaybharti.vocabwall.data.AuthException
import com.jaybharti.vocabwall.data.InvalidUrlException
import kotlinx.coroutines.CancellationException
import java.io.IOException

/**
 * Posts queued impressions, pushes pending known changes and pulls the word list.
 * Periodic runs retry on network errors; a manual "Sync now" run reports the error and stops,
 * so the UI spinner doesn't hang while offline.
 */
class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val graph = applicationContext.appGraph
        if (!graph.settings.current().isConfigured) return Result.success()
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        return try {
            // Impressions first, so the word list fetched next already carries the new counts.
            graph.exposure.postPending()
            graph.repository.sync()
            graph.exposure.prune()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthException) {
            Result.failure()
        } catch (e: InvalidUrlException) {
            Result.failure()
        } catch (e: IOException) {
            if (manual || runAttemptCount >= MAX_ATTEMPTS) Result.failure() else Result.retry()
        }
    }

    companion object {
        const val KEY_MANUAL = "manual"
        private const val MAX_ATTEMPTS = 5
    }
}
