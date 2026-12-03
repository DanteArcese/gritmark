package dev.gritmark.activity.ui

import android.Manifest
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.activity.data.Activity
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.record.RecordingController
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.components.StatBlock
import dev.gritmark.core.ui.nav.TabTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.UnitSystem
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

@HiltViewModel
class MoveViewModel @Inject constructor(
    private val repo: ActivityRepository,
    private val recorder: RecordingController,
    private val settingsRepo: SettingsRepository,
    val health: HealthConnectManager,
    val plannedRun: dev.gritmark.plan.ui.PlannedRunInbox,
    val links: dev.gritmark.core.remind.ReminderLinks,
    private val runWorkouts: dev.gritmark.activity.workout.RunWorkoutRepository,
) : ViewModel() {
    val workouts = runWorkouts.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val activities = repo.observeFinished().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val routes = repo.observeRoutes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val live = recorder.stats
    val settings = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    /** A start waiting on the one-time "turn on off-pace alerts?" question (#35). */
    val offPaceAsk = kotlinx.coroutines.flow.MutableStateFlow<(() -> Unit)?>(null)

    init { viewModelScope.launch { recorder.restore() } }

    fun start(type: ActivityType, routeId: Long?, workoutId: Long?, indoor: Boolean = false, quick: QuickRunSpec? = null, then: () -> Unit) = viewModelScope.launch {
        val s = settingsRepo.settings.first()
        val raw = quick?.def(s.unitSystem == dev.gritmark.core.units.UnitSystem.METRIC) ?: workoutId?.let { runWorkouts.get(it)?.def() }
        val def = raw?.let { runWorkouts.prepare(it) }?.let { it.copy(autoFinish = it.autoFinish ?: s.autoFinish) }
        val go: () -> Unit = {
            viewModelScope.launch {
                recorder.start(type, routeId, workout = def, indoor = indoor)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { then() }
            }
        }
        if (def != null && hasPaceTarget(def) && !s.offPaceAlerts && !s.offPacePrompted) offPaceAsk.value = go else go()
    }

    /** Answer the one-time question, then carry on with the start that asked it. */
    fun answerOffPace(enable: Boolean) = viewModelScope.launch {
        if (enable) settingsRepo.setOffPaceAlerts(true) else settingsRepo.setOffPacePrompted()
        offPaceAsk.value?.invoke(); offPaceAsk.value = null
    }

    private fun hasPaceTarget(d: dev.gritmark.activity.workout.RunWorkoutDef) = d.plan != null || d.steps.any { st ->
        when (st) { is dev.gritmark.activity.workout.RunStep.Single -> st.pace != null; is dev.gritmark.activity.workout.RunStep.Repeat -> st.steps.any { it.pace != null } }
    }
    fun import(done: (Int) -> Unit) = viewModelScope.launch { done(repo.importFromHealthConnect()) }
}

/** "Run for…" from Move or a planned run's time/distance (#35). */
data class QuickRunSpec(val seconds: Double? = null, val meters: Double? = null, val easyCap: Boolean = false, val autoFinish: Boolean? = true) {
    fun def(metric: Boolean) = dev.gritmark.activity.workout.QuickRun.def(seconds, meters, easyCap, autoFinish, metric = metric)
    fun label(metric: Boolean) = def(metric)?.name.orEmpty()
}

data class Totals(val count: Int, val meters: Double, val seconds: Long, val climb: Double)

fun totals(list: List<Activity>) = Totals(list.size, list.sumOf { it.distanceMeters }, list.sumOf { it.movingSeconds }, list.sumOf { it.elevationGainMeters })

