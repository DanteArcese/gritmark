# Build plan

Work top to bottom. Every milestone ends with an app that builds, runs and is useful.

Status (2026-12-20): milestones 1–5 and 7 are done and the app is in daily use; new work comes
in as GitHub issues (sections 9–11). Open items are the optional ones in section 6.

## 0. Owner setup (by hand)
- [x] Phone set up: app installed from GitHub Releases and updating itself; Health Connect available.
- [x] Release signing secrets in GitHub Actions.
- USDA FoodData Central API key: the `USDA_API_KEY` Actions secret (and `local.properties` for
  local builds). Without it, food search uses USDA's rate-limited `DEMO_KEY`.

## 1. Skeleton
- [x] Kotlin + Compose project in `app/`, package `dev.gritmark`, Material 3, Hilt, Room.
- [x] Bottom navigation: **Today**, **Train**, **Move**, **Eat**, **Progress**.
- [x] Settings: units (metric/imperial), body weight, theme (system/dark/light).
- [x] Empty Room database with migrations set up from day one (`exportSchema = true`).

## 2. Strength training log
- [x] Exercise library: seed ~100 common exercises (name, muscle groups, equipment);
      add/edit custom exercises.
- [x] Routines/templates: create a routine, reorder exercises, target sets × reps.
- [x] Live workout screen: start from routine or empty, log sets (weight, reps, RPE optional),
      "same as last time" prefill, warm-up flag, notes.
- [x] Rest timer with notification + vibration; keeps running with screen off.
- [x] History list and workout detail.
- [x] Personal records (heaviest weight, best estimated 1RM, most reps at a weight, volume).
- [x] Charts per exercise (estimated 1RM and volume over time).
- [x] Write finished workouts to Health Connect (ExerciseSession).

## 3. Food & nutrient tracking
- [x] Daily diary by meal (breakfast, lunch, dinner, snacks) with date switcher.
- [x] Food search via USDA FoodData Central; cache results and nutrients locally.
- [x] Barcode scanning (CameraX + ML Kit) → Open Food Facts lookup → fall back to manual entry.
- [x] Serving sizes and unit conversion; quick-add calories/macros.
- [x] Recent foods, favorites, saved meals, copy yesterday's meal.
- [x] Custom foods and recipes (ingredients → per-serving nutrients).
- [x] Targets: calories, protein/carbs/fat, fiber, and key micronutrients with progress bars.
- [x] Nutrient detail view for a day (all tracked micronutrients vs targets).
- [x] Write nutrition records to Health Connect.

## 4. Run / bike GPS tracking
- [x] Activity types: run, ride, walk, hike.
- [x] Recording foreground service: start/pause/resume/stop, survives screen-off; handle
      battery-optimization prompts and permission flows (fine + background location,
      notification permission).
- [x] Live stats: time, distance, current/average pace or speed, elevation gain.
- [x] GPS filtering/smoothing (accuracy threshold, outlier rejection), auto-pause.
- [x] Splits per km/mile; activity summary with route map.
- [x] History, totals by week/month, personal bests (fastest 1k/1mi/5k/10k, longest ride).
- [x] Write ExerciseSession + ExerciseRoute to Health Connect; optionally read activities
      recorded by watches.
- [x] Export GPX.

## 5. Today & Progress
- [x] Today screen: calories in vs. estimated burn, macros, today's workout/activity.
- [x] Progress: body weight log + trend line, weekly training volume, weekly distance,
      nutrient averages.
- [x] Streaks and simple goals.

## 6. Later / optional
- [x] Backup/restore to a file (Settings → Backup; pick Google Drive in the file picker to store it there).
- [x] Automatic backup: daily or weekly to a chosen folder (last 5 kept) or one file replaced
      each time (Settings → Backup → Automatic backup).
- [~] Import from other apps: Strong, Hevy and generic CSV lifting history, GPX routes done;
      Liftoff needs an export sample (#8); FIT activity files not yet.
- [ ] Wear OS companion for logging sets and recording runs.
- [ ] Heart rate via Bluetooth chest strap or Health Connect.
- [ ] Optional cloud sync (no backend today; would need an owner decision, see section 8).

## 7. Distribution
- [x] Signed release APK on every push (GitHub Actions → GitHub Releases, with SHA-256).
- [x] In-app updater: background check every ~3 h, verified download, PackageInstaller install;
      never during a workout, recording or while the app is open.
- [x] AGPL-3.0 license, README, contributing/security docs, issue templates, fastlane metadata.
- [x] Obtainium: install and update from GitHub Releases (README).
- [~] F-Droid: `fdroid` flavour (free software only), tag-based versions, draft metadata done;
      submission by the owner, ideally after 6 months public (June 2027). See `docs/DISTRIBUTION.md`.
- [ ] Google Play (long term): `play` flavour without the updater, privacy policy, closed test
      with 12 testers for 14 days, policy declarations. See `docs/DISTRIBUTION.md`.

## 8. Claude access via MCP (deferred — owner decision 2026-11-30: "not now")
Goal: use Gritmark from the Claude phone app. Kept here so it can be picked up later.
- **Constraint:** the Claude app reaches custom connectors (remote MCP) from Anthropic's cloud, so
  the server needs a public HTTPS URL; a phone can't host one reliably. Local storage itself is
  not the problem.
- **Chosen design if revived:** a stateless relay the owner owns (Cloudflare Worker, free tier,
  deployed by GitHub Actions). Claude → relay (OAuth, paired with a one-time code shown in the
  app) → Gritmark over an outbound connection held by a foreground service while "Claude access"
  is on. The relay stores nothing; data stays in Room on the phone. Offline phone = "not
  reachable".
- **Permissions:** read everything + log (food, sets, workouts, weigh-ins, start/stop recording).
  No bulk deletes, restore or settings changes from Claude. In-app switch and activity log.
- **Tools map to existing repository functions** (`WorkoutRepository`, `NutritionRepository`,
  `ActivityRepository`, `BodyRepository`), so UI and Claude share one code path.
- **Before building:** amend CLAUDE.md's "no backend" and health-data rules (data Claude reads
  goes to Anthropic and passes through the relay), make the feature opt-in, off by default.
