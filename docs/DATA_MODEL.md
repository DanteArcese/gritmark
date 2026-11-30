# Data model

Room entities. All quantities stored in SI units; convert at the UI layer.
Timestamps are `Instant` (epoch millis, UTC) plus the zone ID where the day boundary matters.
Kept in sync with the Room entities. Schema JSON for each version is in `app/schemas/`.

| DB version | Added |
|---|---|
| 1 | body_weight |
| 2 | exercises, routines, routine_exercises, workouts, workout_exercises, workout_sets |

## Core
- **UserSettings** (DataStore, not Room): unit system, body weight default, nutrient targets,
  theme.
- **BodyWeightEntry**: id, timestamp, weightKg, note

## Strength training
- **Exercise**: id, name, primaryMuscle, secondaryMuscles (list), equipment, isCustom, archived
- **Routine**: id, name, notes, sortOrder
- **RoutineExercise**: id, routineId, exerciseId, sortOrder, targetSets, targetRepsMin,
  targetRepsMax, restSeconds
- **Workout**: id, startedAt, endedAt?, routineId?, name, notes. `endedAt == null` marks the one
  workout in progress; edits during a workout go straight to the database so nothing is lost if
  the app is killed.
- **WorkoutExercise**: id, workoutId, exerciseId, sortOrder, notes, restSeconds (copied from the
  routine so the rest timer can be tuned per workout)
- **WorkoutSet**: id, workoutExerciseId, setIndex, weightKg, reps, rpe?, isWarmup,
  completedAt? (null = not ticked; unticked sets are dropped when the workout is finished)
- Derived (queries, not tables): estimated 1RM (Epley), PRs, volume per workout/week.
  See `workout/data/StrengthMath.kt`.
- Exercises are seeded from `SeedExercises.kt` on first use (~107 entries). Health Connect
  records use `clientRecordId = "workout-<id>"` so re-writes update instead of duplicating.

## Activities (run / bike)
- **Activity**: id, type (RUN, RIDE, WALK, HIKE), startedAt, endedAt, movingSeconds,
  distanceMeters, elevationGainMeters, avgSpeedMps, maxSpeedMps, title, notes,
  healthConnectId?
- **TrackPoint**: id, activityId, timestamp, lat, lon, altitudeMeters?, accuracyMeters,
  speedMps?, isPaused
- **Split**: activityId, index, distanceMeters, durationSeconds (or compute on the fly)

## Nutrition
- **Food**: id, source (USDA, OFF, CUSTOM, RECIPE), sourceId?, barcode?, name, brand?,
  defaultServingGrams, lastUsedAt, isFavorite
- **FoodNutrient**: foodId, nutrientId, amountPer100g
- **Nutrient**: id, key (e.g. `protein`, `vitamin_c`), name, unit (g, mg, µg, kcal),
  usdaNumber?
- **ServingSize**: id, foodId, label ("1 cup", "1 slice"), grams
- **Recipe**: foodId (the recipe is also a Food), servings
- **RecipeIngredient**: recipeFoodId, ingredientFoodId, grams
- **DiaryEntry**: id, date (local), meal (BREAKFAST, LUNCH, DINNER, SNACK), foodId, grams,
  loggedAt
- **SavedMeal** / **SavedMealItem**: name; foodId + grams per item
- **NutrientTarget**: nutrientId, minAmount?, maxAmount?

## Health Connect mapping
| Gritmark                 | Health Connect record            |
|--------------------------|----------------------------------|
| Workout                  | ExerciseSessionRecord (strength) |
| Activity + TrackPoints   | ExerciseSessionRecord + ExerciseRoute, DistanceRecord |
| DiaryEntry (per meal)    | NutritionRecord                  |
| BodyWeightEntry          | WeightRecord                     |
