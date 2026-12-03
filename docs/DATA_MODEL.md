# Data model

Room entities. All quantities stored in SI units; convert at the UI layer.
Timestamps are `Instant` (epoch millis, UTC) plus the zone ID where the day boundary matters.
Kept in sync with the Room entities. Schema JSON for each version is in `app/schemas/`.

| DB version | Added |
|---|---|
| 1 | body_weight |
| 2 | exercises, routines, routine_exercises, workouts, workout_exercises, workout_sets |
| 3 | foods, food_nutrients, serving_sizes, recipes, recipe_ingredients, diary_entries, saved_meals, saved_meal_items, nutrient_targets |
| 4 | activities, track_points, best_efforts |
| 5 | planned_routes; activities.plannedRouteId |
| 6 | training_plans, plan_sessions, plan_marks |
| 7 | routine_set_targets; progression/superset columns on routine and workout exercises; set targets |
| 8 | activities.isRace (race / time trial flag) |
| 9 | run_workouts; activities.workoutJson, activities.workoutSkips |
| 10 | body_measurements |
| 11 | routine_exercises.targetWeightKg / targetPct1Rm; routine_set_targets.weightKg / pct1Rm |
| 12 | activities.indoor |
| 13 | exercises.usesBar / barKg; routine_exercises.warmups; workout_exercises.warmups |
| 14 | calendar_events (plan → device calendar sync; emptied in backups) |
| 15 | plan_sessions.targetSeconds / targetMeters (planned run length, #35) |

## Core
- **UserSettings** (DataStore, not Room): unit system, body weight (kept equal to the latest
  weigh-in), theme, weekly session goal, weekly distance goal, running goal (distance key,
  target seconds, race date). Running maths (Riegel prediction, training-pace zones as
  multiples of 5K pace) in `activity/goal/RunningMath.kt`.
- **BodyWeightEntry**: id, timestamp, weightKg, note. Trend line = exponential smoothing
  (10 %/day, gap-aware) in `progress/ProgressMath.kt`.
- Energy burn on Today is an estimate: ~24 kcal/kg/day resting + activity (per-kg-per-km for foot
  sports, METs for rides and strength).

## Body measurements (v10)
- **BodyMeasurement**: id, timestamp, waistM?, neckM?, hipsM?, chestM?, armM?, thighM? (meters),
  bodyFatPct?, note, healthConnectId? (unique; set for body-fat readings imported from Health
  Connect). Shown in cm or inches.
- Body fat shown is the logged value, else the U.S. Navy estimate (`core/body/Measurements.kt`,
  `NavyBodyFat`) from height and sex in settings plus that entry's neck, waist (and hips for
  women): men 495 / (1.0324 − 0.19077·log10(waist − neck) + 0.15456·log10(height)) − 450;
  women 495 / (1.29579 − 0.35004·log10(waist + hips − neck) + 0.22100·log10(height)) − 450, in cm.
- Logged body fat is written to Health Connect as a BodyFatRecord with clientRecordId
  `bodyfat-<id>` (edits update it); readings from other apps are imported once by record id.

## Strength training
- **Exercise**: id, name, primaryMuscle, secondaryMuscles (list), equipment, isCustom, archived
- **Routine**: id, name, notes, sortOrder
- **RoutineExercise**: id, routineId, exerciseId, sortOrder, targetSets, targetRepsMin,
  targetRepsMax, restSeconds
- **Workout**: id, startedAt, endedAt?, routineId?, name, notes. `endedAt == null` marks the one
  workout in progress; edits during a workout go straight to the database so nothing is lost if
  the app is killed.
- **RoutineExercise** (v7 additions): supersetWithNext, progression (NONE, DOUBLE, TOP_SET),
  incrementKg? (null = +5 kg/10 lb lower body, +2.5 kg/5 lb upper).
- **RoutineSetTarget** (v7): routineExerciseId, setIndex, repsMin, repsMax, rpeMin?, rpeMax?, amrap,
  percentOfFirst? — optional per-set targets; none = targetSets × targetRepsMin–Max.
- **WorkoutExercise**: id, workoutId, exerciseId, sortOrder, notes, restSeconds (copied from the
  routine so the rest timer can be tuned per workout); v7: supersetWithNext, suggestion (shown
  reason), deloadSuggested, previousWeights (to undo a suggestion).
