# Android contracts (shared by parallel agents — do not deviate)

Three agents build the app in parallel. Each owns specific files. **Only create/edit files you own.** If you need something from another agent's area, code against the exact signatures below (they will exist).

Base package: `com.jaybharti.vocabwall` (dir `android/app/src/main/java/com/jaybharti/vocabwall/`).

## Ownership
| Agent | Owns |
|---|---|
| **CORE** | `android/settings.gradle.kts`, `android/build.gradle.kts`, `android/gradle.properties`, `android/gradle/libs.versions.toml` (already exist — finish/adjust), `android/app/build.gradle.kts`, `android/app/proguard-rules.pro`, `AndroidManifest.xml`, `res/values/*.xml`, `res/xml/*`, `VocabWallApp.kt`, `AppGraph.kt`, `data/**`, `sync/**`, `rotation/**`, tests for those, `.github/workflows/android.yml` |
| **RENDER** | `render/**`, `wallpaper/**`, tests `render/**` (`WallpaperRendererLayoutTest`, `ScreenshotRenderTest`) |
| **UI** | `ui/**` (MainActivity, theme, screens, viewmodels, WallpaperPreview composable, SetWallpaper helper) |

## Shared signatures

```kotlin
// ---- CORE: VocabWallApp.kt
class VocabWallApp : android.app.Application() {
    lateinit var graph: AppGraph; private set
    // onCreate: graph = AppGraph(this); SyncScheduler.schedulePeriodic(this)
}
val android.content.Context.appGraph: AppGraph get() = (applicationContext as VocabWallApp).graph

// ---- CORE: AppGraph.kt
class AppGraph(val context: android.content.Context) {
    val database: data.AppDatabase
    val settings: data.SettingsStore
    val api: data.VocabApi
    val repository: data.WordRepository
}

// ---- CORE: data/WordEntity.kt  (Room @Entity(tableName = "words"))
data class WordEntity(
    @PrimaryKey val id: Long, val word: String, val definition: String, val example: String?,
    val partOfSpeech: String?, val source: String?, val addedAt: String, val timesShown: Int,
    val known: Boolean, val score: Double, val pendingKnown: Boolean? = null,
)

// ---- CORE: data/SettingsStore.kt
data class Settings(
    val workerUrl: String = "", val token: String = "",   // token never logged
    val intervalMinutes: Int = 10, val fontScale: Float = 1.0f, val onboardingDone: Boolean = false,
    val lastSyncAt: Long = 0L, val lastSyncCount: Int = 0, val lastSyncError: String? = null,
    val currentWordId: Long? = null,
) { val isConfigured: Boolean get() = workerUrl.isNotBlank() && token.isNotBlank() }

class SettingsStore(context: Context) {
    val settings: kotlinx.coroutines.flow.StateFlow<Settings>
    val changes: kotlinx.coroutines.flow.SharedFlow<Unit>   // emits after any setter
    fun current(): Settings = settings.value
    fun setConnection(url: String, token: String)
    fun setIntervalMinutes(v: Int)           // clamps 5..120
    fun setFontScale(v: Float)               // clamps 0.8..1.3
    fun setOnboardingDone(v: Boolean)
    fun setCurrentWordId(id: Long?)
    fun setLastSync(at: Long, count: Int, error: String?)
    fun loadCycleState(): rotation.CycleState
    fun saveCycleState(state: rotation.CycleState)
    var lastRotationAt: Long                 // epoch ms, persisted
    fun requestRotate()                      // emits on rotateRequests (used by "Mark current word known" and "next word")
    val rotateRequests: kotlinx.coroutines.flow.SharedFlow<Unit>
}

// ---- CORE: data/VocabApi.kt
class AuthException : java.io.IOException("unauthorized")
class VocabApi(private val settings: SettingsStore) {
    suspend fun fetchWords(): List<WordDto>
    suspend fun setKnown(id: Long, known: Boolean)
    suspend fun markShown(id: Long)                       // best effort; throws IOException on failure
    suspend fun testConnection(url: String, token: String): Result<Int>   // count of words, uses given creds (not saved ones)
    companion object { fun normalizeBaseUrl(raw: String): String? }       // null if invalid
}
@kotlinx.serialization.Serializable data class WordDto(
    val id: Long, val word: String, val definition: String, val example: String? = null,
    @SerialName("part_of_speech") val partOfSpeech: String? = null, val source: String? = null,
    @SerialName("added_at") val addedAt: String, @SerialName("times_shown") val timesShown: Int = 0,
    val known: Boolean = false, val weight: Double = 1.0, val score: Double = 1.0,
)

// ---- CORE: data/WordRepository.kt
class WordRepository(dao: WordDao, api: VocabApi, settings: SettingsStore) {
    fun observeAll(): kotlinx.coroutines.flow.Flow<List<WordEntity>>
    suspend fun activeWords(): List<WordEntity>        // known = false (respecting pendingKnown)
    suspend fun byId(id: Long): WordEntity?
    suspend fun sync(): Int                            // returns word count; throws AuthException / IOException
    suspend fun setKnown(id: Long, known: Boolean)     // local + best-effort push
}

// ---- CORE: sync/SyncScheduler.kt
object SyncScheduler {
    fun schedulePeriodic(context: Context)
    fun syncNow(context: Context)
    fun observeSyncNow(context: Context): kotlinx.coroutines.flow.Flow<Boolean>   // true while the one-time sync is RUNNING/ENQUEUED
}

// ---- CORE: rotation/WordRotator.kt (pure Kotlin)
data class CandidateWord(val id: Long, val score: Double)
data class CycleState(val cycleIndex: Int = 0, val remaining: List<Long> = emptyList(), val lastId: Long? = null)
object WordRotator {
    fun next(active: List<CandidateWord>, state: CycleState, random: kotlin.random.Random = kotlin.random.Random.Default): Pair<CandidateWord?, CycleState>
}

// ---- RENDER: render/RenderWord.kt, render/Typefaces.kt, render/WallpaperRenderer.kt
data class RenderWord(val word: String, val partOfSpeech: String?, val definition: String, val example: String?)
fun WordEntity.toRenderWord(): RenderWord
object Typefaces { fun get(context: Context): Typefaces.Set; data class Set(val word: Typeface, val wordSemibold: Typeface, val example: Typeface, val body: Typeface, val bodyMedium: Typeface, val label: Typeface) }
class WallpaperRenderer(private val fonts: Typefaces.Set) {
    fun draw(canvas: android.graphics.Canvas, width: Int, height: Int, word: RenderWord?, fontScale: Float, alpha: Float = 1f)
    fun measureBlock(width: Int, height: Int, word: RenderWord?, fontScale: Float): BlockMetrics
    fun renderBitmap(width: Int, height: Int, word: RenderWord?, fontScale: Float): android.graphics.Bitmap   // convenience for previews/tests
}
data class BlockMetrics(val top: Float, val bottom: Float, val headwordSizePx: Float, val headwordLines: Int, val exampleShown: Boolean)
object SampleWords { val all: List<RenderWord> }   // ~6 nice samples (laconic, obsequious, incontrovertible, sanguine, ephemeral, alacrity) for onboarding/preview

// ---- RENDER: wallpaper/VocabWallpaperService.kt
class VocabWallpaperService : android.service.wallpaper.WallpaperService()
// Reads AppGraph via applicationContext.appGraph. Listens to settings.changes, settings.rotateRequests, repository.observeAll().

// ---- UI: ui/MainActivity.kt  (launcher; manifest entry by CORE uses ".ui.MainActivity")
// ---- UI: ui/SetWallpaper.kt
object SetWallpaper { fun launch(context: Context) }
```

