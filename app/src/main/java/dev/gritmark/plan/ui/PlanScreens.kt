package dev.gritmark.plan.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.ui.nav.MoveRoute
import dev.gritmark.plan.data.MarkStatus
import dev.gritmark.plan.data.PlanRepository
import dev.gritmark.plan.data.PlanSchedule
import dev.gritmark.plan.data.PlanSession
import dev.gritmark.plan.data.PlanTransfer
import dev.gritmark.plan.data.PlanWeek
import dev.gritmark.plan.data.SessionKind
import dev.gritmark.plan.data.SessionStatus
import dev.gritmark.plan.data.TrainingPlan
import dev.gritmark.workout.data.WorkoutRepository
import dev.gritmark.workout.ui.LiveWorkoutRoute
import dev.gritmark.workout.ui.SharedTextInbox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

private val dayFmt get() = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
private val shortFmt get() = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

/** Starting and marking planned sessions; shared by the week view and the Today card. */
class PlanSessionActions @Inject constructor(
    private val plans: PlanRepository,
    private val workouts: WorkoutRepository,
    private val runs: PlannedRunInbox,
) {
    /**
     * Lift → starts its routine (or resumes the workout in progress); run → hands it to Move.
     * Returns the route to open. Callers navigate on the main thread (navigation from the
     * database thread crashes).
     */
    suspend fun prepare(s: PlanSession): Any = when (s.kind) {
        SessionKind.LIFT -> { workouts.startWorkout(s.routineId); LiveWorkoutRoute }
        else -> {
            runs.pending.value = PlannedRunInbox.PlannedRun(s.title.ifBlank { s.kind.title }, s.description, s.runWorkoutId, s.targetSeconds, s.targetMeters)
            MoveRoute
        }
    }
    suspend fun mark(s: PlanSession, date: LocalDate, status: MarkStatus?) = plans.mark(s.id, date, status)
}

/** Tabs (Move) keep their state; other screens are pushed. */
fun NavController.go(route: Any) = navigate(route) { launchSingleTop = true }

// ---------------------------------------------------------------- plans list

@HiltViewModel
class PlansViewModel @Inject constructor(private val repo: PlanRepository, private val calendar: dev.gritmark.plan.calendar.CalendarSync) : ViewModel() {
    val plans = repo.observePlans().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun create(then: (Long) -> Unit) = viewModelScope.launch {
        val next = LocalDate.now().with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY))
        then(repo.createPlan("My plan", next, 12))
    }
    fun setActive(p: TrainingPlan, on: Boolean) = viewModelScope.launch { repo.setActive(p.id, on) }
    fun delete(p: TrainingPlan) = viewModelScope.launch { repo.deletePlan(p.id) }
    fun export(id: Long, out: java.io.OutputStream?, done: (String) -> Unit) = viewModelScope.launch {
        done(runCatching { out!!.use { o -> o.write(repo.exportPlan(id)!!.toByteArray()) } }.fold({ "Plan exported" }, { "Export failed: ${it.message}" }))
    }
    fun exportIcs(id: Long, out: java.io.OutputStream?, done: (String) -> Unit) = viewModelScope.launch {
        done(runCatching { out!!.use { o -> o.write(calendar.ics(id)!!.toByteArray()) } }.fold({ "Calendar file saved. Open it with your calendar app to add the sessions." }, { "Export failed: ${it.message}" }))
    }
}

