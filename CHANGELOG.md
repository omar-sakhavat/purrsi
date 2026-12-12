# Changelog

Notable changes to Purrsi. Versions follow `vX.Y.Z` tags on `main`; the numeric
suffix in the project's internal notes (v13.x, v14.x) maps to these releases.

## 2.0.0 (`versionCode 29`)

The UI release. Nothing new to configure — every screen was opened, measured and rebuilt.

### One sheet shell instead of five
The settings sheet, studio, pet, see-&-ask, theme picker and clipboard panel each had their own
`AnimatedVisibility`, their own scrim alpha (0.62 / 0.72 / 0.76), their own corner radius (24 / 26dp)
and their own enter offset (`it / 3`). Not one could be thrown away with a drag. `DexSheet` now owns the
shared shell — scrim that closes on tap, spring slide, grabber, drag-down-to-dismiss (96dp, the panel
follows the finger), one radius, one padding, and a **close button pinned to the header** so it can
never scroll away. Sheets keep their own surface colour: the theme picker still paints the theme it is
previewing.

The clipboard panel used to float 80dp above the bottom edge inside a second card — it is a sheet now,
and sits where the thumb already is.

### Press feedback on every control
`Modifier.dexPress` replaces bare `clickable` on tiles, tab buttons, the dock, the studio D-pad and
sheet actions: scale to 0.94 on **press-down** (not on release), a haptic tick, an accent glow while
held. The system ripple was nearly invisible on the dark themes, so a tap looked like nothing happened
until the next screen appeared.

### Motion that means something
- `rememberStagger(index)` — list cards rise 10dp and fade in, 40 ms apart, capped at six. Applied to
  the pet shop.
- `rememberPulse(ticket)` — a value that just changed gives one small pulse.
- `rememberBreath()` — a slow 1.5 % breath for hero areas.
- Studio tabs cross-fade with a 6dp rise (220/160 ms) instead of a jump-cut.
- Home tabs cross-fade with a 6dp rise instead of an instant swap.

All of the above is zeroed by **Reduce Motion**; haptics follow the in-app switch and the phone's
setting. Reduced motion removes the movement, never the information.

### Delivery
The build report was arriving as text only: the APK was concatenated into one `bytes` object before
upload, so a 45 MB upload blew the 120 s timeout and the pipeline quietly fell back to a message. The
upload streams the file now and retries a reset connection; unit tests cover the multipart body, the
declared `Content-Length` and the retry. The APK reaches Telegram again.

### Tidying
One spacing/type/icon/touch scale (`DexMetrics`) at the new call sites, `UI-AUDIT.md` records the
surface-by-surface audit that drove the release. `dexPress` no longer installs a ripple *and* a scale —
one indication only.

## 1.9.2 (`versionCode 28`)

A full debug pass: every tab, every sheet, all thirteen themes, and the paths a user actually walks.

### Dead taps removed (all thirteen themes)
- «ببین» on the themed home opened the **clipboard** panel: the skinned stage received `onOpenSee` and
  never forwarded it into `DexHomeActions`. Wired, and the silent fallback was deleted so it can never
  degrade again.
- The glass dock's mark button was `onClick = {}` — an unlabelled button with no action.
- Island «فرمان» called a window that opens *under* the island, so tapping it looked like nothing
  happened. It enters voice now.
- Island torch tile: the toggle worked, the tile never lit up because its state was hard-coded `false`.
- The remaining `onClick = {}` hits are deliberate: taps inside a sheet that must not fall through to
  the scrim. Each one is commented as such.

### Duplicated navigation and clipped docks
- On the Voice tab the themed screens drew a three-tab switcher **and** a five-button dock plus the
  bottom nav: three navigation surfaces in ~200dp. The tab row is now hidden on Voice and kept on
  Chat/Hub, where it is the only one.
- `DexFitBox` floor raised 0.72 → 0.86 so captions never shrink to ~7sp, and a theme that cannot fit
  even at that floor now falls back to a scroll instead of showing a card cut in half (GLASS and EMBER
  are genuinely taller than a 760dp phone). Verified in the rendered screenshots: all thirteen homes
  end with their own last row, none is clipped.

