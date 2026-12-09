package com.jaybharti.vocabwall.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import com.jaybharti.vocabwall.AppGraph
import com.jaybharti.vocabwall.appGraph
import com.jaybharti.vocabwall.data.WordEntity
import com.jaybharti.vocabwall.data.isTip
import com.jaybharti.vocabwall.render.RenderWord
import com.jaybharti.vocabwall.render.Typefaces
import com.jaybharti.vocabwall.render.WallpaperRenderer
import com.jaybharti.vocabwall.render.toRenderWord
import com.jaybharti.vocabwall.rotation.CandidateWord
import com.jaybharti.vocabwall.rotation.ItemRotator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * Vocab Wall live wallpaper.
 *
 * Battery rules (design.md): draws only on visibility/surface changes, rotations, settings/word
 * changes and during the 600 ms fade. No continuous animation, no offset parallax.
 *
 * Every engine displays `settings.currentWordId`; rotations update it under a process-wide lock,
 * so a home and a lock-screen engine (or a preview) stay in sync and rotate only once per event.
 */
class VocabWallpaperService : WallpaperService() {

    private val renderer: WallpaperRenderer by lazy { WallpaperRenderer(Typefaces.get(applicationContext)) }

    override fun onCreateEngine(): Engine = VocabEngine()

    private enum class Trigger {
        /** Screen on / unlock: 4 s debounce. */
        SCREEN,

        /** Interval elapsed (timer tick or became visible after the interval). */
        TIMER,

        /** Explicit request from the app ("Mark current word known", "next word"). */
        REQUEST,

        /** The current word is known, deleted, or there is none yet. */
        REPLACE,
    }

    private class Rotation(val id: Long, val word: RenderWord)

    private inner class VocabEngine : Engine() {

        private val graph: AppGraph by lazy { applicationContext.appGraph }
        private val mainHandler = Handler(Looper.getMainLooper())
        private val scope = CoroutineScope(
            SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e ->
                // Never let a background failure crash the wallpaper (the system would reset it).
                Log.w(TAG, "engine task failed: ${e.javaClass.simpleName}")
            }
        )

        // All state below is touched on the main thread only.
        private var visible = false
        private var hasSurface = false
        private var surfaceWidth = 0
        private var surfaceHeight = 0
        private var fontScale = 1f
        private var intervalMinutes = 10

        private var hasShown = false
        private var shownId: Long? = null
        private var shownWord: RenderWord? = null

        private var wordsLoaded = false
        private var wordsById: Map<Long, WordEntity> = emptyMap()

        private var receiverRegistered = false
        private var hardwareCanvasFailed = false

        // Fade state
        private var fading = false
        private var fadeStart = 0L
        private var fadeFrom: RenderWord? = null

