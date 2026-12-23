# Rotation v2: exposure-aware, self-correcting rotation (0.3.0)

Status: implemented in 0.3.0. Supersedes the cycle pick in `.kiro/specs/android/spec.md` (WordRotator) for
the live wallpaper. The cycle rotator (`ItemRotator` / `WordRotator`) stays as the fallback when the local
impression log cannot be read, and its cadence code is shared with the new rotator.

## Problem (2026-12-23)
214 active rows: 45 words, 169 tips. Strict 1-in-2 alternation made each word come round ~4x per pass of the
tips (12-08 words had `times_shown` ~35, most tips 1-2). The rotation did not know what Jay had actually seen,
or for how long.

## Goals
1. Every active item is *read* (not just glanced at) at least once in every 24 h when the number of rotations
   allows it; otherwise every N days, with N measured and shown.
2. Track, per item, how many times it was shown and for how long it was really on screen.
3. Items seen a lot recently drop below less-seen items. Never-shown items go first.
4. Once every item has a real read in the last 24 h (equilibrium), keep balancing by decayed read credit.

## A. Exposure tracking (Android)

### Impression
An *impression* is one stint of one item as the current wallpaper item: from the moment it becomes the current
item until it is replaced. It accumulates **visible ms** only while all of these hold:
- at least one **non-preview** engine is visible (home and lock engines are a union: two visible engines count
  once; preview engines never count);
- the screen is interactive (`PowerManager.isInteractive`, `ACTION_SCREEN_ON` / `ACTION_SCREEN_OFF`);
- the item is the current item.

Durations use `SystemClock.elapsedRealtime()` (monotonic); `started_at` is wall-clock epoch ms of the first
visible millisecond. An impression that never became visible is not recorded (it was never seen).

Pure state machine: `rotation/ImpressionTracker.kt` (no Android deps, unit-tested). Android wrapper:
`data/ExposureRecorder.kt` (Room + REST), one per process in `AppGraph`.

### Storage
Room table `impressions` (DB version 2 -> 3, real `Migration(2, 3)`; words and pending known changes survive):

| column | type | notes |
|---|---|---|
| `id` | TEXT PK | random UUID, created in memory, so every flush is an idempotent upsert |
| `item_id` | INTEGER | server id of the word or tip |
| `started_at` | INTEGER | epoch ms (indexed) |
| `visible_ms` | INTEGER | only ever grows (`MAX(old, new)`) |
| `ended` | INTEGER 0/1 | 1 once replaced, or when a previous process died with it open |
| `posted` | INTEGER 0/1 | 1 once the server accepted it (or rejected it permanently) |

- Flushed (upsert) when counting pauses (visibility false, screen off) and when the item is replaced. All DB
  work runs on one background thread, in order. Rows still open when the process starts belong to a dead
  process: they are closed (`ended = 1`) and posted.
- Rows older than 7 days are pruned (on recorder start and after each sync).

### Read credit
- `r(d) = 0` if `d < 2 s` (a glance), else `min(1, (d - 2 s) / 18 s)`. About 20 s on screen = one full read.
- Per item over the 7-day log: decayed credit `C(i) = Σ r(d) · 0.5^(age / 24 h)` (age from `started_at`),
  `reads24(i) = Σ r(d)` over the last 24 h, `shows24(i)` = impressions in the last 24 h, `lastReadAt(i)` =
  latest `started_at` with `r > 0`, `shownLocally(i)` = any impression in the log.

## B. Selection (`rotation/SmartRotator.kt`, pure Kotlin)
Input: active items (known excluded) with `id`, `isTip`, server `score`, server `times_shown`; the impression
log; the current id; `now`; a `Random`. Output: the pick and the new tip counter. Deterministic for a given
(input, seeded Random).

1. **Pool** by kind mix:
   - **Even** (default): words and tips share one pool (fairness per item).
   - **1 in N**: the kind is chosen by exactly the old cadence (`TipCadence`, shared with `ItemRotator`:
     N-1 words then a tip; no tips -> words and the counter waits at "tip next"; no words -> tips), then
     steps 2-4 run inside that kind.
   - **Off**: words only.
