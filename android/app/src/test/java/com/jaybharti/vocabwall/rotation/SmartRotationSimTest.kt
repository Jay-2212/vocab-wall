package com.jaybharti.vocabwall.rotation

import com.jaybharti.vocabwall.rotation.ExposureMath.DAY_MS
import com.jaybharti.vocabwall.rotation.ExposureMath.HOUR_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Day-long simulations of the real pool with realistic phone use: about 60 wakes a day between 07:00
 * and 23:00, each showing the wallpaper for 5-60 s, and some 1 s glances. Pure JVM.
 */
class SmartRotationSimTest {

    private companion object {
        const val START = 400 * DAY_MS // midnight
        const val WAKE_START = 7 * HOUR_MS
        const val WAKE_END = 23 * HOUR_MS
    }

    /** The pool on 2026-12-23: 45 words shown ~5-35 times before, 169 tips shown 1-9 times. */
    private val words = (1L..45L).map { SmartItem(it, isTip = false, score = 0.4 + it / 45.0, serverTimesShown = 5 + (it % 31).toInt()) }
    private val tips = (1001L..1169L).map { SmartItem(it, isTip = true, score = 1.5, serverTimesShown = 1 + (it % 9).toInt()) }

    private class Sim(
        val words: List<SmartItem>,
        val tips: List<SmartItem>,
        val every: Int = TipFrequency.EVEN,
        seed: Int,
        val glanceRate: Double = 0.15,
    ) {
        private val pickRandom = Random(seed)
        private val userRandom = Random(seed * 31 + 7)
        val log = ArrayList<Impression>()
        var current: Long? = null
        var sinceTip = 0
        var glances = 0

        /** Items that could be picked right now (pool minus the anti-repeat window), mirroring [SmartRotator.pick]. */
        fun eligible(pool: List<SmartItem>): List<SmartItem> {
            val window = ExposureMath.recentIds(log).filter { id -> pool.any { it.id == id } }
                .take(SmartRotator.recentWindow(pool.size)).toMutableSet()
            current?.let { window.add(it) }
            return pool.filter { it.id !in window }
        }

        /** One wake at [now]: rotate, then the user looks for a while. [check] sees the state before the pick. */
        fun wake(now: Long, check: (Map<Long, ItemExposure>, SmartPick) -> Unit = { _, _ -> }): SmartPick {
            val before = ExposureMath.aggregate(log, now)
            val p = SmartRotator.next(words, tips, every, sinceTip, log, current, now, pickRandom)!!
            check(before, p)
            sinceTip = p.sinceTip
            current = p.id
            val glance = userRandom.nextDouble() < glanceRate
            if (glance) glances++
            val visible = if (glance) 1_000L else 5_000L + userRandom.nextLong(55_001L)
            log += Impression(p.id, now, visible)
            return p
        }

        /** Wake times for [days] days, [perDay] a day, jittered within the waking hours. */
        fun wakeTimes(days: Int, perDay: Int): List<Long> = (0 until days).flatMap { day ->
            val slot = (WAKE_END - WAKE_START) / perDay
            (0 until perDay).map { i -> START + day * DAY_MS + WAKE_START + i * slot + userRandom.nextLong(slot / 2) }
        }
    }

    private fun readCounts(log: List<Impression>): Map<Long, Int> =
        log.filter { ExposureMath.readCredit(it.visibleMs) > 0.0 }.groupingBy { it.itemId }.eachCount()

    /** Longest time between two reads of the same item (including from the first wake to its first read). */
    private fun maxReadGap(log: List<Impression>, ids: List<Long>): Long {
        val first = log.minOf { it.startedAtMs }
        return ids.maxOf { id ->
            val times = listOf(first) + log.filter { it.itemId == id && ExposureMath.readCredit(it.visibleMs) > 0.0 }.map { it.startedAtMs }
            times.zipWithNext { a, b -> b - a }.maxOrNull() ?: Long.MAX_VALUE
        }
    }

