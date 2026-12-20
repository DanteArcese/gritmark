# Changelog

Gritmark is released continuously: every push to `main` becomes a GitHub Release
(`v0.6.<build>`). Notable changes are summarised here.

## 0.30 — F-Droid-ready build
- A second build, `fdroid`, made only of free software: Android's own GPS for recording,
  ZXing for barcodes and no self-updater (F-Droid handles updates). The GitHub build is unchanged.
- Versions now come from the release tags, so F-Droid can build any release from source.
- `docs/DISTRIBUTION.md`: Obtainium, the F-Droid submission steps and the Google Play plan.

## 0.29.1 — Install with Obtainium
- README: step-by-step install and updates through Obtainium, as an alternative to the built-in
  updater.

## 0.29 — Automatic backups
- Settings → Backup → Automatic backup (off by default): daily or weekly, to a folder you choose
  (a new dated copy each time; the last 5 are kept) or to one file that's replaced each time,
  which is the way to use Google Drive if its picker doesn't offer folders.
- Settings shows when the last backup ran; a failed backup sends one notification and shows the
  reason. "Back up now" runs one straight away.
- Backups are built completely before being written, so a failure never replaces a good backup
  with a broken one. The backup location stays on this phone (it isn't included in backups).

## 0.28 — Timed runs that finish themselves (#35)
- Optional auto-finish: when a workout's last step ends, Gritmark announces "Workout complete"
  with your time, distance and pace, counts down 10 seconds (Keep recording to carry on), then
  saves. Time and distance end exactly at the end of the last step. Works with the screen off and
  on the treadmill. Set it per workout or as a default in Settings → Recording.
- One-sided pace targets: "easy or slower", "slower than 11:30 /mi", "faster than 7:00 /mi". In
  the workout editor pick Range / Not faster / Not slower. Off-pace alerts only fire on the
  limited side.
- Move → Workout → "Run for a set time or distance…": a quick 30-minute (or 5 km) run, optionally
  kept easy, that saves itself at the end.
- Plan run sessions can have a `time` or `distance` (also editable in the app); Start sets up the
  quick run for you.
- The first workout with a pace target asks once whether to turn on off-pace alerts.

## 0.27.1 — Calendar sync fixes
- Gritmark's events are now also recognised by the Gritmark link in their description. Google's
  calendar sync can drop the hidden app marker, which left events behind (and duplicated them on
  later syncs). The next sync, or "Remove all Gritmark events", now clears those leftovers.
- The calendar picker lists every calendar on the phone and says why one can't be used.

## 0.27 — Training plan in your calendar (#31)
- Settings → Calendar sync (off by default): the active plan's sessions go into a calendar on the
  phone you pick (a Google calendar shows them in Google Calendar; or create a "Gritmark" calendar
  on the phone). Calendar permission is asked for only when you turn it on.
- Times per session type (lifts 6:00 PM / 1 h, runs 7:00 AM / 30 min by default), per-weekday
  overrides, and runs as long as their run workout or pace plan. Events list the routine's
  exercises or the run's steps and link back to Gritmark (today's session starts; other days open
  the plan week).
- Kept in step automatically: edits, re-imports, deloads and other week changes, switching or
  deleting the plan, skipped sessions (removed) and done ones (✓). Only events Gritmark created
  are ever changed; turning sync off can remove the upcoming ones, and "Remove all Gritmark
  events" clears them.
- No calendar access needed for the alternative: Training plans → ⋮ → Export to calendar (.ics).

## 0.26 — Automatic warm-ups per exercise (#28)
- Routine exercises can have warm-ups: off, the Settings ramp, or a custom ramp such as
  `bar×10, 60%×5, 80%×2`. They're added when the workout starts and redone if you change set 1's
  weight before warming up.
- Routine and plan JSON: `"warmups": true` or a ramp string; previews flag bad ramps; export and
  re-import keep them.
- Smith machine squat, bench press, RDL and calf raise in the library; any exercise can be marked
  "Loaded on a bar" with its own bar weight, so warm-ups start with the empty bar and the plate
  calculator works.

## 0.25 — Pace plans (#26)
- Pace plans: a distance, a goal time and target splits (even, negative or your own, per km or
  mile), made in the app, from the running goal, or imported as JSON.
- While running: the split's target, seconds and distance ahead or behind, and projected finish;
  each split is spoken with its target and where you stand. The summary shows target vs actual
  per split and the finish vs the goal. Works indoors too (splits timed at target pace).
- Off-pace alerts (setting, off by default) for any step with a pace target.