        private val tick = Runnable { onTick() }
        private val fadeFrame = Runnable { stepFade() }

        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> rotate(Trigger.SCREEN)
                }
            }
        }

        // -----------------------------------------------------------------------------------------
        // Lifecycle
        // -----------------------------------------------------------------------------------------

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(false)
            setOffsetNotificationsEnabled(false)

            val settings = graph.settings
            val s = settings.current()
            fontScale = s.fontScale
            intervalMinutes = s.intervalMinutes

            if (!isPreview) {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                }
                // Protected system broadcasts; the exported flag is required to receive them.
                ContextCompat.registerReceiver(
                    this@VocabWallpaperService, screenReceiver, filter, ContextCompat.RECEIVER_EXPORTED,
                )
                receiverRegistered = true
                scope.launch {
                    settings.rotateRequests.collect { rotate(Trigger.REQUEST, currentIdSetting()) }
                }
            }
            scope.launch { settings.changes.collect { applySettings() } }
            scope.launch {
                graph.repository.observeAll().collect { list ->
                    wordsById = list.associateBy { it.id }
                    wordsLoaded = true
                    resolveCurrent()
                }
            }
        }

        override fun onDestroy() {
            scope.cancel()
            mainHandler.removeCallbacks(tick)
            mainHandler.removeCallbacks(fadeFrame)
            fading = false
            if (receiverRegistered) {
                try {
                    unregisterReceiver(screenReceiver)
                } catch (e: IllegalArgumentException) {
                }
                receiverRegistered = false
            }
            super.onDestroy()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                drawCurrent()
                if (!isPreview) {
                    val elapsed = System.currentTimeMillis() - graph.settings.lastRotationAt
                    if (elapsed < 0 || elapsed >= intervalMs()) rotate(Trigger.TIMER) else scheduleTimer()
                }
            } else {
                mainHandler.removeCallbacks(tick)
                stopFade()
            }
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            hasSurface = true
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            hasSurface = true
            surfaceWidth = width
            surfaceHeight = height
            drawCurrent()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            drawCurrent()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            hasSurface = false
            stopFade()
            super.onSurfaceDestroyed(holder)
        }

        /** No parallax: offsets are ignored. */
        override fun onOffsetsChanged(
            xOffset: Float, yOffset: Float, xOffsetStep: Float, yOffsetStep: Float, xPixelOffset: Int, yPixelOffset: Int,
        ) = Unit

        // -----------------------------------------------------------------------------------------
        // Settings and words
        // -----------------------------------------------------------------------------------------

        /** Current word id from settings; negative ids (a "none" sentinel) are treated as null. */
        private fun currentIdSetting(): Long? {
            val id: Long? = graph.settings.current().currentWordId
            return id?.takeIf { it >= 0L }
        }

        private fun applySettings() {
            val s = graph.settings.current()
            var redraw = false
            if (s.fontScale != fontScale) {
                fontScale = s.fontScale
                redraw = true
            }
            if (s.intervalMinutes != intervalMinutes) {
                intervalMinutes = s.intervalMinutes
                scheduleTimer()
            }
            if (wordsLoaded && (!hasShown || currentIdSetting() != shownId)) {
                resolveCurrent()
            } else if (redraw) {
                drawCurrent()
            }
        }

        /** Shows the word in `currentWordId`, or replaces it when it is known, deleted or missing. */
        private fun resolveCurrent() {
            if (!wordsLoaded) return
            val id = currentIdSetting()
            val entity = id?.let { wordsById[it] }
            if (entity != null && !entity.isKnownNow()) {
                present(entity.id, entity.toRenderWord())
                return
            }
            val firstActive = wordsById.values.firstOrNull { !it.isKnownNow() }
            if (isPreview) {
                // Previews never rotate; show something meaningful.
                val shown = entity ?: firstActive
                present(shown?.id, shown?.toRenderWord())
                return
            }
            if (firstActive != null) {
                // Keep showing the old word (if any) until the replacement is chosen.
                if (entity != null) present(entity.id, entity.toRenderWord())
                rotate(Trigger.REPLACE, id)
            } else {
                // Nothing active: keep a known word on screen rather than the "connect" empty state.
                present(entity?.id, entity?.toRenderWord())
            }
        }

        // -----------------------------------------------------------------------------------------
        // Rotation
        // -----------------------------------------------------------------------------------------

        private fun intervalMs(): Long = intervalMinutes.coerceIn(5, 120) * 60_000L

        private fun scheduleTimer() {
            mainHandler.removeCallbacks(tick)
            if (isPreview || !visible) return
            val interval = intervalMs()
            val elapsed = System.currentTimeMillis() - graph.settings.lastRotationAt
            val delay = (interval - elapsed).coerceIn(MIN_TIMER_DELAY_MS, interval)
            mainHandler.postDelayed(tick, delay)
        }

        private fun onTick() {
            if (!visible || isPreview) return
            rotate(Trigger.TIMER)
        }

        private fun rotate(trigger: Trigger, replacingId: Long? = null) {
            if (isPreview) return
            val interval = intervalMs()
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    rotationLock.withLock { rotateLocked(trigger, replacingId, interval) }
                }
                if (result != null) {
                    present(result.id, result.word)
                    markShown(result.id)
                }
                scheduleTimer()
            }
        }

        /** Runs on IO under [rotationLock]. Returns null when this trigger should not rotate. */
        private suspend fun rotateLocked(trigger: Trigger, replacingId: Long?, interval: Long): Rotation? {
            val settings = graph.settings
            val now = System.currentTimeMillis()
            val since = now - settings.lastRotationAt
            val recent = { window: Long -> since in 0L until window }
            when (trigger) {
                Trigger.SCREEN -> if (recent(SCREEN_DEBOUNCE_MS)) return null
                Trigger.TIMER -> if (recent(interval - TIMER_SLACK_MS)) return null
                Trigger.REQUEST ->
                    if (currentIdSetting() != replacingId || recent(REQUEST_DEBOUNCE_MS)) return null
                Trigger.REPLACE -> if (currentIdSetting() != replacingId) return null
            }

            val active = graph.repository.activeWords()
            if (active.isEmpty()) return null
            val (tipRows, wordRows) = active.partition { it.isTip }
            val (pick, nextState) = ItemRotator.next(
                words = wordRows.map { CandidateWord(it.id, it.score) },
                tips = tipRows.map { CandidateWord(it.id, it.score) },
                tipsEvery = settings.current().tipsEvery,
                state = settings.loadRotationState(),
                random = Random.Default,
            )
            val picked = pick?.let { p -> active.firstOrNull { it.id == p.id } } ?: return null

            settings.saveRotationState(nextState)
            settings.lastRotationAt = now
            settings.setCurrentWordId(picked.id)
            return Rotation(picked.id, picked.toRenderWord())
        }

        /** Best-effort `POST /api/words/{id}/shown`; failures are ignored. */
        private fun markShown(id: Long) {
            if (!graph.settings.current().isConfigured) return
            scope.launch(Dispatchers.IO) {
                try {
                    graph.api.markShown(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                }
            }
        }

        // -----------------------------------------------------------------------------------------
        // Presentation and fade
        // -----------------------------------------------------------------------------------------

        private fun present(id: Long?, word: RenderWord?) {
            if (hasShown && id == shownId && word == shownWord) return
            val previous = shownWord
            val hadShown = hasShown
            val idChanged = id != shownId
            shownId = id
            shownWord = word
            hasShown = true
            if (!hasSurface) return
            if (hadShown && idChanged && visible && !isPreview && previous != word) {
                startFade(previous)
            } else if (!fading) {
                drawFrame(word, 1f)
            }
            // While fading, the next frame picks up shownWord (same-id content edits).
        }

        private fun drawCurrent() {
            if (!fading) drawFrame(shownWord, 1f)
        }

        private fun startFade(previous: RenderWord?) {
            val now = SystemClock.uptimeMillis()
            // If a fade is already running and still showing its old word, keep fading that word out.
            fadeFrom = if (fading && now - fadeStart < FADE_OUT_MS) fadeFrom else previous
            fadeStart = now
            fading = true
            mainHandler.removeCallbacks(fadeFrame)
            stepFade()
        }

        private fun stopFade() {
            fading = false
            fadeFrom = null
            mainHandler.removeCallbacks(fadeFrame)
        }

        private fun stepFade() {
            if (!fading) return
            if (!visible || !hasSurface) {
                stopFade()
                return
            }
            val t = SystemClock.uptimeMillis() - fadeStart
            when {
                t >= FADE_TOTAL_MS -> {
                    stopFade()
                    drawFrame(shownWord, 1f)
                    return
                }
                t < FADE_OUT_MS -> drawFrame(fadeFrom, 1f - easeOutCubic(t / FADE_OUT_MS.toFloat()))
                else -> drawFrame(shownWord, easeOutCubic((t - FADE_OUT_MS) / FADE_IN_MS.toFloat()))
            }
            mainHandler.postDelayed(fadeFrame, FRAME_MS)
        }

        private fun drawFrame(word: RenderWord?, alpha: Float) {
            if (!hasSurface) return
            val holder = surfaceHolder
            var canvas: Canvas? = null
            try {
                canvas = lockCanvas(holder) ?: return
                val w = if (surfaceWidth > 0) surfaceWidth else canvas.width
                val h = if (surfaceHeight > 0) surfaceHeight else canvas.height
                if (hasShown) {
                    renderer.draw(canvas, w, h, word, fontScale, alpha)
                } else {
                    // Words not loaded yet: plain black, never a flash of the empty state.
                    canvas.drawColor(Color.BLACK)
                }
            } catch (e: RuntimeException) {
                Log.w(TAG, "draw failed: ${e.javaClass.simpleName}")
            } finally {
                if (canvas != null) {
                    try {
                        holder.unlockCanvasAndPost(canvas)
                    } catch (e: RuntimeException) {
                    }
                }
            }
        }

        private fun lockCanvas(holder: SurfaceHolder): Canvas? {
            if (!hardwareCanvasFailed) {
                try {
                    holder.lockHardwareCanvas()?.let { return it }
                } catch (e: RuntimeException) {
                    hardwareCanvasFailed = true
                }
            }
            return holder.lockCanvas()
        }
    }

    private companion object {
        const val TAG = "VocabWallpaper"

        const val SCREEN_DEBOUNCE_MS = 4_000L
        const val REQUEST_DEBOUNCE_MS = 1_000L
        const val TIMER_SLACK_MS = 1_000L
        const val MIN_TIMER_DELAY_MS = 1_000L

        const val FADE_OUT_MS = 250L
        const val FADE_IN_MS = 350L
        const val FADE_TOTAL_MS = FADE_OUT_MS + FADE_IN_MS
        const val FRAME_MS = 33L

        /** Serialises rotations across engines (home + lock + preview) in this process. */
        val rotationLock = Mutex()

        fun easeOutCubic(p: Float): Float {
            val x = 1f - p.coerceIn(0f, 1f)
            return 1f - x * x * x
        }
    }
}

/** Effective known state, honouring a local change not yet pushed to the server. */
private fun WordEntity.isKnownNow(): Boolean = pendingKnown ?: known
