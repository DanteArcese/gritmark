# Build plan

Work top to bottom. Every milestone ends with an app that builds, runs and is useful.

## 0. Owner setup (by hand)
- [ ] Install Android Studio; enable Developer options + USB debugging on the phone.
- [ ] Get a free USDA FoodData Central API key (https://fdc.nal.usda.gov/api-key-signup) —
      needed from Milestone 3. Put it in `local.properties` as `USDA_API_KEY=...`.
- [ ] Make sure Health Connect is available on the phone (built into Android 14+; app on older).

## 1. Skeleton
- [x] Kotlin + Compose project in `app/`, package `dev.gritmark`, Material 3, Hilt, Room.
- [x] Bottom navigation: **Today**, **Train**, **Move**, **Eat**, **Progress**.
- [x] Settings: units (metric/imperial), body weight, theme (system/dark/light).
- [x] Empty Room database with migrations set up from day one (`exportSchema = true`).

## 2. Strength training log
- [ ] Exercise library: seed ~100 common exercises (name, muscle groups, equipment);
      add/edit custom exercises.
- [ ] Routines/templates: create a routine, reorder exercises, target sets × reps.
- [ ] Live workout screen: start from routine or empty, log sets (weight, reps, RPE optional),
      "same as last time" prefill, warm-up flag, notes.
- [ ] Rest timer with notification + vibration; keeps running with screen off.
- [ ] History list and workout detail.
- [ ] Personal records (heaviest weight, best estimated 1RM, most reps at a weight, volume).
- [ ] Charts per exercise (estimated 1RM and volume over time).
- [ ] Write finished workouts to Health Connect (ExerciseSession).

## 3. Food & nutrient tracking
- [ ] Daily diary by meal (breakfast, lunch, dinner, snacks) with date switcher.
- [ ] Food search via USDA FoodData Central; cache results and nutrients locally.
- [ ] Barcode scanning (CameraX + ML Kit) → Open Food Facts lookup → fall back to manual entry.
- [ ] Serving sizes and unit conversion; quick-add calories/macros.
- [ ] Recent foods, favorites, saved meals, copy yesterday's meal.
- [ ] Custom foods and recipes (ingredients → per-serving nutrients).
- [ ] Targets: calories, protein/carbs/fat, fiber, and key micronutrients with progress bars.
- [ ] Nutrient detail view for a day (all tracked micronutrients vs targets).
- [ ] Write nutrition records to Health Connect.

## 4. Run / bike GPS tracking
- [ ] Activity types: run, ride, walk, hike.
- [ ] Recording foreground service: start/pause/resume/stop, survives screen-off; handle
      battery-optimization prompts and permission flows (fine + background location,
      notification permission).
- [ ] Live stats: time, distance, current/average pace or speed, elevation gain.
- [ ] GPS filtering/smoothing (accuracy threshold, outlier rejection), auto-pause.
- [ ] Splits per km/mile; activity summary with route map.
- [ ] History, totals by week/month, personal bests (fastest 1k/1mi/5k/10k, longest ride).
- [ ] Write ExerciseSession + ExerciseRoute to Health Connect; optionally read activities
      recorded by watches.
- [ ] Export GPX.

## 5. Today & Progress
- [ ] Today screen: calories in vs. estimated burn, macros, today's workout/activity.
- [ ] Progress: body weight log + trend line, weekly training volume, weekly distance,
      nutrient averages.
- [ ] Streaks and simple goals.

## 6. Later / optional
- [ ] Backup/restore to a file (and optionally Google Drive).
- [ ] Wear OS companion for logging sets and recording runs.
- [ ] Heart rate via Bluetooth chest strap or Health Connect.
- [ ] Import from other apps (CSV from Strong/Liftoff exports, GPX/FIT files).

## Known limits
- Food data quality depends on USDA / Open Food Facts; branded items may be incomplete.
- Background GPS reliability varies by phone maker's battery management.
- Not intended for Play Store at first; publishing would need a privacy policy and Google's
  Health Connect permission review.
