package com.jaybharti.vocabwall.render

import com.jaybharti.vocabwall.data.WordEntity
import com.jaybharti.vocabwall.data.isTip

/**
 * The subset of a word that the wallpaper renderer draws. A `null` RenderWord means the
 * empty state ("vocab wall" / "Open the app to connect your word list.").
 *
 * A tip ([isTip]) reuses the same fields: [word] is the title, [definition] the body and [tag]
 * the label suffix ("LR", "Grammar", …). [partOfSpeech] is not used for tips.
 *
 * Equality is by content, which the renderer uses as its layout cache key.
 */
data class RenderWord(
    val word: String,
    val partOfSpeech: String?,
    val definition: String,
    val example: String?,
    val isTip: Boolean = false,
    val tag: String? = null,
)

/** Maps a Room row to the renderer model, normalising blank optional fields to `null`. */
fun WordEntity.toRenderWord(): RenderWord {
    val tip = isTip
    val cleanTag = partOfSpeech?.trim()?.takeIf { it.isNotEmpty() }
    return RenderWord(
        word = word.trim(),
        partOfSpeech = if (tip) null else cleanTag,
        definition = definition.trim(),
        example = example?.trim()?.takeIf { it.isNotEmpty() },
        isTip = tip,
        tag = if (tip) cleanTag else null,
    )
}
