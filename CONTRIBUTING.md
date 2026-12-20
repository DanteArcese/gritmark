# Contributing to Gritmark

Thanks for helping! Gritmark is a small, personal, local-first app, so the bar is: it works
offline, it keeps health data on the phone, and it stays simple.

## Before you start
- For bugs, include your phone model, Android version and Gritmark version
  (**Settings → Updates**). Never paste food logs, routes or body data into issues.
- For bigger changes, open an issue first so we can agree on the approach.
- Read [`CLAUDE.md`](CLAUDE.md) — it's the project's rulebook (stack, privacy rules, conventions).

## Development setup
1. JDK 17+ and the Android SDK (Android Studio is easiest).
2. `local.properties` in the repo root:
   ```properties
   sdk.dir=/path/to/Android/sdk
   USDA_API_KEY=your-free-key   # https://fdc.nal.usda.gov/api-key-signup
   ```
3. `./gradlew installDebug` with a phone connected over USB.

## Code style
- Kotlin + Jetpack Compose (Material 3), MVVM, Hilt, Room. Feature packages:
  `workout/`, `activity/`, `nutrition/`, `progress/`, `core/`.
- Small, readable files. Store SI units; convert only in the UI.
- Any schema change bumps the Room version and adds a migration; the exported schema in
  `app/schemas/` is committed and `MigrationTest` must pass.
- No new network destinations, analytics or logging of health data.

## Tests
```bash
./gradlew testGithubDebugUnitTest testFdroidDebugUnitTest lintGithubDebug
```
Tests run on the JVM with Robolectric (no emulator), including end-to-end UI flows. Put
tricky logic (unit conversion, PRs, GPS math, nutrient totals) in pure functions with unit tests.

## Pull requests
- One topic per PR, with tests for logic changes and a screenshot for UI changes.
- CI must be green. By contributing you agree your code is released under the
  [AGPL-3.0-or-later](LICENSE).

## How releases work
Every push to `main` runs [`release.yml`](.github/workflows/release.yml): tests and lint, then a
signed release APK published as GitHub Release `v0.6.<run number>` with a `.sha256` file.
The in-app updater installs the newest release.

Signing uses one permanent key stored only in GitHub Actions secrets (**Settings → Secrets and
variables → Actions**):

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | the PKCS12 keystore, base64-encoded (`base64 -w0 gritmark.p12`) |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | key alias (`gritmark`) |
| `KEY_PASSWORD` | key password (same as the keystore password for PKCS12) |
| `USDA_API_KEY` | optional — lets release builds search USDA without the demo-key limit |

To make a new key: `keytool -genkeypair -storetype PKCS12 -keystore gritmark.p12 -alias gritmark
-keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Gritmark"`. Changing the key means everyone
has to uninstall and reinstall once (back up first in **Settings → Backup**).
