# Vocab Wall

A live wallpaper for Android that puts one vocabulary word at a time on your home screen: pure black, white serif, quiet grey definition. AI agents feed it words through a remote **MCP server** on Cloudflare; the phone syncs them and rotates a new word on every screen-on and every few minutes.

<p align="center"><img src="docs/screenshots/01_laconic.png" width="30%"> <img src="docs/screenshots/02_obsequious.png" width="30%"> <img src="docs/screenshots/04_long_definition.png" width="30%"></p>

- **Wallpaper**: one AMOLED look (#000000) with the word centred in the middle 40% of the screen, clear of top widgets and the bottom search bar / dock. The part of speech is in small caps, then a hairline divider, the definition and an optional italic example. Long words and definitions shrink to fit. Words fade softly when they change, and nothing animates otherwise.
- **Rotation**: a new word on screen-on / unlock and every N minutes (default 10). Order is weighted random (unknown and recent words come up more often) with no repeats until the cycle ends.
- **Sync**: WorkManager every 15 minutes, plus **Sync now**. Words are cached offline in Room.
- **App**: a dark-only Material 3 app with onboarding, a live preview, settings, a searchable word list with known/learning states, and **Mark current word known**.

## Architecture

```
AI agent (Gemini / Claude / Kiro / …) ──MCP over HTTPS──▶  Cloudflare Worker  ──▶  D1 (words table)
                                                         /mcp   (Streamable HTTP, stateless)
Android app (WorkManager sync) ─────REST over HTTPS──▶   /api/words …
```

| Part | Where | Notes |
|---|---|---|
| Worker | `worker/` | TypeScript, official MCP TypeScript SDK (`WebStandardStreamableHTTPServerTransport`, stateless; no Durable Objects), D1, vitest + workers pool |
| Android | `android/` | Kotlin, minSdk 26, targetSdk 35, Compose M3, `WallpaperService`, Room, WorkManager, EncryptedSharedPreferences |
| CI | `.github/workflows/android.yml` | Unit tests + Robolectric screenshot render, release APK, GitHub release on `v*` tags |
| Kiro | `.kiro/` | Steering (product, tech, design, security) and specs used to generate the code |

**Base URL:** `https://vocab-wall.jb-brain.workers.dev`
**MCP endpoint:** `https://vocab-wall.jb-brain.workers.dev/mcp`

All MCP and REST calls need `Authorization: Bearer <VOCAB_WALL_TOKEN>`. The token is called **"the Vocab Wall token"**. It lives only as a Cloudflare Worker secret and in Jay's password vault. It is never in this repo.

## For AI agents: how to add words

### Connect
- Transport: **Streamable HTTP** (stateless, JSON responses)
- URL: `https://vocab-wall.jb-brain.workers.dev/mcp`
- Header: `Authorization: Bearer <VOCAB_WALL_TOKEN>`, which is the Vocab Wall token. Ask Jay for it, or read it from the vault entry "Vocab Wall MCP token".

### Tools
| Tool | Input | What it does |
|---|---|---|
| `add_words` | `{ words: [{ word, definition, example?, part_of_speech?, source? }] }` (1–200) | Upserts. Matching is case-insensitive, so an existing word gets its definition/example updated and keeps its known state. |
| `list_words` | `{ query?, known?, source?, limit?, offset? }` | Search or filter the list |
| `mark_known` | `{ word? \| id?, known? = true }` | Takes a word out of rotation, or puts it back with `known: false` |
| `remove_word` | `{ word? \| id? }` | Deletes a word |
| `stats` | `{}` | Totals, known vs learning, counts per source, most-shown words |

### The Gemini revision workflow (exact steps)
1. Open **https://gemini.google.com** while signed in as Jay.
2. Open the **2–3 most recent revision chats** (verbal ability / vocabulary / RC practice) from the left sidebar.
3. Extract **every vocabulary word Jay got wrong, asked about, or that was defined** in those chats. Skip common words he clearly knows.
4. For each word, write:
   - `definition`: concise, **15 words max**, in plain English
   - `example`: one natural sentence that uses the word
   - `part_of_speech`: `noun`, `verb`, `adjective`, `adverb`, …
   - `source`: `gemini-YYYY-MM-DD`, using the date you ran this (e.g. `gemini-2026-12-08`)
5. Call **`add_words`** once with the whole batch (up to 200). Duplicates are fine because they merge.
6. Optionally call `stats` and report how many were added vs updated.

Example call:
```json
{
  "name": "add_words",
  "arguments": {
    "words": [
      { "word": "laconic", "part_of_speech": "adjective",
        "definition": "Using very few words; concise to the point of seeming curt.",
        "example": "His laconic reply, 'Fine,' ended the debate.",
        "source": "gemini-2026-12-08" }
    ]
  }
}
```

### Client config snippets
Replace `<VOCAB_WALL_TOKEN>` with the Vocab Wall token. Never commit it.

**Claude Desktop** (`claude_desktop_config.json`; uses the `mcp-remote` bridge):
```json
{
  "mcpServers": {
    "vocab-wall": {
      "command": "npx",
      "args": ["-y", "mcp-remote", "https://vocab-wall.jb-brain.workers.dev/mcp",
               "--header", "Authorization: Bearer ${VOCAB_WALL_TOKEN}"],
      "env": { "VOCAB_WALL_TOKEN": "<VOCAB_WALL_TOKEN>" }
    }
  }
}
```
(In Claude.ai / Claude Desktop "Custom connectors" you can also add the URL directly if your plan supports remote connectors with headers.)

**Kiro** (`~/.kiro/settings/mcp.json` or `.kiro/settings/mcp.json`):
```json
{
  "mcpServers": {
    "vocab-wall": {
      "url": "https://vocab-wall.jb-brain.workers.dev/mcp",
      "headers": { "Authorization": "Bearer ${VOCAB_WALL_TOKEN}" }
    }
  }
}
```

**Gemini CLI / Antigravity** (`~/.gemini/settings.json`):
```json
{
  "mcpServers": {
    "vocab-wall": {
      "httpUrl": "https://vocab-wall.jb-brain.workers.dev/mcp",
      "headers": { "Authorization": "Bearer $VOCAB_WALL_TOKEN" }
    }
  }
}
```

**Generic Streamable HTTP** (any MCP client):
```json
{
  "type": "streamable-http",
  "url": "https://vocab-wall.jb-brain.workers.dev/mcp",
  "headers": { "Authorization": "Bearer <VOCAB_WALL_TOKEN>" }
}
```

Raw JSON-RPC check with curl:
```bash
curl -s https://vocab-wall.jb-brain.workers.dev/mcp \
  -H "Authorization: Bearer $VOCAB_WALL_TOKEN" \
  -H "Content-Type: application/json" -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

### REST (used by the app)
- `GET /api/words?limit=500&include_known=0`: active words, sorted by score (weight × recency × novelty, and known words are down-weighted)
- `POST /api/words`: `{ words: [...] }` or a single word, with the same upsert as `add_words`
- `POST /api/words/:id/known`: body `{ "known": true|false }`
- `POST /api/words/:id/shown`: increments `times_shown`

## Install on a Samsung (S24 Ultra)
1. On the phone, open the **latest release** at https://github.com/Jay-2212/vocab-wall/releases and download `vocab-wall-<version>.apk`.
2. Open the APK. When Samsung asks, allow **Install unknown apps** for your browser or My Files (Settings → Apps → *your browser* → Install unknown apps → Allow). Then tap **Install**.
3. Open **Vocab Wall**. In onboarding (or Settings later), paste:
   - **Worker URL**: `https://vocab-wall.jb-brain.workers.dev`
   - **Token**: the Vocab Wall token (it is stored encrypted on the phone)
   - Tap **Test connection**, then **Sync now**.
4. Tap **Set as wallpaper**, then choose **Home screen** or **Home and lock screens**.
5. Adjust the rotation interval and font size in Settings if you like.

> **Debug key:** unless release-secret signing is configured in CI, the APK is signed with the committed `android/keystore/vocabwall-debug.jks` (password `android`, alias `androiddebugkey`). It is a public debug key for a sideloaded personal app, not a secret. Because every build uses the same key, updates install over the old app and keep your saved URL and token.
>
> **Signing note:** see the release notes for whether the APK is release-signed or debug-signed. If an update refuses to install over the old one ("App not installed… conflicts"), uninstall the old version first. Your words live on the server, so nothing is lost.

## Development
```bash
# Worker
cd worker && npm install && npm test && npm run typecheck
npx wrangler d1 migrations apply vocab-wall --remote
npx wrangler secret put MCP_TOKEN      # paste the Vocab Wall token when prompted
npx wrangler deploy
VOCAB_WALL_URL=https://vocab-wall.jb-brain.workers.dev VOCAB_WALL_TOKEN=... npm run e2e

# Android (needs JDK 17 + Android SDK; CI does this on every push)
cd android && ./gradlew testDebugUnitTest assembleRelease
```

## Who built what
This project was built with **Kiro CLI** (Claude Opus model, sub-agents) and orchestrated by **Hark**, Jay's AI assistant.
- **Kiro wrote** the application code: the Worker (MCP server, REST, D1 layer, weighting, tests, e2e/seed scripts), the whole Android app (wallpaper engine, renderer, rotation, sync, Room, Compose UI, tests) and the CI workflow. It also made the fixes after CI and review findings.
- **Hark wrote** the `.kiro/` steering and specs (including the design research in `.kiro/steering/design.md`) and the prompts. Hark also made the launcher icon and font instances, wrote this README, created the Cloudflare D1 database, generated and set the secret, deployed, seeded the words, ran the end-to-end checks and reviewed the screenshots. Hark also made four small CI and compile fixes by hand: SDK packages, an `AnimatedVisibility` overload, a missing `Duration` import, and timeouts on the screenshot step.

## Credits
- Fonts: [Cormorant Garamond](https://github.com/CatharsisFonts/Cormorant) and [Manrope](https://github.com/sharanda/manrope), both under the SIL Open Font License 1.1 (see `licenses/`).
- Built on the [Model Context Protocol TypeScript SDK](https://github.com/modelcontextprotocol/typescript-sdk), Cloudflare Workers + D1, and AndroidX / Jetpack Compose.

MIT licensed. See `LICENSE`.
