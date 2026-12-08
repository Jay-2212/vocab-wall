package com.jaybharti.vocabwall.rotation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class WordRotatorTest {

    private fun words(n: Int, score: Double = 1.0): List<CandidateWord> =
        (1L..n.toLong()).map { CandidateWord(it, score) }

    /** Runs [count] picks, returning picked ids and the final state. */
    private fun pick(
        active: List<CandidateWord>,
        count: Int,
        start: CycleState = CycleState(),
        random: Random = Random(42),
    ): Pair<List<Long>, CycleState> {
        var state = start
        val ids = ArrayList<Long>()
        repeat(count) {
            val (w, s) = WordRotator.next(active, state, random)
            assertNotNull(w)
            ids.add(w!!.id)
            state = s
        }
        return ids to state
    }

    @Test
    fun emptyListReturnsNull() {
        val (w, s) = WordRotator.next(emptyList(), CycleState(cycleIndex = 3), Random(1))
        assertNull(w)
        assertEquals(3, s.cycleIndex)
        assertTrue(s.remaining.isEmpty())
    }

    @Test
    fun everyWordAppearsExactlyOncePerCycle() {
        val active = words(12)
        for (seed in 0 until 20) {
            val (ids, state) = pick(active, 12, random = Random(seed))
            assertEquals("no repeats within a cycle", 12, ids.toSet().size)
            assertEquals(active.map { it.id }.toSet(), ids.toSet())
            assertTrue(state.remaining.isEmpty())
            assertEquals(0, state.cycleIndex)
        }
    }

    @Test
    fun secondCycleAlsoCoversAllWordsAndIncrementsIndex() {
        val active = words(8)
        val (first, afterFirst) = pick(active, 8, random = Random(7))
        val (second, afterSecond) = pick(active, 8, start = afterFirst, random = Random(8))
        assertEquals(8, first.toSet().size)
        assertEquals(8, second.toSet().size)
        assertEquals(1, afterSecond.cycleIndex)
        assertTrue(afterSecond.remaining.isEmpty())
    }

    @Test
    fun noBackToBackRepeatAcrossCycleBoundaries() {
        for (n in 2..5) {
            val active = words(n)
            for (seed in 0 until 50) {
                val (ids, _) = pick(active, n * 20, random = Random(seed))
                for (i in 1 until ids.size) {
                    assertNotEquals("n=$n seed=$seed index=$i", ids[i - 1], ids[i])
                }
            }
        }
    }

    @Test
    fun singleWordIsAlwaysReturned() {
        val active = words(1)
        val (ids, state) = pick(active, 5)
        assertEquals(listOf(1L, 1L, 1L, 1L, 1L), ids)
        assertTrue(state.cycleIndex >= 4)
    }

    @Test
    fun higherScoreIsPickedFirstMoreOften() {
        val active = listOf(CandidateWord(1L, 10.0)) + (2L..5L).map { CandidateWord(it, 1.0) }
        val random = Random(2026)
        var heavyFirst = 0
        val trials = 2000
        repeat(trials) {
            val (w, _) = WordRotator.next(active, CycleState(), random)
            if (w!!.id == 1L) heavyFirst++
        }
        // Expected share 10/14 ≈ 0.71; uniform would be 0.20.
        val share = heavyFirst.toDouble() / trials
        assertTrue("heavy word share was $share", share > 0.60 && share < 0.82)
    }

    @Test
    fun zeroAndNegativeScoresStillGetPicked() {
        val active = listOf(CandidateWord(1L, 0.0), CandidateWord(2L, -3.0), CandidateWord(3L, Double.NaN))
        val (ids, _) = pick(active, 3)
        assertEquals(setOf(1L, 2L, 3L), ids.toSet())
    }

    @Test
    fun wordsAddedMidCycleJoinTheCurrentCycle() {
        val start = words(3)
        val (firstIds, mid) = pick(start, 1)
        val grown = start + CandidateWord(99L, 1.0)
        val (restIds, end) = pick(grown, 3, start = mid)
        val all = firstIds + restIds
        assertEquals(4, all.toSet().size)
        assertTrue(99L in all)
        assertEquals("still the first cycle", 0, end.cycleIndex)
        assertTrue(end.remaining.isEmpty())
    }

    @Test
    fun knownOrDeletedWordsAreRemovedFromTheCycle() {
        val start = words(5)
        val (firstIds, mid) = pick(start, 1)
        val removed = (1L..5L).filter { it != firstIds[0] }.take(2).toSet()
        val shrunk = start.filter { it.id !in removed }
        val (restIds, end) = pick(shrunk, 2, start = mid)
        assertTrue(restIds.none { it in removed })
        assertEquals(3, (firstIds + restIds).toSet().size)
        assertEquals(0, end.cycleIndex)
        assertTrue(end.remaining.isEmpty())

        // The next pick starts a new cycle without the removed words.
        val (next, afterNext) = WordRotator.next(shrunk, end, Random(3))
        assertTrue(next!!.id !in removed)
        assertEquals(1, afterNext.cycleIndex)
        assertTrue(afterNext.remaining.none { it in removed })
    }

    @Test
    fun staleRemainingWithNoActiveWordsStartsNewCycle() {
        val state = CycleState(cycleIndex = 2, remaining = listOf(100L, 101L), lastId = 5L, cycleIds = listOf(5L, 100L, 101L))
        val active = words(3)
        // None of the old remaining ids are active; ids 1..3 are new, so they join the cycle.
        val (ids, end) = pick(active, 3, start = state)
        assertEquals(setOf(1L, 2L, 3L), ids.toSet())
        assertTrue(end.remaining.isEmpty())
    }

    @Test
    fun stateRecordsLastPick() {
        val (w, s) = WordRotator.next(words(4), CycleState(), Random(9))
        assertEquals(w!!.id, s.lastId)
        assertTrue(w.id !in s.remaining)
        assertEquals(3, s.remaining.size)
    }
}
