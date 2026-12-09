package com.jaybharti.vocabwall.render

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Renders the wallpaper with the production [WallpaperRenderer] into PNGs under
 * `app/build/screenshots/` (uploaded by CI as the `wallpaper-screenshots` artifact), and checks
 * that every lit pixel sits inside the middle 40% band.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxxhdpi", application = Application::class)
class ScreenshotRenderTest {

    private lateinit var renderer: WallpaperRenderer
    private val outDir = File(System.getProperty("user.dir") ?: ".", "build/screenshots")

    @Before
    fun setUp() {
        renderer = WallpaperRenderer(Typefaces.get(ApplicationProvider.getApplicationContext<Application>()))
        outDir.mkdirs()
    }

    @Test fun laconic() = shot("01_laconic.png", RenderFixtures.laconic)

    @Test fun obsequious() = shot("02_obsequious.png", RenderFixtures.obsequious)

    @Test fun incontrovertible() = shot("03_incontrovertible.png", RenderFixtures.incontrovertible)

    @Test fun longDefinition() = shot("04_long_definition.png", RenderFixtures.longDefinition)

    @Test fun noExample() = shot("05_no_example.png", RenderFixtures.noExample)

    @Test fun emptyState() = shot("06_empty_state.png", null)

    @Test fun fontScale130() = shot("07_font_130.png", RenderFixtures.laconic, fontScale = 1.3f)

    @Test fun smallerScreen() = shot("08_1080x2340.png", RenderFixtures.obsequious, width = 1080, height = 2340)

    @Test fun twoWordHeadword() = shot("09_two_words.png", RenderFixtures.twoWords)

    @Test fun tip() = shot("10_tip.png", RenderFixtures.tip, bandTop = 0.33f, bandBottom = 0.67f)

    @Test fun tipLong() = shot("11_tip_long.png", RenderFixtures.tipLong, bandTop = 0.33f, bandBottom = 0.67f)

    @Test fun tipNoTag() = shot("12_tip_no_tag.png", RenderFixtures.tipNoTag, bandTop = 0.33f, bandBottom = 0.67f)

    @Test
    fun zeroAlphaIsPureBlack() {
        val bitmap = Bitmap.createBitmap(360, 780, Bitmap.Config.ARGB_8888)
        renderer.draw(android.graphics.Canvas(bitmap), 360, 780, RenderFixtures.laconic, 1f, alpha = 0f)
        val lit = litRows(bitmap)
        assertTrue("alpha 0 must draw only black, lit rows: ${lit.size}", lit.isEmpty())
        bitmap.recycle()
    }

    private fun shot(
        name: String,
        word: RenderWord?,
        fontScale: Float = 1.0f,
        width: Int = 1440,
        height: Int = 3120,
        bandTop: Float = 0.30f,
        bandBottom: Float = 0.70f,
    ) {
        val bitmap = renderer.renderBitmap(width, height, word, fontScale)
        val file = File(outDir, name)
        FileOutputStream(file).use { out -> assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) }

        assertTrue("$name was not written", file.exists())
        assertTrue("$name is suspiciously small: ${file.length()} bytes", file.length() > 2_000)

        // Corner pixel is the AMOLED black background.
        assertTrue("$name background is not black", bitmap.getPixel(0, 0) == Color.BLACK)

        val lit = litRows(bitmap)
        assertTrue("$name has no visible text", lit.size > height / 50)
        // Every lit pixel stays in 0.30 H … 0.70 H (small allowance for anti-aliasing and glyph overshoot).
        val tolerance = (height * 0.004f).toInt()
        val minRow = lit.first()
        val maxRow = lit.last()
        assertTrue("$name: ink at row $minRow above band", minRow >= (height * bandTop).toInt() - tolerance)
        assertTrue("$name: ink at row $maxRow below band", maxRow <= (height * bandBottom).toInt() + tolerance)
        bitmap.recycle()
    }

    /** Sorted indices of rows that contain any pixel noticeably brighter than black. */
    private fun litRows(bitmap: Bitmap): List<Int> {
        val w = bitmap.width
        val row = IntArray(w)
        val rows = ArrayList<Int>()
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (p in row) {
                if (Color.red(p) > LIT || Color.green(p) > LIT || Color.blue(p) > LIT) {
                    rows += y
                    break
                }
            }
        }
        return rows
    }

    private companion object {
        const val LIT = 10
    }
}
