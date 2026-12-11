# Purrsi 🐾

**[فارسی](README_FA.md)**

Purrsi is a free Android AI companion: a small animated cat that lives around your phone's camera/notch as a
"Dynamic Island", chats and talks with you, and helps with everyday tasks — in **Persian (Dari/Farsi) and English**.

It runs on a **free Gemini API key** (your own). No account, no server of ours, no ads, no tracking.

## What it does
- **Live island + pet** — music, timers, calls, downloads, battery and prayer countdowns show on the island; the cat reacts.
- **Chat and live voice** — text chat, Gemini Live voice, two-way voice interpreter, screen and photo questions.
- **Today card and widget** — Solar Hijri / lunar date, weather (Open-Meteo), offline prayer times, Qibla, tasbih,
  Ramadan mode, exchange rates (AFN, USD, EUR, IRT, PKR …).
- **Local first** — many commands (timers, alarms, flashlight, settings, calculations) are answered on the phone,
  without the internet.
- **Phone help, always with your permission** — open apps, read the screen, draft messages. Anything that sends,
  calls or changes something asks you first; nothing is sent automatically.

## Privacy and security
- Your API keys are stored encrypted with the Android Keystore and are never exported or logged.
- App backup is off; logs mask keys and private data; nothing personal is shown on the lock screen.
- Official builds contain **no remote-control or test channel**.
- Updates are checked only against this repository's GitHub Releases and must be signed with the same key.
- Found a security problem? Please open a private security advisory on GitHub instead of a public issue.

## No-VPN relay (optional)
In regions where Gemini is not available, deploy `cloudflare-no-vpn-worker.js` as your own free Cloudflare Worker
(set a long random `RELAY_SECRET`), then paste `https://<your-worker>.workers.dev/<RELAY_SECRET>` into
Settings → Advanced network settings (Proxy / Relay). Without a personal relay, requests go directly to Google's official API; public proxy nodes are never used.

## Install
Download the latest signed APK from **Releases**. Updates install over the previous version without losing data.
Android 8.0+ (minSdk 26, targetSdk 36). Releases provide three signed APKs: `arm64-v8a` for 64-bit ARM phones, `armeabi-v7a` for 32-bit ARM phones, and a `universal` APK that runs on either. Prefer the ABI-matched one — it is much smaller. The in-app OTA feed is ABI-aware and picks the right file; downloading manually from Releases or Drive means choosing it yourself.

## Build
Kotlin + Jetpack Compose. Built and signed by GitHub Actions (`.github/workflows/android-ci.yml`).
Local build: `./gradlew :app:assembleRelease` (without `keystore.properties` it is debug-signed).
See [docs/DEVELOPING.md](docs/DEVELOPING.md) for the full workflow and
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for how the code is laid out.
Changes per release are listed in [CHANGELOG.md](CHANGELOG.md).

## Branches
- `dev` — code under development. Every push builds and runs the tests.
- `main` — tested code. Merge `dev` into `main` only after the tests pass.
- A release is a tag `vX.Y.Z` on `main`. CI stops a tag that is not on `main`, a tag whose name
  does not match `versionName`, or a `versionCode` that is not higher than an older release.

## License
MIT — see [LICENSE](LICENSE).
