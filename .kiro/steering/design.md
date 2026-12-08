---
inclusion: always
---
# Design — Vocab Wall

**One look only.** Pure black AMOLED background (`#000000`) with white and grey type. No colour, no gradients, no images, no themes, no light backgrounds anywhere (wallpaper *or* app). Polished, minimal, premium: a single word set beautifully in the dark, readable at a glance between home-screen widgets and the dock.

(History: an earlier brief asked for 5+ photo/gradient/paper themes. Jay replaced it on 2026-12-08 with this single black look. Do not build themes, photo handling or a credits screen for photos.)

## Research findings (Dec 2026) that still apply
| Source | Finding | Rule for us |
|---|---|---|
| Material 3 Expressive — editorial treatments (m3.material.io/styles/typography/editorial-treatments, /blog/building-with-m3-expressive) | Type can dominate the screen for hero moments; emphasized type marks the one thing that matters; strong scale contrast; spring motion; "effects" springs for opacity. | The headword is the hero: large refined serif. Everything else steps down sharply in size and brightness. |
| Google expressive-design research (design.google/library/expressive-material-design-google-research) | Avoid crowding the screen with several large elements; clear scale and placement. | Exactly one large element. Everything aligned on one centred axis. |
| NN/g text contrast; WCAG 2.2 | Body ≥ 4.5:1, large ≥ 3:1. | On `#000`: `#CFCFCF` ≈ 13:1, `#9A9A9A` ≈ 7.4:1, `#8A8A8A` ≈ 6:1 — all pass. Never go dimmer than `#808080` for text. |
| Lock/home-screen wallpaper guides (dailywall.app, DreamPixel, iScreen, androidayuda, 2026) | Keep the top clear for clock/widgets and the bottom clear for dock; one block of text, not scattered lines; home screens need calm compositions; short is sweet. | Text block lives in the **middle 40%** of the height, centred. |
| Plume, Eachday, WordShine, "A New Word Every Day" (word-of-the-day apps) | The best feel like reading, not gaming: serif headword, small-caps part of speech, hairline rule, no streak guilt. | Dictionary idiom in the dark; no gamification. |
| AMOLED power | Black pixels are off on OLED. | True `#000000` background, small lit area, no animation loops. |

## Fonts (bundled OFL, `app/src/main/assets/fonts/`) — pairing chosen 2026-12-08
Three pairings were rendered on black at 1440×3120 and compared (`docs/design/font-pairings.png`): A) Instrument Serif + Inter, B) **Cormorant Garamond + Manrope**, C) Fraunces Light + Inter. **B was chosen**: Cormorant's Garamond-style high contrast and open counters read as the most refined and "book-like" at headword size on pure black; Manrope's geometric-humanist forms give a calm, modern body that doesn't compete. A was elegant but condensed/editorial-news; C's hairlines at opsz 144 broke up at phone scale.
- `cormorant_garamond_medium.ttf` (wght 500) — headword.
- `cormorant_garamond_semibold.ttf` (wght 600) — app display/headline text.
- `cormorant_garamond_italic.ttf` (italic wght 500) — example sentence.
- `manrope_regular.ttf` (wght 420) — definition, body UI text.
- `manrope_medium.ttf` (wght 500) — labels, buttons.
- `manrope_semibold.ttf` (wght 600) — part of speech (small caps), overlines, titles.
Cormorant has a small x-height: the headword target is `0.178 W` (not 0.165) and the example size is `0.045 W` (not 0.040). Manrope body stays `0.040 W` with letter-spacing `0.005 em`.

## Wallpaper layout (canvas W × H; S24 Ultra 1440 × 3120 but must work at any size)
- **Safe band**: all text inside the vertical band `0.30 H … 0.70 H` (the middle 40%). The block is centred vertically on `0.50 H` and horizontally on `0.50 W`. All lines **centre-aligned**.
- **Text column width**: `0.80 W` (margins `0.10 W` each side).
- Order and style (sizes are relative to W, then multiplied by the user font-scale 0.8–1.3):
  1. **Part of speech** — above the headword. Small caps look: uppercase, Manrope SemiBold, `0.026 W`, letter-spacing `0.22 em`, colour `#8A8A8A`. Omit if empty.
  2. **Headword** — Cormorant Garamond Medium, colour `#FFFFFF`, target `0.178 W` (~256 px on 1440), letter-spacing `-0.01 em`. Max 2 lines. Auto-shrink in 3% steps down to `0.080 W` until the longest line fits the column and the block fits the band; break only at spaces/hyphens (not mid-word) — if a single word can't fit even at the floor, shrink further rather than breaking it.
  3. **Divider** — centred hairline, width `0.10 W`, thickness `max(1 px, 0.0010 W)`, colour `#FFFFFF` at 18% alpha (≈ `#2E2E2E`).
  4. **Definition** — Manrope Regular, `0.040 W`, line-height 1.42, colour `#CFCFCF`, max 4 lines.
  5. **Example** (optional) — Cormorant Garamond Italic, `0.045 W`, line-height 1.40, colour `#9A9A9A`, max 3 lines, wrapped in typographic quotes “…”.
