# Routine import format

Gritmark imports and exports workout routines as JSON (**Train → ⋮ → Import / Export routines**).
You can write the file by hand, export one from Gritmark and edit it, or ask an AI assistant to
write it — then **share the reply to Gritmark** (Share → Gritmark) or paste it on the import
screen. You'll see a preview before anything is saved.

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
| `exercises[].rest` | no | Seconds (`90`), `"90s"`, `"1:30"` or `"2 min"`; default 90 s |
| `exercises[].muscle` | no | Only used when creating a custom exercise: Chest, Back, Shoulders, Biceps, Triceps, Forearms, Quads, Hamstrings, Glutes, Calves, Core, Full body |
| `exercises[].equipment` | no | Barbell, Dumbbell, Machine, Cable, Bodyweight, Kettlebell, Band, Other. Also picks the right variant ("Dumbbell" → Dumbbell Row). |

Also accepted: a bare list of routines, a single routine object, an exercise given as just a
name string, and JSON wrapped in a ```` ```json ```` code block with text around it.

## Prompt for an AI assistant

> Write my workout routines for the Gritmark app as JSON in this format: an object with
> `"routines"`, each routine having `"name"`, optional `"notes"` and `"exercises"`; each
> exercise has `"name"`, `"sets"`, `"reps"` (like "6-8") and `"rest"` (seconds). Use common
> exercise names (e.g. "Bench Press", "Back Squat", "Romanian Deadlift", "Lat Pulldown").
> Reply with only the JSON in a code block. My program: …
