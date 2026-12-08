# Spec — vocab-wall Worker (worker/)

Follow `.kiro/steering/tech.md` and `.kiro/steering/security.md` exactly.

## Files to create
```
worker/package.json            name "vocab-wall-worker", type "module", scripts: test, typecheck, deploy, e2e, seed
worker/tsconfig.json           strict, moduleResolution "bundler", types ["@cloudflare/workers-types", "@cloudflare/vitest-pool-workers"]
worker/wrangler.toml           name = "vocab-wall", main = "src/index.ts", compatibility_date = "2025-11-01", compatibility_flags = ["nodejs_compat"],
                               [[d1_databases]] binding = "DB", database_name = "vocab-wall", database_id = "51b2b614-bee5-44bf-b505-254d2e3bba40", migrations_dir = "migrations"
                               [observability] enabled = true. NO account_id, NO vars containing secrets.
worker/migrations/0001_init.sql
worker/src/index.ts            router: GET / (health, no auth), /mcp (auth), /api/* (auth), 404 JSON otherwise
worker/src/auth.ts             bearer check, constant-time compare (timingSafeEqual over SHA-256 digests via crypto.subtle so lengths don't leak)
worker/src/db.ts               all SQL (prepared statements only, never string-concatenate user input)
worker/src/weights.ts          scoring function (pure, unit-tested)
worker/src/validate.ts         zod schemas shared by MCP and REST
worker/src/mcp.ts              McpServer factory registering the 5 tools
worker/test/*.test.ts          vitest workers-pool tests
worker/test/apply-migrations.ts setup file
worker/vitest.config.ts        defineWorkersConfig; miniflare bindings { MCP_TOKEN: "test-token-not-secret", TEST_MIGRATIONS }
worker/scripts/e2e.mjs         real MCP client e2e (see below)
worker/scripts/seed.mjs        seeds ~15 CAT/NMAT words via the MCP add_words tool using the real MCP client
```

## D1 schema (0001_init.sql)
```sql
CREATE TABLE IF NOT EXISTS words (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  word TEXT NOT NULL,
  word_key TEXT NOT NULL UNIQUE,          -- lower(trim(word)), for case-insensitive uniqueness
  definition TEXT NOT NULL,
  example TEXT,
  part_of_speech TEXT,
  source TEXT,
  added_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
  updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
  times_shown INTEGER NOT NULL DEFAULT 0,
  known INTEGER NOT NULL DEFAULT 0,       -- 0/1
  weight REAL NOT NULL DEFAULT 1.0
);
CREATE INDEX IF NOT EXISTS idx_words_known ON words(known);
CREATE INDEX IF NOT EXISTS idx_words_added ON words(added_at);
```
(`word` also satisfies "unique, case-insensitive" via word_key.)

## Validation (zod)
WordInput = { word: string trimmed 1..64, definition: string trimmed 1..300, example?: string ≤400, part_of_speech?: string ≤32 (normalize to lowercase, e.g. "noun","verb","adjective","adverb"), source?: string ≤64 }. `add_words.words`: array 1..200.

## Upsert semantics (add_words and POST /api/words)
- Key = lower(trim(word)). If new → insert. If exists → update definition/example/part_of_speech/source with the new non-empty values, set updated_at, **keep** known/times_shown/weight/added_at. Dedupe duplicates within the same batch (last one wins).
- Return `{ added: n, updated: m, words: [{id, word, status: "added"|"updated"}] }`.
- Use `DB.batch` for efficiency; `INSERT … ON CONFLICT(word_key) DO UPDATE …` with `RETURNING id, (xmax…)` is not available in SQLite — determine added vs updated by checking existing keys first in one `SELECT … WHERE word_key IN (…)` (chunk to ≤ 90 params).

## MCP tools (McpServer, names exactly)
- `add_words` — input `{ words: WordInput[] }` → upsert result (as JSON text content AND `structuredContent`).
- `list_words` — input `{ query?: string (matches word or definition, case-insensitive LIKE with escaped wildcards), known?: boolean, source?: string, limit?: 1..500 default 100, offset?: ≥0 default 0 }` → `{ total, words: Word[] }` ordered by added_at desc.
- `mark_known` — input `{ word?: string, id?: number, known?: boolean default true }` (one of word/id required) → `{ id, word, known }` or isError "not found".
- `remove_word` — input `{ word?: string, id?: number }` → `{ removed: true, id, word }` or isError.
- `stats` — no input → `{ total, known, learning, sources: [{source, count}], last_added_at, most_shown: [{word, times_shown}] (top 5) }`.
- Server info: name "vocab-wall", version "0.1.0". Include brief tool descriptions useful to agents (e.g. add_words: "Add or update vocabulary words for Jay's wallpaper. Keep definitions ≤15 words. source like gemini-YYYY-MM-DD.").
- Word JSON shape everywhere: `{ id, word, definition, example, part_of_speech, source, added_at, times_shown, known (boolean), weight }`.

