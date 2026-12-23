package com.jaybharti.vocabwall.data

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.jaybharti.vocabwall.rotation.ExposureMath
import com.jaybharti.vocabwall.rotation.Impression
import com.jaybharti.vocabwall.rotation.ImpressionSnapshot
import com.jaybharti.vocabwall.rotation.ImpressionTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Records how long each wallpaper item is really on screen (`.kiro/specs/rotation-v2/spec.md`).
 * One per process (in [com.jaybharti.vocabwall.AppGraph]), shared by every wallpaper engine.
 *
 * The in-memory [ImpressionTracker] decides what to write; every DB access runs on one background
 * thread, so writes land in order and a rotation always reads the impression it just ended. Ended
 * impressions are posted to the Worker; failures stay queued and are retried later.
 */
class ExposureRecorder(
    context: Context,
    private val database: () -> AppDatabase,
    private val api: VocabApi,
    private val settings: SettingsStore,
) {
    private val dao: ImpressionDao by lazy { database().impressionDao() }

    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "vocab-exposure").apply { isDaemon = true } }
    private val dbDispatcher = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val postMutex = Mutex()

    private val tracker = ImpressionTracker(
        elapsedMs = { SystemClock.elapsedRealtime() },
        wallMs = { System.currentTimeMillis() },
        newKey = { UUID.randomUUID().toString() },
        interactive = context.getSystemService(PowerManager::class.java)?.isInteractive ?: true,
    )

    init {
        // Rows still open belong to a process that died; close them before this process writes any.
        execute {
            dao.endAllOpen()
            dao.pruneBefore(System.currentTimeMillis() - ExposureMath.LOG_WINDOW_MS)
        }
        postPendingAsync()
    }

    // ---- called by wallpaper engines (main thread; cheap) ------------------------------------------

    /** A non-preview engine became visible or hidden. Preview engines must not call this. */
    fun engineVisible(engine: Any, visible: Boolean) = persist(tracker.setEngineVisible(engine, visible))

    /** Screen on / off. */
    fun screenInteractive(on: Boolean) = persist(tracker.setInteractive(on))

    /** The item non-preview engines are showing now (null = nothing). Same id again is a no-op. */
    fun showing(id: Long?) {
        val ended = tracker.setItem(id) ?: return
        persist(ended)
        postPendingAsync()
    }

    /** Item of the open impression (what non-preview engines are showing), or null. */
    fun currentItemId(): Long? = tracker.currentItemId()

    // ---- rotation and UI ---------------------------------------------------------------------------

    /**
     * Ends the current impression (the item is about to be replaced) and returns the log of the last
     * 7 days, including it. Blocking: call it off the main thread. Throws if the log can't be read.
     */
    fun endCurrentAndLoad(nowMs: Long): List<Impression> {
        persist(tracker.setItem(null))
        postPendingAsync()
        return executor.submit(Callable { loadLocked(nowMs) }).get(LOAD_TIMEOUT_S, TimeUnit.SECONDS)
    }

    /** The log of the last 7 days plus the open impression, for the coverage line. */
    suspend fun log(nowMs: Long): List<Impression> {
        val open = tracker.current()
        val stored = withContext(dbDispatcher) { dao.since(nowMs - ExposureMath.LOG_WINDOW_MS) }
        val rows = if (open == null) stored else stored.filter { it.id != open.key } + open.toEntity()
        return rows.map { it.toImpression() }
    }

    /** Emits whenever the impression table changes. */
    fun changes(): Flow<Int> = dao.observeCount()

    /** Posts ended impressions not yet accepted by the Worker, oldest first. Never throws on network errors. */
    suspend fun postPending() {
        if (!settings.current().isConfigured) return
        if (!postMutex.tryLock()) return // another run is already posting
        try {
            repeat(MAX_POST_BATCHES) {
                val rows = withContext(dbDispatcher) { dao.pendingPosts(POST_BATCH) }
                if (rows.isEmpty()) return
                for (row in rows) {
                    try {
                        api.markShown(row.itemId, row.visibleMs, row.startedAt)
                    } catch (e: HttpStatusException) {
                        // 400 (bad report) and 404 (item deleted) will never succeed; anything else is retried.
                        if (e.code != 400 && e.code != 404) return
                    }
                    withContext(dbDispatcher) { dao.markPosted(row.id) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Offline or unauthorized: the rows stay queued.
        } catch (e: RuntimeException) {
            Log.w(TAG, "posting impressions failed: ${e.javaClass.simpleName}")
        } finally {
            postMutex.unlock()
        }
    }

    /** Drops impressions older than the 7-day window. Never throws. */
    suspend fun prune() {
        try {
            withContext(dbDispatcher) { dao.pruneBefore(System.currentTimeMillis() - ExposureMath.LOG_WINDOW_MS) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            Log.w(TAG, "prune failed: ${e.javaClass.simpleName}")
        }
    }

    // ---- internals ---------------------------------------------------------------------------------

    private fun loadLocked(nowMs: Long): List<Impression> =
        dao.since(nowMs - ExposureMath.LOG_WINDOW_MS).map { it.toImpression() }

    private fun persist(snapshot: ImpressionSnapshot?) {
        if (snapshot == null) return
        val row = snapshot.toEntity()
        execute {
            dao.insertOrIgnore(row)
            dao.grow(row.id, row.visibleMs, row.ended)
        }
    }

    private fun postPendingAsync() {
        scope.launch { postPending() }
    }

    private fun execute(block: () -> Unit) {
        executor.execute {
            try {
                block()
            } catch (e: RuntimeException) {
                // Never let a DB error kill the wallpaper process; the row is simply lost.
                Log.w(TAG, "impression write failed: ${e.javaClass.simpleName}")
            }
        }
    }

    private companion object {
        const val TAG = "VocabExposure"
        const val LOAD_TIMEOUT_S = 5L
        const val POST_BATCH = 50
        const val MAX_POST_BATCHES = 6
    }
}
