package com.jaybharti.vocabwall.render

import android.app.Application
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Layout rules from design.md: the block always stays inside 0.30 H … 0.70 H, and the headword is
 * never broken inside a word.
 *
 * Uses a plain [Application] so the test does not build the real AppGraph (keystore, WorkManager).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxxhdpi", application = Application::class)
class WallpaperRendererLayoutTest {

    private lateinit var renderer: WallpaperRenderer

    private val sizes = listOf(1440 to 3120, 1080 to 2340)
    private val scales = listOf(0.8f, 1.0f, 1.3f)
    private val words: List<RenderWord?> = RenderFixtures.all + listOf(null)

    @Before
    fun setUp() {
        renderer = WallpaperRenderer(Typefaces.get(ApplicationProvider.getApplicationContext<Application>()))
    }

    @Test
    fun blockStaysInsideMiddleBand() {
        for ((w, h) in sizes) for (scale in scales) for (word in words) {
            val m = renderer.measureBlock(w, h, word, scale)
            val label = "${word?.word ?: "<empty>"} @ ${w}x$h, scale $scale"
            assertTrue("$label: top ${m.top} above band ${0.30f * h}", m.top >= 0.30f * h - 0.5f)
            assertTrue("$label: bottom ${m.bottom} below band ${0.70f * h}", m.bottom <= 0.70f * h + 0.5f)
            assertTrue("$label: empty block", m.bottom - m.top > 0.05f * h)
        }
    }

    @Test
    fun blockIsVerticallyCentred() {
        for ((w, h) in sizes) for (scale in scales) for (word in words) {
            val m = renderer.measureBlock(w, h, word, scale)
            val centre = (m.top + m.bottom) / 2f
            assertEquals("${word?.word} centre @ ${w}x$h, $scale", h / 2f, centre, 1.0f)
        }
    }

    @Test
    fun headwordIsNeverBrokenMidWord() {
        for ((w, h) in sizes) for (scale in scales) for (word in RenderFixtures.all) {
            val lines = renderer.headwordLineTexts(w, h, word, scale)
            val label = "${word.word} @ ${w}x$h, scale $scale -> $lines"
            assertFalse("$label: ellipsized", renderer.headwordEllipsized(w, h, word, scale))
            assertEquals("$label: text changed", word.word, lines.joinToString(""))
            for (i in 0 until lines.size - 1) {
                val end = lines[i].last()
                assertTrue("$label: line $i ends mid-word", end.isWhitespace() || end == '-')
            }
            if (WallpaperRenderer.headwordTokens(word.word).size == 1) {
                assertEquals("$label: single word must stay on one line", 1, lines.size)
            }
            assertTrue("$label: more than 2 lines", lines.size <= 2)
        }
    }

    @Test
    fun bundledFontsAreLoaded() {
        val fonts = Typefaces.get(ApplicationProvider.getApplicationContext<Application>())
        val serifFallback = Typeface.SERIF
        val sansFallback = Typeface.SANS_SERIF
        assertNotSame("Cormorant Garamond did not load", serifFallback, fonts.word)
        assertNotSame("Cormorant Garamond Italic did not load", serifFallback, fonts.example)
        assertNotSame("Manrope did not load", sansFallback, fonts.body)
        // The bundled serif is much narrower than the system fallback would be at the same size.
        val paint = Paint().apply { textSize = 100f }
        paint.typeface = fonts.word
        val cormorant = paint.measureText("incontrovertible")
        assertEquals("Cormorant advance for 'incontrovertible'", 640.4f, cormorant, 25f)
    }

    @Test
    fun shortWordUsesTargetSize() {
        val m = renderer.measureBlock(1440, 3120, RenderFixtures.laconic, 1.0f)
        assertEquals(0.178f * 1440, m.headwordSizePx, 0.5f)
        assertEquals(1, m.headwordLines)
        assertTrue(m.exampleShown)
    }

