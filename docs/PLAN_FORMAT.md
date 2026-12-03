# Training plan format

A **training plan** maps the days of a multi-week program to sessions: lifts (your routines),
runs and anything else. Import one from **Train → ⋮ → Training plans → Import** (file, paste, or
Share → Gritmark from another app), check the preview, and it becomes your active plan. Export
any plan from the same screen.

> **In the app:** every import screen (and the empty Train, Plans and Run workouts screens) has
> **Copy AI prompt** and **Copy template**, so you don't need this page to get started. It's the
> full reference.

## Example — 12 weeks, 3 lifts + 3 runs

```json
{
  "gritmark": "plan",
  "version": 1,
  "name": "Sub-25 5K + recomp",
  "start": "2026-12-07",
  "weeks": 12,
  "sessions": [
    { "day": "Mon", "type": "lift", "routine": "Lift A" },
    { "day": "Wed", "type": "lift", "routine": "Lift B" },
    { "day": "Fri", "type": "lift", "routine": "Lift C" },
    { "day": "Tue", "type": "run", "title": "Intervals: 6 x 400 m", "description": "10 min easy, 6 x 400 m @ 8:15/mi w/ 90 s jog, 5 min easy", "weeks": "1-4" },
    { "day": "Tue", "type": "run", "title": "Tempo", "description": "20 min easy with 12 min tempo in the middle", "weeks": [5, 6, 8, 9, 10, 11] },
    { "day": "Tue", "type": "run", "title": "5K time trial", "week": 7 },
    { "day": "Thu", "type": "run", "title": "Easy run", "time": "35 min", "description": "Conversational" },
    { "day": "Sat", "type": "run", "title": "Long run", "description": "45-60 min easy" },
    { "day": "Mon", "type": "lift", "routine": "Lift A", "title": "Deload", "description": "Same weights, half the sets", "week": 12 }
  ],
  "routines": [
    { "name": "Lift A", "exercises": [ { "name": "Back Squat", "sets": 3, "reps": "5-8", "rest": "3:00" }, { "name": "Bench Press", "sets": 3, "reps": "6-8", "rest": 150 } ] },
    { "name": "Lift B", "exercises": [ { "name": "Deadlift", "sets": 3, "reps": "5", "rest": "3:00" }, { "name": "Overhead Press", "sets": 3, "reps": "6-8" } ] },
    { "name": "Lift C", "exercises": [ { "name": "Front Squat", "sets": 3, "reps": "6-8" }, { "name": "Pull-Up", "sets": 3, "reps": "6-10" } ] }
  ]
}
```

## Fields

| Field | Notes |
|---|---|
| `name` | Plan name |
| `start` | First day of week 1 (`YYYY-MM-DD`). Default: next Monday |
| `weeks` | Length in weeks. Default 12 |
| `sessions[].day` | `Mon`…`Sun` (or `Monday`, or `1`–`7`) |
| `sessions[].type` | `lift`, `run` or `other`. A session with `routine` is a lift |
| `sessions[].routine` | For lifts: a routine name (existing, or defined in `routines`) |
| `sessions[].workout` | For runs: a run workout name (existing, or defined in `runWorkouts`); Start then picks it on Move |
| `sessions[].time`, `distance` | For runs without a `workout`: how long, e.g. `"30 min"`, `"45:00"`, `"5 km"`, `"3 mi"`. Start then sets up a quick run that finishes and saves itself at the end (if auto-finish is on in Settings). Without these, a length like "30 min" in the title or description is used |
| `sessions[].title`, `description` | Free text shown on Today and in the week view |
| `sessions[].week` | Only in that week. Omit (or `"all"`) for every week |
| `sessions[].weeks` | Several specific weeks: `[1, 2, 3]` or `"1-4"` |
| `routines` | Optional routine definitions, same format as [ROUTINE_FORMAT.md](ROUTINE_FORMAT.md), including starting `weight`s and `warmups` |
| `runWorkouts` | Optional run workout definitions, same format as [RUN_WORKOUT_FORMAT.md](RUN_WORKOUT_FORMAT.md) |

**How weeks combine:** each day shows its every-week sessions, but a session with a `week` (or
`weeks`) replaces that day's every-week sessions **of the same type** in those weeks. So a week 7
Tuesday run replaces only the Tuesday run, not a Tuesday lift.

**Done or missed:** a lift is ticked off by any workout you finish that day (its own routine
first), a run by any run you record that day. You can also mark a session done or skipped by
hand. Past sessions that weren't done show as missed.

## Prompt for an AI assistant

> Write my training plan for the Gritmark app as JSON with `name`, `start` (YYYY-MM-DD),
> `weeks`, and `sessions` (each with `day` Mon–Sun, `type` lift/run/other, `routine` for lifts,
> `title` and `description` for runs, `time` ("30 min") or `distance` ("5 km") for simple runs, `workout` naming a structured run, and `week` or `weeks` when a session only applies to
> certain weeks). Define structured runs in `runWorkouts` (format: steps with `type`, `time` or `distance`, `pace`, and `repeat` blocks). Include the lifting routines in `routines` (each with `name` and `exercises`
> having `name`, `sets`, `reps` like "6-8", `rest` in seconds). Reply with only the JSON in a
> code block. My program: …

## Importing again (updating)

A plan whose name you already have is **updated in place**: same plan, still active if it was,
with the file's name, start, weeks, notes and sessions. Sessions that still exist on the same
weeks and weekday keep their done / skipped marks; removed ones lose theirs. Routines in the
file update the same-named routines (see ROUTINE_FORMAT.md) and run workouts replace the
same-named ones. The preview shows **New / Update / Unchanged** for the plan, each routine and
each run workout, with the changes (sessions added, removed or moved, dates, weeks). An
unchanged file writes nothing. **Import as new copies** keeps the old behaviour: a new plan
that becomes active.