@Composable
fun PlansScreen(nav: NavController, vm: PlansViewModel = hiltViewModel()) {
    val plans by vm.plans.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var exportId by remember { mutableStateOf(0L) }
    var confirmDelete by remember { mutableStateOf<TrainingPlan?>(null) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.export(exportId, context.contentResolver.openOutputStream(uri)) { m -> scope.launch { snackbar.showSnackbar(m) } }
    }
    val icsExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        if (uri != null) vm.exportIcs(exportId, context.contentResolver.openOutputStream(uri)) { m -> scope.launch { snackbar.showSnackbar(m) } }
    }
    Scaffold(
        topBar = { BackTopBar("Training plans", { nav.popBackStack() }) { TextButton(onClick = { nav.navigate(PlanImportRoute) }) { Text("Import") } } },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { vm.create { nav.navigate(PlanEditRoute(it)) } }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New plan") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p)) {
            if (plans.isEmpty()) item {
                dev.gritmark.core.ui.components.ImportOptions(
                    dev.gritmark.core.ui.components.ImportTemplate.PLAN,
                    "A plan puts your routines and runs on days of the week for a set number of weeks. Today then shows what's planned, and missed sessions are easy to spot. Build one with New plan, or import one.",
                    onImport = { nav.navigate(PlanImportRoute) }, modifier = Modifier.padding(16.dp),
                )
            }
            items(plans, key = { it.id }) { pl ->
                var menu by remember { mutableStateOf(false) }
                ListItem(
                    headlineContent = { Text(pl.name) },
                    supportingContent = {
                        val end = pl.startDate.plusWeeks(pl.weeks.toLong()).minusDays(1)
                        Text("${pl.weeks} weeks · ${pl.startDate.format(shortFmt)} – ${end.format(shortFmt)}${if (pl.active) " · active" else ""}")
                    },
                    trailingContent = {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Plan options") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text(if (pl.active) "Deactivate" else "Make active") }, onClick = { menu = false; vm.setActive(pl, !pl.active) })
                                DropdownMenuItem({ Text("Week view") }, onClick = { menu = false; nav.navigate(PlanWeekRoute(pl.id)) })
                                DropdownMenuItem({ Text("Export") }, onClick = { menu = false; exportId = pl.id; exporter.launch("${pl.name.replace(Regex("[^A-Za-z0-9]+"), "-").lowercase()}.json") })
                                DropdownMenuItem({ Text("Export to calendar (.ics)") }, onClick = { menu = false; exportId = pl.id; icsExporter.launch("${pl.name.replace(Regex("[^A-Za-z0-9]+"), "-").lowercase()}.ics") })
                                DropdownMenuItem({ Text("Delete") }, onClick = { menu = false; confirmDelete = pl })
                            }
                        }
                    },
                    modifier = Modifier.clickable { nav.navigate(PlanEditRoute(pl.id)) },
                )
                HorizontalDivider()
            }
        }
    }
    confirmDelete?.let { pl ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null }, title = { Text("Delete \"${pl.name}\"?") },
            text = { Text("Workouts and runs you logged are kept; only the plan goes.") },
            confirmButton = { TextButton(onClick = { vm.delete(pl); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

// ---------------------------------------------------------------- plan editor

@HiltViewModel
class PlanEditViewModel @Inject constructor(
    private val repo: PlanRepository,
    workouts: WorkoutRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val id = handle.toRoute<PlanEditRoute>().id
    val plan = repo.observePlan(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val sessions = repo.observeSessions(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val routines = workouts.observeRoutines().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun update(p: TrainingPlan) = viewModelScope.launch { repo.updatePlan(p) }
    fun setActive(on: Boolean) = viewModelScope.launch { repo.setActive(id, on) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanEditScreen(nav: NavController, vm: PlanEditViewModel = hiltViewModel()) {
    val plan by vm.plan.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val routines by vm.routines.collectAsStateWithLifecycle()
    val names = routines.associate { it.id to it.name }
    var pickDate by remember { mutableStateOf(false) }
    val pl = plan

    Scaffold(
        topBar = { BackTopBar("Edit plan", { nav.popBackStack() }) { TextButton(onClick = { nav.navigate(PlanWeekRoute(vm.id)) }) { Text("Week view") } } },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { nav.navigate(PlanSessionEditRoute(vm.id)) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add session") }) },
    ) { p ->
        if (pl == null) return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                var name by remember(pl.id) { mutableStateOf(pl.name) }
                OutlinedTextField(name, { name = it; if (it.isNotBlank()) vm.update(pl.copy(name = it.trim())) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickDate = true }) { Text("Starts ${pl.startDate.format(dayFmt)}") }
                    IconButton(enabled = pl.weeks > 1, onClick = { vm.update(pl.copy(weeks = pl.weeks - 1)) }) { Text("−", style = MaterialTheme.typography.titleLarge) }
                    Text("${pl.weeks} weeks")
                    IconButton(onClick = { vm.update(pl.copy(weeks = pl.weeks + 1)) }) { Text("+", style = MaterialTheme.typography.titleLarge) }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Active plan (shown on Today)", Modifier.weight(1f))
                    Switch(pl.active, vm::setActive)
                }
            }
            item { Text("Every week", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
            val repeating = sessions.filter { it.week == null }
            if (repeating.isEmpty()) item { Text("Nothing yet. Tap Add session.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(repeating, key = { it.id }) { s -> SessionRow(s, names) { nav.navigate(PlanSessionEditRoute(vm.id, s.id)) } }
            val specific = sessions.filter { it.week != null }.groupBy { it.week!! }.toSortedMap()
            if (specific.isNotEmpty()) item {
                Text("Specific weeks", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                Text("These replace that day's every-week session of the same kind.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            specific.forEach { (w, list) ->
                item(key = "w$w") { Text("Week $w · ${PlanSchedule.weekStart(pl, w).format(shortFmt)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(list, key = { it.id }) { s -> SessionRow(s, names) { nav.navigate(PlanSessionEditRoute(vm.id, s.id)) } }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(40.dp)) }
        }
    }
    if (pickDate && pl != null) {
        val state = rememberDatePickerState(initialSelectedDateMillis = pl.startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms -> vm.update(pl.copy(startDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate())) }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

@Composable
private fun SessionRow(s: PlanSession, names: Map<Long, String>, onClick: () -> Unit) {
    val label = if (s.kind == SessionKind.LIFT) s.routineId?.let { names[it] } ?: s.title.ifBlank { "Lift (no routine)" } else s.title.ifBlank { s.kind.title }
    ListItem(
        overlineContent = { Text("${PlanTransfer.dayName(s.weekday)} · ${s.kind.title}") },
        headlineContent = { Text(label + if (s.kind == SessionKind.LIFT && s.title.isNotBlank() && s.title != label) " · ${s.title}" else "") },
        supportingContent = if (s.description.isNotBlank()) ({ Text(s.description, maxLines = 2) }) else null,
        modifier = Modifier.clickable(onClick = onClick),
    )
}

// ---------------------------------------------------------------- session editor

@HiltViewModel
class PlanSessionEditViewModel @Inject constructor(
    private val repo: PlanRepository,
    workouts: WorkoutRepository,
    runWorkouts: dev.gritmark.activity.workout.RunWorkoutRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val route = handle.toRoute<PlanSessionEditRoute>()
    val runWorkouts = runWorkouts.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val plan = repo.observePlan(route.planId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val routines = workouts.observeRoutines().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val existing = MutableStateFlow<PlanSession?>(null)
    val loaded = MutableStateFlow(route.id == 0L)
    init { if (route.id > 0) viewModelScope.launch { existing.value = repo.session(route.id); loaded.value = true } }
    fun save(s: PlanSession, then: () -> Unit) = viewModelScope.launch { repo.saveSession(s); then() }
    fun delete(then: () -> Unit) = viewModelScope.launch { repo.deleteSession(route.id); then() }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PlanSessionEditScreen(nav: NavController, vm: PlanSessionEditViewModel = hiltViewModel()) {
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val routines by vm.routines.collectAsStateWithLifecycle()
    val runWorkouts by vm.runWorkouts.collectAsStateWithLifecycle()
    val existing by vm.existing.collectAsStateWithLifecycle()
    if (!loaded) return
    val e = existing
    var day by remember(e) { mutableStateOf(e?.weekday ?: 1) }
    var week by remember(e) { mutableStateOf(e?.week) }
    var kind by remember(e) { mutableStateOf(e?.kind ?: SessionKind.LIFT) }
    var routineId by remember(e) { mutableStateOf(e?.routineId) }
    var runWorkoutId by remember(e) { mutableStateOf(e?.runWorkoutId) }
    var title by remember(e) { mutableStateOf(e?.title.orEmpty()) }
    var description by remember(e) { mutableStateOf(e?.description.orEmpty()) }
    var length by remember(e) { mutableStateOf(runLengthText(e?.targetSeconds, e?.targetMeters)) }
    val parsedLength = parseRunLength(length)
    var weekMenu by remember { mutableStateOf(false) }
    val weeks = plan?.weeks ?: 12

    Scaffold(topBar = {
        BackTopBar(if (e == null) "Add session" else "Edit session", { nav.popBackStack() }) {
            if (e != null) TextButton(onClick = { vm.delete { nav.popBackStack() } }) { Text("Delete") }
        }
    }) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Day", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..7).forEach { d -> FilterChip(day == d, { day = d }, { Text(PlanTransfer.dayName(d)) }) }
            }
            Text("Which weeks", style = MaterialTheme.typography.labelLarge)
            Box {
                OutlinedButton(onClick = { weekMenu = true }) { Text(week?.let { "Only week $it" } ?: "Every week") }
                DropdownMenu(weekMenu, { weekMenu = false }) {
                    DropdownMenuItem({ Text("Every week") }, onClick = { week = null; weekMenu = false })
                    (1..weeks).forEach { w -> DropdownMenuItem({ Text("Only week $w") }, onClick = { week = w; weekMenu = false }) }
                }
            }
            Text("Kind", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SessionKind.entries.forEach { k -> FilterChip(kind == k, { kind = k }, { Text(k.title) }) }
            }
            if (kind == SessionKind.LIFT) {
                Text("Routine", style = MaterialTheme.typography.labelLarge)
                if (routines.isEmpty()) Text("Create a routine on the Train tab first, or import a plan that includes routines.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    routines.forEach { r -> FilterChip(routineId == r.id, { routineId = r.id }, { Text(r.name) }) }
                }
            }
            if (kind == SessionKind.RUN && runWorkouts.isNotEmpty()) {
                Text("Run workout (optional)", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(runWorkoutId == null, { runWorkoutId = null }, { Text("None") })
                    runWorkouts.forEach { w -> FilterChip(runWorkoutId == w.id, { runWorkoutId = w.id; if (title.isBlank()) title = w.name }, { Text(w.name) }) }
                }
            }
            if (kind == SessionKind.RUN && runWorkoutId == null) OutlinedTextField(
                length, { length = it }, singleLine = true, isError = length.isNotBlank() && parsedLength == null,
                label = { Text("Time or distance (optional)") },
                supportingText = { Text("e.g. 30 min, 45:00, 5 km, 3 mi. Start sets up a run that ends there.") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(title, { title = it }, label = { Text(if (kind == SessionKind.LIFT) "Note (optional, e.g. Deload)" else "Title (e.g. Intervals)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(description, { description = it }, label = { Text("Description (optional)") }, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp))
            Button(
                enabled = (kind != SessionKind.LIFT || routineId != null || title.isNotBlank()) && (length.isBlank() || parsedLength != null),
                onClick = {
                    val s = (e ?: PlanSession(planId = vm.route.planId, weekday = day, kind = kind)).copy(
                        weekday = day, week = week, kind = kind, routineId = if (kind == SessionKind.LIFT) routineId else null,
                        runWorkoutId = if (kind == SessionKind.RUN) runWorkoutId else null,
                        title = title.trim(), description = description.trim(),
                        targetSeconds = parsedLength?.first.takeIf { kind == SessionKind.RUN && runWorkoutId == null },
                        targetMeters = parsedLength?.second.takeIf { kind == SessionKind.RUN && runWorkoutId == null },
                    )
                    vm.save(s) { nav.popBackStack() }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save") }
        }
    }
}

/** A planned run's length as typed: "30 min", "45:00", "30" → seconds; "5 km", "3 mi", "400 m" → meters. */
internal fun parseRunLength(text: String): Pair<Double?, Double?>? {
    val t = text.trim().lowercase()
    if (t.isEmpty()) return null
    t.toDoubleOrNull()?.let { return if (it > 0) it * 60 to null else null } // a bare number is minutes
    val m = Regex("""^(\d+(?:\.\d+)?)\s*m$""").matchEntire(t)
    if (m != null) { // "30 m" is minutes, "400 m" meters
        val n = m.groupValues[1].toDouble()
        return if (n >= 100) null to n else n * 60 to null
    }
    dev.gritmark.activity.workout.RunWorkoutTransfer.distance(t)?.takeIf { it > 0 }?.let { return null to it }
    return dev.gritmark.activity.workout.RunWorkoutTransfer.duration(t)?.takeIf { it > 0 }?.let { it to null }
}

internal fun runLengthText(seconds: Double?, meters: Double?): String {
    if (seconds != null) return if (seconds % 60 == 0.0) "${(seconds / 60).toLong()} min" else dev.gritmark.activity.workout.fmtDuration(seconds)
    if (meters == null) return ""
    if (meters % 1000 == 0.0) return "${(meters / 1000).toLong()} km"
    val miles = Math.round(meters / 1609.344 * 100) / 100.0
    if (kotlin.math.abs(miles * 1609.344 - meters) < 0.01) return "${if (miles % 1.0 == 0.0) miles.toLong().toString() else miles.toString()} mi"
    return "${Math.round(meters)} m"
}

// ---------------------------------------------------------------- week view

@HiltViewModel
class PlanWeekViewModel @Inject constructor(
    private val repo: PlanRepository,
    val actions: PlanSessionActions,
    handle: SavedStateHandle,
) : ViewModel() {
    private val route = handle.toRoute<PlanWeekRoute>()
    val week = MutableStateFlow(route.week)
    val data = MutableStateFlow<PlanWeek?>(null)
    private var job: kotlinx.coroutines.Job? = null

    init { load() }

    private fun load() {
        job?.cancel()
        job = viewModelScope.launch {
            val requested = week.value
            repo.observeWeek(route.planId.takeIf { it > 0 }) { p ->
                if (requested > 0) requested else PlanSchedule.weekOf(p, LocalDate.now()) ?: if (LocalDate.now().isBefore(p.startDate)) 1 else p.weeks
            }.collect { data.value = it; if (it != null) week.value = it.week }
        }
    }

    fun shift(by: Int) { val p = data.value ?: return; week.value = (p.week + by).coerceIn(1, p.plan.weeks); load() }
    fun start(s: PlanSession, go: (Any) -> Unit) = viewModelScope.launch { go(actions.prepare(s)) }
    fun mark(s: PlanSession, date: LocalDate, st: MarkStatus?) = viewModelScope.launch { actions.mark(s, date, st) }
}

@Composable
fun PlanWeekScreen(nav: NavController, vm: PlanWeekViewModel = hiltViewModel()) {
    val w by vm.data.collectAsStateWithLifecycle()
    Scaffold(topBar = { BackTopBar(w?.plan?.name ?: "Plan", { nav.popBackStack() }) {
        w?.let { TextButton(onClick = { nav.navigate(PlanEditRoute(it.plan.id)) }) { Text("Edit") } }
    } }) { p ->
        val wk = w
        if (wk == null) { Text("No active plan.", Modifier.padding(p).padding(16.dp)); return@Scaffold }
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = wk.week > 1, onClick = { vm.shift(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous week") }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Week ${wk.week} of ${wk.plan.weeks}", style = MaterialTheme.typography.titleMedium)
                        Text("${wk.days.first().date.format(shortFmt)} – ${wk.days.last().date.format(shortFmt)}", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(enabled = wk.week < wk.plan.weeks, onClick = { vm.shift(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next week") }
                }
                WeekSummary(wk)
            }
            items(wk.days, key = { it.date.toString() }) { day ->
                SectionCard(day.date.format(dayFmt) + if (day.date == LocalDate.now()) " · today" else "") {
                    if (day.sessions.isEmpty()) Text("Rest day", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    day.sessions.forEach { (s, status) ->
                        SessionLine(s, status, wk, day.date, onStart = { vm.start(s) { r -> nav.go(r) } }) { st -> vm.mark(s, day.date, st) }
                    }
                }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(16.dp)) }
        }
    }
}

@Composable
fun WeekSummary(wk: PlanWeek) {
    val c = wk.counts
    val total = c.values.sum()
    Text(
        "${c[SessionStatus.DONE] ?: 0} of $total done" +
            (c[SessionStatus.MISSED]?.let { " · $it missed" } ?: "") + (c[SessionStatus.SKIPPED]?.let { " · $it skipped" } ?: ""),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** One planned session with its status, a Start button when it's for today, and a mark menu. */
@Composable
fun SessionLine(s: PlanSession, status: SessionStatus, wk: PlanWeek?, date: LocalDate, onStart: () -> Unit, onMark: (MarkStatus?) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        StatusIcon(status, Modifier.padding(end = 10.dp))
        Column(Modifier.weight(1f)) {
            Text(sessionLabel(s, wk), style = MaterialTheme.typography.bodyLarge)
            if (s.description.isNotBlank()) Text(s.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (status == SessionStatus.TODAY || (status == SessionStatus.MISSED && date == LocalDate.now().minusDays(1))) {
            TextButton(onClick = onStart) { Text("Start") }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Session options") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Start now") }, onClick = { menu = false; onStart() })
                DropdownMenuItem({ Text("Mark done") }, onClick = { menu = false; onMark(MarkStatus.DONE) })
                DropdownMenuItem({ Text("Skip") }, onClick = { menu = false; onMark(MarkStatus.SKIPPED) })
                DropdownMenuItem({ Text("Clear mark") }, onClick = { menu = false; onMark(null) })
            }
        }
    }
}

// ---------------------------------------------------------------- import

@HiltViewModel
class PlanImportViewModel @Inject constructor(private val repo: PlanRepository, inbox: SharedTextInbox) : ViewModel() {
    val text = MutableStateFlow(inbox.text.value.orEmpty().also { inbox.text.value = null })
    val parsed = MutableStateFlow<PlanTransfer.Parsed?>(null)
    val done = MutableStateFlow<String?>(null)
    init { if (text.value.isNotBlank()) preview() }
    fun setText(t: String) { text.value = t; parsed.value = null; done.value = null }
    val preview = MutableStateFlow<PlanRepository.Preview?>(null)
    val mode = MutableStateFlow(dev.gritmark.workout.data.ImportMode.UPDATE)
    val routineModes = MutableStateFlow<Map<String, dev.gritmark.workout.data.ImportMode>>(emptyMap())
    fun setMode(m: dev.gritmark.workout.data.ImportMode) { mode.value = m; routineModes.value = emptyMap() }
    fun setRoutineMode(name: String, m: dev.gritmark.workout.data.ImportMode) { routineModes.value = routineModes.value + (name to m) }
    fun preview() = viewModelScope.launch {
        val p = PlanTransfer.parse(text.value)
        preview.value = p.plan?.let { repo.previewPlan(it) }
        parsed.value = p
    }
    fun import() = viewModelScope.launch {
        val d = parsed.value?.plan ?: return@launch
        val r = repo.importPlan(d, mode.value, d.routines.associate { it.name to (routineModes.value[it.name] ?: mode.value) })
        val routinesText = listOfNotNull(
            r.newRoutines.takeIf { it > 0 }?.let { "$it new routine(s)" }, r.updatedRoutines.takeIf { it > 0 }?.let { "$it routine(s) updated" },
        ).joinToString(", ").let { if (it.isEmpty()) "" else " ($it)" }
        done.value = when (r.status) {
            dev.gritmark.workout.data.ImportStatus.UNCHANGED -> "\"${d.name}\" is already up to date$routinesText."
            dev.gritmark.workout.data.ImportStatus.UPDATE -> "Updated \"${d.name}\"$routinesText. Done and skipped marks were kept for sessions that are still there."
            dev.gritmark.workout.data.ImportStatus.NEW -> "Imported \"${d.name}\" with ${r.sessions} sessions$routinesText. It's now your active plan."
        } + (if (r.unresolved.isEmpty()) "" else " No routine found for: ${r.unresolved.joinToString()} (edit those sessions to pick one).")
    }
}

@Composable
fun PlanImportScreen(nav: NavController, vm: PlanImportViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val text by vm.text.collectAsStateWithLifecycle()
    val parsed by vm.parsed.collectAsStateWithLifecycle()
    val done by vm.done.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val routineModes by vm.routineModes.collectAsStateWithLifecycle()
    vm.preview.collectAsStateWithLifecycle() // recompose when the preview arrives
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()?.let { vm.setText(it); vm.preview() }
    }
    Scaffold(topBar = { BackTopBar("Import plan", { nav.popBackStack() }) }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("Paste a plan, pick a .json file, or share one from another app to Gritmark.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item { dev.gritmark.core.ui.components.TemplateHelp(dev.gritmark.core.ui.components.ImportTemplate.PLAN) }
            item { dev.gritmark.core.ui.components.TemplateActions(dev.gritmark.core.ui.components.ImportTemplate.PLAN, onUse = vm::setText) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pick.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }) { Text("Pick file") }
                    Button(enabled = text.isNotBlank(), onClick = vm::preview) { Text("Preview") }
                }
            }
            item { OutlinedTextField(text, vm::setText, label = { Text("Plan JSON") }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 280.dp)) }
            done?.let { msg -> item { SectionCard("Done") { Text(msg); Button(onClick = { nav.popBackStack() }) { Text("Back") } } } }
            val r = parsed
            if (r != null && done == null) {
                if (r.problems.isNotEmpty()) item { SectionCard("Notes") { r.problems.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) } } }
                val pv = vm.preview.value
                r.plan?.let { d ->
                    if (pv != null && (pv.plan.status != dev.gritmark.workout.data.ImportStatus.NEW || pv.routines.any { it.status != dev.gritmark.workout.data.ImportStatus.NEW })) item {
                        dev.gritmark.core.ui.components.ImportModeRow(mode) { vm.setMode(it) }
                    }
                    item {
                        SectionCard(d.name) {
                            pv?.let { dev.gritmark.core.ui.components.PreviewStatus(it.plan, mode) { m -> vm.setMode(m) } }
                            Text("${d.weeks} weeks from ${d.start.format(dayFmt)} · ${d.sessions.size} sessions · ${d.routines.size} routine(s) included")
                            d.sessions.filter { it.week == null }.sortedBy { it.weekday }.forEach {
                                Text("${PlanTransfer.dayName(it.weekday)} · ${it.kind.title}: ${it.routine ?: it.title}", style = MaterialTheme.typography.bodyMedium)
                            }
                            val specific = d.sessions.count { it.week != null }
                            if (specific > 0) Text("+ $specific week-specific session(s)", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (pv != null && (pv.routines.isNotEmpty() || pv.runWorkouts.isNotEmpty())) item {
                        SectionCard("Included routines and run workouts") {
                            pv.routines.forEach { rp ->
                                Text(rp.name, style = MaterialTheme.typography.titleSmall)
                                dev.gritmark.core.ui.components.PreviewStatus(rp, routineModes[rp.name] ?: mode) { vm.setRoutineMode(rp.name, it) }
                            }
                            pv.runWorkouts.forEach { wp ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(wp.name, style = MaterialTheme.typography.titleSmall)
                                    dev.gritmark.core.ui.components.StatusBadge(wp.status)
                                }
                            }
                        }
                    }
                    val updating = pv != null && pv.plan.status != dev.gritmark.workout.data.ImportStatus.NEW && mode == dev.gritmark.workout.data.ImportMode.UPDATE
                    val nothing = updating && pv!!.plan.status == dev.gritmark.workout.data.ImportStatus.UNCHANGED &&
                        pv.routines.all { it.status == dev.gritmark.workout.data.ImportStatus.UNCHANGED && (routineModes[it.name] ?: mode) == dev.gritmark.workout.data.ImportMode.UPDATE } &&
                        pv.runWorkouts.all { it.status == dev.gritmark.workout.data.ImportStatus.UNCHANGED }
                    item {
                        Button(onClick = vm::import, enabled = !nothing, modifier = Modifier.fillMaxWidth()) {
                            Text(when { nothing -> "Already up to date"; updating -> "Update plan"; else -> "Import and make active" })
                        }
                    }
                }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(16.dp)) }
        }
    }
}
