package com.jaybharti.vocabwall.rotation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImpressionTrackerTest {

    private var elapsed = 1_000_000L
    private var wall = 1_766_000_000_000L
    private var keys = 0
    private val home = Any()
    private val lock = Any()

    private fun tracker(interactive: Boolean = true) =
        ImpressionTracker({ elapsed }, { wall }, { "k${++keys}" }, interactive)

    private fun advance(ms: Long) {
        elapsed += ms
        wall += ms
    }

    @Test
    fun countsOnlyWhileVisibleAndScreenOn() {
        val t = tracker()
        t.setItem(7L)
        advance(5_000) // not visible yet
        assertNull(t.current())
        t.setEngineVisible(home, true)
        val start = wall
        advance(12_000)
        val paused = t.setInteractive(false)
        assertNotNull(paused)
        assertEquals(12_000L, paused!!.visibleMs)
        assertEquals(start, paused.startedAtMs)
        assertFalse(paused.ended)
        advance(60_000) // screen off: not counted
        t.setInteractive(true)
        advance(3_000)
        assertEquals(15_000L, t.current()!!.visibleMs)
    }

    @Test
    fun homeAndLockVisibleTogetherCountOnce() {
        val t = tracker()
        t.setItem(1L)
        t.setEngineVisible(home, true)
        t.setEngineVisible(lock, true)
        advance(10_000)
        assertNull("one engine hiding does not pause", t.setEngineVisible(lock, false))
        advance(10_000)
        val paused = t.setEngineVisible(home, false)
        assertEquals(20_000L, paused!!.visibleMs)
    }

    @Test
    fun replacingTheItemEndsTheImpressionAndStartsANewOne() {
        val t = tracker()
        t.setEngineVisible(home, true)
        t.setItem(1L)
        advance(8_000)
        val ended = t.setItem(2L)
        assertEquals(1L, ended!!.itemId)
        assertEquals(8_000L, ended.visibleMs)
        assertTrue(ended.ended)
        advance(4_000)
        val now = t.current()!!
        assertEquals(2L, now.itemId)
        assertEquals(4_000L, now.visibleMs)
        assertNotEquals(ended.key, now.key)
    }

    @Test
    fun theSameImpressionKeepsItsKeyAcrossPauses() {
        val t = tracker()
        t.setItem(3L)
        t.setEngineVisible(home, true)
        advance(1_000)
        val first = t.setEngineVisible(home, false)!!
        t.setEngineVisible(home, true)
        advance(1_000)
        val second = t.setEngineVisible(home, false)!!
        assertEquals(first.key, second.key)
        assertEquals(2_000L, second.visibleMs)
    }

    @Test
    fun anItemThatWasNeverSeenIsNotRecorded() {
        val t = tracker(interactive = false)
        t.setEngineVisible(home, true)
        t.setItem(1L)
        advance(30_000)
        assertNull(t.setItem(2L))
        assertNull(t.current())
    }

    @Test
    fun settingTheSameItemAgainIsANoOp() {
        val t = tracker()
        t.setEngineVisible(home, true)
        t.setItem(5L)
        advance(2_500)
        assertNull(t.setItem(5L))
        assertEquals(2_500L, t.current()!!.visibleMs)
        assertTrue(t.isCounting())
        assertEquals(5L, t.currentItemId())
    }

    @Test
    fun clearingTheItemStopsCounting() {
        val t = tracker()
        t.setEngineVisible(home, true)
        t.setItem(5L)
        advance(2_500)
        val ended = t.setItem(null)
        assertEquals(2_500L, ended!!.visibleMs)
        assertFalse(t.isCounting())
        advance(10_000)
        assertNull(t.current())
    }
}
