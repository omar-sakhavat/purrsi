# Changelog

Notable changes to Purrsi. Versions follow `vX.Y.Z` tags on `main`; the numeric
suffix in the project's internal notes (v13.x, v14.x) maps to these releases.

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
