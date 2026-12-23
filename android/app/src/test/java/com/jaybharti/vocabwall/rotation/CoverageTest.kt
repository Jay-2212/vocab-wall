package com.jaybharti.vocabwall.rotation

import com.jaybharti.vocabwall.rotation.ExposureMath.DAY_MS
import com.jaybharti.vocabwall.rotation.ExposureMath.HOUR_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverageTest {

    private val now = 100 * DAY_MS
    private val ids = (1L..214L).toList()

    /** [perDay] reads of [visibleMs] spread over [days] days before [now]. */
    private fun log(perDay: Int, days: Int, visibleMs: Long = 30_000L): List<Impression> =
        (0 until perDay * days).map { i ->
            val at = now - days * DAY_MS + (i.toLong() * DAY_MS / perDay) + 1
            Impression(ids[i % ids.size], at, visibleMs)
        }

    @Test
    fun readCreditCurve() {
        assertEquals(0.0, ExposureMath.readCredit(0), 0.0)
        assertEquals(0.0, ExposureMath.readCredit(1_000), 0.0)
        assertEquals(0.0, ExposureMath.readCredit(2_000), 0.0)
        assertEquals(0.5, ExposureMath.readCredit(11_000), 1e-9)
        assertEquals(1.0, ExposureMath.readCredit(20_000), 1e-9)
        assertEquals(1.0, ExposureMath.readCredit(600_000), 1e-9)
    }

    @Test
    fun decayHalvesEveryDay() {
        assertEquals(1.0, ExposureMath.decay(0), 1e-9)
        assertEquals(0.5, ExposureMath.decay(DAY_MS), 1e-9)
        assertEquals(0.25, ExposureMath.decay(2 * DAY_MS), 1e-9)
        assertEquals(1.0, ExposureMath.decay(-HOUR_MS), 1e-9)
    }

    @Test
    fun aWeekAtSixtyReadsADayGivesAPassOfAbout3Point6Days() {
        val c = CoverageMath.compute(ids, log(perDay = 60, days = 7), now)
        assertEquals(214, c.active)
        assertEquals(60.0, c.readsPerDay!!, 0.5)
        assertEquals(214.0 / 60.0, c.passDays!!, 0.05)
        assertEquals(60, c.readIn24h)
        assertFalse(c.dailyGuarantee)
    }

    @Test
    fun aSmallPoolIsCoveredDaily() {
        val small = (1L..30L).toList()
        val l = (0 until 120).map { i -> Impression(small[i % 30], now - 2 * DAY_MS + i * (DAY_MS / 60), 25_000L) }
        val c = CoverageMath.compute(small, l, now)
        assertEquals(60.0, c.readsPerDay!!, 0.6)
        assertEquals(0.5, c.passDays!!, 0.01)
        assertTrue(c.dailyGuarantee)
        assertEquals(30, c.readIn24h)
    }

    @Test
    fun aShortFirstSessionCountsAsAtLeastOneDay() {
        // 10 reads in the first 3 hours: 10 per day, not 80.
        val l = (0 until 10).map { i -> Impression(ids[i], now - 3 * HOUR_MS + i * 60_000L, 30_000L) }
        val c = CoverageMath.compute(ids, l, now)
        assertEquals(10.0, c.readsPerDay!!, 1e-9)
        assertEquals(21.4, c.passDays!!, 1e-9)
    }

    @Test
    fun glancesAreNotReadsAndOldHistoryIsIgnored() {
        val glances = (0 until 50).map { i -> Impression(ids[i], now - HOUR_MS + i, 1_000L) }
        val ancient = (0 until 50).map { i -> Impression(ids[i], now - 8 * DAY_MS, 30_000L) }
        val c = CoverageMath.compute(ids, glances + ancient, now)
        assertEquals(0, c.readIn24h)
        assertNull(c.readsPerDay)
        assertNull(c.passDays)
        assertFalse(c.dailyGuarantee)
    }

    @Test
    fun readsOfItemsNoLongerActiveStillMeasureTheRateButNotCoverage() {
        val l = (0 until 20).map { i -> Impression(1000L + i, now - HOUR_MS, 30_000L) }
        val c = CoverageMath.compute(listOf(1L, 2L), l, now)
        assertEquals(0, c.readIn24h)
        assertEquals(20.0, c.readsPerDay!!, 1e-9)
        assertEquals(0.1, c.passDays!!, 1e-9)
    }

    @Test
    fun emptyPool() {
        val c = CoverageMath.compute(emptyList(), log(60, 1), now)
        assertEquals(0, c.active)
        assertNull(c.passDays)
    }
}
