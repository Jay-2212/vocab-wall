package com.jaybharti.vocabwall.rotation

/**
 * The state of one impression as it should be stored. [key] identifies the row, so writing the
 * same impression again is an update, never a second row.
 */
data class ImpressionSnapshot(
    val key: String,
    val itemId: Long,
    val startedAtMs: Long,
    val visibleMs: Long,
    val ended: Boolean,
)

/**
 * Measures how long the current wallpaper item is really on screen. Pure Kotlin; one instance per
 * process, shared by every wallpaper engine.
 *
 * Time counts while all of these hold: an item is current, at least one registered (non-preview)
 * engine is visible, and the screen is interactive. Engines are a union, so a home and a
 * lock-screen engine that are both visible count the time once.
 *
 * Every method returns the snapshot to persist, or null when nothing needs writing. A snapshot is
 * returned when counting pauses (visibility false, screen off) and, with `ended = true`, when the
 * item is replaced. Impressions with no visible time are never returned: the item was not seen.
 *
 * @param elapsedMs monotonic clock (SystemClock.elapsedRealtime on Android).
 * @param wallMs wall clock (System.currentTimeMillis), used only for the start time.
 * @param newKey unique row key for a new impression.
 */
class ImpressionTracker(
    private val elapsedMs: () -> Long,
    private val wallMs: () -> Long,
    private val newKey: () -> String,
    interactive: Boolean = true,
) {
    private val visibleEngines = HashSet<Any>()
    private var interactive = interactive

    private var itemId: Long? = null
    private var key: String? = null
    private var startedAtMs = 0L
    private var accumulatedMs = 0L
    private var countingSince: Long? = null

    @Synchronized
    fun setEngineVisible(engine: Any, visible: Boolean): ImpressionSnapshot? {
        val changed = if (visible) visibleEngines.add(engine) else visibleEngines.remove(engine)
        return if (changed) update() else null
    }

    @Synchronized
    fun setInteractive(on: Boolean): ImpressionSnapshot? {
        if (interactive == on) return null
        interactive = on
        return update()
    }

    /** Makes [id] the current item. Returns the ended impression of the previous item, if it was seen. */
    @Synchronized
    fun setItem(id: Long?): ImpressionSnapshot? {
        if (id == itemId) return null
        pause()
        val ended = snapshot(ended = true)
        itemId = id
        key = null
        startedAtMs = 0L
        accumulatedMs = 0L
        update()
        return ended
    }

    /** The open impression as it stands now (not ended), or null when nothing has been seen yet. */
    @Synchronized
    fun current(): ImpressionSnapshot? = snapshot(ended = false)

    @Synchronized
    fun currentItemId(): Long? = itemId

    @Synchronized
    fun isCounting(): Boolean = countingSince != null

    private fun shouldCount(): Boolean = itemId != null && interactive && visibleEngines.isNotEmpty()

    /** Starts or pauses counting to match the state. Returns a snapshot when counting paused. */
    private fun update(): ImpressionSnapshot? {
        val should = shouldCount()
        if (should && countingSince == null) {
            countingSince = elapsedMs()
            if (key == null) {
                key = newKey()
                startedAtMs = wallMs()
            }
            return null
        }
        if (!should && countingSince != null) {
            pause()
            return snapshot(ended = false)
        }
        return null
    }

    private fun pause() {
        val since = countingSince ?: return
        accumulatedMs += (elapsedMs() - since).coerceAtLeast(0L)
        countingSince = null
    }

    private fun snapshot(ended: Boolean): ImpressionSnapshot? {
        val k = key ?: return null
        val id = itemId ?: return null
        val live = countingSince?.let { (elapsedMs() - it).coerceAtLeast(0L) } ?: 0L
        val visible = accumulatedMs + live
        if (visible <= 0L) return null
        return ImpressionSnapshot(k, id, startedAtMs, visible, ended)
    }
}
