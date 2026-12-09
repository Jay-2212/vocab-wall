package com.jaybharti.vocabwall.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "words")
data class WordEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Long,
    @ColumnInfo(name = "word")
    val word: String,
    @ColumnInfo(name = "definition")
    val definition: String,
    @ColumnInfo(name = "example")
    val example: String?,
    @ColumnInfo(name = "part_of_speech")
    val partOfSpeech: String?,
    @ColumnInfo(name = "source")
    val source: String?,
    @ColumnInfo(name = "added_at")
    val addedAt: String,
    @ColumnInfo(name = "times_shown")
    val timesShown: Int,
    @ColumnInfo(name = "known")
    val known: Boolean,
    @ColumnInfo(name = "score")
    val score: Double,
    /** null = no pending change; true/false = local known state not yet pushed to the server. */
    @ColumnInfo(name = "pending_known")
    val pendingKnown: Boolean? = null,
    /** [KIND_WORD] or [KIND_TIP]. Tips reuse the word columns: word = title, definition = body, part_of_speech = tag. */
    @ColumnInfo(name = "kind")
    val kind: String = KIND_WORD,
)

val WordEntity.isTip: Boolean get() = kind == KIND_TIP

/** Known state as the user sees it (a pending local change wins over the server value). */
val WordEntity.effectiveKnown: Boolean get() = pendingKnown ?: known
