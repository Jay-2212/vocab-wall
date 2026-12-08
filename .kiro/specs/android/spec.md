# Spec — Vocab Wall Android app (android/) + CI

Follow `.kiro/steering/tech.md`, `design.md` (single pure-black look — no themes, no photos), `security.md`.

Already provided by the operator (do not regenerate, do not delete):
- `android/gradlew`, `android/gradlew.bat`, `android/gradle/wrapper/gradle-wrapper.jar`, `android/gradle/wrapper/gradle-wrapper.properties` (Gradle 8.11.1)
- `android/app/src/main/assets/fonts/{cormorant_garamond_medium,cormorant_garamond_semibold,cormorant_garamond_italic,manrope_regular,manrope_medium,manrope_semibold}.ttf` (pairing chosen in design.md)
- `android/app/src/main/res/mipmap-*/ic_launcher*.png` and `mipmap-anydpi-v26/ic_launcher.xml`, `ic_launcher_round.xml` (adaptive icon with foreground/background/monochrome). The splash uses `@mipmap/ic_launcher_foreground`. Resource names: `@mipmap/ic_launcher`, `@mipmap/ic_launcher_round`, `@mipmap/ic_launcher_foreground`.

## Project files
```
android/settings.gradle.kts         rootProject.name = "VocabWall"; include(":app"); pluginManagement/dependencyResolutionManagement with google(), mavenCentral(), gradlePluginPortal()
android/build.gradle.kts            plugins apply false (alias from catalog)
android/gradle.properties           org.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8, android.useAndroidX=true, kotlin.code.style=official, android.nonTransitiveRClass=true
android/gradle/libs.versions.toml   versions from tech.md
android/app/build.gradle.kts
android/app/proguard-rules.pro
android/app/src/main/AndroidManifest.xml
android/app/src/main/res/xml/vocab_wallpaper.xml      <wallpaper android:thumbnail="@mipmap/ic_launcher" android:settingsActivity="com.jaybharti.vocabwall.ui.MainActivity" android:description="@string/wallpaper_description"/>
android/app/src/main/res/values/{strings.xml,themes.xml,colors.xml}
android/app/src/main/java/com/jaybharti/vocabwall/...
android/app/src/test/java/com/jaybharti/vocabwall/...
.github/workflows/android.yml
```

