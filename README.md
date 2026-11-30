# Gritmark

An all-in-one Android fitness app: strength training log, run/bike GPS tracking, and food &
nutrient tracking. Local-first, no accounts, no ads. Syncs with other apps through
Health Connect.

## Status
Milestones 1–5 of [`docs/PLAN.md`](docs/PLAN.md) are done, plus backup/restore from Milestone 6:

- **Train**: 107-exercise library + custom exercises, routines with targets, live workout logging
  with "previous" values, warm-ups, RPE, notes, a rest timer that works with the screen off,
  history, personal records, and 1RM/volume charts.
- **Move**: GPS recording for runs, rides, walks and hikes in a foreground service, with
  filtering, auto-pause, splits, elevation, an OpenStreetMap route, best efforts, weekly/monthly
  totals and GPX export.
- **Eat**: diary by meal, USDA FoodData Central search, barcode scanning (Open Food Facts → USDA),
  servings, quick add, recent/favorites/saved meals, custom foods, recipes, 38 tracked nutrients
  with editable targets (FDA Daily Values by default).
- **Today / Progress**: calories in vs estimated burn, goals and streaks, body weight trend,
  weekly volume and distance, nutrient averages.
- **Health Connect**: writes workouts, runs/rides with routes and distance, nutrition and weight;
  can import runs/rides recorded by other apps.

## Build and install
Requirements: Android Studio (or JDK 17+ and the Android SDK), a phone on Android 9+.

1. Create `local.properties` in the repo root (Android Studio does the first line):
   ```
   sdk.dir=/path/to/Android/sdk
   USDA_API_KEY=your-free-key-from-fdc.nal.usda.gov
   ```
2. Plug in the phone with USB debugging on, then:
   ```
   ./gradlew installDebug          # or installRelease for the smaller, optimised build
   ```
3. Run the tests: `./gradlew testDebugUnitTest` (JVM + Robolectric; no device needed).

See **Owner to-do** in `docs/PLAN.md` for the first-run permissions and phone settings.

## Docs
- [`CLAUDE.md`](CLAUDE.md) — project rules and stack for Claude Code
- [`docs/PLAN.md`](docs/PLAN.md) — build plan, owner to-dos, known limits
- [`docs/DATA_MODEL.md`](docs/DATA_MODEL.md) — database and Health Connect mapping

## Data sources
- Food search and nutrients: [USDA FoodData Central](https://fdc.nal.usda.gov/) (public domain)
- Barcode lookups: [Open Food Facts](https://world.openfoodfacts.org/) (ODbL)
- Maps: © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, via osmdroid