@Composable
fun MoveScreen(nav: NavController, onSettings: () -> Unit, vm: MoveViewModel = hiltViewModel()) {
    val list by vm.activities.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    var type by remember { mutableStateOf(ActivityType.RUN) }
    val routes by vm.routes.collectAsStateWithLifecycle()
    var routeId by remember { mutableStateOf<Long?>(null) }
    var routeMenu by remember { mutableStateOf(false) }
    val workouts by vm.workouts.collectAsStateWithLifecycle()
    var workoutId by remember { mutableStateOf<Long?>(null) }
    var workoutMenu by remember { mutableStateOf(false) }
    var quick by remember { mutableStateOf<QuickRunSpec?>(null) }
    var quickDialog by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var indoor by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val permissions = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (android.os.Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.ACCESS_FINE_LOCATION] == true) { denied = false; vm.plannedRun.pending.value = null; vm.start(type, routeId, workoutId, quick = quick.takeIf { type != ActivityType.HIKE }) { nav.navigate(RecordingRoute) } }
        else denied = true
    }
    // "Start run" from a launcher shortcut or the widget.
    val startRun by vm.links.startRun.collectAsStateWithLifecycle()
    LaunchedEffect(startRun) {
        if (startRun) { vm.links.startRun.value = false; type = ActivityType.RUN; if (live == null) launcher.launch(permissions) }
    }
    val hcLauncher = rememberLauncherForActivityResult(
        androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()
    ) { vm.import { n -> scope.launch { snackbar.showSnackbar(if (n == 0) "No new activities found" else "Imported $n activities") } } }

    Scaffold(
        topBar = {
            TabTopBar("Move", onSettings) {
                IconButton(onClick = { nav.navigate(RoutesRoute) }) { Icon(Icons.Filled.Map, "Routes") }
                IconButton(onClick = { nav.navigate(PersonalBestsRoute) }) { Icon(Icons.Filled.EmojiEvents, "Personal bests") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Add activity manually") }, onClick = { menu = false; nav.navigate(ManualActivityRoute()) })
                        DropdownMenuItem({ Text("Run workouts") }, onClick = { menu = false; nav.navigate(dev.gritmark.activity.workout.RunWorkoutsRoute) })
                        DropdownMenuItem({ Text("Import from Health Connect") }, onClick = {
                            menu = false
                            if (vm.health.status() == dev.gritmark.core.health.HealthConnectStatus.AVAILABLE) hcLauncher.launch(vm.health.permissions)
                            else scope.launch { snackbar.showSnackbar("Health Connect isn't available") }
                        })
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                val l = live
                if (l != null) {
                    Card(
                        Modifier.fillMaxWidth().clickable { nav.navigate(RecordingRoute) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        ListItem(
                            headlineContent = { Text("${l.type.title} ${if (l.status.name == "PAUSED") "paused" else "in progress"}") },
                            supportingContent = { Text("${Format.distance(l.distanceMeters, s.unitSystem)} · ${Format.clock(l.movingSeconds)} · tap to open") },
                            leadingContent = { Icon(Icons.Filled.PlayArrow, null) },
                        )
                    }
                } else SectionCard(null) {
                    val planned by vm.plannedRun.pending.collectAsStateWithLifecycle()
                    planned?.let { pr ->
                        LaunchedEffect(pr) {
                            type = ActivityType.RUN
                            if (pr.runWorkoutId != null) { workoutId = pr.runWorkoutId; quick = null }
                            else dev.gritmark.activity.workout.QuickRun.lengthOf(pr.seconds, pr.meters, pr.title, pr.description)?.let { (sec, m) ->
                                workoutId = null; quick = QuickRunSpec(sec, m, autoFinish = null)
                            }
                        }
                        Text("Planned: ${pr.title}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        if (pr.description.isNotBlank()) Text(pr.description, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { vm.plannedRun.pending.value = null }) { Text("Dismiss") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActivityType.entries.forEach { t -> FilterChip(type == t, { type = t }, { Text(t.title) }) }
                    }
                    if (type != ActivityType.HIKE) Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (type == ActivityType.RIDE) "Indoor (trainer)" else "Indoor (treadmill)")
                            Text("No GPS: a timer with workout cues; enter the distance at the end.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        androidx.compose.material3.Switch(indoor, { indoor = it })
                    }
                    if (!indoor || type == ActivityType.HIKE) Box {
                        val chosen = routes.firstOrNull { it.id == routeId }
                        TextButton(onClick = { routeMenu = true }) {
                            Text(if (chosen != null) "Route: ${chosen.name} (${Format.distance(chosen.distanceMeters, s.unitSystem)})" else "Route: none")
                        }
                        DropdownMenu(routeMenu, { routeMenu = false }) {
                            DropdownMenuItem({ Text("No route") }, onClick = { routeId = null; routeMenu = false })
                            routes.forEach { r ->
                                DropdownMenuItem({ Text("${r.name} · ${Format.distance(r.distanceMeters, s.unitSystem)}") }, onClick = { routeId = r.id; routeMenu = false })
                            }
                            DropdownMenuItem({ Text("Plan or import a route…") }, onClick = { routeMenu = false; nav.navigate(RoutesRoute) })
                        }
                    }
                    Box {
                        val chosen = workouts.firstOrNull { it.id == workoutId }
                        val metric = s.unitSystem == dev.gritmark.core.units.UnitSystem.METRIC
                        TextButton(onClick = { workoutMenu = true }) {
                            Text(quick?.let { "Workout: ${it.label(metric)}${if (it.easyCap) " (easy)" else ""}" } ?: if (chosen != null) "Workout: ${chosen.name}" else "Workout: free run")
                        }
                        DropdownMenu(workoutMenu, { workoutMenu = false }) {
                            DropdownMenuItem({ Text("Free run (no steps)") }, onClick = { workoutId = null; quick = null; workoutMenu = false })
                            DropdownMenuItem({ Text("Run for a set time or distance…") }, onClick = { workoutMenu = false; quickDialog = true }, modifier = Modifier.testTag("quick-run"))
                            workouts.forEach { w -> DropdownMenuItem({ Text(w.name) }, onClick = { workoutId = w.id; quick = null; workoutMenu = false }) }
                            DropdownMenuItem({ Text("Create or import workouts…") }, onClick = { workoutMenu = false; nav.navigate(dev.gritmark.activity.workout.RunWorkoutsRoute) })
                        }
                    }
                    Button(onClick = {
                        if (indoor && type != ActivityType.HIKE) { vm.plannedRun.pending.value = null; vm.start(type, null, workoutId, indoor = true, quick = quick) { nav.navigate(RecordingRoute) } }
                        else launcher.launch(permissions)
                    }, modifier = Modifier.fillMaxWidth()) { Text(if (indoor && type != ActivityType.HIKE) "Start indoor ${type.title.lowercase()}" else "Start ${type.title.lowercase()}") }
                    if (denied) Text("Gritmark needs precise location to record a route. Allow it in the app's settings.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                if (quickDialog) QuickRunDialog(quick, s.unitSystem == dev.gritmark.core.units.UnitSystem.METRIC, { quickDialog = false }) { quick = it; workoutId = null; quickDialog = false }
                val ask by vm.offPaceAsk.collectAsStateWithLifecycle()
                if (ask != null) androidx.compose.material3.AlertDialog(
                    onDismissRequest = { vm.answerOffPace(false) },
                    title = { Text("Off-pace alerts?") },
                    text = { Text("This workout has a pace target. Gritmark can tell you when you drift off it for a while. You can change this later in Settings.") },
                    confirmButton = { TextButton(onClick = { vm.answerOffPace(true) }) { Text("Turn on") } },
                    dismissButton = { TextButton(onClick = { vm.answerOffPace(false) }) { Text("Not now") } },
                )
            }
            item { BatteryCard() }
            item { dev.gritmark.activity.goal.RunningGoalCard(nav, showPrompt = true, withChart = false) }
            val finished = list
            if (finished != null && finished.isNotEmpty()) {
                item { TotalsCard(finished, s.unitSystem) }
            }
            item { Text("History", style = MaterialTheme.typography.titleMedium) }
            if (finished != null && finished.isEmpty()) item {
                Text("Your runs, rides, walks and hikes will show up here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(finished.orEmpty(), key = { it.id }) { a -> ActivityRow(a, s.unitSystem) { nav.navigate(ActivityDetailRoute(a.id)) } }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(16.dp)) }
        }
    }
}

@Composable
private fun BatteryCard() {
    val context = LocalContext.current
    val pm = context.getSystemService(PowerManager::class.java)
    var ignoring by remember { mutableStateOf(pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true) }
    LaunchedEffect(Unit) { ignoring = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true }
    if (ignoring) return
    SectionCard("Keep recording reliable") {
        Text("Some phones stop GPS apps in the background. Let Gritmark run without battery restrictions so recordings aren't cut short.", style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = {
            @android.annotation.SuppressLint("BatteryLife")
            val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
            runCatching { context.startActivity(i) }.onFailure { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            ignoring = true
        }) { Text("Allow") }
    }
}

@Composable
private fun TotalsCard(all: List<Activity>, u: UnitSystem) {
    val today = LocalDate.now()
    val weekStart = Dates.startOfDay(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
    val monthStart = Dates.startOfDay(today.withDayOfMonth(1))
    var month by remember { mutableStateOf(false) }
    val from = if (month) monthStart else weekStart
    SectionCard(null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!month, { month = false }, { Text("This week") })
            FilterChip(month, { month = true }, { Text("This month") })
        }
        ActivityType.entries.forEach { t ->
            val tt = totals(all.filter { it.type == t && it.startedAt >= from })
            if (tt.count > 0) {
                Text(t.title + "s", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StatBlock("Distance", Format.distance(tt.meters, u))
                    StatBlock("Time", Format.clock(tt.seconds))
                    StatBlock("Climb", Format.elevation(tt.climb, u))
                    StatBlock("Count", tt.count.toString())
                }
            }
        }
        if (all.none { it.startedAt >= from }) Text("Nothing yet ${if (month) "this month" else "this week"}.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ActivityRow(a: Activity, u: UnitSystem, onClick: () -> Unit) {
    ListItem(
        overlineContent = { Text("${Dates.day(a.startedAt)} · ${a.type.title}") },
        headlineContent = { Text(a.title) },
        supportingContent = { Text("${Format.distance(a.distanceMeters, u)} · ${Format.clock(a.movingSeconds)} · ${paceOrSpeed(a.type, a.avgSpeedMps, u)}") },
        modifier = Modifier.clickable(onClick = onClick),
    )
    HorizontalDivider()
}


/** "Run for…": minutes or a distance, an optional easy-pace cap, and whether to save at the end. */
@Composable
private fun QuickRunDialog(current: QuickRunSpec?, metric: Boolean, onDismiss: () -> Unit, onPick: (QuickRunSpec) -> Unit) {
    var byTime by remember { mutableStateOf(current?.meters == null) }
    val unit = if (metric) 1000.0 else 1609.344
    var text by remember {
        mutableStateOf(current?.seconds?.let { fmtNum(it / 60) } ?: current?.meters?.let { fmtNum(it / unit) } ?: "30")
    }
    var easy by remember { mutableStateOf(current?.easyCap ?: false) }
    var finish by remember { mutableStateOf(current?.autoFinish ?: true) }
    val n = text.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Run for…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(byTime, { if (!byTime) { byTime = true; text = "30" } }, { Text("Time") })
                    FilterChip(!byTime, { if (byTime) { byTime = false; text = if (metric) "5" else "3" } }, { Text("Distance") })
                }
                androidx.compose.material3.OutlinedTextField(
                    text, { text = it }, singleLine = true,
                    label = { Text(if (byTime) "Minutes" else if (metric) "Kilometres" else "Miles") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("quick-amount"),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(easy, { easy = it })
                    Text("Keep it easy (alert only if faster than easy pace)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(finish, { finish = it }, Modifier.testTag("quick-finish"))
                    Text("Finish and save when time's up")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = n != null, onClick = {
                onPick(if (byTime) QuickRunSpec(seconds = n!! * 60, easyCap = easy, autoFinish = finish) else QuickRunSpec(meters = n!! * unit, easyCap = easy, autoFinish = finish))
            }, modifier = Modifier.testTag("quick-ok")) { Text("Set") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun fmtNum(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(java.util.Locale.US, v).trimEnd('0').trimEnd('.')