- **Spacing** (relative to W, scaled with font-scale): POS→headword `0.022 W`; headword→divider `0.050 W`; divider→definition `0.050 W`; definition→example `0.036 W`.
- **Fit algorithm**: measure the full block with `StaticLayout` (ALIGN_CENTER; hyphenation off for headword; `HYPHENATION_FREQUENCY_NORMAL` for body on API 29+). If taller than the band (`0.40 H`): (1) shrink body + example together in 4% steps down to 75% of their target; (2) reduce example to 2 lines, then drop the example; (3) ellipsize definition at 4 then 3 lines; (4) shrink headword further. Never draw outside the band.
- **Empty state** (no words yet / not configured): the headword slot shows “vocab wall” in Cormorant Garamond Medium at `0.12 W`, `#FFFFFF`; below the divider, Manrope Regular `0.036 W` `#8A8A8A`: “Open the app to connect your word list.”
- No other elements: no meta line, no dates, no counters, no icons, no shadows.

## Motion & battery
- Draw only on: visibility → true, surface changed, rotation event, settings change, and during a fade.
- **Fade between words**: 600 ms total — old block fades out over the first 250 ms, new block fades in over the last 350 ms (ease-out cubic), ~30 fps, then stop. Implement by drawing the black background then the block with `Paint.alpha` / `canvas.saveLayerAlpha` — no full-screen bitmap snapshots needed because the background is flat black. No fade when not visible (swap instantly) and none in previews.
- Ignore `onOffsetsChanged` (no parallax). No continuous animation.

## App UI — dark only (Compose, Material 3)
- **Always dark.** Use a fixed dark M3 `darkColorScheme` (no light scheme, ignore system light mode, no dynamic colour — dynamic colour can add hue we don't want). Background and surface `#000000`; `surfaceContainerLowest #050505`, `surfaceContainerLow #0C0C0C`, `surfaceContainer #121212`, `surfaceContainerHigh #1A1A1A`, `surfaceContainerHighest #222222`; `onSurface #EDEDED`; `onSurfaceVariant #A0A0A0`; `outline #3A3A3A`; `outlineVariant #262626`; `primary #FFFFFF`, `onPrimary #000000`, `primaryContainer #2A2A2A`, `onPrimaryContainer #FFFFFF`; `secondary #CFCFCF`; `tertiary #BDBDBD`; `error #FF8A80`. Monochrome everywhere.
- Window background, splash, status/navigation bars: black (`enableEdgeToEdge` with dark system-bar style; `android:windowBackground` `#000000` in the theme; `Theme.SplashScreen` with `windowSplashScreenBackground #000000` and a white icon). **No white flash** at any launch stage — the base XML theme must be a dark `Theme.Material3.Dark.NoActionBar` parent (from `com.google.android.material:material` 1.12.0) or `android:Theme.Material.NoActionBar` with black window background.
- Typography: Cormorant Garamond (SemiBold for display/headline, Medium for large text) and Manrope for title/body/label. Load with `androidx.compose.ui.text.font.Font(path = "fonts/…", assetManager = context.assets)`.
- Shapes: 24–28 dp rounded containers on `surfaceContainerLow` with a 1 dp `outlineVariant` border; generous 24 dp page padding; 16 dp gaps. Buttons: primary = white filled with black text; secondary = outlined.
- Screens:
  1. **Onboarding** (first launch, 3 pages, pager dots): (a) hero — live wallpaper preview (renderer output) in a phone-shaped frame cycling sample words with the same fade, title “Words that find you” (Cormorant Garamond), one-line subtitle in grey; (b) connect — Worker URL + token (masked with reveal), “Test connection” calling `GET /api/words?limit=1`, friendly result text; Skip allowed; (c) “Set as wallpaper” (ACTION_CHANGE_LIVE_WALLPAPER with our component) + Done.
  2. **Home / Settings**: large live preview (phone-shaped 9:19.5, rounded 32 dp, 1 dp outline, renders the current word via `WallpaperRenderer` into a Bitmap at ~1/3 scale; tap to preview the next word). Then: rotation interval slider 5–120 min (default 10) with value label; font size slider 80–130%; actions: **Set as wallpaper**, **Sync now** (spinner, then “Synced 2 min ago · 37 words”), **Mark current word known**. Connection section (URL, masked token, Test). Links: **Words**, **About**.
  3. **Words**: search field, filter chips All / Learning / Known with counts, rows with headword in Cormorant Garamond Medium 26 sp, POS overline (Manrope SemiBold, tracked, grey), one-line definition, trailing toggle (known = filled check; learning = outlined circle). Known rows at 55% alpha. Empty state: large serif “Aa” in `#2A2A2A` and guidance text.
  4. **About**: short blurb; honest build note (“Code generated by Kiro (Opus) from specs, steering and prompts written by Hark; Hark orchestrated, reviewed, deployed and made the icon”); fonts (Cormorant Garamond, Manrope — SIL OFL 1.1); open-source libraries; version.
- Launcher icon: adaptive icon PNGs provided in `res/mipmap-*` (black background, white serif mark). Monochrome layer provided.
- Motion: springs `spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)`; `AnimatedContent` fades for preview word changes.

## Screenshot review checklist (before release)
- Block visually centred; nothing above `0.30 H` or below `0.70 H`.
- Headword never clipped or broken mid-word; long words (“incontrovertible”, “obsequiousness”, “pusillanimous”) shrink gracefully.
- Long definition + long example still fit with breathing room.
- Hierarchy reads instantly: word ≫ definition > example > POS.
- Empty state looks intentional.
