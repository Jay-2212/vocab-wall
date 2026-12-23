package com.jaybharti.vocabwall.rotation

/**
 * How well the rotation is covering the active pool.
 *
 * @property active items in rotation.
 * @property readIn24h active items with a read (more than a glance) in the last 24 h.
 * @property readsPerDay measured impressions per day that counted as a read; null without data.
 * @property passDays days one full pass of the pool takes at that rate; null without data.
 */
data class Coverage(
    val active: Int,
    val readIn24h: Int,
    val readsPerDay: Double?,
    val passDays: Double?,
) {
    /** True when the measured rate reads every item at least once a day. */
    val dailyGuarantee: Boolean get() = passDays != null && passDays <= 1.0
}

object CoverageMath {

    /**
     * Rate = reads in the log / log span in days, with the span clamped to 1..7 days so a short first
     * session cannot overstate it. Pass = active / rate.
     */
    fun compute(activeIds: Collection<Long>, log: List<Impression>, nowMs: Long): Coverage {
        val ids = activeIds.toSet()
        val window = log.filter { (nowMs - it.startedAtMs).coerceAtLeast(0L) < ExposureMath.LOG_WINDOW_MS }
        val exposure = ExposureMath.aggregate(window, nowMs)
        val readIn24h = ids.count { (exposure[it]?.reads24 ?: 0.0) > 0.0 }

        val reads = window.count { ExposureMath.readCredit(it.visibleMs) > 0.0 }
        if (reads == 0) return Coverage(ids.size, readIn24h, null, null)
        val earliest = window.minOf { it.startedAtMs }
        val spanDays = ((nowMs - earliest).coerceAtLeast(0L).toDouble() / ExposureMath.DAY_MS).coerceIn(1.0, 7.0)
        val perDay = reads / spanDays
        val passDays = if (ids.isEmpty()) null else ids.size / perDay
        return Coverage(ids.size, readIn24h, perDay, passDays)
    }
}
