package com.jaybharti.vocabwall.rotation

import kotlin.random.Random

/**
 * Persisted state of the combined word + tip rotation.
 *
 * @property words cycle state for vocabulary words.
 * @property tips cycle state for tips (independent: each kind finishes its own cycle).
 * @property sinceTip words shown since the last tip.
 */
data class RotationState(
    val words: CycleState = CycleState(),
    val tips: CycleState = CycleState(),
    val sinceTip: Int = 0,
)

/** The item chosen by [ItemRotator]. */
data class RotationPick(val id: Long, val isTip: Boolean)

/** How often a tip replaces a word. */
object TipFrequency {
    const val OFF = 0

    /** 1 in 2: strict alternation, word, tip, word, tip. */
    const val DEFAULT = 2

    /** Allowed values: Off, 1 in 2, 1 in 3, 1 in 4, 1 in 6. */
    val OPTIONS: List<Int> = listOf(OFF, 2, 3, 4, 6)

    fun sanitize(every: Int): Int = if (every in OPTIONS) every else DEFAULT
}

/**
 * Mixes tips into the word rotation. Pure Kotlin, no Android deps.
 *
 * With `tipsEvery = N` (2, 3, 4 or 6) every Nth item is a tip: N-1 words, then one tip, repeating.
 * N = 2 alternates word, tip, word, tip.
 * Within each kind the pick is weighted-random without repeats until that kind's cycle ends
 * ([WordRotator]). If there are no tips the rotation shows words only (and the counter waits at
 * "tip is next", so the first tip appears right after tips arrive). If there are no words but
 * there are tips, tips are shown. `tipsEvery = 0` (Off) never shows a tip.
 */
object ItemRotator {

    fun next(
        words: List<CandidateWord>,
        tips: List<CandidateWord>,
        tipsEvery: Int,
        state: RotationState,
        random: Random = Random.Default,
    ): Pair<RotationPick?, RotationState> {
        val every = TipFrequency.sanitize(tipsEvery)
        val tipsEnabled = every != TipFrequency.OFF && tips.isNotEmpty()

        val wantTip = when {
            !tipsEnabled -> false
            words.isEmpty() -> true
            else -> state.sinceTip >= every - 1
        }

        if (wantTip) {
            val (pick, tipState) = WordRotator.next(tips, state.tips, random)
            if (pick != null) {
                return RotationPick(pick.id, isTip = true) to state.copy(tips = tipState, sinceTip = 0)
            }
        }

        val (pick, wordState) = WordRotator.next(words, state.words, random)
        if (pick == null) return null to state.copy(words = wordState)
        // Cap the counter so a long tip-less stretch doesn't queue up several tips in a row.
        val since = if (tipsEnabled) state.sinceTip + 1 else minOf(state.sinceTip + 1, maxOf(every - 1, 0))
        return RotationPick(pick.id, isTip = false) to state.copy(words = wordState, sinceTip = since)
    }
}
