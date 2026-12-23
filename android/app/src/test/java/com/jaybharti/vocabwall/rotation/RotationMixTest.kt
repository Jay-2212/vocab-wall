package com.jaybharti.vocabwall.rotation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Pure JVM tests of the rotation as the wallpaper engine drives it: [RotationGate] decides whether a
 * trigger may rotate, then [ItemRotator] picks. [Phone] mirrors `VocabWallpaperService.rotateLocked`
 * (gate, pick, save state, stamp `lastRotationAt`, store the current id) without Android.
 */
class RotationMixTest {

    private companion object {
        const val SECOND = 1_000L
        const val MINUTE = 60_000L
        const val INTERVAL = 10 * MINUTE
    }

    private fun words(range: LongRange, score: Double = 1.0) = range.map { CandidateWord(it, score) }

    /** A phone holding settings (state, lastRotationAt, current id) and the list of items shown. */
    private class Phone(
        var words: List<CandidateWord>,
        var tips: List<CandidateWord>,
        var every: Int = TipFrequency.DEFAULT,
        seed: Int = 1,
    ) {
        private val random = Random(seed)
        var state = RotationState()
        var lastRotationAt = 0L
        var current: Long? = null
        val shown = ArrayList<RotationPick>()

        fun rotate(
            trigger: RotationTrigger,
            now: Long,
            replacingId: Long? = null,
            interval: Long = INTERVAL,
        ): Boolean {
            if (!RotationGate.allows(trigger, now, lastRotationAt, interval, current, replacingId)) return false
            val (pick, next) = ItemRotator.next(words, tips, every, state, random)
            if (pick == null) return false
            state = next
            lastRotationAt = now
            current = pick.id
            shown += pick
            return true
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Extra rotations: one phone wake must burn one item
    // ---------------------------------------------------------------------------------------------

    @Test
    fun unlockAfterScreenOnDoesNotRotateAgain() {
        val phone = Phone(words(1L..37L), words(1001L..1072L))
        // ACTION_SCREEN_ON at the lock screen, ACTION_USER_PRESENT 8 s later (fingerprint, read a notification).
        assertTrue(phone.rotate(RotationTrigger.SCREEN, now = 100 * MINUTE))
        assertFalse(phone.rotate(RotationTrigger.SCREEN, now = 100 * MINUTE + 8 * SECOND))
        assertFalse(phone.rotate(RotationTrigger.SCREEN, now = 100 * MINUTE + 45 * SECOND))
        assertEquals(1, phone.shown.size)
    }

    @Test
    fun aSlowUnlockStillCountsAsTheSameWake() {
        val phone = Phone(words(1L..37L), words(1001L..1072L))
        assertTrue(phone.rotate(RotationTrigger.SCREEN, now = 100 * MINUTE))
        // Read the lock screen for 100 s before unlocking.
        assertFalse(phone.rotate(RotationTrigger.SCREEN, now = 100 * MINUTE + 100 * SECOND))
        assertEquals(1, phone.shown.size)
    }

    @Test
    fun aWakeLongAfterTheLastOneRotatesAgain() {
        val phone = Phone(words(1L..37L), words(1001L..1072L))
        assertTrue(phone.rotate(RotationTrigger.SCREEN, now = 100 * MINUTE))
        assertTrue(phone.rotate(RotationTrigger.SCREEN, now = 100 * MINUTE + 5 * MINUTE))
    }

    @Test
    fun fortyWakesADayAreFortyRotationsNotEighty() {
        val phone = Phone(words(1L..37L), words(1001L..1072L))
        val unlockDelays = listOf(2L, 3L, 6L, 9L, 15L, 22L) // seconds from screen-on to unlock
        repeat(40) { i ->
            val wake = 10 * MINUTE + i * 20 * MINUTE
            phone.rotate(RotationTrigger.SCREEN, wake) // ACTION_SCREEN_ON
            phone.rotate(RotationTrigger.SCREEN, wake + unlockDelays[i % unlockDelays.size] * SECOND) // ACTION_USER_PRESENT
        }
        assertEquals(40, phone.shown.size)
    }

    @Test
    fun timerRotatesOnlyOnceTheIntervalHasPassed() {
        val phone = Phone(words(1L..37L), words(1001L..1072L))
        assertTrue(phone.rotate(RotationTrigger.TIMER, now = 100 * MINUTE))
        assertFalse(phone.rotate(RotationTrigger.TIMER, now = 105 * MINUTE))
        assertTrue(phone.rotate(RotationTrigger.TIMER, now = 110 * MINUTE))
    }

    @Test
    fun clockGoingBackwardsStillRotatesOnce() {
        val phone = Phone(words(1L..37L), words(1001L..1072L))
        phone.lastRotationAt = 500 * MINUTE
        assertTrue(phone.rotate(RotationTrigger.TIMER, now = 100 * MINUTE))
        assertFalse(phone.rotate(RotationTrigger.TIMER, now = 101 * MINUTE))
    }

    /**
     * "Mark current word known": Room emits as soon as the row is written, the engine replaces the
     * known word (REPLACE), and only after the network push does the app ask for a rotation (REQUEST).
     * The REQUEST must name the word the user marked, so it is dropped once something else is showing.
     * (Model of the call sequence; the ViewModel itself needs Android.)
     */
    @Test
    fun markingKnownRotatesOnce() {
        val phone = Phone(words(1L..37L), words(1001L..1072L))
        phone.rotate(RotationTrigger.SCREEN, now = 100 * MINUTE)
        val marked = phone.current!!

        assertTrue(phone.rotate(RotationTrigger.REPLACE, now = 101 * MINUTE, replacingId = marked))
        val replacement = phone.current
        // The push to the server took 3 s; the request carries the id the user marked.
        assertFalse(phone.rotate(RotationTrigger.REQUEST, now = 101 * MINUTE + 3 * SECOND, replacingId = marked))
        assertEquals(replacement, phone.current)
        assertEquals(2, phone.shown.size)
    }

    /**
     * Before 0.2.1 the engine read "the current id" when the request reached it, not when the user
     * asked. After "Mark known" the REPLACE rotation had already moved on, so the request rotated away
     * from the brand-new item: 3 rotations (and 3 items burnt) for one tap.
     */
    @Test
    fun markKnownRequestUsesTheIdCapturedWhenAsked() {
        fun scenario(requestIdAtDelivery: Boolean): Int {
            val phone = Phone(words(1L..37L), words(1001L..1072L))
            phone.rotate(RotationTrigger.SCREEN, now = 100 * MINUTE)
            val marked = phone.current!!
            phone.rotate(RotationTrigger.REPLACE, now = 101 * MINUTE, replacingId = marked)
            val at = 101 * MINUTE + 3 * SECOND
            phone.rotate(RotationTrigger.REQUEST, now = at, replacingId = if (requestIdAtDelivery) phone.current else marked)
            return phone.shown.size
        }
        assertEquals("old behaviour: current id read on delivery", 3, scenario(requestIdAtDelivery = true))
        assertEquals("fixed: id captured when the user tapped", 2, scenario(requestIdAtDelivery = false))
    }

    @Test
    fun aRequestDeliveredToTwoEnginesRotatesOnce() {
        val phone = Phone(words(1L..37L), words(1001L..1072L))
        phone.rotate(RotationTrigger.SCREEN, now = 100 * MINUTE)
        val seen = phone.current // captured once, when the user tapped the preview
        val at = 100 * MINUTE + 30 * SECOND
        assertTrue("home engine", phone.rotate(RotationTrigger.REQUEST, now = at, replacingId = seen))
        assertFalse("lock-screen engine", phone.rotate(RotationTrigger.REQUEST, now = at + 5 * SECOND, replacingId = seen))
        assertEquals(2, phone.shown.size)
    }

    @Test
    fun aTapOnTheCurrentItemStillRotates() {
        val phone = Phone(words(1L..37L), words(1001L..1072L))
        phone.rotate(RotationTrigger.SCREEN, now = 100 * MINUTE)
        val seen = phone.current
        assertTrue(phone.rotate(RotationTrigger.REQUEST, now = 100 * MINUTE + 30 * SECOND, replacingId = seen))
        assertFalse(phone.rotate(RotationTrigger.REQUEST, now = 100 * MINUTE + 30 * SECOND + 200, replacingId = phone.current))
    }

    @Test
    fun replaceIsDroppedWhenAnotherEngineAlreadyReplaced() {
        val phone = Phone(words(1L..37L), words(1001L..1072L))
        phone.rotate(RotationTrigger.SCREEN, now = 100 * MINUTE)
        val old = phone.current
        assertTrue(phone.rotate(RotationTrigger.REPLACE, now = 101 * MINUTE, replacingId = old))
        assertFalse(phone.rotate(RotationTrigger.REPLACE, now = 101 * MINUTE, replacingId = old))
    }

    // ---------------------------------------------------------------------------------------------
    // The mix: 1 in 2 (new default) and the existing options
    // ---------------------------------------------------------------------------------------------

    @Test
    fun evenIsTheDefaultAndOneInTwoAnOption() {
        assertEquals(TipFrequency.EVEN, TipFrequency.DEFAULT)
        assertEquals(listOf(0, -1, 2, 3, 4, 6), TipFrequency.OPTIONS)
        assertEquals(2, TipFrequency.sanitize(2))
        assertEquals(TipFrequency.EVEN, TipFrequency.sanitize(99))
        assertEquals(0, TipFrequency.sanitize(0))
        assertEquals(3, TipFrequency.sanitize(3))
    }

    @Test
    fun oneInTwoAlternatesWordTipWordTipFromTheStart() {
        val phone = Phone(words(1L..37L), words(1001L..1072L), every = 2)
        repeat(500) { i -> assertTrue(phone.rotate(RotationTrigger.TIMER, now = (i + 1) * INTERVAL)) }
        phone.shown.forEachIndexed { i, p -> assertEquals("item $i", i % 2 == 1, p.isTip) }
    }

    @Test
    fun oneInThreeIsWordWordTipExactly() {
        val phone = Phone(words(1L..37L), words(1001L..1072L), every = 3)
        repeat(300) { i -> phone.rotate(RotationTrigger.TIMER, now = (i + 1) * INTERVAL) }
        assertEquals(300, phone.shown.size)
        phone.shown.forEachIndexed { i, p -> assertEquals("item $i", i % 3 == 2, p.isTip) }
    }

    @Test
    fun oneInFourAndOneInSixKeepTheirCadence() {
        listOf(4, 6).forEach { every ->
            val phone = Phone(words(1L..37L), words(1001L..1072L), every = every)
            repeat(240) { i -> phone.rotate(RotationTrigger.TIMER, now = (i + 1) * INTERVAL) }
            phone.shown.forEachIndexed { i, p -> assertEquals("every=$every item $i", i % every == every - 1, p.isTip) }
        }
    }

    @Test
    fun oneInTwoFallsBackToWordsWhenThereAreNoTipsAndResumesWhenTheyArrive() {
        val phone = Phone(words(1L..37L), emptyList(), every = 2)
        repeat(6) { i -> phone.rotate(RotationTrigger.TIMER, now = (i + 1) * INTERVAL) }
        assertTrue(phone.shown.none { it.isTip })
        phone.tips = words(1001L..1010L)
        phone.rotate(RotationTrigger.TIMER, now = 7 * INTERVAL)
        phone.rotate(RotationTrigger.TIMER, now = 8 * INTERVAL)
        phone.rotate(RotationTrigger.TIMER, now = 9 * INTERVAL)
        // The tip is next right away, then it alternates again.
        assertEquals(listOf(true, false, true), phone.shown.takeLast(3).map { it.isTip })
    }

    @Test
    fun oneInTwoFallsBackToTipsWhenThereAreNoWords() {
        val phone = Phone(emptyList(), words(1001L..1010L), every = 2)
        repeat(10) { i -> phone.rotate(RotationTrigger.TIMER, now = (i + 1) * INTERVAL) }
        assertEquals(10, phone.shown.size)
        assertTrue(phone.shown.all { it.isTip })
        phone.words = words(1L..5L)
        phone.rotate(RotationTrigger.TIMER, now = 11 * INTERVAL) // sinceTip is 0: a word comes first
        phone.rotate(RotationTrigger.TIMER, now = 12 * INTERVAL)
        assertEquals(listOf(false, true), phone.shown.takeLast(2).map { it.isTip })
    }

    @Test
    fun offNeverShowsATipAndSwitchingBackToOneInTwoAlternates() {
        val phone = Phone(words(1L..37L), words(1001L..1072L), every = TipFrequency.OFF)
        repeat(20) { i -> phone.rotate(RotationTrigger.TIMER, now = (i + 1) * INTERVAL) }
        assertTrue(phone.shown.none { it.isTip })
        phone.every = 2
        repeat(8) { i -> phone.rotate(RotationTrigger.TIMER, now = (21 + i) * INTERVAL) }
        val tail = phone.shown.takeLast(8).map { it.isTip }
        assertEquals(4, tail.count { it })
        assertTrue(tail.zipWithNext().all { (a, b) -> a != b })
    }

    // ---------------------------------------------------------------------------------------------
    // Cycles at the real pool size (37 words, 72 tips): no early repeats, no restarts
    // ---------------------------------------------------------------------------------------------

    @Test
    fun everyWordAppearsOncePerCycleAndEveryTipOncePerCycle() {
        val phone = Phone(words(1L..37L), words(1001L..1072L), every = 2)
        repeat(2 * 72 * 2 + 10) { i -> phone.rotate(RotationTrigger.TIMER, now = (i + 1) * INTERVAL) }
        val wordIds = phone.shown.filter { !it.isTip }.map { it.id }
        val tipIds = phone.shown.filter { it.isTip }.map { it.id }
        wordIds.chunked(37).filter { it.size == 37 }.forEach { assertEquals(37, it.toSet().size) }
        tipIds.chunked(72).filter { it.size == 72 }.forEach { assertEquals(72, it.toSet().size) }
        assertTrue(wordIds.size >= 2 * 37)
        assertTrue(tipIds.size >= 72)
    }

    @Test
    fun aSyncThatReplacesRowsWithTheSameIdsDoesNotRestartTheCycle() {
        val phone = Phone(words(1L..37L, 1.0), words(1001L..1072L, 1.0), every = 2)
        repeat(30) { i -> phone.rotate(RotationTrigger.TIMER, now = (i + 1) * INTERVAL) }
        val before = phone.shown.filter { !it.isTip }.map { it.id }
        // Sync: new row objects, same ids, different scores (times_shown changed on the server).
        phone.words = words(1L..37L, 2.5)
        phone.tips = words(1001L..1072L, 0.7)
        repeat(30) { i -> phone.rotate(RotationTrigger.TIMER, now = (31 + i) * INTERVAL) }
        val allWords = phone.shown.filter { !it.isTip }.map { it.id }
        // 30 words in total so far: still inside the first cycle of 37, so no id repeats.
        assertEquals(allWords.size, allWords.toSet().size)
        assertTrue(before.size < allWords.size)
    }

    @Test
    fun wordsAddedMidCycleAreAllShownBeforeAnyWordRepeats() {
        // 8 old words rotate for a while (cycle in progress), then 29 new words arrive on a sync.
        val oldWords = words(1L..8L, 0.5)
        val phone = Phone(oldWords, words(1001L..1072L), every = 2, seed = 5)
        repeat(8 * 22 * 2 + 6) { i -> phone.rotate(RotationTrigger.TIMER, now = (i + 1) * INTERVAL) }
        val remainingOld = phone.state.words.remaining.size
        val start = phone.shown.size

        phone.words = oldWords + words(101L..129L, 3.0)
        repeat(2 * (29 + remainingOld) + 2) { i ->
            phone.rotate(RotationTrigger.TIMER, now = (10_000 + i) * INTERVAL)
        }
        val afterArrival = phone.shown.drop(start).filter { !it.isTip }.map { it.id }
        val firstCycle = afterArrival.take(29 + remainingOld)
        assertEquals("no repeat before the cycle ends", firstCycle.size, firstCycle.toSet().size)
        assertTrue("all 29 new words come up in that stretch", (101L..129L).all { it in firstCycle })
    }

    @Test
    fun tipsAddedMidCycleAreAllShownBeforeAnyTipRepeats() {
        val oldTips = words(1001L..1031L)
        val phone = Phone(words(1L..37L), oldTips, every = 2, seed = 9)
        repeat(2 * (31 * 3 + 10)) { i -> phone.rotate(RotationTrigger.TIMER, now = (i + 1) * INTERVAL) }
        val remainingOld = phone.state.tips.remaining.size
        val start = phone.shown.size

        phone.tips = oldTips + words(1032L..1072L)
        repeat(2 * (41 + remainingOld) + 2) { i ->
            phone.rotate(RotationTrigger.TIMER, now = (10_000 + i) * INTERVAL)
        }
        val tipsAfter = phone.shown.drop(start).filter { it.isTip }.map { it.id }.take(41 + remainingOld)
        assertEquals(tipsAfter.size, tipsAfter.toSet().size)
        assertTrue((1032L..1072L).all { it in tipsAfter })
    }

    @Test
    fun nothingActiveRotatesNothingAndKeepsTheState() {
        val phone = Phone(words(1L..3L), emptyList(), every = 2)
        phone.rotate(RotationTrigger.TIMER, now = INTERVAL)
        val saved = phone.state
        phone.words = emptyList()
        assertFalse(phone.rotate(RotationTrigger.TIMER, now = 2 * INTERVAL))
        assertEquals(saved.tips, phone.state.tips)
        assertNull(ItemRotator.next(emptyList(), emptyList(), 2, saved, Random(1)).first)
        assertNotNull(ItemRotator.next(words(1L..3L), emptyList(), 2, saved, Random(1)).first)
    }
}