    private fun readIds(log: List<Impression>, from: Long = Long.MIN_VALUE, until: Long = Long.MAX_VALUE): Set<Long> =
        log.filter { it.startedAtMs in from until until && ExposureMath.readCredit(it.visibleMs) > 0.0 }.map { it.itemId }.toSet()

    // ---- (a) the real pool, one day and several days ----------------------------------------------

    @Test
    fun oneDayOfTheRealPoolNeverRepeatsAReadItemWhileOthersAreStarved() {
        for (seed in 1..5) {
            val sim = Sim(words, tips, seed = seed)
            val pool = words + tips
            sim.wakeTimes(days = 1, perDay = 60).forEach { now ->
                sim.wake(now) { exposure, pick ->
                    val starvedEligible = sim.eligible(pool).filter { (exposure[it.id]?.reads24 ?: 0.0) <= 0.0 }
                    if (starvedEligible.isNotEmpty()) {
                        assertTrue(
                            "seed $seed: picked ${pick.id}, read in the last 24 h, while ${starvedEligible.size} were starved",
                            (exposure[pick.id]?.reads24 ?: 0.0) <= 0.0,
                        )
                    }
                }
            }
            // 214 items and ~60 wakes: nothing is read twice in the day, words included.
            val readsPerItem = sim.log.filter { ExposureMath.readCredit(it.visibleMs) > 0.0 }.groupingBy { it.itemId }.eachCount()
            assertTrue("seed $seed: ${readsPerItem.filterValues { it > 1 }}", readsPerItem.values.all { it == 1 })
            // Words get their share of the day, not one card in two.
            val wordShows = sim.log.count { it.itemId < 1000L }
            assertTrue("seed $seed: $wordShows word shows", wordShows in 5..25)
        }
    }

    @Test
    fun withoutGlancesTheFirstPassReadsEveryItemInExactly214Wakes() {
        for (seed in 1..5) {
            val sim = Sim(words, tips, seed = seed, glanceRate = 0.0)
            sim.wakeTimes(days = 4, perDay = 60).take(214).forEach { sim.wake(it) }
            assertEquals("seed $seed", (words + tips).map { it.id }.toSet(), readIds(sim.log))
        }
    }

    @Test
    fun everyItemIsReadOnceRotationsAllowAndThePassesKeepGoing() {
        for (seed in 1..5) {
            val sim = Sim(words, tips, seed = seed)
            val all = (words + tips).map { it.id }.toSet()
            val wakes = sim.wakeTimes(days = 10, perDay = 60)
            var fullAt = -1
            wakes.forEachIndexed { i, now ->
                sim.wake(now)
                if (fullAt < 0 && readIds(sim.log) == all) fullAt = i + 1
            }
            // One pass needs 214 reads plus one extra wake per glance. A glanced item also sits out the
            // anti-repeat window, which can cost a few more wakes at the very end of the pass.
            val glancesBefore = sim.log.take(fullAt).count { ExposureMath.readCredit(it.visibleMs) <= 0.0 }
            assertTrue("seed $seed: full pass after $fullAt wakes ($glancesBefore glances)", fullAt in 214..(214 + glancesBefore + 3 * 21))

            // Later passes: every item is read again within any later stretch of 1.25 passes (glances
            // vary from pass to pass, so allow a quarter extra).
            val pass = fullAt * 5 / 4
            val times = sim.log.map { it.startedAtMs }
            for (startIdx in fullAt until wakes.size - pass step 60) {
                val ids = readIds(sim.log, times[startIdx], times[startIdx + pass])
                assertEquals("seed $seed window from wake $startIdx", all, ids)
            }

            // The old complaint: no word piles up. Over 10 days every item is read 2 or 3 times
            // (before 0.3.0 a word came round ~4x per pass of the tips).
            val reads = readCounts(sim.log)
            assertEquals(all, reads.keys)
            assertTrue("seed $seed reads ${reads.values.min()}..${reads.values.max()}", reads.values.max() - reads.values.min() <= 1)
        }
    }

