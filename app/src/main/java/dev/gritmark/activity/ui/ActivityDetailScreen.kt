package dev.gritmark.activity.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.activity.data.Activity
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.data.BestEffort
import dev.gritmark.activity.track.BestEffortDistance
import dev.gritmark.activity.track.Split
import dev.gritmark.activity.track.SplitMath
import dev.gritmark.activity.track.TrackAccumulator
import dev.gritmark.activity.track.TrackSeries
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.components.ChartPoint
import dev.gritmark.core.ui.components.LineChart
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.components.StatBlock
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.Units
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class TrackDetail(
    val route: List<Pair<Double, Double>?>,
    val series: TrackSeries,
    val efforts: List<BestEffort>,
    val planned: List<Pair<Double, Double>> = emptyList(),
    /** Structured workout: completed steps and how many there were in total. */
    val steps: List<dev.gritmark.activity.workout.StepResult> = emptyList(),
    val stepCount: Int = 0,
    val plan: dev.gritmark.activity.workout.PacePlan? = null,
)

@HiltViewModel
class ActivityDetailViewModel @Inject constructor(
    private val repo: ActivityRepository,
    settings: SettingsRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val id = handle.toRoute<ActivityDetailRoute>().id
    val activity = repo.observe(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    val track = MutableStateFlow<TrackDetail?>(null)

    init {
        viewModelScope.launch(Dispatchers.Default) {
            val a = repo.get(id) ?: return@launch
            val pts = repo.points(id)
            val acc = TrackAccumulator.replay(a.type, pts.map { it.sample() to it.segment }, a.autoPause)
            val route = mutableListOf<Pair<Double, Double>?>()
            var seg = pts.firstOrNull()?.segment
            pts.forEach { p -> if (p.segment != seg) { route += null; seg = p.segment }; route += p.lat to p.lon }
            val planned = a.plannedRouteId?.let { repo.route(it) }?.let { dev.gritmark.activity.track.RoutePlan.decode(it.points) }.orEmpty()
            val def = a.workoutJson?.let(dev.gritmark.activity.workout.RunWorkoutCodec::decode)
            val flat = def?.let(dev.gritmark.activity.workout.StepEngine::flatten).orEmpty()
            // Indoors there's only the total distance: spread it evenly over the moving time.
            val (ms, ts) = if (a.indoor) listOf(0.0, a.distanceMeters) to listOf(0.0, a.movingSeconds.toDouble())
                else (listOf(0.0) + acc.points.map { it.distance }) to (listOf(0.0) + acc.points.map { it.movingMs / 1000.0 })
            val results = if (flat.isEmpty()) emptyList() else dev.gritmark.activity.workout.StepEngine.results(
                flat, ms, ts, dev.gritmark.activity.workout.RunWorkoutCodec.skips(a.workoutSkips),
            )
            track.value = TrackDetail(route, TrackSeries.of(acc.points), repo.efforts(id), planned, results, flat.size, def?.plan)
        }
    }

    fun rename(a: Activity, title: String, notes: String) = viewModelScope.launch { repo.update(a.copy(title = title, notes = notes)) }
    fun delete(then: () -> Unit) = viewModelScope.launch { repo.delete(id); then() }
    fun setRace(on: Boolean) = viewModelScope.launch { repo.setRace(id, on) }
    suspend fun gpxFile(cacheDir: File): File? = withContext(Dispatchers.IO) {
        val xml = repo.gpx(id) ?: return@withContext null
        File(cacheDir, "gpx").apply { mkdirs() }.let { dir -> File(dir, "gritmark-$id.gpx").apply { writeText(xml) } }
    }
}

@Composable
fun ActivityDetailScreen(nav: NavController, vm: ActivityDetailViewModel = hiltViewModel()) {
    val a by vm.activity.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val track by vm.track.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val u = s.unitSystem

    Scaffold(topBar = {
        BackTopBar(a?.title ?: "Activity", { nav.popBackStack() }) {
            if (track?.route?.isNotEmpty() == true) IconButton(onClick = {
                scope.launch {
                    val f = vm.gpxFile(context.cacheDir) ?: return@launch
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
                    val send = Intent(Intent.ACTION_SEND).setType("application/gpx+xml").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, "Export GPX"))
                }
            }) { Icon(Icons.Filled.Share, "Export GPX") }
            a?.takeIf { it.untracked && it.source != dev.gritmark.activity.data.ActivitySource.HEALTH_CONNECT }?.let { act ->
                IconButton(onClick = { nav.navigate(ManualActivityRoute(act.id)) }) { Icon(Icons.Filled.Edit, "Edit activity") }
            }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete activity") }
        }
    }) { p ->
        val act = a ?: return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(p), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            track?.let { t -> if (t.route.isNotEmpty()) item { RouteMap(t.route, Modifier.fillMaxWidth().height(280.dp), planned = t.planned) } }
            item {
                val kind = when { act.indoor -> " · indoor"; act.source == dev.gritmark.activity.data.ActivitySource.MANUAL -> " · added by hand"; else -> "" }
                SectionCard("${Dates.dayYear(act.startedAt)} · ${Dates.time(act.startedAt)} · ${act.type.title}$kind", Modifier.padding(horizontal = 16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatBlock("Distance", Format.distance(act.distanceMeters, u))
                        StatBlock("Moving time", Format.clock(act.movingSeconds))
                        StatBlock(paceOrSpeedLabel(act.type), paceOrSpeed(act.type, act.avgSpeedMps, u))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatBlock("Climb", Format.elevation(act.elevationGainMeters, u))
                        StatBlock("Max speed", Format.speed(act.maxSpeedMps, u))
                        StatBlock("Elapsed", Format.clock(((act.endedAt ?: act.startedAt) - act.startedAt) / 1000))
                    }
                    if (act.notes.isNotBlank()) Text(act.notes, style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        TextButton(onClick = { edit = true }) { Text("Edit title & notes") }
                        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                        if (act.type == dev.gritmark.activity.track.ActivityType.RUN) {
                            Text("Race / time trial", style = MaterialTheme.typography.bodyMedium)
                            androidx.compose.material3.Switch(act.isRace, vm::setRace, Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
            val t = track
            if (t != null && t.series.distance.size > 1) {
                val splits = SplitMath.splits(t.series, Units.metersPerDistanceUnit(u))
                item { SplitsCard(splits, act, u) }
                val alts = t.series.distance.zip(t.series.altitude).mapNotNull { (d, h) -> h?.let { ChartPoint(Units.distanceFromMeters(d, u), Units.elevationFromMeters(it, u)) } }
                if (alts.size > 2) item {
                    SectionCard("Elevation (${Units.elevationUnit(u)})", Modifier.padding(horizontal = 16.dp)) {
                        LineChart(downsample(alts, 300), yLabel = { it.toInt().toString() }, xLabel = { "${Format.number(it)} ${Units.distanceUnit(u)}" }, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
            }
            if (t != null && t.plan != null) item { PacePlanCard(t.plan, t.steps, u) }
            else if (t != null && t.stepCount > 0) item { WorkoutStepsCard(t.steps, t.stepCount, u) }
            if (t != null && t.efforts.isNotEmpty()) item {
                SectionCard("Best efforts", Modifier.padding(horizontal = 16.dp)) {
                    t.efforts.mapNotNull { e -> runCatching { BestEffortDistance.valueOf(e.distanceKey) }.getOrNull()?.let { it to e.seconds } }
                        .sortedBy { it.first.meters }
                        .forEach { (d, secs) -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(d.label); Text(Format.clock(secs.toLong())) } }
                }
            }
            if (act.source == dev.gritmark.activity.data.ActivitySource.HEALTH_CONNECT) item {
                Text("Imported from Health Connect (no route).", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(16.dp)) }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete activity?") },
        confirmButton = { TextButton(onClick = { vm.delete { nav.popBackStack() } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
    val act = a
    if (edit && act != null) {
        var title by remember { mutableStateOf(act.title) }
        var notes by remember { mutableStateOf(act.notes) }
        AlertDialog(
            onDismissRequest = { edit = false },
            title = { Text("Edit") },
            text = {
                androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(notes, { notes = it }, label = { Text("Notes") })
                }
            },
            confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = { vm.rename(act, title.trim(), notes); edit = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { edit = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SplitsCard(splits: List<Split>, a: Activity, u: dev.gritmark.core.units.UnitSystem) {
    SectionCard("Splits", Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth()) {
            listOf(Units.distanceUnit(u), paceOrSpeedLabel(a.type), "Elev").forEachIndexed { i, h ->
                Text(h, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, textAlign = if (i == 0) TextAlign.Start else TextAlign.End)
            }
        }
        val fastest = splits.filter { it.distanceMeters > Units.metersPerDistanceUnit(u) * 0.9 }.minOfOrNull { it.paceSecondsPerMeter }
        splits.forEach { sp ->
            val mps = if (sp.seconds > 0) sp.distanceMeters / sp.seconds else 0.0
            val best = fastest != null && sp.paceSecondsPerMeter == fastest && splits.size > 1
            Row(Modifier.fillMaxWidth()) {
                val label = if (sp.distanceMeters < Units.metersPerDistanceUnit(u) * 0.99) Format.number(Units.distanceFromMeters(sp.distanceMeters, u), 2) else sp.index.toString()
                Text(label, Modifier.weight(1f))
                Text(paceOrSpeed(a.type, mps, u), Modifier.weight(1f), textAlign = TextAlign.End, color = if (best) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                Text(sp.elevationDelta?.let { (if (it >= 0) "+" else "") + Format.elevation(it, u) } ?: "—", Modifier.weight(1f), textAlign = TextAlign.End)
            }
        }
    }
}

private fun downsample(p: List<ChartPoint>, max: Int): List<ChartPoint> =
    if (p.size <= max) p else p.filterIndexed { i, _ -> i % (p.size / max + 1) == 0 } + p.last()

@Composable
private fun WorkoutStepsCard(steps: List<dev.gritmark.activity.workout.StepResult>, total: Int, u: dev.gritmark.core.units.UnitSystem) {
    val wt = dev.gritmark.activity.workout.WorkoutText
    SectionCard("Workout · ${steps.size} of $total steps", Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth()) {
            listOf("Step", "Time", "Dist", "Pace").forEachIndexed { i, h ->
                Text(h, Modifier.weight(if (i == 0) 1.6f else 1f), style = MaterialTheme.typography.labelMedium, textAlign = if (i == 0) TextAlign.Start else TextAlign.End)
            }
        }
        steps.forEach { r ->
            val color = when (r.vsTarget) { -1 -> MaterialTheme.colorScheme.tertiary; 1 -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.onSurface }
            Row(Modifier.fillMaxWidth()) {
                Text(listOfNotNull(r.step.rep?.substringBefore("/")?.removePrefix("Rep ")?.let { "#$it" }, r.step.type.title).joinToString(" "), Modifier.weight(1.6f))
                Text(Format.clock(Math.round(r.seconds)), Modifier.weight(1f), textAlign = TextAlign.End)
                Text(wt.shortDistance(r.meters, u), Modifier.weight(1f), textAlign = TextAlign.End)
                Text(wt.paceValue(r.secPerKm, u).substringBefore(" "), Modifier.weight(1f), textAlign = TextAlign.End, color = color)
            }
            wt.pace(r.step.pace, u)?.let { Text("  target $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (steps.size < total) Text("${total - steps.size} step(s) not reached.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Pace plan result (#26): each split's target vs actual, and the finish vs the goal. */
@Composable
private fun PacePlanCard(p: dev.gritmark.activity.workout.PacePlan, splits: List<dev.gritmark.activity.workout.StepResult>, u: dev.gritmark.core.units.UnitSystem) {
    val clock: (Double) -> String = { dev.gritmark.activity.workout.clockText(it) }
    val unit = if (p.splitM > 1500) "Mile" else "Km"
    val done = splits.size == p.splitSeconds.size
    val total = splits.sumOf { it.seconds }
    SectionCard("Pace plan · goal ${clock(p.goalSeconds)}", Modifier.padding(horizontal = 16.dp)) {
        if (done) {
            val diff = total - p.goalSeconds
            Text(
                "Finished in ${clock(total)} · " + if (kotlin.math.abs(diff) < 1) "on goal" else "${Math.round(kotlin.math.abs(diff))} s ${if (diff < 0) "under" else "over"} goal",
                style = MaterialTheme.typography.titleMedium, color = if (diff <= 0.5) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
            )
        } else Text("${splits.size} of ${p.splitSeconds.size} splits run", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth()) {
            listOf("Split", "Target", "Actual", "±").forEachIndexed { i, h ->
                Text(h, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, textAlign = if (i == 0) TextAlign.Start else TextAlign.End)
            }
        }
        var cumulative = 0.0; var planned = 0.0
        splits.forEachIndexed { i, r ->
            val target = p.splitSeconds[i]
            val diff = r.seconds - target
            cumulative += r.seconds; planned += target
            Row(Modifier.fillMaxWidth()) {
                val last = i == p.splitSeconds.lastIndex && p.lengthOf(i) < p.splitM - 1
                Text(if (last) dev.gritmark.activity.workout.WorkoutText.shortDistance(p.lengthOf(i), u) else "$unit ${i + 1}", Modifier.weight(1f))
                Text(clock(target), Modifier.weight(1f), textAlign = TextAlign.End)
                Text(clock(r.seconds), Modifier.weight(1f), textAlign = TextAlign.End)
                Text((if (diff > 0) "+" else "−") + Math.round(kotlin.math.abs(diff)), Modifier.weight(1f), textAlign = TextAlign.End,
                    color = if (diff > 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary)
            }
        }
        if (splits.isNotEmpty()) Text("Overall: ${dev.gritmark.activity.workout.PlanCues.aheadWords(planned - cumulative)} after ${splits.size} split(s)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
