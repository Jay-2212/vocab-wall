package com.jaybharti.vocabwall.rotation

import kotlin.math.sqrt
import kotlin.random.Random

/**
 * An active (not known) word or tip as the smart rotation sees it.
 *
 * @property score server score (higher = slightly more often in equilibrium).
 * @property serverTimesShown `times_shown` from the server: tells "never shown on any phone, ever"
 *   apart from "not in the local 7-day log".
 */
data class SmartItem(
    val id: Long,
    val isTip: Boolean,
    val score: Double = 1.0,
    val serverTimesShown: Int = 0,
)

/** Why an item was picked. */
enum class PickReason {
    /** Never shown anywhere. */
    NEVER_SHOWN,

    /** No read in the last 24 h (never read, only glanced at, or read more than 24 h ago). */
    STARVED,

    /** Everyone was read in the last 24 h: lowest decayed credit. */
    BALANCE,
}

/** The item chosen by [SmartRotator], and the tip counter to save. */
data class SmartPick(val id: Long, val isTip: Boolean, val sinceTip: Int, val reason: PickReason)

/**
 * Exposure-aware rotation (`.kiro/specs/rotation-v2/spec.md`). Pure Kotlin, no Android deps, and
 * deterministic for a given input and seeded [Random].
 *
 * 1. Pool: Even = words and tips together; 1 in N = the kind chosen by [TipCadence], then that kind;
 *    Off = words only.
 * 2. Anti-repeat: skip the current item and the last `min(20, pool / 3)` items shown.
 * 3. Starved first (no read in 24 h): never-shown items, then the item read longest ago.
 * 4. Otherwise: lowest decayed read credit divided by quality, weighted random among near-ties.
 */
object SmartRotator {

    const val MAX_RECENT = 20

    /** Last-read times in the same slot count as a tie, broken at random. */
    const val READ_BUCKET_MS = 2 * ExposureMath.HOUR_MS

    /**
     * Equilibrium keys within this much of the lowest are near-ties (0.1 of a read: for a single read,
     * about 3.5 h of decay).
     */
    const val NEAR_TIE = 0.1

    fun next(
        words: List<SmartItem>,
        tips: List<SmartItem>,
        tipsEvery: Int,
        sinceTip: Int,
        log: List<Impression>,
        currentId: Long?,
        nowMs: Long,
        random: Random,
    ): SmartPick? {
        val every = TipFrequency.sanitize(tipsEvery)
        val tipsEnabled = every != TipFrequency.OFF && tips.isNotEmpty()
        val exposure = ExposureMath.aggregate(log, nowMs)
        val recent = ExposureMath.recentIds(log)

        fun pickFrom(pool: List<SmartItem>) = pick(pool, exposure, recent, currentId, random)

        if (every == TipFrequency.EVEN) {
            val pool = if (tipsEnabled) words + tips else words
            val (item, reason) = pickFrom(pool) ?: return null
            return SmartPick(item.id, item.isTip, sinceTip = 0, reason = reason)
        }

        val wantTip = when {
            !tipsEnabled -> false
            words.isEmpty() -> true
            else -> TipCadence.tipDue(every, sinceTip)
        }
        if (wantTip) {
            pickFrom(tips)?.let { (item, reason) -> return SmartPick(item.id, isTip = true, sinceTip = 0, reason = reason) }
        }
        val (item, reason) = pickFrom(words) ?: return null
        return SmartPick(item.id, isTip = false, sinceTip = TipCadence.sinceAfterWord(every, sinceTip, tipsEnabled), reason = reason)
    }

    /** `sqrt(clamp(score, 0.5, 2))`: at most a 2:1 preference. NaN counts as 1. */
    fun quality(score: Double): Double = if (score.isNaN()) 1.0 else sqrt(score.coerceIn(0.5, 2.0))

    /** Anti-repeat window for a pool of [poolSize] items. */
    fun recentWindow(poolSize: Int): Int = minOf(MAX_RECENT, poolSize / 3)

    /** Steps 2-4 inside one pool. Null only for an empty pool. */
    fun pick(
        pool: List<SmartItem>,
        exposure: Map<Long, ItemExposure>,
        recentIds: List<Long>,
        currentId: Long?,
        random: Random,
    ): Pair<SmartItem, PickReason>? {
        val items = pool.distinctBy { it.id }
        if (items.isEmpty()) return null
        val ids = items.mapTo(HashSet()) { it.id }

        // Anti-repeat: current item and the last K shown from this pool, relaxed if nothing is left.
        val window = recentIds.filter { it in ids }.take(recentWindow(items.size)).toHashSet()
        if (currentId != null) window.add(currentId)
        val candidates = items.filter { it.id !in window }
            .ifEmpty { items.filter { it.id != currentId } }
            .ifEmpty { items }

        fun exp(item: SmartItem) = exposure[item.id] ?: ItemExposure()

        // Tier 0: starved.
        val starved = candidates.filter { exp(it).reads24 <= 0.0 }
        if (starved.isNotEmpty()) {
            val never = starved.filter { it.serverTimesShown <= 0 && exp(it).shows == 0 }
            if (never.isNotEmpty()) return weightedPick(never, random) to PickReason.NEVER_SHOWN
            val bucketOf = starved.associate { it.id to (exp(it).lastReadAtMs?.let { t -> Math.floorDiv(t, READ_BUCKET_MS) } ?: Long.MIN_VALUE) }
            val oldest = bucketOf.values.min()
            return weightedPick(starved.filter { bucketOf[it.id] == oldest }, random) to PickReason.STARVED
        }

        // Equilibrium: lowest credit per unit of quality, random among near-ties.
        val keys = candidates.associate { it.id to exp(it).credit / quality(it.score) }
        val lowest = keys.values.min()
        val near = candidates.filter { keys[it.id]!! <= lowest + NEAR_TIE }
        return weightedPick(near, random) to PickReason.BALANCE
    }

    private fun weightedPick(items: List<SmartItem>, random: Random): SmartItem {
        if (items.size == 1) return items[0]
        val total = items.sumOf { quality(it.score) }
        var r = random.nextDouble() * total
        for (item in items) {
            r -= quality(item.score)
            if (r < 0.0) return item
        }
        return items.last()
    }
}