- Alternative considered: full cloud copy + two-way sync (works with the phone off) — larger,
  stores health data in the cloud; would be part of milestone 6's optional cloud sync.

## 9. Owner feedback round 1
- [x] Routine import/export as JSON (Train → ⋮), Share → Gritmark from other apps, format in
      `docs/ROUTINE_FORMAT.md` with a prompt for AI assistants.
- [x] Route planning: tap points on a map (straight segments), loop / out-and-back, estimated
      time from your own pace, GPX import; pick a route before starting and see it while recording.
- [x] Barcode scanner crash: camera now stays bound for the whole screen and is torn down in a
      safe order (analyzer → unbind → scanner → thread).
- [x] Clear messages for network failures (offline vs. DNS blocked vs. timeout).
- [x] In-app feedback → pre-filled GitHub issue; crash reports captured locally and offered on Today.
- [x] Road-following route planning and place search (BRouter + Photon, approved by the owner
      2026-11-30; only the points being joined / the typed text are sent).

## 10. Owner feature requests (GitHub issues)
- [x] #2 Training plans (dated multi-week schedule, Today card, week view, JSON import/export).
- [x] #4 Lifting progression · [x] #5 Running goal · [x] #3 Structured runs · [x] #6 Reminders ·
      [~] #8 History import (Strong, Hevy, generic CSV done; Liftoff needs an export sample; FIT runs not yet) · [x] #7 Body measurements

## 11. Owner feature requests, round 2 (GitHub issues)
- [x] #13 Edit finished workouts and log past ones
- [x] #10 Target weights in routines and plans · [x] #12 Swap an exercise · [x] #15 Warm-ups and
      plate calculator · [x] #11 Treadmill and manual runs · [x] #14 Maintenance estimate · [x] #16 Re-import updates in place · [x] #26 Pace plans · [x] #28 Automatic warm-ups ·
      [x] #31 Plan sessions in the phone's calendar (CalendarContract sync, .ics export) ·
      [x] #35 Timed runs: auto-finish with spoken summary, one-sided pace targets, quick runs

## Owner to-do (by hand)
- `local.properties` in the repo root: `sdk.dir=…` (Android Studio writes it) and
  `USDA_API_KEY=your-key`. Without a key, food search falls back to USDA's shared `DEMO_KEY`,
  which allows only a few searches per hour.
- First run on the phone: allow notifications (rest timer, recording), location ("While using
  the app" + precise) when starting a run, and camera for barcodes. In Settings → Health Connect,
  tap **Connect** to choose what Gritmark may write/read.
- On phones with aggressive battery management (Samsung, Xiaomi, OnePlus…), tap **Allow** on
  the "Keep recording reliable" card in the Move tab, and check dontkillmyapp.com for your model.
- Release signing: add the signing secrets to GitHub Actions once (see CONTRIBUTING.md →
  "How releases work"). Then every push to `main` publishes an APK the app updates itself to.
- Optional: Open Food Facts asks apps to put a contact in their User-Agent. Edit
  `FoodApi.USER_AGENT` if you want to add one (kept generic so the public repo has no personal
  details).

## Known limits
- Food data quality depends on USDA / Open Food Facts; branded items may be incomplete.
- Background GPS reliability varies by phone maker's battery management.
- Not intended for Play Store at first; publishing would need a privacy policy and Google's
  Health Connect permission review (and Play's policies on exact alarms, battery-optimisation
  exemption and foreground-service location).
- Energy burn is a body-weight-only estimate (no height/age/sex/heart rate).
- Imported Health Connect sessions have no route (route reads need a per-session consent flow).
- The barcode model is bundled (offline, works without Play Services) and makes the APK ~27 MB;
  switching to `play-services-mlkit-barcode-scanning` would shrink it to a few MB.
- Robolectric can't idle with a text field inside a dialog, so dialog flows (quick add, naming)
  are covered by repository tests rather than UI tests.
