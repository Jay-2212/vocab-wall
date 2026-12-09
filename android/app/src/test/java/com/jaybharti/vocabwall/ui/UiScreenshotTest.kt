package com.jaybharti.vocabwall.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.jaybharti.vocabwall.R
import com.jaybharti.vocabwall.data.Settings
import com.jaybharti.vocabwall.data.KIND_TIP
import com.jaybharti.vocabwall.data.WordEntity
import com.jaybharti.vocabwall.ui.about.AboutScreen
import com.jaybharti.vocabwall.ui.components.ConnectionFields
import com.jaybharti.vocabwall.ui.components.PrimaryButton
import com.jaybharti.vocabwall.ui.home.HomeContent
import com.jaybharti.vocabwall.ui.home.PreviewState
import com.jaybharti.vocabwall.ui.onboarding.OnboardingContent
import com.jaybharti.vocabwall.ui.onboarding.PAGE_CONNECT
import com.jaybharti.vocabwall.ui.onboarding.PAGE_HERO
import com.jaybharti.vocabwall.ui.onboarding.PAGE_WALLPAPER
import com.jaybharti.vocabwall.ui.preview.LocalPreviewSync
import com.jaybharti.vocabwall.ui.theme.VocabWallTheme
import com.jaybharti.vocabwall.ui.words.WordFilter
import com.jaybharti.vocabwall.ui.words.WordKind
import com.jaybharti.vocabwall.ui.words.WordsContent
import com.jaybharti.vocabwall.ui.words.WordsUiState
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Renders the real app screens (stateless content composables fed with fake state) into PNGs under
 * `app/build/ui-screenshots/` for visual review, and checks that every screen is dark.
 *
 * Opt-in: excluded from the default unit test run. CI runs it with
 * `./gradlew testDebugUnitTest -PuiShots --tests '*UiScreenshotTest*'` (continue-on-error).
 *
 * No AppGraph, EncryptedSharedPreferences, Room or WorkManager is touched: the plain [Application]
 * replaces VocabWallApp and every screen gets plain values and no-op lambdas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = Application::class)
class UiScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val outDir = File(System.getProperty("user.dir") ?: ".", "build/ui-screenshots")

    @Before
    fun setUp() {
        outDir.mkdirs()
        // Manual clock: nothing advances unless settle() advances it, so no animation can keep the UI busy.
        compose.mainClock.autoAdvance = false
    }

    @Test
    fun onboardingHero() = shot("01_onboarding_1_hero.png") {
        OnboardingContent(
            connectionFields = { BlankConnectionFields() },
            onSaveConnection = {},
            onDone = {},
            initialPage = PAGE_HERO,
            animateSamples = false,
        )
    }

    @Test
    fun onboardingConnect() = shot("02_onboarding_2_connect.png") {
        OnboardingContent(
            connectionFields = { BlankConnectionFields() },
            onSaveConnection = {},
            onDone = {},
            initialPage = PAGE_CONNECT,
            animateSamples = false,
        )
    }

    @Test
    fun onboardingWallpaper() = shot("03_onboarding_3_wallpaper.png") {
        OnboardingContent(
            connectionFields = { BlankConnectionFields() },
            onSaveConnection = {},
            onDone = {},
            initialPage = PAGE_WALLPAPER,
            animateSamples = false,
        )
    }

    @Test
    fun home() = shot("04_home_top.png") { HomeSample() }

    @Test
    fun homeScrolledToBottom() = shot(
        name = "05_home_bottom.png",
        beforeCapture = {
            val about = ApplicationProvider.getApplicationContext<Application>().getString(R.string.ui_link_about)
            compose.onNodeWithText(about).performScrollTo()
        },
    ) { HomeSample() }

    @Test
    fun words() = shot("06_words.png") {
        WordsContent(
            state = WordsUiState(
                loaded = true,
                items = sampleWords,
                allCount = sampleWords.size,
                learningCount = sampleWords.count { !it.isKnownLocally },
                knownCount = sampleWords.count { it.isKnownLocally },
            ),
            filter = WordFilter.All,
            query = "",
            onQueryChange = {},
            onSelectFilter = {},
            onToggleKnown = {},
            onBack = {},
        )
    }

    @Test
    fun wordsTips() = shot("09_words_tips.png") {
        WordsContent(
            state = WordsUiState(
                loaded = true,
                items = sampleTips,
                allCount = sampleTips.size,
                learningCount = sampleTips.count { !it.isKnownLocally },
                knownCount = sampleTips.count { it.isKnownLocally },
                wordsTotal = sampleWords.size,
                tipsTotal = sampleTips.size,
            ),
            filter = WordFilter.All,
            query = "",
            onQueryChange = {},
            onSelectFilter = {},
            onToggleKnown = {},
            onBack = {},
            kind = WordKind.Tips,
        )
    }

    @Test
    fun wordsEmpty() = shot("07_words_empty.png") {
        WordsContent(
            state = WordsUiState(loaded = true),
            filter = WordFilter.All,
            query = "",
            onQueryChange = {},
            onSelectFilter = {},
            onToggleKnown = {},
            onBack = {},
        )
    }

    @Test
    fun about() = shot("08_about.png") { AboutScreen(onBack = {}) }

    // ---- fixtures ----

    @Composable
    private fun BlankConnectionFields() {
        ConnectionFields(
            url = "",
            token = "",
            tokenVisible = false,
            status = TestStatus.Idle,
            onUrlChange = {},
            onTokenChange = {},
            onToggleTokenVisible = {},
            onTest = {},
        )
    }

    @Composable
    private fun HomeSample() {
        val settings = Settings(
            workerUrl = "https://vocab-wall.example.workers.dev",
            token = "placeholder-not-a-token",
            intervalMinutes = 10,
            fontScale = 1.0f,
            onboardingDone = true,
            lastSyncAt = System.currentTimeMillis() - 2 * 60_000L,
            lastSyncCount = 37,
            currentWordId = sampleWords.first().id,
        )
        HomeContent(
            settings = settings,
            preview = PreviewState(
                loaded = true,
                word = sampleWords.first(),
                activeCount = sampleWords.count { !it.isKnownLocally },
                totalCount = sampleWords.size,
            ),
            syncing = false,
            wallpaperActive = false,
            onPreviewTap = {},
            onIntervalChange = {},
            onFontScaleChange = {},
            onSetWallpaper = {},
            onSyncNow = {},
            onMarkKnown = {},
            onOpenWords = {},
            onOpenAbout = {},
            tickSyncStatus = false,
            connectionFields = {
                ConnectionFields(
                    url = settings.workerUrl,
                    token = settings.token,
                    tokenVisible = false,
                    status = TestStatus.Ok(37),
                    onUrlChange = {},
                    onTokenChange = {},
                    onToggleTokenVisible = {},
                    onTest = {},
                    extraAction = {
                        PrimaryButton(onClick = {}, enabled = false) {
                            Text(stringResource(R.string.ui_save_connection), style = MaterialTheme.typography.labelLarge)
                        }
                    },
                )
            },
        )
    }

    private val sampleWords: List<WordEntity> = listOf(
        word(1, "laconic", "adjective", "Using very few words; concise to the point of seeming curt.",
            "His laconic reply, 'Fine,' ended the debate.", known = false, addedAt = "2026-12-08T09:00:00Z"),
        word(2, "obsequious", "adjective", "Excessively eager to please or obey.",
            "The obsequious waiter hovered over every table.", known = true, addedAt = "2026-12-08T08:00:00Z"),
        word(3, "incontrovertible", "adjective", "Not able to be denied or disputed.",
            "The video was incontrovertible proof.", known = false, addedAt = "2026-12-07T09:00:00Z"),
        word(4, "sanguine", "adjective", "Optimistic, especially in a difficult situation.",
            "She remained sanguine about the results.", known = true, addedAt = "2026-12-07T08:00:00Z"),
        word(5, "ephemeral", "adjective", "Lasting for a very short time.",
            "Fame on social media is often ephemeral.", known = false, addedAt = "2026-12-06T09:00:00Z"),
        word(6, "alacrity", "noun", "Brisk and cheerful readiness.",
            "He accepted the invitation with alacrity.", known = false, addedAt = "2026-12-06T08:00:00Z",
            pendingKnown = true),
    )

    private val sampleTips: List<WordEntity> = listOf(
        word(101, "'Definitely' options are usually traps", "LR",
            "In Indian LR sets, an option claiming something must definitely be true is rarely correct unless every case forces it.",
            "", known = false, addedAt = "2026-12-09T09:00:00Z", kind = KIND_TIP),
        word(102, "Eliminate before you choose", "Quant",
            "Cross out the two worst options first; the answer is usually easier to see among the rest.",
            "", known = true, addedAt = "2026-12-08T09:00:00Z", kind = KIND_TIP),
    )

    private fun word(
        id: Long,
        word: String,
        pos: String,
        definition: String,
        example: String,
        known: Boolean,
        addedAt: String,
        pendingKnown: Boolean? = null,
        kind: String = "word",
    ) = WordEntity(
        id = id,
        word = word,
        definition = definition,
        example = example,
        partOfSpeech = pos,
        source = "gemini-2026-12-08",
        addedAt = addedAt,
        timesShown = 0,
        known = known,
        score = 1.0,
        pendingKnown = pendingKnown,
        kind = kind,
    )

    // ---- capture ----

    private fun shot(
        name: String,
        beforeCapture: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        val started = System.nanoTime()
        // LocalPreviewSync: previews render on the composition thread with no fade, so nothing waits on
        // Dispatchers.Default or on animation frames the manual clock never produces.
        compose.setContent {
            CompositionLocalProvider(LocalPreviewSync provides true) {
                VocabWallTheme { content() }
            }
        }
        settle()
        beforeCapture()
        settle()

        val bitmap = capture(name)
        val file = File(outDir, name)
        FileOutputStream(file).use { out -> assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) }
        val ms = (System.nanoTime() - started) / 1_000_000
        println("UI screenshot: ${file.absolutePath} (${bitmap.width}x${bitmap.height}, ${ms} ms)")

        assertTrue("$name was not written", file.exists() && file.length() > 2_000)
        assertDark(name, bitmap)
    }

    /**
     * Advances the manual clock by a fixed 1.2 s in frame-sized steps: past the 600 ms fades, the pager
     * dot springs and the first layout pass that gives the preview its size. Nothing in the screens loops
     * here (hero cycling, sync-status ticker and preview fades are off), so each waitForIdle returns.
     */
    private fun settle() {
        repeat(SETTLE_STEPS) {
            compose.mainClock.advanceTimeBy(STEP_MS)
            compose.waitForIdle()
        }
    }

    /** Compose capture first; if PixelCopy is unavailable, draw the window's decor view instead. */
    private fun capture(name: String): Bitmap = try {
        compose.onRoot().captureToImage().asAndroidBitmap()
    } catch (e: Throwable) {
        println("$name: captureToImage failed (${e.javaClass.simpleName}: ${e.message}); falling back to decorView.draw")
        var out: Bitmap? = null
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            out = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        checkNotNull(out) { "$name: decorView fallback produced no bitmap" }
    }

    /** No white screens: the left page margin is black and bright pixels stay a small part of the frame. */
    private fun assertDark(name: String, bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        var bright = 0
        var total = 0
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                if (luma(bitmap.getPixel(x, y)) > 200) bright++
                total++
                x += 4
            }
            y += 4
        }
        val brightShare = bright.toDouble() / total
        assertTrue("$name looks light: ${"%.1f".format(brightShare * 100)}% bright pixels", brightShare < 0.25)

        val margin = bitmap.getPixel(2, h / 2)
        assertTrue("$name page margin is not black: #${Integer.toHexString(margin)}", luma(margin) < 16)
    }

    private fun luma(c: Int): Int = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000

    private companion object {
        const val SETTLE_STEPS = 75
        const val STEP_MS = 16L
    }
}
