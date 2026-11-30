package dev.gritmark.activity.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.google.android.gms.location.LocationServices
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.track.RoutePlan
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable object RoutesRoute
@Serializable data class RoutePlannerRoute(val id: Long = 0)

@HiltViewModel
class RoutesViewModel @Inject constructor(private val repo: ActivityRepository, settings: SettingsRepository) : ViewModel() {
    val routes = repo.observeRoutes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    fun delete(id: Long) = viewModelScope.launch { repo.deleteRoute(id) }
    fun importGpx(xml: String?, name: String, done: (String) -> Unit) = viewModelScope.launch {
        val id = xml?.let { repo.importGpxRoute(it, name) }
        done(if (id != null) "Route imported" else "No track or route points found in that file")
    }
}

@Composable
fun RoutesScreen(nav: NavController, vm: RoutesViewModel = hiltViewModel()) {
    val routes by vm.routes.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val xml = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
        val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Imported route"
        vm.importGpx(xml, name) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
    }
    Scaffold(
        topBar = { BackTopBar("Routes", { nav.popBackStack() }) { TextButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text("Import GPX") } } },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { nav.navigate(RoutePlannerRoute()) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Plan a route") })
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p)) {
            if (routes.isEmpty()) item {
                Text(
                    "Plan a route by tapping points on the map, or import a GPX file from a route planner. Pick it on the Move tab before you start, and it's shown while you record.",
                    Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(routes, key = { it.id }) { r ->
                ListItem(
                    headlineContent = { Text(r.name) },
                    supportingContent = { Text("${Format.distance(r.distanceMeters, s.unitSystem)}${if (r.source == "GPX") " · from GPX" else ""}") },
                    trailingContent = { IconButton(onClick = { vm.delete(r.id) }) { Icon(Icons.Filled.Delete, "Delete route") } },
                    modifier = Modifier.clickable { nav.navigate(RoutePlannerRoute(r.id)) },
                )
                HorizontalDivider()
            }
        }
    }
}

@HiltViewModel
class RoutePlannerViewModel @Inject constructor(
    private val repo: ActivityRepository,
    settings: SettingsRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val id = handle.toRoute<RoutePlannerRoute>().id
    val points = MutableStateFlow<List<Pair<Double, Double>>>(emptyList())
    val name = MutableStateFlow("")
    val loaded = MutableStateFlow(id == 0L)
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    val speeds = MutableStateFlow<Map<ActivityType, Double>>(emptyMap())
    /** Where to open the map when the plan is empty: last recorded start point, if any. */
    val fallbackCenter = MutableStateFlow<Pair<Double, Double>?>(null)

    init {
        viewModelScope.launch {
            speeds.value = ActivityType.entries.associateWith { repo.typicalSpeed(it) }
            if (id > 0) repo.route(id)?.let { r -> points.value = RoutePlan.decode(r.points); name.value = r.name }
            loaded.value = true
            repo.observeFinishedOnce().firstOrNull()?.let { a -> repo.points(a.id).firstOrNull()?.let { fallbackCenter.value = it.lat to it.lon } }
        }
    }

    fun add(lat: Double, lon: Double) { points.value = points.value + (lat to lon) }
    fun undo() { points.value = points.value.dropLast(1) }
    fun clear() { points.value = emptyList() }
    fun loop() { points.value = RoutePlan.closeLoop(points.value) }
    fun outAndBack() { points.value = RoutePlan.outAndBack(points.value) }
    fun save(then: () -> Unit) = viewModelScope.launch { repo.saveRoute(id, name.value.trim(), points.value); then() }
}

@SuppressLint("MissingPermission") // checked before the call
@Composable
fun RoutePlannerScreen(nav: NavController, vm: RoutePlannerViewModel = hiltViewModel()) {
    val pts by vm.points.collectAsStateWithLifecycle()
    val name by vm.name.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val speeds by vm.speeds.collectAsStateWithLifecycle()
    val fallback by vm.fallbackCenter.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var here by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var type by remember { mutableStateOf(ActivityType.RUN) }
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            runCatching { LocationServices.getFusedLocationProviderClient(context).lastLocation.addOnSuccessListener { l -> if (l != null) here = l.latitude to l.longitude } }
        }
    }
    val dist = RoutePlan.distance(pts)
    val u = s.unitSystem

    Scaffold(topBar = {
        BackTopBar(if (vm.id > 0) "Edit route" else "Plan a route", { nav.popBackStack() }) {
            IconButton(enabled = pts.isNotEmpty(), onClick = vm::undo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo last point") }
        }
    }) { p ->
        Column(Modifier.fillMaxSize().padding(p)) {
            if (loaded) {
                val center = here ?: fallback
                RouteMap(
                    route = emptyList(), planned = pts, onTap = vm::add, waypoints = true,
                    center = center, zoom = if (center != null) 15.0 else 3.0,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Format.distance(dist, u), style = MaterialTheme.typography.headlineSmall)
                            val speed = speeds[type]
                            Text(
                                if (pts.size < 2) "Tap the map to add points" else "≈ ${Format.clock((dist / (speed ?: 2.8)).toLong())} at your usual ${type.title.lowercase()} pace",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActivityType.entries.forEach { t -> FilterChip(type == t, { type = t }, { Text(t.title) }) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistChip(enabled = pts.size >= 2, onClick = vm::loop, label = { Text("Back to start") })
                        AssistChip(enabled = pts.size >= 2, onClick = vm::outAndBack, label = { Text("Out & back") })
                        AssistChip(enabled = pts.isNotEmpty(), onClick = vm::clear, label = { Text("Clear") })
                    }
                    OutlinedTextField(name, { vm.name.value = it }, label = { Text("Route name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(enabled = pts.size >= 2, onClick = { vm.save { nav.popBackStack() } }, modifier = Modifier.fillMaxWidth()) { Text("Save route") }
                    Text(
                        "Points are joined with straight lines; for routes that follow roads or trails, plan them in a route-planning site and import the GPX.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
