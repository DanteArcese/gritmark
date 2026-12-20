<div align="center">

<img src="assets/readme/logo.svg" alt="Gritmark" width="420">

**Lift, run, eat — one app, all on your phone.**<br>
A free, open-source strength log, run & ride GPS tracker and food diary for Android.<br>
No account. No server. No ads.

<a href="https://github.com/DanteArcese/gritmark/actions/workflows/release.yml"><img alt="Build" src="https://img.shields.io/github/actions/workflow/status/DanteArcese/gritmark/release.yml?style=flat-square&label=build&labelColor=1C1B1F"></a>
<a href="https://github.com/DanteArcese/gritmark/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/DanteArcese/gritmark?style=flat-square&labelColor=1C1B1F&color=FF6B2C"></a>
<a href="https://github.com/DanteArcese/gritmark/releases"><img alt="Downloads" src="https://img.shields.io/github/downloads/DanteArcese/gritmark/total?style=flat-square&labelColor=1C1B1F&color=FF6B2C"></a>
<img alt="Android 9+" src="https://img.shields.io/badge/Android-9%2B-3DDC84?style=flat-square&logo=android&logoColor=white&labelColor=1C1B1F">
<a href="LICENSE"><img alt="License: AGPL-3.0" src="https://img.shields.io/badge/license-AGPL--3.0-FF6B2C?style=flat-square&labelColor=1C1B1F"></a>

<br><br>

<a href="https://github.com/DanteArcese/gritmark/releases/latest"><img src="assets/readme/badge-android.svg" alt="Download the Android APK" height="56"></a>