## REST (all require bearer)
- `GET /api/words?limit=…&include_known=0|1` → `{ count, generated_at, words: [Word & { score }] }`, only `known = 0` unless include_known=1, sorted by score desc, limit default 500 max 1000.
- `POST /api/words` → body either `{ words: WordInput[] }` or a single `WordInput` → upsert result, 200. Invalid JSON/body → 400 `{ error, details }`.
- `POST /api/words/:id/known` → optional body `{ known?: boolean }` default true → `{ id, word, known }`, 404 if missing.
- `POST /api/words/:id/shown` → increments times_shown → `{ id, times_shown }` (used by the app; optional).
- `GET /` → `{ name: "vocab-wall", ok: true, mcp: "/mcp" }` without auth.
- Unknown route → 404 JSON. Wrong method → 405 JSON. Handler errors → 500 `{ error: "internal_error" }` (log message server-side only, never token).
- Respond with `content-type: application/json; charset=utf-8`.

## Weighting (weights.ts, pure)
`score = weight × recency × novelty × unknownBoost` where
- recency = 1 + 2·exp(−ageDays/7)  (fresh words up to 3×, decays over ~weeks)
- novelty = 1 / (1 + 0.15·times_shown)
- unknownBoost = known ? 0.25 : 1
Round score to 4 decimals. Unit-test monotonicity (newer > older, fewer shown > more shown, unknown > known).

## /mcp handling
- Accept POST (JSON-RPC). For GET return 405 (stateless server, no SSE stream) with `Allow: POST`; DELETE → 405.
- Per request: `const server = createServer(env); const transport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined, enableJsonResponse: true }); await server.connect(transport); const res = await transport.handleRequest(request); ctx.waitUntil(server.close()) or close after response`.
- Auth check happens before the transport sees the request.

## Tests (vitest workers pool) — must all pass with `npm test`
1. GET / health 200 without auth.
2. /api/words without token → 401; wrong token → 401; never echoes token.
3. POST /api/words single + batch; dedupe case-insensitive ("Laconic" then "laconic" → one row, status updated, known preserved).
4. GET /api/words excludes known, ordering by score (fresh unknown first), include_known=1 includes.
5. POST /api/words/:id/known toggles; 404 on missing id.
6. MCP over HTTP: `initialize` (protocolVersion "2025-06-18") returns serverInfo.name "vocab-wall"; `tools/list` lists exactly the 5 tools; `tools/call add_words` adds; `list_words` with query; `mark_known` by word; `remove_word`; `stats` counts. (Send `Accept: application/json, text/event-stream`. With enableJsonResponse the reply is JSON.)
7. MCP without token → 401.
8. weights.ts unit tests.
9. Validation: empty word / 65-char word / 201 words → 400 (REST) and isError or JSON-RPC error (MCP).

## scripts/e2e.mjs (real client)
Uses `Client` from `@modelcontextprotocol/sdk/client/index.js` + `StreamableHTTPClientTransport` from `@modelcontextprotocol/sdk/client/streamableHttp.js` with `requestInit: { headers: { Authorization: "Bearer " + process.env.VOCAB_WALL_TOKEN } }` against `${VOCAB_WALL_URL}/mcp`. Steps: connect (initialize), listTools (assert 5), callTool add_words with one test word `zz-e2e-test-<timestamp>` (source "e2e"), then `fetch GET /api/words?include_known=1` with bearer and assert the word is present, then callTool remove_word to clean up, then stats. Print a PASS/FAIL summary; exit 1 on failure. Never print the token or headers.

## scripts/seed.mjs
Same client; calls add_words once with the 15 seed words below, source "seed-2026-12-08"; prints the result counts.
Seed words (definition ≤ 15 words, example natural):
1. laconic (adjective) — using very few words; concise to the point of seeming curt. — “His laconic reply, ‘Fine,’ ended the debate.”
2. obfuscate (verb) — to make something deliberately unclear or hard to understand. — “The report obfuscated the losses behind jargon.”
3. ephemeral (adjective) — lasting for a very short time. — “Fame on social media is often ephemeral.”
4. pragmatic (adjective) — dealing with things sensibly and realistically rather than idealistically. — “She took a pragmatic approach to the budget cuts.”
5. equivocal (adjective) — open to more than one interpretation; deliberately ambiguous. — “The minister gave an equivocal answer about the tax.”
6. mitigate (verb) — to make something less severe, serious, or painful. — “Planting trees can mitigate urban heat.”
7. sanguine (adjective) — optimistic, especially in a difficult situation. — “Investors remained sanguine despite the slowdown.”
8. ubiquitous (adjective) — present or found everywhere. — “Smartphones have become ubiquitous in Indian cities.”
9. perfunctory (adjective) — done with minimum effort, as a routine duty. — “He gave the form a perfunctory glance and signed it.”
10. alacrity (noun) — brisk and cheerful readiness. — “She accepted the offer with alacrity.”
11. cogent (adjective) — clear, logical, and convincing. — “The author makes a cogent case for reform.”
12. intransigent (adjective) — unwilling to change one's views or to agree. — “Talks stalled because both sides stayed intransigent.”
13. venal (adjective) — open to bribery; motivated by money rather than principle. — “The venal official sold permits to the highest bidder.”
14. obsequious (adjective) — excessively eager to please or obey. — “The obsequious waiter hovered over every table.”
15. vindicate (verb) — to clear of blame or prove right. — “The final results vindicated her bold strategy.”