### Contrast
- The crystal dock group painted white icons on a light chip on light themes (the HOLO mic was
  almost invisible). On light palettes the dock now uses the theme's contrast-checked content colour,
  and every dock button carries a content description.

### Text that was quietly wrong
- `DexSmartRewrite`: the ASCII→Persian comma pass turned `1,000` into `1،000`, and the spacing pass
  could interact with times. Digits are now protected in both directions; regression tests added
  (`rewriteNeverBreaksNumbers`).

### Release channel
- APKs are delivered **only to Telegram** from now on; Google Drive is no longer used for builds and
  every file was removed from it.

## 1.9.1 (`versionCode 27`)

### The empty expanded island (regression from 1.8.2)
- The control row carried `Modifier.weight(1f, fill = false)`. `DexFitBox` measures its content with an
  **unbounded height**, and a weighted child in an unbounded column resolves to zero — so the row was
  measured, laid out and completely invisible. That is the black box with only a header in the report.
  The row wraps its content again; vertical placement is the fit box's job.
- The expanded island no longer reserves an estimated 268/352dp for rows that no longer exist: it is
  measured. Header + moment + controls are counted, media adds 58dp, focus adds 14dp.

### A picture for the state that broke
- `V190ExpandedIslandScreenshotTest` renders the expanded island (idle, timer running, listening) into
  `build/skin-shots/island_expanded.png` on every CI run. State and size unit tests could not have caught
  this: every number was right, the measurement was wrong. Only a picture shows it.

## 1.9.0 (`versionCode 26`)

### The build reports to your phone
- Every signed build now posts itself to Telegram: pass/fail, branch, commit, version, run link, and the
  arm64 APK attached when the Bot API can carry it.
- `tools/telegram_report.py` follows the API's own rules: multipart cap 50 MB (with an explicit message
  instead of an opaque 400 when a file is bigger), 4 096-character text cap, `retry_after` honoured on
  429, and the token never printed or echoed.
- Credentials live in GitHub Secrets (`TELEGRAM_BOT_TOKEN`, `TELEGRAM_CHAT_ID`), never in the repo.
- The step runs with `always()`, so a failed build is the one that definitely reports.

## 1.8.2 (`versionCode 25`)

### The island stops wasting its own area
- The contextual card is hidden on short screens, but its 6dp spacer was not: the expanded island carried an
  invisible band above the control row and measured taller than it drew. Two visible consequences in one
  report: dead space under the tiles, and a tile row pushed to the very top.
- The control row is centred in the height that is left, and the expanded content is measured and scaled
  with `DexFitBox` (min 0.80) instead of being given an estimated height.

### One design standard
- `DexMetrics`: the only place a size may be written down. A 4dp space grid (2dp hairlines), a 48dp touch
  minimum with a 40dp dense variant for the island only, a 4dp icon ladder, a seven-step type ladder
  (10 → 28sp) with a Persian step (+6 %, because Vazirmatn's x-height is smaller than Latin's), card
  padding/gaps, tile heights, and per-family radii (pixel themes are square, glass is 24dp).
- The pet card, the tab actions and the island fit box all read from it now; the ad-hoc 46/48/74dp and
  9/10/11.5sp values they used before are gone.

## 1.8.1 (`versionCode 24`)

The layout round: the home screen fits, the buttons belong to their theme, and nothing on screen is a
secret or a cut-off line.

### One screen, no scrolling
- `DexFitBox` measures each theme home once and either lays it out naturally or scales the whole block
  down so every row is visible. The shop's last rows (the gift, the coin total) are no longer cut off
  mid-line. Width is capped so a sentence does not run the full width of a panel, and the block is
  centred as in iOS instead of being stretched edge to edge.
- Header and tab rows size themselves from the real width budget: actions shrink 48 → 34 dp before
  anything is pushed off the screen edge, so the settings button is never half outside the phone.

### Buttons follow the theme
- Per-theme tile heights and rhythm (ARCADE 56, BRUTAL 62, MATRIX 46, light themes 56, dark 50; stacked
  tiles 52–80), and per-theme bento card heights. One 74 dp block on all thirteen was why they still
  read as one app with thirteen palettes.