- Progression rules are pure functions in `workout/data/Progression.kt`: increments are added
  exactly; only %-of-set-1 back-offs are rounded to 2.5 kg / 5 lb. Deload is offered when the last
  two sessions didn't beat the best estimated 1RM before them.
- **WorkoutSet**: id, workoutExerciseId, setIndex, weightKg, reps, rpe?, isWarmup,
  completedAt? (null = not ticked; unticked sets are dropped when the workout is finished);
  v7: targetLabel?, amrap
- Derived (queries, not tables): estimated 1RM (Epley), PRs, volume per workout/week.
  See `workout/data/StrengthMath.kt`.
- Exercises are seeded from `SeedExercises.kt` on first use (~107 entries). Health Connect
  records use `clientRecordId = "workout-<id>"` so re-writes update instead of duplicating.

- Starting weights (v11): `RoutineExercise.targetWeightKg` / `targetPct1Rm` (all sets without
  their own) and `RoutineSetTarget.weightKg` / `pct1Rm` (one set). Used only when the exercise
  has no history yet (`Progression.firstSession`); % of 1RM uses the best estimated 1RM, and
  % of set 1 back-offs follow set 1's starting weight.

## Activities (run / bike)
- **Activity**: id, type (RUN, RIDE, WALK, HIKE), startedAt, endedAt? (null = recording now),
  movingSeconds, distanceMeters, elevationGainMeters, avgSpeedMps, maxSpeedMps, title, notes,
  source (GRITMARK, HEALTH_CONNECT), healthConnectId? (unique; set for imported sessions)
- **TrackPoint**: id, activityId, timestamp, lat, lon, altitudeMeters?, accuracyMeters, speedMps?,
  segment (increments on each resume; no distance is counted between segments). Every accepted
  fix is written immediately, so a recording survives the app being killed.
- **PlannedRoute** (v5): id, name, createdAt, distanceMeters, points ("lat,lon;…"), source
  (DRAWN, GPX). Activity gains `plannedRouteId?` for the route followed.
- **RunWorkout** (v9): id, name, steps (JSON of `RunWorkoutDef`: steps and repeat blocks, each
  step a type, a time *or* distance and an optional pace target or zone), createdAt.
  Activity gains `workoutJson?` (the workout as run, zone paces resolved at start) and
  `workoutSkips?` (comma-separated moving-seconds marks where a step was skipped). Step progress
  and per-step results are recomputed from the track, so they survive a restart
  (`activity/workout/StepEngine.kt`). Auto-pause is off for workout recordings.
- Untracked activities (v12): `source = MANUAL` for ones typed in by hand, `indoor = true` for
  treadmill / trainer recordings (a timer, no GPS; distance entered at the end). Neither has
  track points. Best efforts come only from GPS tracks, except a manual race / time trial within
  1% of a standard distance (time scaled to the exact distance). Indoors, distance steps with a
  pace target become timed steps; per-step pace assumes an even pace over the total distance.
  Health Connect uses the treadmill / stationary-bike exercise types for indoor activities.
- **BestEffort**: activityId, distanceKey (`K1`, `MILE`, `K5`, `K10`, `HALF`, `K20`, `K40`),
  seconds — fastest moving time over that distance inside the activity, computed on save.
