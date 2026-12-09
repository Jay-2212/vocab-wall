package com.jaybharti.vocabwall.ui

import android.content.Context
import com.jaybharti.vocabwall.R
import com.jaybharti.vocabwall.data.WordEntity
import com.jaybharti.vocabwall.data.isTip
import com.jaybharti.vocabwall.render.RenderWord

/** Short relative time like "just now", "2 min ago", "3 h ago", "4 d ago". */
fun relativeTime(context: Context, thenMs: Long, nowMs: Long): String {
    val diff = (nowMs - thenMs).coerceAtLeast(0L)
    val minutes = diff / 60_000L
    return when {
        minutes < 1L -> context.getString(R.string.ui_time_just_now)
        minutes < 60L -> context.getString(R.string.ui_time_minutes, minutes.toInt())
        minutes < 60L * 24L -> context.getString(R.string.ui_time_hours, (minutes / 60L).toInt())
        else -> context.getString(R.string.ui_time_days, (minutes / (60L * 24L)).toInt())
    }
}

fun wordCount(context: Context, count: Int): String =
    context.resources.getQuantityString(R.plurals.ui_word_count, count, count)

/** Local known state, honouring a change that has not been pushed to the server yet. */
val WordEntity.isKnownLocally: Boolean get() = pendingKnown ?: known

/** Maps a Room row to the renderer's model (built directly from the shared RenderWord constructor). */
fun WordEntity.asRenderWord(): RenderWord {
    val cleanTag = partOfSpeech?.takeIf { it.isNotBlank() }
    return RenderWord(
        word = word,
        partOfSpeech = if (isTip) null else cleanTag,
        definition = definition,
        example = example?.takeIf { it.isNotBlank() },
        isTip = isTip,
        tag = if (isTip) cleanTag else null,
    )
}
