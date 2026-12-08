package com.jaybharti.vocabwall.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * Single source of truth for words: Room cache plus the Worker REST API.
 * Known-state changes are written locally first (with a pending flag) and pushed when possible.
 */
class WordRepository(
    private val dao: WordDao,
    private val api: VocabApi,
    private val settings: SettingsStore,
) {
    private val syncMutex = Mutex()

    fun observeAll(): Flow<List<WordEntity>> = dao.observeAll()

    /** Words in rotation: not known, where a pending local change wins. */
    suspend fun activeWords(): List<WordEntity> = dao.activeWords()

    suspend fun byId(id: Long): WordEntity? = dao.byId(id)

    /**
     * Pushes pending known changes, then replaces the cache with the server list.
     * Returns the number of words on the server. Throws [AuthException] / [IOException].
     */
    suspend fun sync(): Int = syncMutex.withLock {
        val previous = settings.current()
        try {
            pushPending()

            val remote = api.fetchWords()
            val pending: Map<Long, Boolean> = dao.pendingKnown()
                .mapNotNull { e -> e.pendingKnown?.let { e.id to it } }
                .toMap()
            val entities = remote.map { dto ->
                val p = pending[dto.id]
                // A local change not yet pushed stays the visible truth.
                if (p != null) dto.toEntity(pendingKnown = p).copy(known = p) else dto.toEntity()
            }
            if (entities.isNotEmpty()) dao.upsertAll(entities)

            val keep = remote.mapTo(HashSet()) { it.id }
            val stale = dao.allIds().filter { it !in keep }
            stale.chunked(DELETE_CHUNK).forEach { dao.deleteIn(it) }

            settings.setLastSync(System.currentTimeMillis(), remote.size, null)
            remote.size
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            settings.setLastSync(previous.lastSyncAt, previous.lastSyncCount, describe(e))
            throw e
        }
    }

    /** Updates locally (marked pending), then tries to push right away. Never throws on network errors. */
    suspend fun setKnown(id: Long, known: Boolean) {
        dao.setKnown(id, known, known)
        if (!settings.current().isConfigured) return
        syncMutex.withLock {
            val row = dao.byId(id) ?: return@withLock
            // Another call may have changed or already pushed it.
            if (row.pendingKnown != known) return@withLock
            try {
                api.setKnown(id, known)
                clearIfUnchanged(id, known)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpStatusException) {
                if (e.code == 404) clearIfUnchanged(id, known)
            } catch (e: IOException) {
                // Offline or unauthorized: the next sync pushes it.
            }
        }
    }

    private suspend fun pushPending() {
        for (row in dao.pendingKnown()) {
            val target = row.pendingKnown ?: continue
            try {
                api.setKnown(row.id, target)
                clearIfUnchanged(row.id, target)
            } catch (e: HttpStatusException) {
                // 404: the word was removed on the server; drop the change so the row can be deleted.
                if (e.code == 404) clearIfUnchanged(row.id, target) else throw e
            }
        }
    }

    private suspend fun clearIfUnchanged(id: Long, pushed: Boolean) {
        val now = dao.byId(id) ?: return
        if (now.pendingKnown == pushed) dao.clearPending(id)
    }

    private fun describe(e: IOException): String = when (e) {
        is AuthException -> "Unauthorized. Check the token."
        is InvalidUrlException -> "Worker URL is not set or invalid."
        is HttpStatusException -> "Server error (HTTP ${e.code})."
        else -> "Network error. Will retry."
    }

    private companion object {
        const val DELETE_CHUNK = 500
    }
}
