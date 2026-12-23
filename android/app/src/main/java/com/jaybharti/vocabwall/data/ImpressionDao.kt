package com.jaybharti.vocabwall.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Blocking DAO: [ExposureRecorder] calls it from its single background thread, so writes land in
 * the order they were made. Never call it on the main thread.
 */
@Dao
interface ImpressionDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertOrIgnore(row: ImpressionEntity): Long

    /** Monotonic update: visible time and the ended flag never go backwards. */
    @Query("UPDATE impressions SET visible_ms = MAX(visible_ms, :visibleMs), ended = MAX(ended, :ended) WHERE id = :id")
    fun grow(id: String, visibleMs: Long, ended: Boolean): Int

    @Query("SELECT * FROM impressions WHERE started_at >= :fromMs ORDER BY started_at")
    fun since(fromMs: Long): List<ImpressionEntity>

    /** Rows left open by a process that died: they can't grow any more. */
    @Query("UPDATE impressions SET ended = 1 WHERE ended = 0")
    fun endAllOpen(): Int

    @Query("SELECT * FROM impressions WHERE ended = 1 AND posted = 0 ORDER BY started_at LIMIT :limit")
    fun pendingPosts(limit: Int): List<ImpressionEntity>

    @Query("UPDATE impressions SET posted = 1 WHERE id = :id")
    fun markPosted(id: String): Int

    @Query("DELETE FROM impressions WHERE started_at < :beforeMs")
    fun pruneBefore(beforeMs: Long): Int

    /** Emits on every write to the table; used to refresh the coverage line. */
    @Query("SELECT COUNT(*) FROM impressions")
    fun observeCount(): Flow<Int>
}
