package com.jaybharti.vocabwall.rotation

import com.jaybharti.vocabwall.rotation.ExposureMath.DAY_MS
import com.jaybharti.vocabwall.rotation.ExposureMath.HOUR_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SmartRotatorTest {

    private val now = 50 * DAY_MS

    private fun items(range: LongRange, isTip: Boolean = false, shown: Int = 1, score: Double = 1.0) =
        range.map { SmartItem(it, isTip, score, serverTimesShown = shown) }

    /** Drives [SmartRotator.next] like the engine: each pick is shown for [visibleMs] and logged. */
    private class Driver(
        var words: List<SmartItem>,
        var tips: List<SmartItem> = emptyList(),
        var every: Int = TipFrequency.EVEN,
        seed: Int = 1,
        startMs: Long,
        val log: MutableList<Impression> = ArrayList(),
    ) {
        val random = Random(seed)
        var now = startMs
        var current: Long? = null
        var sinceTip = 0
        val picks = ArrayList<SmartPick>()

        fun step(visibleMs: (Long) -> Long = { 30_000L }, gapMs: Long = 16 * 60_000L): SmartPick? {
            val p = SmartRotator.next(words, tips, every, sinceTip, log, current, now, random) ?: return null
            sinceTip = p.sinceTip
            current = p.id
            picks += p
            val d = visibleMs(p.id)
            if (d > 0) log += Impression(p.id, now, d)
            now += gapMs
            return p
        }
    }

    // ---- (b) glances do not satisfy coverage --------------------------------------------------------

    @Test
    fun aGlancedItemStaysStarvedAndComesBackRightAfterTheAntiRepeatWindow() {
        // 10 items (window K = 3). Item 10 is only ever glanced at; the rest are read.
        val d = Driver(items(1L..10L), startMs = now)
        val positions = ArrayList<Int>()
        repeat(60) { i ->
            val p = d.step(visibleMs = { id -> if (id == 10L) 1_000L else 30_000L })!!
            if (p.id == 10L) positions += i
        }
        // Never inside the window; once the others have all been read it returns every 4th pick:
        // 3 others (the window), then it again.
        val gaps = positions.zipWithNext { a, b -> b - a }
        assertTrue("gaps $gaps", gaps.all { it >= 4 })
        val late = positions.filter { it >= 20 }.zipWithNext { a, b -> b - a }
        assertTrue("late gaps $late", late.size >= 8 && late.all { it == 4 })
        val coverage = CoverageMath.compute((1L..10L).toList(), d.log, d.now)
        assertEquals("the glanced item is not counted as read", 9, coverage.readIn24h)
    }

    @Test
    fun aGlanceDoesNotRemoveAnItemFromTierZero() {
        val pool = items(1L..30L)
        // Everyone read 1 h ago except 30, glanced at 2 h ago.
        val log = (1L..29L).map { Impression(it, now - HOUR_MS, 30_000L) } + Impression(30L, now - 2 * HOUR_MS, 1_500L)
        val (item, reason) = SmartRotator.pick(pool, ExposureMath.aggregate(log, now), ExposureMath.recentIds(log).take(0), null, Random(1))!!
        assertEquals(30L, item.id)
        assertEquals(PickReason.STARVED, reason)
    }

    // ---- (c) newly synced items first ---------------------------------------------------------------

    @Test
    fun newlySyncedItemsAreShownBeforeAnyReShow() {
        val d = Driver(items(1L..50L), startMs = now)
        repeat(120) { d.step() }
        // A sync brings 5 brand-new words (times_shown 0 on the server, nothing in the log).
        d.words = d.words + items(101L..105L, shown = 0)
        val next = (1..5).map { d.step()!! }
        assertEquals((101L..105L).toSet(), next.map { it.id }.toSet())
        assertTrue(next.all { it.reason == PickReason.NEVER_SHOWN })
    }

    @Test
    fun newItemsJumpTheQueueEvenInEquilibrium() {
        // 12 items all read in the last hours: tier 0 is empty.
        val log = (1L..12L).map { Impression(it, now - it * HOUR_MS, 30_000L) }
        val pool = items(1L..12L) + SmartItem(99L, isTip = true, serverTimesShown = 0)
        val p = SmartRotator.next(pool.filter { !it.isTip }, pool.filter { it.isTip }, TipFrequency.EVEN, 0, log, 1L, now, Random(3))!!
        assertEquals(99L, p.id)
        assertEquals(PickReason.NEVER_SHOWN, p.reason)
    }

    @Test
    fun anItemShownOnTheServerButMissingLocallyIsStarvedNotNew() {
        val log = (1L..5L).map { Impression(it, now - 30 * HOUR_MS, 30_000L) }
        val pool = items(1L..5L) + SmartItem(6L, false, serverTimesShown = 3) + SmartItem(7L, false, serverTimesShown = 0)
        val exposure = ExposureMath.aggregate(log, now)
        val (first, reason) = SmartRotator.pick(pool, exposure, emptyList(), null, Random(1))!!
        assertEquals(7L, first.id)
        assertEquals(PickReason.NEVER_SHOWN, reason)
        // Without the new one: 6 was never read locally, so it is older than anything read 30 h ago.
        val (second, r2) = SmartRotator.pick(pool.filter { it.id != 7L }, exposure, emptyList(), null, Random(1))!!
        assertEquals(6L, second.id)
        assertEquals(PickReason.STARVED, r2)
    }

    // ---- (d) anti-repeat ----------------------------------------------------------------------------

    @Test
    fun antiRepeatWindowHoldsForLargeAndSmallPools() {
        for ((size, window) in listOf(60 to 20, 214 to 20, 9 to 3, 4 to 1)) {
            // Everything is only glanced at, so every item stays starved forever: only the window
            // stops an immediate repeat.
            val d = Driver(items(1L..size.toLong()), startMs = now, seed = size)
            repeat(size * 4) { d.step(visibleMs = { 1_000L }) }
            val ids = d.picks.map { it.id }
            ids.windowed(window + 1).forEachIndexed { i, w ->
                assertEquals("pool $size at $i: $w", w.size, w.toSet().size)
            }
            assertEquals(window, SmartRotator.recentWindow(size))
        }
    }

    @Test
    fun twoItemsNeverRepeatBackToBackAndOneItemAlwaysShows() {
        val two = Driver(items(1L..2L), startMs = now)
        repeat(20) { two.step() }
        two.picks.zipWithNext().forEach { (a, b) -> assertNotEquals(a.id, b.id) }
        val one = Driver(items(1L..1L), startMs = now)
        repeat(5) { one.step() }
        assertTrue(one.picks.all { it.id == 1L })
    }

    @Test
    fun theCurrentItemIsNeverPickedAgainWhenThereIsAChoice() {
        // Only item 1 is starved, but it is the current item.
        val log = (2L..5L).map { Impression(it, now - HOUR_MS, 30_000L) }
        val p = SmartRotator.next(items(1L..5L), emptyList(), TipFrequency.EVEN, 0, log, 1L, now, Random(1))!!
        assertNotEquals(1L, p.id)
    }

    // ---- equilibrium --------------------------------------------------------------------------------

    @Test
    fun equilibriumPicksTheLowestDecayedCredit() {
        // All read within 24 h; item 3 was read longest ago (lowest decayed credit), item 4 read twice.
        val log = listOf(
            Impression(1L, now - 2 * HOUR_MS, 30_000L),
            Impression(2L, now - 3 * HOUR_MS, 30_000L),
            Impression(3L, now - 20 * HOUR_MS, 30_000L),
            Impression(4L, now - 1 * HOUR_MS, 30_000L),
            Impression(4L, now - 4 * HOUR_MS, 30_000L),
        )
        val (item, reason) = SmartRotator.pick(items(1L..4L), ExposureMath.aggregate(log, now), emptyList(), null, Random(1))!!
        assertEquals(3L, item.id)
        assertEquals(PickReason.BALANCE, reason)
    }

    @Test
    fun qualityIsAGentleNudge() {
        assertEquals(1.0, SmartRotator.quality(1.0), 1e-9)
        assertEquals(Math.sqrt(2.0), SmartRotator.quality(3.0), 1e-9)
        assertEquals(Math.sqrt(0.5), SmartRotator.quality(0.01), 1e-9)
        assertEquals(1.0, SmartRotator.quality(Double.NaN), 1e-9)
    }

    // ---- (e) kind mix ------------------------------------------------------------------------------

    @Test
    fun fixedCadencesMatchTheOldPattern() {
        for (every in listOf(2, 3, 4, 6)) {
            val d = Driver(items(1L..37L), items(1001L..1072L, isTip = true), every = every, startMs = now)
            repeat(120) { d.step() }
            d.picks.forEachIndexed { i, p -> assertEquals("every=$every item $i", i % every == every - 1, p.isTip) }
        }
    }

    @Test
    fun evenSharesOnePoolSoWordsComeUpInProportion() {
        val d = Driver(items(1L..45L), items(1001L..1169L, isTip = true), every = TipFrequency.EVEN, startMs = now)
        repeat(214) { d.step() }
        val ids = d.picks.map { it.id }
        assertEquals("one pass shows every item once", 214, ids.toSet().size)
        assertEquals(45, d.picks.count { !it.isTip })
    }

    @Test
    fun offShowsWordsOnlyAndNothingWithoutWords() {
        val d = Driver(items(1L..10L), items(1001L..1010L, isTip = true), every = TipFrequency.OFF, startMs = now)
        repeat(30) { d.step() }
        assertTrue(d.picks.none { it.isTip })
        assertNull(SmartRotator.next(emptyList(), items(1001L..1010L, isTip = true), TipFrequency.OFF, 0, emptyList(), null, now, Random(1)))
        assertNull(SmartRotator.next(emptyList(), emptyList(), TipFrequency.EVEN, 0, emptyList(), null, now, Random(1)))
    }

    @Test
    fun missingKindsFallBackLikeTheCycleRotator() {
        // No tips at 1 in 2: words only, and the counter waits at "tip next".
        val d = Driver(items(1L..10L), emptyList(), every = 2, startMs = now)
        repeat(5) { d.step() }
        assertTrue(d.picks.none { it.isTip })
        d.tips = items(1001L..1005L, isTip = true)
        repeat(3) { d.step() }
        assertEquals(listOf(true, false, true), d.picks.takeLast(3).map { it.isTip })
        // No words: tips only.
        val t = Driver(emptyList(), items(1001L..1005L, isTip = true), every = 3, startMs = now)
        repeat(6) { t.step() }
        assertTrue(t.picks.all { it.isTip })
    }

    @Test
    fun withAFixedCadenceEachKindIsBalancedOnItsOwn() {
        val d = Driver(items(1L..10L), items(1001L..1040L, isTip = true), every = 2, startMs = now)
        repeat(80) { d.step() }
        val words = d.picks.filter { !it.isTip }.map { it.id }
        val tips = d.picks.filter { it.isTip }.map { it.id }
        // 40 word slots over 10 words: about 4 each, never more than one apart; 40 tips once each.
        val counts = words.groupingBy { it }.eachCount().values
        assertEquals(10, counts.size)
        assertTrue("word counts $counts", counts.max() - counts.min() <= 1)
        assertEquals(40, tips.toSet().size)
    }

    // ---- determinism -------------------------------------------------------------------------------

    @Test
    fun sameSeedSameSequence() {
        fun run(seed: Int) = Driver(items(1L..45L), items(1001L..1169L, isTip = true), startMs = now, seed = seed)
            .also { d -> repeat(300) { i -> d.step(visibleMs = { if (i % 7 == 0) 1_000L else 25_000L }) } }
            .picks.map { it.id }
        assertEquals(run(11), run(11))
        assertNotEquals(run(11), run(12))
    }
}
