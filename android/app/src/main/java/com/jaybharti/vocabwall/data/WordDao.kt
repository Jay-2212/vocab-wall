package com.jaybharti.vocabwall.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WordDao {

    @Query("SELECT * FROM words ORDER BY added_at DESC, id DESC")
    fun observeAll(): Flow<List<WordEntity>>

    /** Active = not known, where a pending local change wins over the server value. */
    @Query("SELECT * FROM words WHERE COALESCE(pending_known, known) = 0 ORDER BY score DESC")
    suspend fun activeWords(): List<WordEntity>

    @Query("SELECT * FROM words WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): WordEntity?

    @Query("SELECT * FROM words WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<WordEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(words: List<WordEntity>)

    @Query("SELECT id FROM words")
    suspend fun allIds(): List<Long>

    /**
     * Deletes the given rows unless they carry a pending local change.
     * Callers pass at most 500 ids at a time (SQLite bind-variable limit is 999 on older devices).
     */
    @Query("DELETE FROM words WHERE id IN (:ids) AND pending_known IS NULL")
    suspend fun deleteIn(ids: List<Long>)

    @Query("UPDATE words SET known = :known, pending_known = :pending WHERE id = :id")
    suspend fun setKnown(id: Long, known: Boolean, pending: Boolean?)

    @Query("SELECT * FROM words WHERE pending_known IS NOT NULL")
    suspend fun pendingKnown(): List<WordEntity>

    @Query("UPDATE words SET pending_known = NULL WHERE id = :id")
    suspend fun clearPending(id: Long)

    @Query("SELECT COUNT(*) FROM words")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM words")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM words WHERE COALESCE(pending_known, known) = 1")
    fun observeKnownCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM words WHERE COALESCE(pending_known, known) = 0")
    fun observeLearningCount(): Flow<Int>
}
