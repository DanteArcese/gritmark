# Run workout format

A **run workout** is a structured run: warm-up, work and recovery steps (optionally repeated),
cool-down. Pick one on **Move** before you start; the recorder follows the steps, beeps,
vibrates and (if *Settings → Voice cues* is on) speaks each step, with the screen off. The
activity's summary then shows a row per step with its time, distance and pace against target.

> **In the app:** every import screen (and the empty Train, Plans and Run workouts screens) has
> **Copy AI prompt** and **Copy template**, so you don't need this page to get started. It's the
> full reference.

Create workouts in **Move → ⋮ → Run workouts**, or import them there (file, paste, or
Share → Gritmark from another app). Plans can point a run session at a workout (see
[PLAN_FORMAT.md](PLAN_FORMAT.md)).

## Example

```json
{
  "gritmark": "run-workouts",
  "version": 1,
  "workouts": [
    {
      "name": "6 x 400",
      "notes": "Track session",
      "steps": [
        { "type": "warmup", "time": "10:00", "pace": "easy" },
        { "repeat": 6, "steps": [
          { "type": "work", "distance": "400 m", "pace": "1:40-1:45 /400m" },
          { "type": "recovery", "time": "90 s", "note": "Walk or jog" }
        ] },
        { "type": "cooldown", "time": "10 min", "pace": "easy" }
      ]
    },
    {
      "name": "Tempo 20",
      "steps": [
        { "type": "warmup", "distance": "1 mi" },
        { "type": "work", "time": "20:00", "pace": "tempo" },
        { "type": "cooldown", "distance": "1 mi" }
      ]
    }
  ]
}
```

A single workout object, or a bare list of them, also works.

## Fields

| Field | Notes |
|---|---|
| `name` | Workout name (also the activity title when you record it) |
| `notes` | Optional |
| `steps[].type` | `warmup`, `work`, `recovery`, `cooldown` (also `interval`, `jog`, `rest`, `easy`…) |
| `steps[].time` | `"10:00"`, `"90 s"`, `"12 min"` or seconds as a number |
| `steps[].distance` | `"400 m"`, `"1.5 km"`, `"1 mi"` or meters as a number |
| `steps[].pace` | Optional: `easy`, `tempo`, `interval`, `repetition`, or a pace like `"5:00/km"`, `"8:00-8:15 /mi"`, `"1:40-1:45 /400m"`. A single pace means ±5 s |
| `steps[].note` | Optional; spoken with the step |
| `{ "repeat": N, "steps": [...] }` | Repeats the inner steps N times (1–50) |

**Zone paces** (`easy`, `tempo`, `interval`, `repetition`) come from your training paces (your
5K estimate over the last 90 days, else all time, else your running goal) when you start the run.
With nothing to go on, the step keeps no target.

**How steps advance:** time steps use moving time; distance steps use GPS distance. *Skip step*
on the recording screen ends the current step early. Auto-pause is off during a workout so timed
recoveries keep counting when you stand still; the Pause button still stops the clock.

## Prompt for an AI assistant

> Write my run workouts for the Gritmark app as JSON: `{"workouts": [...]}`, each with `name` and
> `steps`. A step has `type` (warmup/work/recovery/cooldown), either `time` ("m:ss") or
> `distance` ("400 m", "1 mi"), and optionally `pace` (easy/tempo/interval/repetition, or like
> "8:00-8:15 /mi") and `note`. Use `{"repeat": N, "steps": [...]}` for intervals. Reply with only
> the JSON in a code block. My workouts: …