### Text that was wrong, not just tight
- The cyber ticker printed the same sentence twice and both "◢" ends were cut off by a `scaleX = 1.08`
  that pushed the strip past the screen. It is screen-wide, clipped, and shows the speech, or one tagline
  — never a duplicate of the status card below it.
- The pet card's stage/trait chip rendered as floating transparent text («این چیه؟»). It is now a level
  badge (LV.1/2/3) with the stage name under it, and the trait on its own coloured line.
- The free-quota line in Settings broke mid-sentence with the reset clock alone on a line. It is two short
  lines now, with Persian digits on the clock.

### Dead taps and duplicated UI
- The big "Active on screen" status card did nothing. It now grants overlay access when that is the
  missing permission, and otherwise opens Studio.
- The pet sheet's only Close button sat at the bottom of a list taller than the phone. A close control
  stays in the corner regardless of scroll.
- The three stat columns in the pet sheet are equal thirds (a large font pushed the third one off the card).

### Privacy
- The island was reading the *encrypted* notification value and displaying and speaking it
  (`V/J+e+tJj2E6r0qMf+GYjK+…`). All readers now go through a decrypting accessor, and anything that still
  looks like stored ciphertext is dropped before it can be shown (`DexSecretBox.looksLikeSecret`).

### CI
- A `dev` push builds debug-signed again (it never publishes); the release rule that refuses a
  debug-signed official build still holds for `main` and tags.
- The signing step verifies the decoded keystore is a non-empty file instead of trusting an env var.
- The release check compares against `origin/main`, not a local branch.

## 1.8.0 (`versionCode 23`)

The release where the pet becomes a creature, focus becomes real, and the island starts thinking.

### The pet has a life (not just an animation)
- **Stages**: Kitten → Teen → Adult, derived from care points, each stage less needy than the last.
  An adult Purrsi looks after himself, which is exactly the promise the CES-2026 pocket pets made.
- **A trait that came from you**: playful / lazy / gentle / curious, scored from what you actually did
  (petted, played, talked, focused). It changes the lines he says, not just his colours.
- **An economy with no money in it**: petting and focus sessions earn coins; coins buy accessories.
  Three new accessories ship with the shop (star scarf, mint bow, moon collar), drawn from primitives.
- **No punishment for absence.** Coming back after hours earns a small gift and a "I missed you",
  never a penalty. This is the single most successful mechanic in Finch and it is now here.
- **«روزِ پرسی» became a card**: stage, trait, coins, care progress to the next stage, the last seven
  days of real screen time, and one honest sentence. It is the first block on every one of the 13
  themes, and tapping it opens the new pet sheet.

### Focus is real
- Blocking the apps you choose while a 25-minute session runs: the accessibility service sends them
  home and offers a 5-minute break, with a 3-second debounce and hard-coded escape routes (launcher,
  system UI, settings, Purrsi itself are never blocked).
- Weekly screen-time report with an explicit usage-access switch, a block list built from the apps
  that are actually installed, and a screenshot-library retention choice (30/90/365 days).
- A finished focus session pays 4 coins, so the loop closes: focus → coins → the cat.

### See & ask, and a searchable screenshot library
- One tile ("ببین") opens three plain-language questions (what does this say / translate / summarise),
  then shows the answer with a copy action.
- Every looked-at screen is indexed for later search. The search is Persian-aware: Arabic yeh/kaf
  are unified, ZWNJ is treated as a space, and Persian/Arabic digits are folded — so "ميخوام" finds
  "می‌خوام". Nothing is read automatically and nothing leaves the phone.

### Persian that is actually typed correctly
- Instant local rewrite ("tidy"): half-spaces (می‌خوام، کتاب‌ها), Arabic letter forms, `،` and `؟`
  in Persian text only, spacing around Latin punctuation. Idempotent by contract, and it never
  touches digits, because a phone number in a message must survive.

### Feel
- One motion system (`DexMotion`): 110 ms tap, 180 ms flips, 220 ms enter, 160 ms exit, 350 ms commit,
  critically-damped spring by default, and everything collapses to 0 with the system's reduced-motion
  flag while the *state change* stays visible.
- `DexHaptics`: tick / click / confirm / pet / reject / celebrate, built on the platform's
  action-oriented constants with a waveform fallback, and a switch in the pet sheet.

