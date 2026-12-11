# Developing Purrsi

## Prerequisites

- JDK 17 (CI uses Temurin 17; the toolchain targets Java 17)
- Android SDK with **compileSdk 36** and the platform/build-tools AGP 8.9.3 wants,
  or just let the wrapper fetch Gradle 8.14.3
- No `keystore.properties` is needed for a debug build

## Build and test

```bash
./gradlew :app:assembleDebug            # fast iteration
./gradlew :app:assembleRelease          # R8 + lintVital; debug-signed without keystore.properties
./gradlew :app:testReleaseUnitTest      # the suite CI runs
```

A release built without `keystore.properties` is **debug-signed** and is not
installable over an official APK. CI refuses to publish one. That is intentional
(`Audit M1`).

## Before you commit

```bash
python3 tools/check_no_emoji.py         # production UI must stay emoji-free
python3 tools/check_version_bump.py     # versionCode above every released tag
```

## Branches and releases

- `dev` — work happens here. Every push builds and tests.
- `main` — tested code. Merge `dev` into `main` only with a green build.
- A release is a `vX.Y.Z` tag on `main`. CI rejects a tag that is not on `main`,
  a tag whose name does not match `versionName`, or a `versionCode` that is not
  higher than an earlier release.

To release: bump `versionCode`/`versionName` in `app/build.gradle.kts`, commit on
`dev`, wait for green, merge to `main`, tag, push the tag.

## Where to put code

- `ui/` — Compose only. No device I/O, no preferences reads beyond rendering.
- `feature/<name>/` — one package per capability; policies and derived state.
- `actions/` — anything that touches the device on the user's behalf, with an
  explicit confirmation gate for sending, calling or changing something.
- `data/` — persistence. `PurrsiPreferences` is the single source of truth.

## Common traps

- **Do not `WRAP_CONTENT` the island window.** The system re-centres it on every
  content change.
- **Do not write physics state at the overlay root.** Read it in the smallest
  composable (see `docs/ARCHITECTURE.md`, "Recomposition budget").
- **Do not pass Parcelables between components.** Mirror through
  `PurrsiPreferences`; a `Parcel: unable to marshal value` crash motivated this.
- **Qt/host emoji in the UI is blocked** by `check_no_emoji.py`; use the icon set
  in `ui/PurrsiIcons.kt`.
- Robolectric downloads its own `android-all` jars. Behind a restrictive network,
  set `ROBOLECTRIC_REPO_URL` (CI defaults to Google's Maven Central mirror).