## 0.24.1 — Keyboard fix (#17)
- The rest timer bar (and any screen's bottom content: route name, measurement fields) now sits
  just above the on-screen keyboard instead of under it; nothing moves when the keyboard is
  closed.

## 0.24 — Re-import updates instead of duplicating (#16)
- Importing a routine or plan you already have (same name) updates it in place: same routine
  and plan, workout history and plan marks kept, plan stays active.
- The preview labels routines, plans and run workouts New / Update / Unchanged and lists what
  changes; an unchanged file adds nothing. "Import as new copies" (or Copy per item) keeps the
  old behaviour.

## 0.23 — Maintenance estimate and suggested targets (#14)
- Progress → Maintenance & targets: estimated maintenance from your logged intake and weight
  trend over the last 4 weeks (with confidence), falling back to the formula estimate until
  there's enough data.
- Settings → Body goal: lose / maintain / gain, weekly rate and protein per kg. Suggested
  calorie and protein targets, applied with one tap (never silently); a check-in card appears
  on Today when there's a new suggestion.
- Warning when losing faster than 1 lb a week during a recomp or slow cut.

## 0.22 — Treadmill and manual runs (#11)
- Move → ⋮ → Add activity manually: type, date and time, moving time, distance, climb, notes and
  an indoor flag; editable afterwards. Counts in totals, plans and the running goal (a race over
  a standard distance also counts as a best effort).
- Indoor (treadmill / trainer) recording: no location permission or GPS, a timer that follows a
  structured workout with the same cues. Distance steps with a pace target become timed steps;
  others end with Skip. At the end, enter the distance from the machine; pace is shown overall
  and per step.
- Health Connect exports indoor runs as treadmill running (and indoor rides as stationary biking).

## 0.21 — Warm-ups and plate calculator (#15)
- Exercise menu → Add warm-ups: warm-up sets ramping to the first working set (default bar×10,
  40%×5, 60%×3, 80%×1), rounded to loadable plates; dumbbells and machines round to
  2.5 kg / 5 lb. Running it again replaces warm-ups not yet done. Warm-ups never count for
  records or volume.
- Set menu → Plates for this set (barbell lifts): plates per side, or the closest loadable weight.
- Settings → Barbell: bar weight, the plates you have, and the warm-up ramp.

## 0.20 — Swap an exercise (#12)
- Live workout → exercise menu → Swap exercise: stand-ins with the same movement and muscle are
  listed first (leg press → hack squat, pull-up → lat pulldown), or search the library.
- The swap keeps the slot: order, superset, rest, set count and rep targets. Weights come from
  the new exercise's history (through the routine's progression rule). Sets already done stay
  with the original exercise.
- "Also change it in the routine" makes the swap permanent.

## 0.19 — Starting weights in routines and plans (#10)
- Routine exercises and individual sets can carry a starting weight (kg, lb, or % of estimated
  1RM). The first session of a new program pre-fills them; after that, progression takes over.
  Back-offs at a % of set 1 follow it.
- Routine and plan JSON: `"weight": 100`, `"225 lb"`, `"75%1RM"` on an exercise or a set; the
  preview shows them and flags any it can't read; export writes them in your units. The copyable
  templates and AI prompts ask for weights.

## 0.18 — Edit finished workouts (#13)
- Workout detail → Edit opens the workout editor: weights, reps, RPE, warm-ups, sets, exercises,
  notes, name, date, start time and length. Records, charts, "previous" numbers, progression
  suggestions and plan completion follow the change; Health Connect gets the new version
  (same record, not a copy).
- History → Log past workout: start from a routine or empty, set when it happened, fill it in.

## 0.17 — Import options everywhere
- Adding food: Breakfast / Lunch / Dinner / Snacks chips on the add screen, so the meal guessed
  by the Log food shortcut or widget (from the time of day) can be switched before logging.
- The empty Train, Training plans and Run workouts screens offer the same choices as the import
  screens: Copy AI prompt, Copy template and Import.

## 0.16 — Shortcuts and widget
- Long-press the app icon: **Log food** (opens the meal for the time of day), **Start run**
  (asks for location if needed, then records), **Workout** (resumes, starts today's planned
  lift, or opens Train) and **Weigh in**.
- **Gritmark today** home-screen widget: calories against target, sessions this week, today's
  planned session, and the same four actions.
- Fix: reminder taps that open a tab now switch to it instead of stacking a second copy.

## 0.15 — Templates you can copy
- Every import screen (routines, plans, run workouts, lifting history) has **Copy AI prompt**,
  **Copy template** and **Use template**. The prompt carries the format, so an assistant can
  write a file Gritmark imports without anyone opening the docs.
- History import also takes pasted CSV.

## 0.14 — Route planner upgrades
- Search for a place or address (OpenStreetMap via Photon) and jump the map there.
- "My location" button and a dot showing where you are.
- Follow roads: taps are joined along roads and trails for your activity (BRouter), with a
  straight line as fallback when offline. Undo, back to start and out & back keep the roads.
- Routes screen links to brouter-web for bigger plans; open or share its GPX with Gritmark to
  import it in one tap.

