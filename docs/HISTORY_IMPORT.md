# Importing lifting history

**Train → ⋮ → Import history** reads a CSV export from another app and saves each workout as a
finished Gritmark workout, so "last time" numbers, records, charts and progression suggestions
work from day one. The file is read on the phone; nothing is uploaded.

> **In the app:** every import screen (and the empty Train, Plans and Run workouts screens) has
> **Copy AI prompt** and **Copy template**, so you don't need this page to get started. It's the
> full reference.

The importer recognises the format from the header row. Columns are matched by name, so their
order and any extra columns don't matter; `,` `;` and tab delimiters all work, as do decimal
commas (`82,5`).

## Strong

Export from Strong's settings ("Export data"). Columns used:
`Date`, `Workout Name`, `Duration`, `Exercise Name`, `Set Order`, `Weight`, `Reps`, `RPE`,
`Notes`, `Workout Notes` (and `Weight Unit` when present). Rows without weight and reps (rest
timers, cardio-only rows) are skipped. If the file doesn't say kg or lb, the preview asks.

## Hevy

Export from Hevy's settings ("Export workouts"). Columns used:
`title`, `start_time`, `end_time`, `description`, `exercise_title`, `exercise_notes`,
`set_index`, `set_type` (`warmup` sets are kept as warm-ups), `weight_kg` or `weight_lbs`,
`reps`, `rpe`.

## Liftoff

Not supported yet: the export columns haven't been confirmed. Attach a sample export (a few
rows is enough) to issue #8, or convert it to the generic format below.

## Generic CSV

For any other app or a spreadsheet. One row per set:

```csv
date,workout,exercise,set,weight,unit,reps,rpe,warmup,notes
2026-10-01 06:00,Upper,Overhead Press,1,40,kg,8,,yes,
2026-10-01 06:00,Upper,Overhead Press,2,50,kg,5,8,,
2026-10-01 06:00,Upper,Barbell Row,1,135,lb,8,,,"grip, then pull"
2026-10-03,Lower,Romanian Deadlift,1,100.5,kg,8,,,
```

| Column | Notes |
|---|---|
| `date` | `2026-10-01 06:00`, `2026-10-01T06:00:00` or `2026-10-01` (then noon). Rows with the same date/time and workout name form one workout |
| `workout` | Workout name (optional) |
| `exercise` | Exercise name; matched to the library, or mapped in the preview |
| `set` | Set number (optional; file order is kept) |
| `weight`, `unit` | `kg` or `lb` per row; without `unit` the preview asks |
| `reps`, `rpe` | Optional RPE 1–10 |
| `warmup` | `yes`/`true`/`warmup` marks a warm-up set |
| `notes`, `duration` | Optional; duration as `1h 5m`, `1:05:00` or seconds |

## Matching and duplicates

Exercise names are matched to the library, understanding equipment in brackets
("Bench Press (Dumbbell)" → Dumbbell Bench Press) and a few common aliases ("Squat" → Back
Squat). The preview lists every name; unmatched ones become custom exercises unless you pick a
library exercise. A workout whose start time is already in your history is skipped, so importing
the same file twice adds nothing. Weights are stored in kg.
