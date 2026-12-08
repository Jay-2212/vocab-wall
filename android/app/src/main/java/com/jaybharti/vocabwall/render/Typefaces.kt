package com.jaybharti.vocabwall.render

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Typeface

/**
 * Loads the six bundled OFL fonts (Cormorant Garamond + Manrope) from assets once and caches them.
 * Shared by the wallpaper engine, the in-app preview and the Robolectric screenshot test (native
 * graphics can rasterise typefaces created from assets).
 */
object Typefaces {

    data class Set(
        /** Cormorant Garamond Medium (500): headword. */
        val word: Typeface,
        /** Cormorant Garamond SemiBold (600): app display / headline text. */
        val wordSemibold: Typeface,
        /** Cormorant Garamond Italic (500): example sentence. */
        val example: Typeface,
        /** Manrope Regular (420): definition, body text. */
        val body: Typeface,
        /** Manrope Medium (500): labels, buttons. */
        val bodyMedium: Typeface,
        /** Manrope SemiBold (600): part of speech (small caps), overlines. */
        val label: Typeface,
    )

    const val WORD = "fonts/cormorant_garamond_medium.ttf"
    const val WORD_SEMIBOLD = "fonts/cormorant_garamond_semibold.ttf"
    const val EXAMPLE = "fonts/cormorant_garamond_italic.ttf"
    const val BODY = "fonts/manrope_regular.ttf"
    const val BODY_MEDIUM = "fonts/manrope_medium.ttf"
    const val LABEL = "fonts/manrope_semibold.ttf"

    @Volatile
    private var cached: Set? = null

    fun get(context: Context): Set = get(context.applicationContext?.assets ?: context.assets)

    fun get(assets: AssetManager): Set {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: load(assets).also { cached = it }
        }
    }

    private fun load(assets: AssetManager): Set = Set(
        word = font(assets, WORD, Typeface.SERIF),
        wordSemibold = font(assets, WORD_SEMIBOLD, Typeface.create(Typeface.SERIF, Typeface.BOLD)),
        example = font(assets, EXAMPLE, Typeface.create(Typeface.SERIF, Typeface.ITALIC)),
        body = font(assets, BODY, Typeface.SANS_SERIF),
        bodyMedium = font(assets, BODY_MEDIUM, Typeface.SANS_SERIF),
        label = font(assets, LABEL, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)),
    )

    /** A missing/corrupt asset must never crash the wallpaper; fall back to a system face. */
    private fun font(assets: AssetManager, path: String, fallback: Typeface): Typeface =
        try {
            Typeface.createFromAsset(assets, path)
        } catch (e: RuntimeException) {
            fallback
        }
}
