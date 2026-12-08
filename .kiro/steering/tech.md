---
inclusion: always
---
# Tech — Vocab Wall

## Repo layout
```
worker/     Cloudflare Worker (TypeScript) + D1 — MCP server at /mcp and REST at /api/*
android/    Android app (Kotlin, Compose UI, WallpaperService), Gradle Kotlin DSL, single :app module
.github/workflows/android.yml   CI: unit tests, Robolectric screenshot render, signed release APK, GitHub release on tags
docs/screenshots/               rendered wallpaper screenshots used by README
.kiro/      steering + specs (this folder)
```

## Worker (worker/)
- Runtime: Cloudflare Workers, free plan. **No Durable Objects.** Stateless MCP.
- Language: TypeScript strict. `wrangler` 4.x (devDependency), `compatibility_date = "2025-11-01"`, `compatibility_flags = ["nodejs_compat"]`.
- MCP: official `@modelcontextprotocol/sdk` **1.32.x**: `McpServer` from `@modelcontextprotocol/sdk/server/mcp.js` and `WebStandardStreamableHTTPServerTransport` from `@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js`. Create a fresh server + transport **per request** with `sessionIdGenerator: undefined` (stateless) and `enableJsonResponse: true`, then `await server.connect(transport); return transport.handleRequest(request)`. Tool input schemas use `zod` (v3.25+ / v4 as the SDK peer allows).
- Storage: D1 binding `DB`, database name `vocab-wall`. Schema via `worker/migrations/0001_init.sql` (wrangler d1 migrations).
- Tests: `vitest` + `@cloudflare/vitest-pool-workers` (0.23.x) using `defineWorkersConfig`, D1 migrations applied in a setup file with `applyD1Migrations(env.DB, env.TEST_MIGRATIONS)` (read with `readD1Migrations` in the config). Test token binding: `MCP_TOKEN = "test-token-not-secret"`. Use `SELF.fetch` for HTTP-level tests including JSON-RPC `initialize`, `tools/list`, `tools/call` against `/mcp` (send `Accept: application/json, text/event-stream` and `Content-Type: application/json`).
- Scripts in worker/package.json: `test` (vitest run), `typecheck` (tsc --noEmit), `deploy` (wrangler deploy), `e2e` (node scripts/e2e.mjs — real MCP client over HTTP, reads URL and token from env vars `VOCAB_WALL_URL`, `VOCAB_WALL_TOKEN`; never prints the token).

## Android (android/)
- Kotlin 2.0.21, AGP 8.7.3, Gradle 8.11.1 (wrapper committed), JDK 17, compileSdk 35, targetSdk 35, minSdk 26, package/applicationId `com.jaybharti.vocabwall`.
- Versions (use a `gradle/libs.versions.toml` catalog): Compose BOM 2024.12.01 (material3, ui, ui-tooling-preview), `org.jetbrains.kotlin.plugin.compose` 2.0.21, activity-compose 1.9.3, lifecycle-runtime-compose / viewmodel-compose 2.8.7, navigation-compose 2.8.5, Room 2.6.1 with KSP 2.0.21-1.0.28, WorkManager 2.10.0, androidx.security:security-crypto 1.1.0-alpha06, androidx.core:core-splashscreen 1.0.1, OkHttp 4.12.0, kotlinx-serialization-json 1.7.3 (plugin `org.jetbrains.kotlin.plugin.serialization` 2.0.21), kotlinx-coroutines-android 1.9.0, material-icons-extended from the BOM.
- Tests: JUnit 4.13.2, Robolectric 4.14.1 (`testOptions.unitTests.isIncludeAndroidResources = true`), kotlinx-coroutines-test, androidx.test core 1.6.1, Room testing.
- **Rendering must be a plain-Canvas renderer** (`render/WallpaperRenderer.kt`) that takes a `Canvas`, size, a `Word` (nullable → empty state), a font-scale and loaded typefaces, and draws the frame. The same renderer is used by: the WallpaperService engine, the in-app live preview, and the Robolectric screenshot test (`@GraphicsMode(GraphicsMode.Mode.NATIVE)`, `@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxxhdpi")`). This is how screenshots are produced in CI.
- Fonts are **assets** (`app/src/main/assets/fonts/*.ttf`) loaded with `Typeface.createFromAsset` so Robolectric native graphics can load them too.
- No code runs on the main thread that touches disk/network except tiny prefs reads.
- Release build: `isMinifyEnabled = true`, `isShrinkResources = true`, with proguard rules for kotlinx.serialization and Room. Signing config reads env vars `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`; if `ANDROID_KEYSTORE_PATH` is unset or the file doesn't exist, `release` uses the `debug` signing config.

## Local environment caveat
The authoring sandbox is linux-arm64 with no JDK/Android SDK, so Android code **cannot be compiled locally**. Write Android code carefully against the pinned APIs; CI (ubuntu-latest, x86_64) is the compiler of record. Worker code can be built and tested locally (`cd worker && npm test`).
