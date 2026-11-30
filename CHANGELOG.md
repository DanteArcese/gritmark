# Changelog

Gritmark is released continuously: every push to `main` becomes a GitHub Release
(`v0.6.<build>`). Notable changes are summarised here.

## 0.6 — In-app updates
- Automatic updates from GitHub Releases (**Settings → Updates**), with checksum verification;
  never installs mid-workout, mid-recording or while the app is open.
- Signed release builds on every push; AGPL-3.0 license; new README, store metadata and
  screenshots.
- Live workout: tapping a weight or reps field selects it, so typing replaces the old value.
- Route map no longer draws outside its frame.

## 0.5 — Today & Progress, backup
- Today dashboard: calories in vs. estimated burn, macros, today's training, weekly goals, streaks.
- Progress: body-weight trend, weekly volume and distance, 7/30-day nutrient averages.
- Backup and restore to a file. Health Connect weight sync. Migration test for every DB version.

## 0.4 — Run & ride tracking
- GPS recording for runs, rides, walks and hikes; filtering, auto-pause, splits, best efforts,
  OpenStreetMap routes, GPX export, Health Connect routes and import.

## 0.3 — Food & nutrients
- Diary by meal; USDA search; barcode scanning; recipes, custom foods, saved meals; 38 nutrients
  with targets; Health Connect nutrition.

## 0.2 — Strength training
- Exercise library, routines, live workouts with rest timer, history, PRs and charts.

## 0.1 — Skeleton
- App shell, settings, database.
