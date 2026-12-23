package com.jaybharti.vocabwall.rotation

import kotlin.math.pow

/**
 * One stint of one item as the visible wallpaper item (see `.kiro/specs/rotation-v2/spec.md`).
 *
 * @property startedAtMs wall-clock epoch ms of the first visible millisecond.
 * @property visibleMs time it was really on screen (engine visible and screen on).
 */
data class Impression(val itemId: Long, val startedAtMs: Long, val visibleMs: Long)

/**
 * What the impression log says about one item.
 *
 * @property credit read credit decayed by age, half-life 24 h: `sum(r(d) * 0.5^(age / 24 h))`.
 * @property reads24 undecayed read credit from impressions that started in the last 24 h.
 * @property shows24 impressions that started in the last 24 h.
 * @property shows impressions anywhere in the log.
 * @property lastReadAtMs start of the latest impression that counted as a read (r > 0), or null.
 * @property lastShownAtMs start of the latest impression, or null.
 */
data class ItemExposure(
    val credit: Double = 0.0,
    val reads24: Double = 0.0,
    val shows24: Int = 0,
    val shows: Int = 0,
    val lastReadAtMs: Long? = null,
    val lastShownAtMs: Long? = null,
)

/** Read credit and per-item aggregation. Pure Kotlin. */
object ExposureMath {
    const val SECOND_MS = 1_000L
    const val HOUR_MS = 3_600_000L
    const val DAY_MS = 86_400_000L

    /** Shorter than this is a glance and earns no credit. */
    const val GLANCE_MS = 2_000L

    /** This long on screen earns one full read. */
    const val FULL_READ_MS = 20_000L

    /** Half-life of read credit. */
    const val HALF_LIFE_MS = DAY_MS

    /** How much history is kept and used. */
    const val LOG_WINDOW_MS = 7 * DAY_MS

    /** `r(d) = 0` for `d < 2 s`, else `min(1, (d - 2 s) / 18 s)`. */
    fun readCredit(visibleMs: Long): Double =
        if (visibleMs < GLANCE_MS) 0.0
        else minOf(1.0, (visibleMs - GLANCE_MS).toDouble() / (FULL_READ_MS - GLANCE_MS))

    /** `0.5^(age / half-life)`; an impression from the future (clock moved back) counts as brand new. */
    fun decay(ageMs: Long): Double = 0.5.pow(ageMs.coerceAtLeast(0L).toDouble() / HALF_LIFE_MS)

    /** Aggregates the impressions of the last [LOG_WINDOW_MS] by item. */
    fun aggregate(log: List<Impression>, nowMs: Long): Map<Long, ItemExposure> {
        val out = HashMap<Long, ItemExposure>()
        for (imp in log) {
            val age = (nowMs - imp.startedAtMs).coerceAtLeast(0L)
            if (age >= LOG_WINDOW_MS) continue
            val r = readCredit(imp.visibleMs)
            val recent = age < DAY_MS
            val e = out[imp.itemId] ?: ItemExposure()
            out[imp.itemId] = ItemExposure(
                credit = e.credit + r * decay(age),
                reads24 = e.reads24 + if (recent) r else 0.0,
                shows24 = e.shows24 + if (recent) 1 else 0,
                shows = e.shows + 1,
                lastReadAtMs = if (r > 0.0) maxOrSelf(e.lastReadAtMs, imp.startedAtMs) else e.lastReadAtMs,
                lastShownAtMs = maxOrSelf(e.lastShownAtMs, imp.startedAtMs),
            )
        }
        return out
    }

    /** Distinct item ids, most recently shown first. */
    fun recentIds(log: List<Impression>): List<Long> =
        log.sortedByDescending { it.startedAtMs }.map { it.itemId }.distinct()

    private fun maxOrSelf(a: Long?, b: Long): Long = if (a == null || b > a) b else a
}
