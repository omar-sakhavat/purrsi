# Purrsi architecture

A map of the codebase for anyone changing it. Package `com.purrsi`, single Gradle
module (`:app`) plus `:tester`.

## Layers

```
MainActivity.kt          app root, tabs, activity lifecycle, launch intents
NotchOverlayService.kt   the always-on overlay: Dynamic Island + the pet window
  ├─ ui/                 Compose surfaces (3350 lines of view code, no business logic)
  ├─ feature/*           one package per capability, mostly state + policies
  ├─ live/               Gemini Live (WebSocket) and chat (REST) clients
  ├─ actions/            the action executor: turns parsed intents into device work
  ├─ data/               PurrsiPreferences (single source of truth) + crypto
  ├─ core/               cross-cutting: app visibility, launch guard, overlay revive
  └─ widget/             home-screen widgets
```

The rule the 1.4.0 roadmap sets: **UI in `ui/`, decisions in `feature/`, side
effects in `actions/`.** New work should follow it even though older files do not.

## The two windows

`NotchOverlayService` owns two `WindowManager` windows:

- **island window** (`setupDynamicNotchWindow`) — a fixed full-width strip at the
  top; the pill, the detached activity bubbles and the expanded panel are drawn
  inside it. Fixed width is deliberate: a `WRAP_CONTENT` window gets re-centred
  by the system on every content change.
- **pet window** (`setupPetWindow`) — the cat itself, positioned per frame by the
  physics loop. The window is offset so speech bubbles and menus can grow outside
  the sprite without a per-frame relayout.

`IslandTouchFrame` is the island window's root view. It receives the single
`ACTION_OUTSIDE` event the system delivers (via `FLAG_WATCH_OUTSIDE_TOUCH`),
which is how a tap anywhere else collapses the expanded island.

## State

`PurrsiPreferences` is the single source of truth for anything that must survive
process death. Compose state (`mutableStateOf`, `MutableStateFlow`) mirrors it for
rendering only — do not treat the UI state as durable, and do not pass Parcelable
payloads between components (there is a comment in `MainActivity.kt` about a
`Parcel: unable to marshal value` crash that motivated this).

Mirrors are started from `onCreate` and each owns one job cancelled in `onDestroy`:

| Mirror | What it shows on the island |
|---|---|
| `startPrayerCountdownTicker` | prayer countdown |
| `startTasbihMirror` | tasbih counter |
| `startLiveActivitiesMirror` | timer, stopwatch, navigation, downloads |
| `startTranslateMirror` | live captions + quick translation |
| `startWave5Mirror` | "remind me" undo, morning brief |
| `startWave6Mirror` | voice-note timer |
| `startWave7Life` | moods, edge walk |

## Recomposition budget

The overlay runs continuously, so recomposition cost is a hard constraint:

- The physics loop writes to state read *inside the pet*, not at the overlay root
  (v13.4 perf note) — the whole app root must not recompose every frame.
- Small `@Composable` hosts exist purely to isolate restarts:
  `StageSpriteHost`, `StageVisualizerHost`.
- Amplitude (~30 Hz) is read lazily inside the sprite.

When adding a live value, read it in the smallest composable that needs it.

## The theme system

A theme is more than a palette. `ui/skin/DexThemeSpec.kt` states the contract every theme satisfies:
display names, the surface family (`ThemeShape`), the texture painted inside tinted surfaces (`SkinSurface`),
the Dynamic Island's texture, silhouette and border, and whether the theme paints in monospace.

`themeSpecFor` is an **exhaustive** `when` over `DexSkin`, so adding a skin to the enum does not compile until
the theme has actually been designed. The picker, the audit and the screenshot matrix all read from it.

Layers, outermost first:

| Layer | File | Notes |
|---|---|---|
| backdrop | `ui/skin/DexSkinBackdrop.kt` | one function per theme; state-reactive for every theme, not just CLASSIC |
| surface texture | `ui/skin/DexSkinTexture.kt` | static, low-alpha, sampled from the skin's palette |
| shapes | `ui/skin/DexSkinShapes.kt` | `dexShape` / `dexPill` / `dexStroke` — the form language of cards and chips |
| controls | `ui/skin/DexSkinStage.kt` | `skinSurface` per skin × `SkinRole` |
| hero | `ui/skin/DexSkinStage.kt` | per-theme home stage |
| island | `ui/DynamicIslandNotchBar.kt` | shape, border, texture and semantic colours from `IslandSkinSpec` |

### Islands are derived, not duplicated

`IslandSkin.MATCH_APP` resolves through `IslandSkin.derived(skin)`: body, accent, the seven semantic colours,
shape, border and texture are all computed from the active `DexPalette`. Before 1.5 it resolved to a separate
hand-written island skin that merely resembled the app theme, so the island could contradict the palette.
An explicitly chosen island skin is still honoured.

### Contrast is enforced, not eyeballed

`contrastProblems()` in `DexThemeSpec.kt` checks every palette at WCAG AA for the text roles the app uses
(body on background / card / surface, muted labels as large text, island text on the island body).
`V150ThemeSystemTest` fails the build if any theme regresses.

## Testing

- **Robolectric** (JVM) with `isIncludeAndroidResources = true` for behaviour.
- **Roborazzi** for deterministic screenshots → `app/build/skin-shots`, uploaded
  by CI as the `skin-shots` artifact. This is the intended way to review UI;
  booting an emulator just to look at a layout is explicitly discouraged.
- `MockWebServer` for the streaming/hedged Gemini request tests (real OkHttp,
  no network).

Run everything the way CI does:

```bash
./gradlew :app:assembleRelease :app:testReleaseUnitTest
```

## Build flavours

- **official** (no property) — no QA agent, no Tester provider or permission.
  Compiles `src/pub` (empty stand-ins).
- **test** (`-PdexQa=true`) — compiles `src/qa`, merges its manifest, and builds
  the `:tester` app. Only reachable from a manual `workflow_dispatch`.
- `-PdexQaX86=true` additionally allows adb `prefill_prompt` to auto-send. It is
  never enabled for a distributed build.
