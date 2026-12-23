package com.jaybharti.vocabwall.rotation

import kotlin.math.floor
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

    /**
     * Even: every item (word or tip) comes round equally often. The mix follows the pool sizes,
     * so 45 words and 169 tips give about one word per five cards, and a small word pool no longer
     * repeats several times for every pass through the tips.
     */
    const val EVEN = -1

    /** Even is the default (0.2.2+). A fixed 1-in-N keeps its exact cadence. */
    const val DEFAULT = EVEN

    /** Allowed values: Off, Even, 1 in 2, 1 in 3, 1 in 4, 1 in 6. */
    val OPTIONS: List<Int> = listOf(OFF, EVEN, 2, 3, 4, 6)

    fun sanitize(every: Int): Int = if (every in OPTIONS) every else DEFAULT
}

/**
 * The fixed 1-in-N cadence, shared by [ItemRotator] (cycle fallback) and [SmartRotator], so both
 * follow exactly the same word/tip pattern.
 */
object TipCadence {
    /** With 1 in [every] (or Off), is a tip due after [sinceTip] words? Callers check tips exist first. */
    fun tipDue(every: Int, sinceTip: Int): Boolean = sinceTip >= every - 1

    /**
     * The counter after a word. While tips are missing it stops at "tip is next", so a long tip-less
     * stretch does not queue up several tips in a row.
     */
    fun sinceAfterWord(every: Int, sinceTip: Int, tipsEnabled: Boolean): Int =
        if (tipsEnabled) sinceTip + 1 else minOf(sinceTip + 1, maxOf(every - 1, 0))
}

/**
 * Cycle-based rotation, used by the wallpaper only when the impression log can't be read
 * (see [SmartRotator] for the normal path).
 *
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
            every == TipFrequency.EVEN -> {
                // Show whichever kind is further behind in its own cycle, so the two cycles run at
                // the same pace and every item is shown about as often as every other. Only the
                // fraction matters: whole cycles counted under an older setting are ignored.
                var behind = WordRotator.progress(tips, state.tips) - WordRotator.progress(words, state.words)
                behind -= floor(behind + 0.5)
                behind < 0.0
            }
            else -> TipCadence.tipDue(every, state.sinceTip)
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
        val since = when {
            every == TipFrequency.EVEN -> 0
            else -> TipCadence.sinceAfterWord(every, state.sinceTip, tipsEnabled)
        }
        return RotationPick(pick.id, isTip = false) to state.copy(words = wordState, sinceTip = since)
    }
}
