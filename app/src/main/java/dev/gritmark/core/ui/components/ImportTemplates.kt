package dev.gritmark.core.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Copyable examples and AI prompts for each import format, so nothing depends on reading the
 * docs in the repository. Each prompt contains the example, so an assistant can copy its shape.
 */
enum class ImportTemplate(val what: String, val example: String, private val instructions: String) {
    ROUTINES(
        "routines",
        """
        {
          "routines": [
            {
              "name": "Upper A",
              "notes": "Heavy day",
              "exercises": [
                { "name": "Bench Press", "sets": 4, "reps": "5-8", "weight": "185 lb", "rest": "3:00", "progression": "double", "increment": "5 lb", "warmups": true },
                { "name": "Barbell Row", "sets": 4, "reps": "6-10", "rest": 120 },
                { "name": "Dumbbell Curl", "sets": 3, "reps": "10-12", "superset": "A" },
                { "name": "Triceps Pushdown", "sets": 3, "reps": "10-12", "superset": "A" }
              ]
            },
            {
              "name": "Lower A",
              "exercises": [
                { "name": "Back Squat", "rest": "3 min", "progression": "top set", "warmups": "bar×10, 60%×5, 80%×2",
                  "sets": [ { "reps": 5, "rir": "1-2", "weight": "225 lb" }, { "reps": 8, "percent": 87.5 }, { "reps": "8+", "percent": 87.5 } ] },
                { "name": "Romanian Deadlift", "sets": 3, "reps": "8-10", "weight": "70%1RM", "rest": 120 }
              ]
            }
          ]
        }
        """.trimIndent(),
        "Write my workout routines for the Gritmark app as JSON with \"routines\". Each routine has \"name\", " +
            "optional \"notes\" and \"exercises\". Each exercise has \"name\" (common names like Bench Press, Back Squat, " +
            "Romanian Deadlift, Lat Pulldown), \"sets\" (a number, or a list of per-set targets with \"reps\", optional " +
            "\"rir\" or \"rpe\", \"percent\" of the first set, \"8+\" for AMRAP), \"reps\" like \"6-8\", \"rest\" " +
            "(seconds or \"m:ss\"), and optionally \"progression\" (\"double\" or \"top set\"), \"increment\" (\"2.5 kg\" " +
            "or \"5 lb\"), \"superset\" (the same letter on exercises done back to back) and, when you know them, " +
            "starting weights: \"weight\" on the exercise (all sets) or on a set, as kg (100), \"225 lb\" or \"75%1RM\"; back-offs " +
            "with \"percent\" follow set 1's weight. Add \"warmups\": true (the app's warm-up ramp) or a ramp like " +
            "\"bar×10, 60%×5, 80%×2\" to main lifts so warm-up sets are added automatically.",
    ),
    PLAN(
        "a training plan",
        """
        {
          "name": "Sub-25 5K + strength",
          "start": "2026-12-07",
          "weeks": 12,
          "sessions": [
            { "day": "Mon", "type": "lift", "routine": "Upper A" },
            { "day": "Tue", "type": "run", "title": "Intervals", "workout": "6 x 400", "weeks": "1-4" },
            { "day": "Tue", "type": "run", "title": "Tempo", "description": "20 min easy with 12 min tempo", "weeks": [5, 6, 8, 9, 10, 11] },
            { "day": "Tue", "type": "run", "title": "5K time trial", "week": 7 },
            { "day": "Thu", "type": "lift", "routine": "Lower A" },
            { "day": "Sat", "type": "run", "title": "Long run", "description": "45-60 min easy" }
          ],
          "routines": [
            { "name": "Upper A", "exercises": [ { "name": "Bench Press", "sets": 3, "reps": "6-8", "weight": "80 kg", "rest": 150, "warmups": true } ] },
            { "name": "Lower A", "exercises": [ { "name": "Back Squat", "sets": 3, "reps": "5-8", "weight": "75%1RM", "rest": "3:00" } ] }
          ],
          "runWorkouts": [
            { "name": "6 x 400", "steps": [
              { "type": "warmup", "time": "10:00", "pace": "easy" },
              { "repeat": 6, "steps": [ { "type": "work", "distance": "400 m", "pace": "interval" }, { "type": "recovery", "time": "90 s" } ] },
              { "type": "cooldown", "time": "5:00", "pace": "easy" }
            ] }
          ]
        }
        """.trimIndent(),
        "Write my training plan for the Gritmark app as JSON with \"name\", \"start\" (YYYY-MM-DD, a Monday), " +
            "\"weeks\" and \"sessions\". Each session has \"day\" (Mon-Sun), \"type\" (lift, run or other), " +
            "\"routine\" for lifts, \"title\" and \"description\" for runs, optional \"workout\" naming a structured " +
            "run, and \"week\" or \"weeks\" (a list or \"1-4\") when it only applies to certain weeks; a week-specific " +
            "session replaces that day's every-week session of the same type. Define the lifting routines in " +
            "\"routines\" (name, exercises with name, sets, reps like \"6-8\", rest in seconds, and \"weight\" as kg, \"225 lb\" " +
            "or \"75%1RM\" when you know it, and \"warmups\": true or a ramp like \"bar×10, 60%×5\" for main lifts) and structured runs in " +
            "\"runWorkouts\" (name and steps; a step has type warmup/work/recovery/cooldown, \"time\" or \"distance\", " +
            "optional \"pace\"; {\"repeat\": N, \"steps\": [...]} for intervals).",
    ),
    RUN_WORKOUTS(
        "run workouts",
        """
        {
          "workouts": [
            { "name": "6 x 400", "steps": [
              { "type": "warmup", "time": "10:00", "pace": "easy" },
              { "repeat": 6, "steps": [
                { "type": "work", "distance": "400 m", "pace": "1:40-1:45 /400m" },
                { "type": "recovery", "time": "90 s", "note": "Walk or jog" }
              ] },
              { "type": "cooldown", "time": "10 min", "pace": "easy" }
            ] },
            { "name": "Tempo 20", "steps": [
              { "type": "warmup", "distance": "1 mi" },
              { "type": "work", "time": "20:00", "pace": "tempo" },
              { "type": "cooldown", "distance": "1 mi" }
            ] },
            { "name": "5K race", "goal": { "distance": "5 km", "time": "24:45", "strategy": "negative" }, "splitUnit": "mi" },
            { "name": "5K splits", "goal": { "distance": "5 km" }, "splitUnit": "mi", "splits": ["8:05", "8:00", "7:55", "0:45"] }
          ]
        }
        """.trimIndent(),
        "Write my run workouts for the Gritmark app as JSON with \"workouts\", each with \"name\" and \"steps\". " +
            "A step has \"type\" (warmup, work, recovery or cooldown), either \"time\" (\"m:ss\", \"90 s\", \"12 min\") or " +
            "\"distance\" (\"400 m\", \"1.5 km\", \"1 mi\"), optionally \"pace\" (easy, tempo, interval, repetition, or a " +
            "pace like \"8:00-8:15 /mi\", \"5:00/km\", \"1:40 /400m\") and a short \"note\" that is read aloud. Use " +
            "{\"repeat\": N, \"steps\": [...]} for intervals. For a race or steady run with target splits, use a pace plan " +
            "instead of steps: {\"name\", \"goal\": {\"distance\": \"5 km\", \"time\": \"24:45\", \"strategy\": \"even\" or \"negative\"}, " +
            "\"splitUnit\": \"km\" or \"mi\"} and optionally \"splits\": [\"8:05\", \"8:00\", …] (the last one covers the partial distance).",
    ),
    HISTORY(
        "lifting history",
        """
        date,workout,exercise,set,weight,unit,reps,rpe,warmup,notes
        2026-10-01 06:00,Upper,Overhead Press,1,40,kg,8,,yes,
        2026-10-01 06:00,Upper,Overhead Press,2,50,kg,5,8,,
        2026-10-01 06:00,Upper,Barbell Row,1,135,lb,8,,,"grip, then pull"
        2026-10-03 18:30,Lower,Romanian Deadlift,1,100,kg,8,,,
        """.trimIndent(),
        "Convert my workout log into CSV for the Gritmark app, one row per set, with exactly these columns: " +
            "date (YYYY-MM-DD HH:MM), workout (name), exercise, set (number), weight, unit (kg or lb), reps, rpe " +
            "(optional), warmup (yes or empty), notes (optional, quoted if it has commas). Sets of the same workout " +
            "share the same date and time.",
    );