### Island
- A **contextual moment card** in the expanded island, with tested precedence:
  timer > prayer within 15 minutes > low battery > media > charging > focus. It shows the one number
  that matters and, when relevant, a progress bar.

## 1.7.2 (`versionCode 22`)

### Fixed (found by reviewing all 13 rendered themes myself)
- **The day strip sat below the fold in six themes.** It was appended to the end of a scrollable column, so
  Matrix, Sakura, Ember, Ocean, Gold and a few others never showed it. It is now the first block under the
  header in all thirteen.
- **The pet's autonomous behaviour never reached the screen.** The mind picked nap / yawn / hop / groom /
  play / wander, but the atlas only ever received a pose, so the sprite played the same idle loop. The
  engine now takes the act (`specForAct`) and the sprite prefers it whenever Purrsi is otherwise idle.
- Added the five missing idle micro-acts to the atlas (yawn, hop, nap, groom, wander) as windows of
  existing clips, so no new art and no APK growth.

## 1.7.1 (`versionCode 21`)

Reported by the user after 1.7.0: «هیچ تغییری نمی‌بینم». Correct — 1.7.0 shipped three changes that were
real but invisible on the home screen. This release makes them visible, and fixes what hid them:

### Fixed
- **Ambient effects disappeared after 20 s of idle.** `animatedEffects` turns false when the screen is calm,
  and every FX entry point did `if (!enabled) return`, so the whole new graphics layer vanished and the
  themes looked identical to the previous release. They now render a still frame instead of nothing, and
  opening the home screen re-stamps the calm clock (`DexSkinState.keepAwake()`).
- **The FX layer could measure to zero height.** It used `matchParentSize()` on a wrapper that had no
  intrinsic height; the hero box now owns a 262 dp height.
- **The island redesign was not in the app.** `DexIslandActions` existed and was tested but nothing used it;
  the expanded island still drew 17 controls. The bar is now the contextual six-slot row (max three when
  compact).
- **Sakura showed invented history** ("three deep breaths today", "25 min focus yesterday"). It now shows
  today's real numbers and the streak.

### Added (visible)
- `ui/skin/DexSkinDayStrip.kt`: «روزِ پرسی» on every theme's home — a 24-hour sparkline of what actually
  happened today, the streak, and one plain sentence. Focus sessions, voice turns and pets are recorded
  into it.

## 1.7.0 (`versionCode 20`)

### Living companion (research-driven)
- `feature/pet/DexPetMind.kt`: Purrsi now runs a real autonomous state machine (watch, look around, yawn,
  groom, play, nap, wake, wander, hop, perk-up). Idle is where a virtual pet's budget belongs, so this is
  where it went: weighted choices (never the same act twice in a row), night/hunger/charge aware, and it
  is silent while you talk to it. Pure + unit tested (`V170PetMindTest`).
- `ui/skin/DexSkinLife.kt`: a living rig for the sprite — eye contact with the last touch, breathing
  weight, a squash-and-spring on every pet, a contact shadow that tightens when awake and spreads in a
  nap. `graphicsLayer` only: no re-layout, no re-measure.
- A short first-person mumble after a touch, cleared after 2.6 s, so it never fights the transcript.

### Graphics pass
- `ui/skin/DexSkinFx.kt`: a shared Canvas FX kit (dust, aurora, scan line, tick ring, spark burst, sonar,
  VU meter, stars, glow pulse, HUD corners). Pure drawing, zero assets, zero APK growth, off with
  `animatedEffects`.
- EMBER, OCEAN and GOLD stop sharing one glow ring: each now has its own hero art (campfire heat shimmer
  + embers, caustic bands + tide arc + bubbles, engraved plates + guilloche rosette + ledger ticks).

### Dynamic Island
- `ui/DexIslandActions.kt`: the action bar is now contextual — six ordered slots (Mute, Shot, Torch,
  Timer, Music, Reply), at most three while compact, and a slot that cannot do anything is not shown.
  Removed: the layout toggle, the duplicate recorder and the per-preset timer row. Tested in
  `V170IslandActionsTest`.

