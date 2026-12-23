package com.jaybharti.vocabwall.rotation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ItemRotatorTest {

    private val words = (1L..30L).map { CandidateWord(it, 1.0) }
    private val tips = (1001L..1010L).map { CandidateWord(it, 1.0) }

    private fun run(
        count: Int,
        every: Int,
        words: List<CandidateWord> = this.words,
        tips: List<CandidateWord> = this.tips,
        seed: Int = 7,
    ): List<RotationPick> {
        var state = RotationState()
        val random = Random(seed)
        val picks = ArrayList<RotationPick>()
        repeat(count) {
            val (pick, next) = ItemRotator.next(words, tips, every, state, random)
            assertNotNull(pick)
            picks += pick!!
            state = next
        }
        return picks
    }

    @Test
    fun oneInFourGivesAboutAQuarterTips() {
        val tipCount = run(400, 4).count { it.isTip }
        assertTrue("tips: $tipCount", tipCount in 80..120)
    }

    @Test
    fun oneInThreeAndOneInSix() {
        assertTrue(run(300, 3).count { it.isTip } in 80..120)
        assertTrue(run(300, 6).count { it.isTip } in 40..60)
    }

    @Test
    fun offGivesNoTips() {
        val picks = run(400, 0)
        assertEquals(0, picks.count { it.isTip })
        assertTrue(picks.all { it.id in 1L..30L })
    }

    @Test
    fun everyNthItemIsATip() {
        val picks = run(40, 4)
        picks.forEachIndexed { i, p -> assertEquals("index $i", (i + 1) % 4 == 0, p.isTip) }
    }

    @Test
    fun noTipsAvailableMeansWordsOnly() {
        val picks = run(100, 4, tips = emptyList())
        assertEquals(0, picks.count { it.isTip })
    }

    @Test
    fun tipIsShownSoonAfterTipsArrive() {
        var state = RotationState()
        val random = Random(1)
        repeat(20) { state = ItemRotator.next(words, emptyList(), 4, state, random).second }
        val (pick, _) = ItemRotator.next(words, tips, 4, state, random)
        assertTrue(pick!!.isTip)
    }

    @Test
    fun onlyTipsAreShownWhenThereAreNoWords() {
        val picks = run(20, 4, words = emptyList())
        assertTrue(picks.all { it.isTip })
    }

    @Test
    fun nothingToShowReturnsNull() {
        assertNull(ItemRotator.next(emptyList(), emptyList(), 4, RotationState(), Random(1)).first)
        // Tips Off and no words: nothing.
        assertNull(ItemRotator.next(emptyList(), tips, 0, RotationState(), Random(1)).first)
    }

    @Test
    fun noRepeatsWithinEachKindsCycle() {
        // 10 tips at 1-in-4: the first 10 tips picked must all differ.
        val tipIds = run(400, 4).filter { it.isTip }.map { it.id }
        assertEquals(10, tipIds.take(10).toSet().size)
        // 30 words: the first 30 words picked must all differ.
        val wordIds = run(400, 4).filter { !it.isTip }.map { it.id }
        assertEquals(30, wordIds.take(30).toSet().size)
    }

    @Test
    fun sanitizesUnknownFrequency() {
        assertEquals(TipFrequency.DEFAULT, TipFrequency.sanitize(5))
        assertEquals(TipFrequency.OFF, TipFrequency.sanitize(0))
        assertFalse(TipFrequency.OPTIONS.contains(5))
        // An unknown value behaves like the default (Even): 30 words + 10 tips -> 1 tip in 4.
        assertEquals(100, run(400, 5).count { it.isTip })
    }

    @Test
    fun evenShowsEveryItemAboutEquallyOften() {
        // The real pool on 2026-12-23: 45 words, 169 tips.
        val w = (1L..45L).map { CandidateWord(it, 1.0) }
        val t = (1001L..1169L).map { CandidateWord(it, 1.0) }
        val picks = run(2 * 214, TipFrequency.EVEN, words = w, tips = t)
        val counts = picks.groupingBy { it.id }.eachCount()
        // Two full joint cycles: every word and every tip exactly twice.
        assertEquals(214, counts.size)
        assertTrue(counts.values.all { it == 2 })
        // Words are spread out, never bunched: no two words back to back.
        assertTrue(picks.zipWithNext().none { (a, b) -> !a.isTip && !b.isTip })
        assertEquals(90, picks.count { !it.isTip })
    }

    @Test
    fun evenWithMoreWordsThanTipsSpreadsTheTips() {
        val picks = run(80, TipFrequency.EVEN) // 30 words, 10 tips
        assertEquals(20, picks.count { it.isTip })
        assertTrue(picks.zipWithNext().none { (a, b) -> a.isTip && b.isTip })
    }

    @Test
    fun evenIgnoresWholeCyclesCountedUnderAnOlderSetting() {
        // Words already went round 7 times under 1-in-2, tips once: Even must not show only tips.
        val w = (1L..45L).map { CandidateWord(it, 1.0) }
        val t = (1001L..1169L).map { CandidateWord(it, 1.0) }
        var state = RotationState(words = CycleState(cycleIndex = 7), tips = CycleState(cycleIndex = 1))
        val random = Random(3)
        val picks = (1..40).map {
            val (p, next) = ItemRotator.next(w, t, TipFrequency.EVEN, state, random)
            state = next
            p!!
        }
        assertTrue(picks.count { !it.isTip } in 6..12)
    }
}