[Download](#download) · [Features](#features) · [Changelog](CHANGELOG.md) · [Roadmap](docs/PLAN.md) · [Contributing](CONTRIBUTING.md)

</div>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01-today.png" width="19%" alt="Today">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/03-workout.png" width="19%" alt="Live workout">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/05-run.png" width="19%" alt="Run summary">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/06-eat.png" width="19%" alt="Food diary">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/08-progress.png" width="19%" alt="Progress">
</p>

## Features

**Train** — a strength log in the spirit of the best lifting apps
- 🏋️ **Exercise library** – 100+ exercises by muscle and equipment, plus your own
- 📋 **Routines** – reorderable exercises with sets × rep range and rest targets; import/export as
  JSON ([format](docs/ROUTINE_FORMAT.md)) — even from an AI assistant via Share → Gritmark
- 📥 **History import** – bring workouts over from Strong, Hevy or any CSV
  ([format](docs/HISTORY_IMPORT.md))
- ✍️ **Live workouts** – last time's numbers next to every set, warm-up flag, RPE and notes
- 📈 **Progression** – per-set targets (top set + back-offs, AMRAP, RPE), supersets, suggested
  weights with the reason, and deload prompts
- ⏱️ **Rest timer** – counts down in a notification and buzzes with the screen off
- 🗓️ **Training plans** – multi-week programs by weekday; Today shows the session to do, the
  week view shows what's done or missed ([format](docs/PLAN_FORMAT.md))
- 🔔 **Reminders** – train (today's plan session), missed-session nudge, weigh-in, food log and
  weekly goal at risk; all optional and quiet once done
- 📅 **Plan in your calendar** – optional sync of the active plan's sessions to a calendar on the
  phone (Google Calendar included, via Android), kept up to date; or export an .ics file
- 🏆 **Records & charts** – heaviest set, estimated 1RM, rep records and volume over time

**Move** — GPS tracking for runs, rides, walks and hikes
- 🛰️ **Screen-off recording** – foreground service with pause, auto-pause and crash recovery
- 📈 **Clean numbers** – accuracy filtering, smoothing, splits per km/mi and elevation gain
- 🗺️ **Route maps** – OpenStreetMap, no API key; export any activity as GPX
- 🧭 **Route planning** – search a place, start from your location, tap points that follow roads
  and trails, or import GPX from any planner; then follow it while recording
- 🔁 **Structured runs** – intervals, tempo and long runs with steps, repeats and pace targets;
  beeps, buzzes and spoken cues with the screen off ([format](docs/RUN_WORKOUT_FORMAT.md))
- 🎯 **Race goal** – target time and pace, current best or prediction, countdown, and training
  paces from your current 5K
- 🥇 **Best efforts** – fastest 1 km, mile, 5 km, 10 km and half; weekly and monthly totals

**Eat** — a nutrient-first food diary
- 🔎 **Food search** – USDA FoodData Central, cached on the phone
- 📷 **Barcode scanner** – Open Food Facts, then USDA, then enter it yourself
- 🥗 **38 nutrients** – macros, vitamins and minerals against targets you can edit
- 🍲 **Recipes & meals** – custom foods, recipes per serving, saved meals, copy yesterday

**Progress**
- 🔥 **Today** – calories in vs. estimated burn, today's training, weekly goals and streaks
- 📱 **Shortcuts & widget** – long-press the icon to log food, start a run or workout, weigh in;
  a home-screen widget shows today at a glance
- ⚖️ **Body weight** – trend line that ignores day-to-day noise
- 📏 **Measurements** – waist and more, weight vs. waist for recomps, Navy body-fat estimate
- 🔄 **Health Connect** – shares workouts, routes, nutrition, weight and body fat with other apps
- 💾 **Backup** – the whole app in one file, restore on any phone

## Download

| | |
|---|---|
| **Android 9+** | [**Latest APK from GitHub Releases**](https://github.com/DanteArcese/gritmark/releases/latest) — every push to `main` publishes a new signed build |
| **Updates** | Built in: **Settings → Updates**. Gritmark checks GitHub every few hours and installs new versions itself |
| **Obtainium** | Install and update straight from GitHub with [Obtainium](https://github.com/ImranR98/Obtainium) (see below) |
| **Other stores** | F-Droid is in progress; Google Play is a long-term goal ([details](docs/DISTRIBUTION.md)) |

1. On your phone, open the latest release and download `gritmark-<version>.apk`.
2. Open it and allow your browser to install apps when Android asks.
3. In Gritmark, go to **Settings → Updates** and tap **Allow Gritmark to install updates** once.

After that, updates install automatically — but never while you're using the app, recording a run or in a workout; you'll see a card on **Today** instead. On Android 12 and newer the first self-update asks you to confirm once; later ones are silent. Each APK is published with a `.sha256` checksum, which the updater verifies before installing.

### With Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) is a free, open-source app that installs apps
from their GitHub releases and keeps them updated, a handy way to follow several apps like this
in one place.

1. Install Obtainium from its [GitHub releases](https://github.com/ImranR98/Obtainium/releases),
   [IzzyOnDroid](https://apt.izzysoft.de/fdroid/index/apk/dev.imranr.obtainium) or
   [F-Droid](https://f-droid.org/packages/dev.imranr.obtainium.fdroid/).
2. In Obtainium tap **Add app**, paste `https://github.com/DanteArcese/gritmark` and tap **Add**.
3. Tap **Install**. Obtainium checks for new versions in the background and notifies you.

Both routes install the same signed APK, so you can switch between them without losing data. If
Obtainium handles updates, turn off **Settings → Updates → Update automatically** in Gritmark so you
aren't asked twice.

## Your data

- Everything you log lives in a database on your phone. There is no Gritmark server or account.
- Food searches send only the search text to USDA; barcode lookups send only the barcode to
  Open Food Facts. In the route planner, place search sends only the typed text (and the map's
  centre, to rank nearby places) to Photon, and "Follow roads" sends only the two points being
  joined to BRouter. Update checks only ask GitHub for the latest release. Your diary, workouts,
  routes and body data never leave the phone unless you export them or turn on Health Connect.
- Android cloud backup is switched off for Gritmark on purpose; use **Settings → Backup** (one-off or automatic, daily/weekly to a folder or file you choose) to keep
  your own copy.

## Building from source

Requirements: JDK 17+ and the Android SDK (or just Android Studio), a phone on Android 9+.

```bash
git clone https://github.com/DanteArcese/gritmark.git && cd gritmark
echo "USDA_API_KEY=your-free-key" >> local.properties   # https://fdc.nal.usda.gov/api-key-signup
./gradlew installDebug          # build and install on a USB-connected phone
./gradlew testGithubDebugUnitTest   # JVM + Robolectric tests, no device needed
```

Local builds can't self-update (they're signed with your debug key). Kotlin · Jetpack Compose ·
Material 3 · Hilt · Room · Health Connect · CameraX + ML Kit · osmdroid.

## Documentation

| | |
|---|---|
| [docs/PLAN.md](docs/PLAN.md) | Milestones, known limits and setup steps |
| [docs/DATA_MODEL.md](docs/DATA_MODEL.md) | Database schema and Health Connect mapping |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Development setup, tests and how releases are made |
| [CHANGELOG.md](CHANGELOG.md) | What changed |
| [SECURITY.md](SECURITY.md) | Reporting a vulnerability |

## Contributing

Gritmark is a personal project, but bug reports, ideas and pull requests are welcome. In the app,
**Settings → Send feedback** opens a pre-filled issue (with an optional crash report). Please
[open an issue](https://github.com/DanteArcese/gritmark/issues/new/choose) first for anything big.
See [CONTRIBUTING.md](CONTRIBUTING.md).

## Contact

- **Issue tracker:** <https://github.com/DanteArcese/gritmark/issues>

## License

- **App code:** [GNU AGPL v3.0 or later](LICENSE)
- **Food data:** [USDA FoodData Central](https://fdc.nal.usda.gov/) (public domain) and
  [Open Food Facts](https://world.openfoodfacts.org/) ([ODbL](https://opendatacommons.org/licenses/odbl/1-0/))
- **Maps:** © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors; place search by
  [Photon](https://photon.komoot.io/), routing by [BRouter](https://brouter.de/)

Gritmark is an independent project and isn't affiliated with any other fitness app.
