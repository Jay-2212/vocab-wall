package com.jaybharti.vocabwall.render

import com.jaybharti.vocabwall.data.WordEntity

/**
 * The subset of a word that the wallpaper renderer draws. A `null` RenderWord means the
 * empty state ("vocab wall" / "Open the app to connect your word list.").
 *
 * Equality is by content, which the renderer uses as its layout cache key.
 */
data class RenderWord(
    val word: String,
    val partOfSpeech: String?,
    val definition: String,
    val example: String?,
)

/** Maps a Room row to the renderer model, normalising blank optional fields to `null`. */
fun WordEntity.toRenderWord(): RenderWord = RenderWord(
    word = word.trim(),
    partOfSpeech = partOfSpeech?.trim()?.takeIf { it.isNotEmpty() },
    definition = definition.trim(),
    example = example?.trim()?.takeIf { it.isNotEmpty() },
)
