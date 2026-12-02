# Routine import format

Gritmark imports and exports workout routines as JSON (**Train → ⋮ → Import / Export routines**).
You can write the file by hand, export one from Gritmark and edit it, or ask an AI assistant to
write it — then **share the reply to Gritmark** (Share → Gritmark) or paste it on the import
screen. You'll see a preview before anything is saved.

> **In the app:** every import screen (and the empty Train, Plans and Run workouts screens) has
> **Copy AI prompt** and **Copy template**, so you don't need this page to get started. It's the
> full reference.

## Example

```json
{
  "gritmark": "routines",
  "version": 1,
  "routines": [
    {
      "name": "Upper A",
      "notes": "Heavy day",
      "exercises": [
        { "name": "Bench Press", "sets": 4, "reps": "5-8", "rest": "3:00" },
        { "name": "Barbell Row", "sets": 4, "reps": "6-10", "rest": 120 },
        { "name": "Seated Dumbbell Press", "sets": 3, "reps": "8-12", "rest": "90s" },
        { "name": "Face Pull", "sets": 3, "reps": 15, "rest": 60 }
      ]
    },
    {
      "name": "Lower A",
      "exercises": [
        { "name": "Back Squat", "sets": 4, "reps": "5", "rest": "3 min" },
        { "name": "Romanian Deadlift", "sets": 3, "reps": "8-10", "rest": 120 },
        { "name": "Sled Push", "sets": 4, "reps": "20", "muscle": "Quads", "equipment": "Other" }
      ]
    }
  ]
}
```

## Fields

| Field | Required | Notes |
|---|---|---|
| `routines[].name` | yes | Routine name |
| `routines[].notes` | no | Free text |
| `exercises[].name` | yes | Matched to the exercise library by name (case, hyphens and plurals don't matter; "Barbell Bench Press" finds "Bench Press"). Unknown names become custom exercises. |
| `exercises[].sets` | no | Default 3 |
| `exercises[].reps` | no | `8`, `"8"`, `"6-8"`; default 8–12 |
| `exercises[].weight` | no | Starting weight for every set without its own: kg (`100`, `"100 kg"`), `"225 lb"`, or `"75%1RM"` (of your estimated 1RM, needs logged history). Used only before there's history to progress from |
| `exercises[].warmups` | no | Automatic warm-up sets: `true` (the ramp from Settings → Barbell) or a ramp like `"bar×10, 60%×5, 80%×2"` (percent of the first working set × reps; `bar` = the empty bar). Added when a workout starts from the routine and redone if set 1's weight changes before any warm-up is done |
| `exercises[].rest` | no | Seconds (`90`), `"90s"`, `"1:30"` or `"2 min"`; default 90 s |
| `exercises[].muscle` | no | Only used when creating a custom exercise: Chest, Back, Shoulders, Biceps, Triceps, Forearms, Quads, Hamstrings, Glutes, Calves, Core, Full body |
| `exercises[].equipment` | no | Barbell, Dumbbell, Machine, Cable, Bodyweight, Kettlebell, Band, Other. Also picks the right variant ("Dumbbell" → Dumbbell Row). |

## Per-set targets, supersets and progression (optional)

```json
{
  "routines": [
    {
      "name": "Lift A",
      "exercises": [
        { "name": "Back Squat",
          "sets": [ { "reps": 5, "rir": "1-2" }, { "reps": 8, "percent": 87.5 }, { "reps": "8+", "percent": 87.5 } ],
          "progression": "top set", "increment": "10 lb", "rest": "3:00" },
        { "name": "Dumbbell Curl", "sets": 3, "reps": "10-12", "progression": "double", "superset": "A" },
        { "name": "Triceps Pushdown", "sets": 3, "reps": "10-12", "progression": "double", "superset": "A" }
      ]
    }
  ]
}
```

| Field | Notes |
|---|---|
| `sets` as a list | One entry per set: `reps` (`5`, `"6-8"`, `"8+"` = AMRAP), `rpe` (`"8-9"`) or `rir` (`"1-2"` ≈ RPE 8–9), `amrap` (true), `percent` of set 1 for back-offs (`87.5`), `weight` for this set (same forms as above) |
| `progression` | `"double"` (add weight once every set reaches the top of its range), `"top set"` (add weight when set 1 hits its reps at or under its RPE, or an AMRAP beats its target by 3+; back-offs follow their percent), or `"none"` |
| `increment` | Weight jump: a number in kg, or `"5 lb"` / `"2.5 kg"`. Default +5 kg / 10 lb for lower-body lifts, +2.5 kg / 5 lb otherwise |
| `superset` | Consecutive exercises with the same label are done back-to-back; the rest timer runs after the last one |

Files without these fields (version 1) work exactly as before.

Also accepted: a bare list of routines, a single routine object, an exercise given as just a
name string, and JSON wrapped in a ```` ```json ```` code block with text around it.

## Prompt for an AI assistant

> Write my workout routines for the Gritmark app as JSON in this format: an object with
> `"routines"`, each routine having `"name"`, optional `"notes"` and `"exercises"`; each
> exercise has `"name"`, `"sets"`, `"reps"` (like "6-8") and `"rest"` (seconds). Use common
> exercise names (e.g. "Bench Press", "Back Squat", "Romanian Deadlift", "Lat Pulldown").
> Reply with only the JSON in a code block. My program: …

## Starting weights

`weight` makes the first session of a new program start at real numbers instead of 0. When you
start a routine exercise the live workout fills weights in this order:

1. the **progression suggestion** from last time (once there's history),
2. otherwise the routine's **starting weights**: a set's own `weight`, else its `percent` of
   set 1 (rounded to loadable plates), else the exercise's `weight`,
3. otherwise 0.

`"75%1RM"` uses your best estimated 1RM for that exercise; without logged history it stays
blank and the preview says so. Export writes weights in your units (`"225 lb"` or `"100 kg"`).

## Importing again (updating)

Importing a file with a routine whose name you already have (ignoring case and punctuation)
**updates that routine in place**: same routine, so past workouts and plan sessions keep
pointing at it; its exercises, set targets, supersets, progression and weights are replaced
with the file's. The preview labels each routine **New**, **Update** (with what changes:
exercises added or removed, sets, reps, rest, weight, progression, superset, order) or
**Unchanged** (nothing is written). Choose **Import as new copies** on the preview, or **Copy**
on one routine, to add a separate routine instead.

## Warm-ups and bars

With `warmups`, starting the routine adds flagged warm-up sets before the first working set
(they never count for records or volume). Barbell lifts, and exercises marked **Loaded on a
bar** (Smith machine; any name containing "Smith" counts), start with the empty bar and round
to plates you can load. Other equipment rounds to 2.5 kg / 5 lb. An exercise can have its own
bar weight in the exercise editor; otherwise the bar weight from Settings → Barbell is used.
Re-importing a routine updates its warm-up settings like any other field.