    @Test
    fun fontScaleMultipliesHeadword() {
        val normal = renderer.measureBlock(1440, 3120, RenderFixtures.laconic, 1.0f)
        val large = renderer.measureBlock(1440, 3120, RenderFixtures.laconic, 1.3f)
        val small = renderer.measureBlock(1440, 3120, RenderFixtures.laconic, 0.8f)
        assertEquals(0.178f * 1440 * 0.8f, small.headwordSizePx, 0.5f)
        assertTrue("1.3 should be clearly larger", large.headwordSizePx > normal.headwordSizePx * 1.2f)
    }

    @Test
    fun longWordsShrinkButStayOnOneLine() {
        for (word in listOf(RenderFixtures.incontrovertible, RenderFixtures.obsequiousness, RenderFixtures.pusillanimous)) {
            for (scale in scales) {
                val m = renderer.measureBlock(1440, 3120, word, scale)
                if (scale >= 1.0f) {
                    assertTrue("${word.word} should shrink", m.headwordSizePx < 0.178f * 1440 * scale)
                }
                assertTrue("${word.word} too small: ${m.headwordSizePx}", m.headwordSizePx >= 0.06f * 1440)
                assertEquals(1, m.headwordLines)
            }
        }
    }

    @Test
    fun emptyStateUsesSmallerTitle() {
        val m = renderer.measureBlock(1440, 3120, null, 1.0f)
        assertEquals(0.12f * 1440, m.headwordSizePx, 0.5f)
        assertFalse(m.exampleShown)
        assertEquals(listOf(WallpaperRenderer.EMPTY_TITLE), renderer.headwordLineTexts(1440, 3120, null, 1.0f))
    }

    @Test
    fun exampleIsWrappedInTypographicQuotes() {
        assertEquals("\u201CHello there.\u201D", WallpaperRenderer.quoteExample("\"Hello there.\""))
        assertEquals("\u201CHello.\u201D", WallpaperRenderer.quoteExample("  \u201CHello.\u201D "))
        assertEquals(null, WallpaperRenderer.quoteExample("  \"\" "))
    }

    @Test
    fun headwordTokensSplitAtSpacesAndHyphens() {
        assertEquals(listOf("self-", "abnegation"), WallpaperRenderer.headwordTokens("self-abnegation"))
        assertEquals(listOf("non", "sequitur"), WallpaperRenderer.headwordTokens(" non  sequitur "))
    }

    @Test
    fun breakHintsFollowHyphensAndStripCleanly() {
        val hinted = WallpaperRenderer.withBreakHints("self-abnegation")
        assertEquals("self-\u200Babnegation", hinted)
        assertEquals("self-abnegation", WallpaperRenderer.stripBreakHints(hinted))
        assertEquals("laconic", WallpaperRenderer.withBreakHints("laconic"))
    }

    @Test
    fun hyphenatedHeadwordBreaksOnlyAfterTheHyphen() {
        for ((w, h) in sizes) for (scale in scales) {
            val lines = renderer.headwordLineTexts(w, h, RenderFixtures.hyphenated, scale)
            val label = "self-abnegation @ ${w}x$h, scale $scale -> $lines"
            assertTrue(label, lines == listOf("self-abnegation") || lines == listOf("self-", "abnegation"))
        }
    }

    @Test
    fun longDefinitionIsNeverEllipsizedAtDefaultScale() {
        val word = RenderFixtures.longDefinition
        for ((w, h) in sizes) {
            val label = "${word.word} @ ${w}x$h, scale 1.0"
            assertFalse("$label: a layout was ellipsized", renderer.anyTextEllipsized(w, h, word, 1.0f))
            val texts = renderer.drawnTexts(w, h, word, 1.0f)
            assertTrue("$label: definition not drawn in full: $texts", word.definition in texts)
            val quoted = WallpaperRenderer.quoteExample(word.example!!)!!
            if (renderer.measureBlock(w, h, word, 1.0f).exampleShown) {
                assertTrue("$label: example shown but not in full: $texts", quoted in texts)
            } else {
                assertFalse("$label: example dropped but still drawn: $texts", texts.any { it.contains("novelist") })
            }
        }
    }

    // ---- tips ----

