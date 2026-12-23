package com.jaybharti.vocabwall.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.jaybharti.vocabwall.rotation.Impression
import com.jaybharti.vocabwall.rotation.ImpressionSnapshot

/**
 * One impression of a word or tip on the wallpaper (`.kiro/specs/rotation-v2/spec.md`). Kept for
 * 7 days. [id] is created in memory when the impression starts, so re-writing it is an update.
 */
@Entity(tableName = "impressions", indices = [Index(value = ["started_at"])])
data class ImpressionEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "item_id")
    val itemId: Long,
    /** Epoch ms of the first visible millisecond. */
    @ColumnInfo(name = "started_at")
    val startedAt: Long,
    /** Time really on screen; only ever grows. */
    @ColumnInfo(name = "visible_ms")
    val visibleMs: Long,
    /** The item was replaced (or the process showing it died). */
    @ColumnInfo(name = "ended")
    val ended: Boolean,
    /** The server accepted the report, or rejected it for good. */
    @ColumnInfo(name = "posted")
    val posted: Boolean = false,
)

fun ImpressionEntity.toImpression(): Impression = Impression(itemId, startedAt, visibleMs)

fun ImpressionSnapshot.toEntity(): ImpressionEntity =
    ImpressionEntity(id = key, itemId = itemId, startedAt = startedAtMs, visibleMs = visibleMs, ended = ended)
