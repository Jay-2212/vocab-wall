package com.jaybharti.vocabwall.rotation

import kotlin.random.Random

/** A word that can be shown, with its server score (higher = shown sooner). */
data class CandidateWord(val id: Long, val score: Double)

/**
 * Persisted rotation state.
 *
 * @property cycleIndex number of the current cycle (starts at 0, +1 per new cycle).
 * @property remaining ids of the current cycle not yet shown.
 * @property lastId id of the word picked last (used to avoid a back-to-back repeat across cycles).
 * @property cycleIds every id that belongs to the current cycle (shown or not). Lets us tell a word
 *   that arrived mid-cycle (not in [cycleIds]) from one already shown this cycle.
 */
data class CycleState(
    val cycleIndex: Int = 0,
    val remaining: List<Long> = emptyList(),
    val lastId: Long? = null,
    val cycleIds: List<Long> = emptyList(),
)

/**
 * Weighted random rotation without replacement within a cycle. Pure Kotlin, no Android deps.
 */
object WordRotator {

    /** Scores below this still get a fair chance of being picked. */
    const val MIN_WEIGHT: Double = 0.05

    fun next(
        active: List<CandidateWord>,
        state: CycleState,
        random: Random = Random.Default,
    ): Pair<CandidateWord?, CycleState> {
        val words = active.distinctBy { it.id }
        if (words.isEmpty()) {
            return null to state.copy(remaining = emptyList(), cycleIds = emptyList())
        }
        val byId: Map<Long, CandidateWord> = words.associateBy { it.id }

        // Older states may lack cycleIds: everything remaining (plus the last pick) is in the cycle.
        val knownCycle: Set<Long> =
            if (state.cycleIds.isNotEmpty()) state.cycleIds.toSet()
            else state.remaining.toSet() + listOfNotNull(state.lastId)

        // Drop known/deleted words, then add words that arrived mid-cycle.
        val remaining = LinkedHashSet<Long>()
        state.remaining.forEach { if (it in byId) remaining.add(it) }
        val cycle = LinkedHashSet<Long>()
        knownCycle.forEach { if (it in byId) cycle.add(it) }
        words.forEach { w ->
            if (w.id !in cycle) {
                cycle.add(w.id)
                remaining.add(w.id)
            }
        }

        var cycleIndex = state.cycleIndex
        if (remaining.isEmpty()) {
            // Start a new cycle with every active word.
            cycleIndex += 1
            cycle.clear()
            words.forEach { cycle.add(it.id); remaining.add(it.id) }
        }

        // Never show the same word twice in a row when there is a choice.
        var candidates = remaining.mapNotNull { byId[it] }
        if (candidates.size > 1 && state.lastId != null) {
            candidates = candidates.filter { it.id != state.lastId }
        }

        val picked = weightedPick(candidates, random)
        remaining.remove(picked.id)

        return picked to CycleState(
            cycleIndex = cycleIndex,
            remaining = remaining.toList(),
            lastId = picked.id,
            cycleIds = cycle.toList(),
        )
    }

    /**
     * How far this pool has come: cycleIndex plus the share of the current cycle already shown,
     * using the same rules as [next] (deleted ids dropped, mid-cycle arrivals added). A finished
     * cycle counts as cycleIndex + 1, the same value the next cycle starts at.
     */
    fun progress(active: List<CandidateWord>, state: CycleState): Double {
        val ids = active.map { it.id }.toSet()
        if (ids.isEmpty()) return state.cycleIndex.toDouble()
        val knownCycle: Set<Long> =
            if (state.cycleIds.isNotEmpty()) state.cycleIds.toSet()
            else state.remaining.toSet() + listOfNotNull(state.lastId)
        val cycle = knownCycle.filter { it in ids }.toMutableSet()
        val remaining = state.remaining.filter { it in ids }.toMutableSet()
        ids.forEach { if (it !in cycle) { cycle.add(it); remaining.add(it) } }
        if (remaining.isEmpty()) return state.cycleIndex + 1.0
        return state.cycleIndex + (cycle.size - remaining.size).toDouble() / cycle.size
    }

    private fun weight(w: CandidateWord): Double {
        val s = w.score
        return if (s.isNaN() || s < MIN_WEIGHT) MIN_WEIGHT else s
    }

    private fun weightedPick(candidates: List<CandidateWord>, random: Random): CandidateWord {
        if (candidates.size == 1) return candidates[0]
        val total = candidates.sumOf { weight(it) }
        var r = random.nextDouble() * total
        for (c in candidates) {
            r -= weight(c)
            if (r < 0.0) return c
        }
        return candidates.last()
    }
}