    @Test
    fun tipStaysInsideTipBandAndIsCentred() {
        for ((w, h) in sizes) for (scale in scales) for (tip in RenderFixtures.tips) {
            val m = renderer.measureBlock(w, h, tip, scale)
            val label = "${tip.word} @ ${w}x$h, scale $scale"
            assertTrue("$label: top ${m.top} above band ${0.33f * h}", m.top >= 0.33f * h - 0.5f)
            assertTrue("$label: bottom ${m.bottom} below band ${0.67f * h}", m.bottom <= 0.67f * h + 0.5f)
            assertEquals("$label: not centred", h / 2f, (m.top + m.bottom) / 2f, 1.0f)
        }
    }

    @Test
    fun longTipFitsBandWithoutBreakingWords() {
        val tip = RenderFixtures.tipLong
        for ((w, h) in sizes) for (scale in scales) {
            val label = "long tip @ ${w}x$h, scale $scale"
            val lines = renderer.headwordLineTexts(w, h, tip, scale)
            assertFalse("$label: title ellipsized", renderer.headwordEllipsized(w, h, tip, scale))
            assertEquals("$label: title text changed", tip.word, lines.joinToString(""))
            assertTrue("$label: title has ${lines.size} lines", lines.size in 1..3)
            for (i in 0 until lines.size - 1) {
                val end = lines[i].last()
                assertTrue("$label: title line $i ends mid-word: $lines", end.isWhitespace() || end == '-')
            }
            val m = renderer.measureBlock(w, h, tip, scale)
            assertTrue("$label: top ${m.top} above band", m.top >= 0.33f * h - 0.5f)
            assertTrue("$label: bottom ${m.bottom} below band", m.bottom <= 0.67f * h + 0.5f)
        }
    }

    @Test
    fun longTipIsNotCutAtNormalScales() {
        val tip = RenderFixtures.tipLong
        for ((w, h) in sizes) for (scale in listOf(0.8f, 1.0f)) {
            val label = "long tip @ ${w}x$h, scale $scale"
            assertFalse("$label: something was ellipsized", renderer.anyTextEllipsized(w, h, tip, scale))
            assertTrue("$label: body not drawn in full", tip.definition in renderer.drawnTexts(w, h, tip, scale))
        }
    }

    @Test
    fun tipLabelShowsTagOrJustTip() {
        assertEquals("TIP \u00B7 LR", renderer.drawnTexts(1440, 3120, RenderFixtures.tip, 1.0f).first())
        assertEquals("TIP \u00B7 GRAMMAR", renderer.drawnTexts(1440, 3120, RenderFixtures.tipLong, 1.0f).first())
        assertEquals("TIP", renderer.drawnTexts(1440, 3120, RenderFixtures.tipNoTag, 1.0f).first())
    }

    @Test
    fun tipTitleIsMuchSmallerThanAHeadword() {
        val word = renderer.measureBlock(1440, 3120, RenderFixtures.laconic, 1.0f)
        val tip = renderer.measureBlock(1440, 3120, RenderFixtures.tip, 1.0f)
        // Target is 0.55x the headword; it may only shrink from there to fit.
        assertTrue("tip title ${tip.headwordSizePx} vs headword ${word.headwordSizePx}", tip.headwordSizePx <= 0.55f * word.headwordSizePx + 0.5f)
        assertTrue("tip title ${tip.headwordSizePx} is too small", tip.headwordSizePx >= 0.35f * word.headwordSizePx)
    }

    @Test
    fun tipWithoutExampleDrawsNoExample() {
        assertFalse(renderer.measureBlock(1440, 3120, RenderFixtures.tipNoExample, 1.0f).exampleShown)
        assertTrue(renderer.measureBlock(1440, 3120, RenderFixtures.tipNoTag, 1.0f).exampleShown)
    }

    @Test
    fun exampleIsShownInFullOrDropped() {
        for ((w, h) in sizes) for (scale in scales) for (word in RenderFixtures.all) {
            val example = word.example ?: continue
            val texts = renderer.drawnTexts(w, h, word, scale)
            val shown = renderer.measureBlock(w, h, word, scale).exampleShown
            val label = "${word.word} @ ${w}x$h, scale $scale"
            if (shown) {
                assertTrue("$label: example cut: $texts", WallpaperRenderer.quoteExample(example)!! in texts)
                assertFalse("$label: text ellipsized while example shown", renderer.anyTextEllipsized(w, h, word, scale))
            }
        }
    }
}