    // ---- equilibrium: a pool that one day can cover ------------------------------------------------

    @Test
    fun aPoolThatFitsInADayIsReadEveryDayAndStaysBalanced() {
        val small = (1L..40L).map { SmartItem(it, isTip = it > 30, score = 1.0, serverTimesShown = 3) }
        val ids = small.map { it.id }
        for (seed in 1..5) {
            // Every wake looked at properly: every item is read every day, at most ~24 h apart.
            val sim = Sim(small.filter { !it.isTip }, small.filter { it.isTip }, seed = seed, glanceRate = 0.0)
            sim.wakeTimes(days = 6, perDay = 60).forEach { sim.wake(it) }
            for (day in 0 until 6) {
                val from = START + day * DAY_MS
                assertEquals("seed $seed day $day", 40, readIds(sim.log, from, from + DAY_MS).size)
            }
            assertTrue("seed $seed max gap ${maxReadGap(sim.log, ids) / HOUR_MS} h", maxReadGap(sim.log, ids) <= 25 * HOUR_MS)
            val reads = readCounts(sim.log)
            assertTrue("seed $seed reads ${reads.values.min()}..${reads.values.max()}", reads.values.max() - reads.values.min() <= 3)
            assertTrue(CoverageMath.compute(ids, sim.log, START + 6 * DAY_MS).dailyGuarantee)
        }
        for (seed in 1..5) {
            // 15% glances: a glanced item waits out the anti-repeat window, so a few slip past midnight,
            // but nothing goes unread for two days and coverage still holds.
            val sim = Sim(small.filter { !it.isTip }, small.filter { it.isTip }, seed = seed)
            sim.wakeTimes(days = 6, perDay = 60).forEach { sim.wake(it) }
            for (day in 0 until 6) {
                val from = START + day * DAY_MS
                assertTrue("seed $seed day $day", readIds(sim.log, from, from + DAY_MS).size >= 37)
            }
            assertTrue("seed $seed max gap ${maxReadGap(sim.log, ids) / HOUR_MS} h", maxReadGap(sim.log, ids) <= 40 * HOUR_MS)
            assertTrue(CoverageMath.compute(ids, sim.log, START + 6 * DAY_MS).dailyGuarantee)
        }
    }

    @Test
    fun coverageOfTheRealPoolReportsTheMultiDayPass() {
        val sim = Sim(words, tips, seed = 3)
        sim.wakeTimes(days = 7, perDay = 60).forEach { sim.wake(it) }
        val c = CoverageMath.compute((words + tips).map { it.id }, sim.log, START + 7 * DAY_MS)
        // ~51 reads a day (60 wakes, 15% glances): a pass takes a bit over 4 days.
        assertTrue("reads/day ${c.readsPerDay}", c.readsPerDay!! in 45.0..56.0)
        assertTrue("pass ${c.passDays}", c.passDays!! in 3.8..4.8)
        assertTrue("read in 24 h ${c.readIn24h}", c.readIn24h in 40..60)
    }

    @Test
    fun oneInTwoStillAlternatesAndBalancesWithinEachKind() {
        val sim = Sim(words, tips, every = 2, seed = 4)
        sim.wakeTimes(days = 4, perDay = 60).forEach { sim.wake(it) }
        val kinds = sim.log.map { it.itemId >= 1000L }
        kinds.forEachIndexed { i, isTip -> assertEquals("item $i", i % 2 == 1, isTip) }
        // 120 word slots over 45 words: every word read, none more than 2 reads ahead of another.
        val wordReads = readCounts(sim.log.filter { it.itemId < 1000L })
        assertEquals(45, wordReads.size)
        assertTrue("word reads ${wordReads.values.min()}..${wordReads.values.max()}", wordReads.values.max() - wordReads.values.min() <= 2)
    }
}