2. **Anti-repeat**: exclude the current id and the last `K = min(20, pool / 3)` distinct items shown (latest
   impressions first). If that leaves nothing, exclude only the current id; if that leaves nothing, use the
   whole pool.
3. **Tier 0, starved** (`reads24 == 0`): picked whenever non-empty.
   - First the never-shown items (`times_shown == 0` on the server and no local impression), weighted random
     by quality.
   - Otherwise the item read longest ago: `lastReadAt` (null = never read = oldest) is bucketed into 2 h slots;
     the oldest slot wins and ties inside it are broken at random. Random tie-breaking keeps each pass from
     replaying the previous pass's order, and the 2 h bucket bounds how far it can reorder.
   - A glance does not count as a read, so a glanced item stays starved and comes back (after the anti-repeat
     window) ahead of items that were read.
4. **Equilibrium** (tier 0 empty): key `C(i) / q(i)`, lowest first. Items whose key is within `0.1` of the
   minimum (for one read, about 3.5 h of decay) are near-ties; pick among them weighted by `q`.
   - Quality `q(i) = sqrt(clamp(score, 0.5, 2))`, a 0.71-1.41 range. *Refinement of the brief's
     `clamp(score, 0.5, 2)`*: the server score already contains a times_shown novelty term, so the full 4x
     range would let the server's view of exposure (heavily shown 12-08 words -> 0.5, new tips -> 2) overrule
     the phone's real exposure data by 4:1. The square root keeps "higher score = slightly more often" at
     most 2:1.
5. Mark known: the item leaves `activeWords()` and the pool. New items from sync have `times_shown == 0` and no
   impressions, so they are never-shown tier 0 items and go first.

## C. Coverage (`rotation/Coverage.kt`)
- `readIn24h` = active items with `reads24 > 0`.
- `readsPerDay` = impressions with `r > 0` in the log (any item) / `max(1, min(7, log span in days))`. The
  floor of one day stops a short first session from overstating the rate. Null when there are none.
- `passDays = active / readsPerDay`. If `passDays <= 1` the 24 h guarantee holds; otherwise the guarantee is
  "every item within ~passDays days".
- Home screen, under the preview hint, `bodySmall` in `onSurfaceVariant`:
  `Read in last 24 h: 180 of 214 · full pass every ~1.3 days` (hours when under a day). Without data, only the
  first half.

## D. Server (Worker)
- Migration `0004_exposure.sql`: `total_visible_ms INTEGER NOT NULL DEFAULT 0`, `last_shown_at TEXT`.
- `POST /api/words/:id/shown` body (optional): `{ "visible_ms": int >= 0, "shown_at": ISO-8601 }`.
  Empty body or `{}` keeps the old behaviour (times_shown + 1, `last_shown_at = now`). `visible_ms` is capped at
  24 h. `shown_at` in the future is clamped to now. `last_shown_at` only moves forward (late offline posts do
  not rewind it). Invalid types -> 400. Response
  `{ id, times_shown, total_visible_ms, last_shown_at }`.
- `total_visible_ms` and `last_shown_at` appear in every word JSON (GET /api/words, list_words, list_tips).
- MCP `stats` gains `coverage: { active, never_shown, shown_last_24h, total_visible_ms, oldest_last_shown_at }`,
  and `most_shown` entries gain `total_visible_ms`.
- The phone posts each impression when it ends; failures stay queued (`posted = 0`) and are retried at the next
  impression end and after every sync. 400 and 404 are permanent (dropped). Auth is unchanged.

## Tests
- `SmartRotatorTest`, `SmartRotationSimTest`, `ImpressionTrackerTest`, `CoverageTest` (pure JVM).
- `DatabaseMigrationTest` (Robolectric): builds a version-2 database by hand, opens it with Room, checks the
  schema validates and rows survive.
- Existing `ItemRotatorTest`, `RotationMixTest`, `WordRotatorTest` unchanged.
- Worker vitest: shown body, columns, stats coverage.
