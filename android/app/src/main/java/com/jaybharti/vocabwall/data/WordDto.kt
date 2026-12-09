package com.jaybharti.vocabwall.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val KIND_WORD = "word"
const val KIND_TIP = "tip"

/** One word (or tip) as returned by the Worker REST API. */
@Serializable
data class WordDto(
    val id: Long,
    val word: String,
    val definition: String,
    val example: String? = null,
    @SerialName("part_of_speech") val partOfSpeech: String? = null,
    val source: String? = null,
    @SerialName("added_at") val addedAt: String = "",
    @SerialName("times_shown") val timesShown: Int = 0,
    val known: Boolean = false,
    val weight: Double = 1.0,
    val score: Double = 1.0,
    /** `"word"` (default when the server omits it) or `"tip"`. For a tip, `word` is the title, `definition` the body and `part_of_speech` the tag. */
    val kind: String = KIND_WORD,
)

/** Body of `GET /api/words`: `{ count, generated_at, words }`. */
@Serializable
data class WordsResponse(
    val count: Int = 0,
    @SerialName("generated_at") val generatedAt: String? = null,
    val words: List<WordDto> = emptyList(),
)

fun WordDto.toEntity(pendingKnown: Boolean? = null): WordEntity = WordEntity(
    id = id,
    word = word,
    definition = definition,
    example = example?.takeIf { it.isNotBlank() },
    partOfSpeech = partOfSpeech?.takeIf { it.isNotBlank() },
    source = source?.takeIf { it.isNotBlank() },
    addedAt = addedAt,
    timesShown = timesShown,
    known = known,
    score = score,
    pendingKnown = pendingKnown,
    kind = if (kind.trim().equals(KIND_TIP, ignoreCase = true)) KIND_TIP else KIND_WORD,
)
