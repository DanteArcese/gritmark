# CLAUDE.md — Gritmark

Context for Claude Code working in this repo.

## What this is
Gritmark is a personal, all-in-one Android fitness app that combines three trackers:
1. **Strength training log** (in the spirit of Liftoff): exercises, sets, reps, weight, rest timer,
   history, personal records.
2. **Run / bike GPS tracking** (in the spirit of Strava): live recording, distance, pace/speed,
   splits, elevation, route map.
3. **Food & nutrient tracking** (in the spirit of Cronometer): food search, barcode scanning,
   calories, macros and micronutrients.

It is a hobby project for the owner's own use, sideloaded first. The owner works through it
with Claude Code, one milestone at a time.

## Hard rules
- **Build one tracker at a time**, in the order in `docs/PLAN.md`. Don't scaffold all three at
  once; each milestone must leave the app building and usable on a device.
- **Local-first.** All user data lives on the device (Room/SQLite). No accounts, no backend,
  no analytics, no ads. Cloud sync is a later, optional milestone.
- **Health data is sensitive.** Never log food, weight, body or location data to Logcat in
  release builds; never send it anywhere except the APIs listed below (food lookups only send
  the search text or barcode, never the user's log).
- **This repo is public.** No API keys or tokens in source. Keys go in `local.properties`
  (git-ignored) and are read into `BuildConfig`.
- **Original branding only.** Don't copy names, icons, layouts or copy text from Liftoff,
  Strava, Cronometer or any other app. Use them as feature references only.
- **Verify versions.** Before adding a dependency, check the current stable version in its
  official docs (Kotlin, AGP, Gradle, Compose BOM, Room, Hilt, Health Connect, CameraX,
  ML Kit, Mapbox/maps SDK). Don't trust remembered version numbers.

## Stack
- Kotlin, Jetpack Compose (Material 3), single-activity, Navigation Compose
- MVVM: Compose UI → ViewModel (StateFlow) → Repository → Room DAO
- Hilt for DI, Room for storage, DataStore for settings, kotlinx.serialization
- Health Connect for exchanging workouts, exercise routes, nutrition and weight with other apps
- Food data: **USDA FoodData Central** API (search + nutrients; free key) and
  **Open Food Facts** API (barcode lookup; no key, set a descriptive User-Agent)
- Barcode: CameraX + ML Kit barcode scanning (`github` build) / ZXing (`fdroid` build)
- GPS: Fused Location Provider (`github`) / Android's GPS provider (`fdroid`) in a foreground
  service (`foregroundServiceType="location"`)
- Two flavours (`docs/DISTRIBUTION.md`): `github` (GitHub Releases, self-updater) and `fdroid`
  (free software only, no updater). Flavour code lives in `app/src/<flavour>/` behind
  `core/platform/Platform.kt`; never add a proprietary library outside the `github` source set.
  Tests: `./gradlew testGithubDebugUnitTest testFdroidDebugUnitTest lintGithubDebug`.
- Maps for routes: osmdroid with OpenStreetMap tiles (owner's choice). Route planner helpers,
  approved by the owner 2026-11-30: **Photon** (photon.komoot.io, place search; sends only the
  typed text and map centre) and **BRouter** (brouter.de, snap to roads/paths; sends only the two
  points being joined). Both key-free, with a descriptive User-Agent.
- Calendar sync (#31, opt-in): plan sessions are written to the phone's calendar through
  Android's `CalendarContract` provider (`plan/calendar/`). Gritmark makes no network call for it;
  Android syncs a Google calendar itself. Only plan/session details go into events, never food,
  body or location data.
- Releases: `.github/workflows/release.yml` publishes a signed `github` APK to GitHub Releases on every
  push to `main`, tagged `v0.6.<build>` (F-Droid builds `fdroid` from those tags); the in-app updater (`core/update/`) installs it. Update checks only call
  `api.github.com` / GitHub release downloads and send no user data.
- Units: support both metric and imperial from day one; store SI units internally
  (kg, meters, seconds, grams/mg/µg)

## Where things are
- `docs/PLAN.md` — milestones, in build order. Tick items off as you finish them.
- `docs/DATA_MODEL.md` — entity sketch for Room. Refine it as you implement; keep it current.
- `app/` — Android project (generated in Milestone 1).
- `fastlane/metadata/android/` — store listing text and screenshots (used by the README).

## Working agreements
- Small, readable files; feature packages (`workout/`, `activity/`, `nutrition/`, `core/`).
- Unit-test the logic that's easy to get wrong: unit conversions, 1RM/PR calculation, pace and
  split math, GPS distance/smoothing, nutrient totals and serving-size scaling.
- After each milestone, update `docs/PLAN.md` and list anything the owner must do by hand.
- Ask the owner before big decisions that are expensive to reverse (schema shape, map SDK,
  adding a backend).