## 0.13 — Body measurements (#7)
- Log waist, neck, hips, chest, arm, thigh and body fat on any date (cm or inches); edit and
  delete entries.
- Progress → Weight vs. waist: weight trend and waist side by side over 12 weeks, the 4-week
  change and a plain verdict ("waist down while weight holds").
- Body-fat estimate from the U.S. Navy tape method once height and sex are set.
- Health Connect: logged body fat is written (edits update it, no duplicates); readings from
  other apps can be imported. Both need the body-fat permission.

## 0.12 — Import lifting history (#8)
- Train → ⋮ → Import history: Strong, Hevy and a generic CSV (`docs/HISTORY_IMPORT.md`).
- Preview with workouts, sets, date range and exercise matching; map unmatched names to a
  library exercise or create custom ones. kg / lb handled per file or per row.
- Imported sessions feed history, records, charts and "last time"; re-importing a file adds
  nothing. Liftoff support waits on a sample export.

## 0.11 — Reminders (#6)
- Settings → Reminders: training (chosen weekdays and time; uses today's plan session when you
  follow a plan), an evening missed-session nudge, weigh-in, food log (fewer than N entries) and
  weekly goal at risk. All off by default.
- Each reminder stays quiet when the thing is already done, has its own notification channel,
  and opens the right place: starts today's planned session, Train, Eat, or the weigh-in dialog.
- Alarms survive Doze, reboots, app updates and clock or time-zone changes.

## 0.10 — Structured run workouts (#3)
- Build run workouts from warm-up, work, recovery and cool-down steps (time or distance), with
  repeats and optional pace targets: a range in your units or a training-pace zone.
- Pick a workout on Move before you start. The recorder shows the current step, what's left,
  your step pace against target and what's next; *Skip step* moves on early.
- Each step change beeps, vibrates and, with *Voice cues* on, is spoken with the screen off.
  *Announce splits* speaks every km / mile on any recording.
- The activity summary lists each step's time, distance and pace. Progress survives the app
  being killed.
- Import / export run workouts as JSON (`docs/RUN_WORKOUT_FORMAT.md`); plans can reference them.

## 0.9 — Running goal (#5)
- Set a race goal (1 km to half marathon, target time, race date). Target pace, current best
  (or a Riegel prediction from your other bests), the gap and a countdown on Today, Move and
  Progress; Progress charts your efforts against the goal line.
- Training paces (easy, tempo, interval, repetition) from your current 5K.
- Mark any run as a race / time trial from its summary.

## 0.8 — Lifting progression (#4)
- Per-set targets: reps or range, RPE/RIR, AMRAP, back-offs as % of set 1 (preset: top set + 2
  back-offs). The simple "3 × 8–12" form still works.
- Progression per exercise: double progression or top set + back-offs, with increments
  (default +5 kg/10 lb lower body, +2.5 kg/5 lb upper). The live workout pre-fills the suggested
  weights and says why; "Use last time's weights" undoes it.
- Supersets: no rest between linked exercises; the timer runs after the last one.
- Deload offered after two sessions without progress (last weights, half the sets).
- Routine JSON v2 (per-set targets, progression, increment, superset); v1 files still import.

## 0.7 — Training plans (#2)
- Plans: a start date, a number of weeks and sessions on weekdays (every week, or specific
  weeks that replace that day's session of the same kind). One active plan at a time.
- Today shows today's planned session with Start (opens the routine's workout, or the run on
  Move) and how the week is going; Train shows the week at a glance.
- Week view with done / missed / skipped, previous and next week, and mark done / skip.
- Import and export plans as JSON (`docs/PLAN_FORMAT.md`, with an AI prompt); Share → Gritmark
  detects plans vs. routines.

## 0.6.x — Feedback round 1
- Import and export workout routines as JSON; share routines from another app (e.g. Claude) to
  Gritmark. Format and an AI prompt in `docs/ROUTINE_FORMAT.md`.
- Plan routes before you go (tap the map, loop, out-and-back, estimated time) or import GPX;
  follow the route while recording with distance to go.
- Fixed: barcode scanner crashing in release builds (issue #1). R8's full-mode shrinking had
  stripped parts of ML Kit it only reaches by reflection; ML Kit is now kept intact. If the
  scanner still can't start you get a message, and you can always type the barcode number.
- Fixed: food search failing with "status code 400". USDA intermittently rejects searches that
  include its "Survey (FNDDS)" data set; search now uses Foundation, SR Legacy and Branded foods.
- Each release now includes its R8 mapping file so crash reports can be decoded exactly.
- Clearer errors when food search can't reach USDA.
- Send feedback from Settings → a pre-filled GitHub issue; crash reports offered on Today.
- Fixed: Settings → Updates → Check now always said "Couldn't reach GitHub" (the request ran on
  the main thread). Installing an update no longer blocks the screen. Update errors now say
  what went wrong.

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
