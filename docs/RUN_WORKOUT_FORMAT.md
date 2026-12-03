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
| `autoFinish` | Optional `true`/`false`: finish and save when the last step ends. Omit to use Settings → Recording → "Finish workouts automatically" |
| `steps[].type` | `warmup`, `work`, `recovery`, `cooldown`, `run` (also `interval`, `jog`, `rest`, `easy`…) |
| `steps[].time` | `"10:00"`, `"90 s"`, `"12 min"` or seconds as a number |
| `steps[].distance` | `"400 m"`, `"1.5 km"`, `"1 mi"` or meters as a number |
| `steps[].pace` | Optional: `easy`, `tempo`, `interval`, `repetition`, or a pace like `"5:00/km"`, `"8:00-8:15 /mi"`, `"1:40-1:45 /400m"`. A single pace means ±5 s. One-sided: `"slower than 11:30 /mi"` (also `"no faster than"`, `"max"`, `"≥"`, `"11:30/mi or slower"`), `"faster than 7:00 /mi"` (also `"under"`, `"min"`, `"≤"`), or a zone with `"or slower"` / `"or faster"` (`"easy or slower"`) |
| `steps[].note` | Optional; spoken with the step |
| `{ "repeat": N, "steps": [...] }` | Repeats the inner steps N times (1–50) |

**Zone paces** (`easy`, `tempo`, `interval`, `repetition`) come from your training paces (your
5K estimate over the last 90 days, else all time, else your running goal) when you start the run.
With nothing to go on, the step keeps no target.

**One-sided targets** only have a limit on one side: "easy or slower" alerts only when you run
faster than easy pace, never for going slower (a walk break is fine).

**When the last step ends:** with auto-finish on (per workout in the editor, or the Settings
default), Gritmark says "Workout complete" with your time, distance and average pace, counts down
10 seconds (tap **Keep recording** on screen or in the notification to carry on), then saves the
activity with its time and distance cut at the end of the last step. It works with the screen off
and indoors (the indoor distance is estimated from the steps' target paces; edit it afterwards if
needed). Without auto-finish the recording just keeps going until you stop it.

**Quick runs:** Move → Workout → "Run for a set time or distance…" makes a one-step run
(e.g. 30 minutes), optionally capped at easy pace, that finishes and saves itself when time's up.

**How steps advance:** time steps use moving time; distance steps use GPS distance. *Skip step*
on the recording screen ends the current step early. Auto-pause is off during a workout so timed
recoveries keep counting when you stand still; the Pause button still stops the clock.

## Prompt for an AI assistant

> Write my run workouts for the Gritmark app as JSON: `{"workouts": [...]}`, each with `name` and
> `steps`. A step has `type` (warmup/work/recovery/cooldown), either `time` ("m:ss") or
> `distance` ("400 m", "1 mi"), and optionally `pace` (easy/tempo/interval/repetition, or like
> "8:00-8:15 /mi") and `note`. Use `{"repeat": N, "steps": [...]}` for intervals. Reply with only
> the JSON in a code block. My workouts: …

## Pace plans (target splits)

For a race or a steady run, a **pace plan** replaces `steps` with a goal and target splits.
Create one in the app (**Move → ⋮ → Run workouts → ⋮ → New pace plan**, or **Make a race pace
plan** on the running goal) or import:

```json
{ "workouts": [
  { "name": "5K race", "goal": { "distance": "5 km", "time": "24:45", "strategy": "negative" }, "splitUnit": "mi" },
  { "name": "5K splits", "goal": { "distance": "5 km" }, "splitUnit": "mi", "splits": ["8:05", "8:00", "7:55", "0:45"] }
] }
```

| Field | Notes |
|---|---|
| `goal.distance` | `"5 km"`, `"10K"`, `"3 mi"`, `"half"`, `"marathon"`, or meters |
| `goal.time` | Goal time, `"24:45"` or `"1:45:00"` |
| `goal.strategy` | `even` (default) or `negative`: each full split 5 s faster than the one before (`goal.step` changes the 5 s) |
| `splitUnit` | `km` (default) or `mi` |
| `splits` | Optional target time per split; the last covers the partial distance. Given splits win over the strategy |

While you run, the recording screen shows the current split's target, how far ahead or behind
the plan you are (seconds and distance) and your projected finish; each split is spoken with
its time, target, ahead/behind and projected finish. The summary lists target vs actual per
split and your finish vs the goal. Indoors, splits are timed at their target pace.

**Off-pace alerts** (Settings → Recording, off by default): in any step with a pace target, a
beep and "speed up" / "ease off" when your pace stays outside the target (±5 s/km) for ~20 s,
at most once a minute. One-sided targets alert only on their limited side. The first time you
start a workout with a pace target, Gritmark asks once whether to turn them on.