## Resource names (CORE creates; others reference)
- Strings: `app_name` = "Vocab Wall", `wallpaper_label` = "Vocab Wall", `wallpaper_description` = "One word at a time, on pure black." — UI may add its own strings in `res/values/strings_ui.xml` (UI owns that file).
- Themes: `@style/Theme.VocabWall`, `@style/Theme.VocabWall.Splash`.
- Icons: `@mipmap/ic_launcher`, `@mipmap/ic_launcher_round`, `@mipmap/ic_launcher_foreground` (exist).
- Fonts: assets `fonts/cormorant_garamond_medium.ttf`, `fonts/cormorant_garamond_semibold.ttf`, `fonts/cormorant_garamond_italic.ttf`, `fonts/manrope_regular.ttf`, `fonts/manrope_medium.ttf`, `fonts/manrope_semibold.ttf` (exist).

## Dependencies available (CORE puts all in app/build.gradle.kts)
core-ktx, core-splashscreen, activity-compose, compose BOM (ui, ui-graphics, ui-tooling-preview, material3, material-icons-extended; ui-tooling debugImplementation), lifecycle-runtime-compose, lifecycle-viewmodel-compose, navigation-compose, room (runtime, ktx, ksp compiler), work-runtime-ktx, security-crypto, okhttp, kotlinx-serialization-json, kotlinx-coroutines-android; test: junit, robolectric, androidx-test-core, kotlinx-coroutines-test, room-testing, work-testing (androidx.work:work-testing 2.10.0).
