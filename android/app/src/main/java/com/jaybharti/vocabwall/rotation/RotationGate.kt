package com.jaybharti.vocabwall.rotation

/** What asked the wallpaper to show a new item. */
enum class RotationTrigger {
    /** Screen on / unlock. */
    SCREEN,

    /** Interval elapsed (timer tick, or the wallpaper became visible after the interval). */
    TIMER,

    /** Explicit request from the app ("next word", "Mark current word known"). */
    REQUEST,

    /** The current item is known, deleted, or there is none yet. */
    REPLACE,
}

/**
 * Decides whether a rotation trigger may rotate right now. Pure Kotlin so the debounce rules are
 * unit-testable. The wallpaper engine calls this under its process-wide rotation lock, with
 * `lastRotationAtMs` read from settings, so a home engine, a lock-screen engine and the app all
 * share one clock.
 */
object RotationGate {
    /**
     * Screen-on and unlock are one wake: ACTION_SCREEN_ON fires at the lock screen and
     * ACTION_USER_PRESENT fires when the user unlocks, typically 2 to 60 s later (bounded by the screen
     * timeout, after which a new SCREEN_ON starts a new wake). A 4 s window let the second broadcast
     * rotate again, so every wake used two items.
     */
    const val SCREEN_DEBOUNCE_MS = 120_000L
    const val REQUEST_DEBOUNCE_MS = 1_000L
    const val TIMER_SLACK_MS = 1_000L

    /**
     * @param currentId the id currently stored as shown.
     * @param replacingId the id the caller wants to rotate away from. [RotationTrigger.REQUEST] and
     *   [RotationTrigger.REPLACE] are dropped when something else is already showing.
     */
    fun allows(
        trigger: RotationTrigger,
        nowMs: Long,
        lastRotationAtMs: Long,
        intervalMs: Long,
        currentId: Long?,
        replacingId: Long?,
    ): Boolean {
        val since = nowMs - lastRotationAtMs
        fun recent(windowMs: Long) = since in 0L until windowMs
        return when (trigger) {
            RotationTrigger.SCREEN -> !recent(SCREEN_DEBOUNCE_MS)
            RotationTrigger.TIMER -> !recent(intervalMs - TIMER_SLACK_MS)
            RotationTrigger.REQUEST -> currentId == replacingId && !recent(REQUEST_DEBOUNCE_MS)
            RotationTrigger.REPLACE -> currentId == replacingId
        }
    }
}