    val prompt: String get() = "$instructions Reply with only the ${if (this == HISTORY) "CSV" else "JSON"} in a code block. Use exactly this shape:\n\n$example\n\nHere is mine:\n"
}

fun copyToClipboard(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
    // Android 13+ shows its own confirmation.
    if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

/**
 * "Copy AI prompt" (paste into an assistant, add your program, share the reply back to Gritmark),
 * "Copy template" and, when [onUse] is given, "Use template" to fill the import box for editing.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TemplateActions(t: ImportTemplate, modifier: Modifier = Modifier, onUse: ((String) -> Unit)? = null) {
    val context = LocalContext.current
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AssistChip(onClick = { copyToClipboard(context, "Gritmark prompt", t.prompt) }, label = { Text("Copy AI prompt") })
        AssistChip(onClick = { copyToClipboard(context, "Gritmark template", t.example) }, label = { Text("Copy template") })
        onUse?.let { use -> AssistChip(onClick = { use(t.example) }, label = { Text("Use template") }) }
    }
}

/** One-line how-to shown above the actions. */
@Composable
fun TemplateHelp(t: ImportTemplate) {
    Text(
        "Ask an assistant: copy the AI prompt, paste it in, describe your ${t.what}, then share the reply to Gritmark or paste it here. Or start from the template and edit it.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Empty-state block for screens that can be filled by importing: what it's for, then the same
 * options as the import screens (copy the AI prompt or template, or open the import screen).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ImportOptions(t: ImportTemplate, intro: String, onImport: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    androidx.compose.foundation.layout.Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(intro, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "To import ${t.what}: copy the AI prompt into an assistant and describe yours, then share the reply to Gritmark, or open Import and paste it.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(onClick = { copyToClipboard(context, "Gritmark prompt", t.prompt) }, label = { Text("Copy AI prompt") })
            AssistChip(onClick = { copyToClipboard(context, "Gritmark template", t.example) }, label = { Text("Copy template") })
            AssistChip(onClick = onImport, label = { Text("Import") })
        }
    }
}