### New feature
- `feature/pet/DexPetDay.kt`: «روزِ پرسی», a local diary of the day (pets, focus, voice turns, prayer
  reminders) with a streak and one honest sentence summarising it. No upload, no guessing.

## 1.6.1 (`versionCode 19`)

### Fixed
- **Overlay panel toggles were dead.** The floating panel rendered «نشان بده», «حرکت» and «رقص» as
  cards, plus a row of timer slots, but none of them was connected to an action. Each now maps to
  real behaviour, and every default parameter falls back to a control the app already had so a
  future caller cannot ship a dead tap again.
- **One vocabulary for tile labels.** `HomeTile` now owns its Persian and English labels, so the
  overlay and the home cannot drift apart or show different words for the same action.
- Added `tools/check_notification_privacy.py`: fails the build if a secret-shaped value (`apiKey`,
  `token`, `sealed`, a `purrenc1:` string or a long base64 literal) is passed into notification text.
  A notification on the user's phone showed a 32-character base64 blob; this guard stops that class.

## 1.6.0 (`versionCode 18`)

### Changed
- **One skin, one layout.** MATRIX, SYNTHWAVE, SAKURA, EMBER, OCEAN and GOLD all rendered through
  `GenericHome`, so six themes shared a single structure and only changed colour. Each now has its
  own composition in `DexSkinLayouts.kt`: a shell-prompt list, a sun-disc horizon with a console
  strip, a petal ring with round chips, a heat ladder with the cat at the bottom, a tide sheet, and
  an engraved ledger with a 2x2 plate.
- `TileInfo` now carries its own `HomeTile`, so per-tile surfaces can branch without re-deriving it.

## 1.5.1 (`versionCode 17`)

### Added
- **Asymmetric bento home block.** The four equal home tiles became a 1.5x
  hero cell (caption, large value, five progress ticks) plus a column of three
  small cells, drawn through `skinSurface` so each skin keeps its own shape
  language. Skips ARCADE, BRUTAL and HOLO, and falls back to the plain grid
  above fontScale 1.3.
- **Spring entrance on the home spine.** The home column arrives with
  `spring(dampingRatio = 0.75, stiffness = 380)` and is gated on
  `DexSkinState.animatedEffects`, so reduced-motion users get the final state.

### Fixed
- `TileInfo` / `tileInfo` widened to `internal` so the bento block can reuse
  the existing tile labels, icons and actions instead of duplicating them.

## Unreleased

### Fixed
- **CI never built pull requests into `dev`.** `pull_request` matched only
  `main`, and the build job itself was disabled for every `pull_request` event,
  so a PR into `dev` ran only the source guard and could be merged unbuilt.
  PRs are now built and tested (PR builds stay debug-signed and are never
  published).
- **Every push queued two identical 20-minute CI runs.** Added a `concurrency`
  group so a superseded run is cancelled.

### Changed
- `MainActivity.kt` split from 2,955 lines into the activity plus
  `ui/MainToolbar.kt`, `ui/StageHosts.kt`, `ui/VoiceStages.kt` and
  `ui/ChatConsoleStage.kt`. No behaviour change.

## 1.4.1 (`versionCode 16`)

### Added
- Live assistant status is announced accessibly.
- Visible home status and accessible Dynamic Island actions.

### Security
- Stale agent runs can no longer clear newer state.
- Ambiguous legacy routine targets fail closed.
- Confirmation is required before opening phone and SMS links.
- Routine replay requires stable view identity.

## 1.4.0

### Added
- Wave 6: on-device OCR (Tesseract for Persian/Arabic, ML Kit for Latin).
- Wave 7: pet moods and edge-walk routines, each behind its own switch.
- Voice-note timer and "look at my screen" answers on the island.

## 1.3.5 (`versionCode 14`)

See [docs/releases/1.3.5.md](docs/releases/1.3.5.md).

## 1.3.2 (`versionCode 11`)

### Added
- Responsive layout model (`ui/DexResponsive.kt`).
- Three simultaneous live activities on the Dynamic Island.
- Expanded settings: jump chips in a `FlowRow`, sliders, model/voice grid,
  three-column wardrobe.

### Fixed
- Expanded island panel raised from 208dp to 232dp so controls are not clipped.