- Splits are computed on the fly from the stored track (`activity/track/Splits.kt`).
- Stats come from `TrackAccumulator`, which replays the stored points: accuracy filter (≤ 25 m),
  teleport rejection (faster than the activity's max speed), 5-fix position smoothing, movement
  counted only beyond max(3 m, accuracy), auto-pause after 10 s below walking pace, and
  elevation gain with smoothing and a 3 m hysteresis.

## Training plans (v6)
- **TrainingPlan**: id, name, startDate (day 1 of week 1), weeks, active (at most one), notes
- **PlanSession**: id, planId, week? (null = every week), weekday (1 = Mon … 7 = Sun), kind
  (LIFT, RUN, OTHER), routineId? (SET NULL if the routine is deleted), runWorkoutId? (for
  structured runs, issue #3), title, description, sortOrder, targetSeconds? / targetMeters? (a
  run's planned time or distance without a workout, v15; Start sets up a quick run). A session with a `week` replaces
  that weekday's every-week sessions of the same kind in that week.
- **PlanMark**: sessionId + date → DONE or SKIPPED (manual). Otherwise status is derived
  (`plan/data/PlanSchedule.kt`): a lift is done by any workout finished that day (its own routine
  first), a run by any recorded run; past undone sessions are MISSED.

## Nutrition
Nutrients are a code catalog (`nutrition/data/Nutrients.kt`), not a table: each has a stable
key (`protein`, `vit_c`, …), unit (kcal, g, mg, µg), the USDA nutrient numbers and Open Food
Facts key it maps from, and the FDA Daily Value used as the default target.

- **Food**: id, source (USDA, OFF, CUSTOM, RECIPE, QUICK), sourceId (unique with source), barcode?,
  name, brand?, defaultServingGrams, defaultServingLabel?, lastUsedAt?, isFavorite, archived.
  QUICK foods back "quick add" entries and are hidden from search.
- **FoodNutrient**: foodId, nutrientKey, amountPer100g (in the nutrient's unit)
- **ServingSize**: id, foodId, label ("1 cup, sliced"), grams
- **Recipe**: foodId (the recipe is also a Food), servings. Its FoodNutrients are recomputed from
  the ingredients after every edit (total ÷ total grams × 100).
- **RecipeIngredient**: id, recipeFoodId, ingredientFoodId, grams
- **DiaryEntry**: id, date (local), meal (BREAKFAST, LUNCH, DINNER, SNACK), foodId, grams,
  servingLabel?, servingQty? (display only; grams are the truth), loggedAt
- **SavedMeal** / **SavedMealItem**: name; foodId + grams (+ serving label/qty) per item
- **NutrientTarget**: nutrientKey, amount? — only overrides are stored; missing row = FDA DV,
  null amount = not tracked.

Liquids from branded databases are listed in ml; Gritmark treats 1 ml ≈ 1 g.

## Health Connect mapping
| Gritmark                 | Health Connect record            |
|--------------------------|----------------------------------|
| Workout                  | ExerciseSessionRecord (strength) |
| Activity + TrackPoints   | ExerciseSessionRecord + ExerciseRoute, DistanceRecord (`activity-<id>`); sessions from other apps are imported as Activities without a route |
| DiaryEntry (per meal)    | NutritionRecord, one per meal per day (`nutrition-<date>-<MEAL>`) |
| BodyWeightEntry          | WeightRecord (`weight-<id>`)     |

## Energy balance (#14)
- **Maintenance** (`progress/Maintenance.kt`): over the last 28 days (yesterday back),
  `average intake − (weight-trend change in kg × 7700 kcal/kg ÷ days between the first and last
  trend points)`. Needs ≥ 10 days with ≥ 800 kcal logged, ≥ 4 weigh-ins and a trend spanning
  ≥ 10 days; confidence is high with ≥ 80% of days logged, 8+ weigh-ins and 3+ weeks.
  Otherwise the formula estimate is shown: 24 kcal/kg/day + average logged exercise.
- **Body goal** (settings, so it's in backups): lose / maintain / gain, a weekly rate in kg and
  protein in g per kg. Suggested calories = maintenance ∓ rate × 7700 / 7 (rounded to 10);
  protein = g/kg × trend weight (rounded to 5). Targets change only when the user taps Apply;
  the suggestion is highlighted again after a week or when it's > 100 kcal off.
- **Too fast**: losing more than 1 lb (0.454 kg) a week while maintaining or gaining, or on a
  slow cut (≤ 1 lb/week) faster than 1.5× the planned rate.

## Calendar sync (#31)
- **CalendarEventLink** (`calendar_events`): eventId (the phone calendar provider's id, primary
  key), key (`sessionId@date`), calendarId, hash of what was written. Lets a sync update or
  delete only what changed. The events themselves also carry Gritmark's package name and a
  `gritmark://plan/session/{id}?date=…` link (CUSTOM_APP_PACKAGE / CUSTOM_APP_URI), which is how
  they are recognised; updates and deletes require that marker or, because Google's sync adapter
  can drop those columns, the "Open in Gritmark: gritmark://plan/session/…" link in the description. Device-specific: backups empty
  this table, and the sync settings (`CalendarPrefs`: calendar id, times, per-weekday overrides)
  live in their own DataStore file (`calendar_sync`) that isn't backed up.