## Packages / classes
- `VocabWallApp : Application` — creates singletons (simple manual DI in `AppGraph`: database, settings, api, repository, rotator); schedules periodic sync on start.
- `data/`:
  - `WordEntity` (Room, table `words`): `id: Long` (server id, PK), `word`, `definition`, `example: String?`, `partOfSpeech: String?`, `source: String?`, `addedAt: String`, `timesShown: Int`, `known: Boolean`, `score: Double`, `pendingKnown: Boolean?` (null = no pending change; true/false = local change not yet pushed).
  - `WordDao`: `observeAll(): Flow<List<WordEntity>>`, `activeWords(): List<WordEntity>` (known = 0), `byId`, `upsertAll`, `deleteNotIn(ids)`, `setKnown(id, known, pending)`, `pendingKnown()`, `clearPending(id)`, counts.
  - `AppDatabase` (version 1, `exportSchema = false`).
  - `SettingsStore`: `EncryptedSharedPreferences` (MasterKey AES256_GCM) for `workerUrl` and `token`; plain `SharedPreferences` for `intervalMinutes` (default 10, range 5..120), `fontScale` (default 1.0, 0.8..1.3), `onboardingDone`, `lastSyncAt`, `lastSyncCount`, `lastSyncError`, `currentWordId`, rotation cycle state (`cycleRemaining` as comma-separated ids, `cycleIndex`). Expose a `StateFlow<Settings>` updated on change, and a `changes: SharedFlow<Unit>` the engine listens to. If EncryptedSharedPreferences creation throws (keystore corruption), delete the file and recreate once.
  - `VocabApi` (OkHttp + kotlinx.serialization): `suspend fun fetchWords(): List<WordDto>` (GET `{base}/api/words?limit=1000`), `suspend fun setKnown(id, known)` (POST `{base}/api/words/{id}/known` body `{"known":bool}`), `suspend fun test(): Result<Int>` (GET `/api/words?limit=1`, returns count). Base URL normalized (trim, strip trailing `/`, require https:// unless host is localhost/10.0.2.2). Bearer header. 15 s timeouts. Map 401 → `AuthException`. Never log headers.
  - `WordRepository`: `sync()` = push pending known changes first (each success clears pending), then fetch, upsert, delete words no longer returned (keep rows with pending changes), store lastSync*, return count. `setKnown(id, known)` = local update with pending flag, then try push immediately (ignore network failure; worker will push later).
- `sync/SyncWorker : CoroutineWorker` — calls `repository.sync()`; `Result.retry()` on IO errors, `failure()` on auth error. `SyncScheduler.schedulePeriodic(context)` = unique periodic work "vocab-sync", 15 min, `NetworkType.CONNECTED`, KEEP; `syncNow(context)` = unique one-time "vocab-sync-now", REPLACE, expedited if possible (fallback non-expedited).
- `rotation/WordRotator` (pure Kotlin, no Android deps, unit-tested): `next(active: List<CandidateWord>, state: CycleState, random: Random): Pair<CandidateWord?, CycleState>`. Weighted random **without replacement** within a cycle: the cycle = all active word ids at cycle start; pick from remaining with probability ∝ score (min 0.05); when remaining is empty (or none of remaining are still active), start a new cycle (cycleIndex+1) — and never pick the same word as the last one at a cycle boundary if more than one word exists. New words that arrive mid-cycle are added to remaining. Known words are removed.
- `render/`:
  - `Typefaces` — loads the 6 fonts from assets once (`Typeface.createFromAsset`), cached.
  - `WallpaperRenderer` — `fun draw(canvas: Canvas, width: Int, height: Int, word: RenderWord?, fontScale: Float, alpha: Float = 1f)`. Implements design.md exactly: black fill, centred block in the 0.30H–0.70H band, POS small caps (#8A8A8A, tracked), headword Cormorant Garamond Medium white with auto-shrink (no mid-word breaks), divider hairline (white @18%), definition Manrope Regular #CFCFCF, example Cormorant Garamond Italic #9A9A9A in “ ”, the fit algorithm, the empty state. `alpha` multiplies the text (for the fade). Use `StaticLayout.Builder` (API 23+), `TextPaint` with `isAntiAlias`, `letterSpacing`. Cache layouts keyed by (word id, width, height, fontScale) so repeated fade frames don't re-measure. Expose `fun measureBlock(...)`: returns the block's top/bottom for tests.
  - `RenderWord(word, partOfSpeech, definition, example)`.
- `wallpaper/VocabWallpaperService : WallpaperService` with `Engine`:
  - On create: register a `BroadcastReceiver` for `ACTION_SCREEN_ON` and `ACTION_USER_PRESENT` (context-registered, `RECEIVER_NOT_EXPORTED` not required for system broadcasts; use `ContextCompat.registerReceiver(..., ContextCompat.RECEIVER_EXPORTED)` for these protected system actions). On either event → `rotate()`, debounced: ignore if the last rotation was < 4 s ago (so screen-on followed by unlock rotates once).
  - Timer: while visible, `Handler(Looper.getMainLooper()).postDelayed(tick, remaining)`; when it fires → rotate and reschedule. When invisible, remove callbacks; on becoming visible, if `now - lastRotation >= interval` rotate, else just draw and schedule the remainder.
  - Rotation reads active words from Room on a background dispatcher (`CoroutineScope(SupervisorJob() + Dispatchers.Default)` owned by the engine, cancelled in onDestroy), calls `WordRotator`, persists `currentWordId` + cycle state, fires `POST /api/words/{id}/shown` best-effort (ignore errors, only if configured), then animates the fade on the main thread.
  - Fade per design.md (600 ms: out 250 ms, in 350 ms, ~30 fps via `Choreographer` or Handler 33 ms). Only while visible; otherwise swap.
  - Drawing: `surfaceHolder.lockHardwareCanvas()` on API 26+ with fallback to `lockCanvas()`; always `unlockCanvasAndPost` in finally.
  - Listen to `SettingsStore.changes` and Room word flow: redraw when the current word's data changes or font scale changes; reschedule when interval changes. If current word becomes known → rotate.
  - `isPreview` engines: do not register receivers/timers beyond a simple redraw; show the current word.
  - Ignore `onOffsetsChanged`.
- `ui/` (Compose):
  - `MainActivity : ComponentActivity` — `installSplashScreen()` before `super.onCreate`; `enableEdgeToEdge(SystemBarStyle.dark(Color.BLACK), SystemBarStyle.dark(Color.BLACK))`; NavHost: `onboarding` (start if !onboardingDone), `home`, `words`, `about`.
  - `theme/Theme.kt` — fixed dark scheme from design.md, typography (Cormorant Garamond display/headline, Manrope others via `Font(path="fonts/x.ttf", assetManager)`), shapes.
  - `OnboardingScreen`, `HomeScreen`, `WordsScreen`, `AboutScreen` per design.md; `HomeViewModel`, `WordsViewModel` (AndroidViewModel or factory using AppGraph).
  - `WallpaperPreview` composable: draws `WallpaperRenderer` into an `android.graphics.Bitmap` (e.g. 360×780) inside `remember`, shows with `Image(bitmap.asImageBitmap())` in a rounded 32 dp phone frame with 1 dp outline; crossfade on word change.
  - `SetWallpaper` helper: `Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(ctx, VocabWallpaperService::class.java))`, fallback `ACTION_LIVE_WALLPAPER_CHOOSER` if no activity resolves.
  - "Mark current word known" → repository.setKnown(currentWordId, true) then signal the engine via settings change (engine rotates).
  - Strings in `strings.xml`.
- Manifest: permissions `INTERNET`, `ACCESS_NETWORK_STATE`; `<application android:name=".VocabWallApp" android:icon="@mipmap/ic_launcher" android:roundIcon="@mipmap/ic_launcher_round" android:theme="@style/Theme.VocabWall" android:allowBackup="false" android:dataExtractionRules / fullBackupContent disabled (token must not be backed up)>`; MainActivity exported launcher with `android:theme="@style/Theme.VocabWall.Splash"`; service `.wallpaper.VocabWallpaperService` with `android:permission="android.permission.BIND_WALLPAPER"`, exported=true, intent-filter `android.service.wallpaper.WallpaperService`, meta-data `android.service.wallpaper` → `@xml/vocab_wallpaper`; `<uses-feature android:name="android.software.live_wallpaper" android:required="true"/>`.
- themes.xml: `Theme.VocabWall` parent `android:Theme.Material.NoActionBar` with `android:windowBackground #000000`, `android:statusBarColor`/`navigationBarColor` black, `android:windowLightStatusBar false`; `Theme.VocabWall.Splash` parent `Theme.SplashScreen` with `windowSplashScreenBackground #000000`, `windowSplashScreenAnimatedIcon @mipmap/ic_launcher_foreground`, `postSplashScreenTheme @style/Theme.VocabWall`. No white anywhere.

## Tests (src/test, JUnit4 + Robolectric where Android needed)
1. `WordRotatorTest` — no repeats within a cycle over N picks; all words appear once per cycle; weighting bias (high-score word picked first more often over 2000 trials, statistically); new mid-cycle words included; known removed; no back-to-back repeat across cycle boundary.
2. `WallpaperRendererLayoutTest` (Robolectric NATIVE) — for short, long ("incontrovertible"), very long definition + example, and missing POS/example: block top ≥ 0.30H and bottom ≤ 0.70H at 1440×3120 and 1080×2340, fontScale 0.8/1.0/1.3; headword not split mid-word.
3. `ScreenshotRenderTest` (Robolectric `@GraphicsMode(NATIVE)`, `@Config(sdk=[34])`) — renders 1440×3120 PNGs into `build/screenshots/` (create dirs; path from `System.getProperty("user.dir")`) for: `01_laconic.png` (adjective, short), `02_obsequious.png`, `03_incontrovertible.png` (long word), `04_long_definition.png` (long def + long example), `05_no_example.png` (no POS, no example), `06_empty_state.png`, plus `07_font_130.png` (fontScale 1.3, laconic) and `08_1080x2340.png`. Asserts files exist and are non-trivial.
4. `ApiUrlTest` — URL normalization rules.

## Gradle details
- `android { namespace = "com.jaybharti.vocabwall"; compileSdk = 35; defaultConfig { applicationId = "com.jaybharti.vocabwall"; minSdk = 26; targetSdk = 35; versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt(); versionName = System.getenv("VERSION_NAME") ?: "0.1.0" } }`; `buildFeatures { compose = true; buildConfig = true }`; Java/Kotlin target 17; `testOptions { unitTests { isIncludeAndroidResources = true; all { it.systemProperty("robolectric.graphicsMode", "NATIVE") } } }`; `packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }`.
- Signing: `signingConfigs { create("release") { … from env vars as in tech.md … } }`; `buildTypes.release.signingConfig = if (keystore file exists) release else debug`.
- `ksp { arg("room.generateKotlin", "true") }`.

## CI: `.github/workflows/android.yml`
- name "Android CI"; on: push (branches [main], tags ['v*']), workflow_dispatch. `permissions: contents: write`.
- Job `build` on ubuntu-latest, `defaults.run.working-directory: android`:
  1. actions/checkout@v4; actions/setup-java@v4 (temurin 17); android-actions/setup-android@v3; gradle/actions/setup-gradle@v4.
  2. `chmod +x gradlew`.
  3. `./gradlew --no-daemon testDebugUnitTest` (runs all unit tests incl. screenshot render).
  4. Upload `android/app/build/screenshots/` as artifact `wallpaper-screenshots` (actions/upload-artifact@v4, if: always()) and test reports `android/app/build/reports/tests/` as `test-reports` (if: always()).
  5. Decode keystore if secret present: `if [ -n "$ANDROID_KEYSTORE_BASE64" ]; then echo "$ANDROID_KEYSTORE_BASE64" | base64 -d > $RUNNER_TEMP/release.jks; echo "ANDROID_KEYSTORE_PATH=$RUNNER_TEMP/release.jks" >> $GITHUB_ENV; echo "SIGNING=release" >> $GITHUB_ENV; else echo "SIGNING=debug" >> $GITHUB_ENV; fi` with env from secrets (ANDROID_KEYSTORE_BASE64, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, ANDROID_KEY_PASSWORD) — secrets passed via `env:` only, never echoed.
  6. `./gradlew --no-daemon assembleRelease` with env VERSION_CODE=${{ github.run_number }}, VERSION_NAME = tag name without leading v on tags else `0.1.0-dev.${{ github.run_number }}`, and the signing env vars.
  7. Rename APK to `vocab-wall-${VERSION_NAME}.apk` (find under app/build/outputs/apk/release/*.apk), upload artifact `vocab-wall-apk`.
  8. On tags only: `softprops/action-gh-release@v2` with `files: android/app/build/outputs/apk/release/vocab-wall-*.apk`, `name: Vocab Wall ${{ github.ref_name }}`, body mentioning the signing mode (`${{ env.SIGNING }}`-signed) and install steps link to README.
