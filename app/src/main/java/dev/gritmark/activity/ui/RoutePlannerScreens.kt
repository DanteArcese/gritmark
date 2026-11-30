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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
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
import dev.gritmark.activity.track.RouteDraft
import kotlinx.coroutines.sync.withLock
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
class RoutesViewModel @Inject constructor(private val repo: ActivityRepository, settings: SettingsRepository, inbox: dev.gritmark.workout.ui.SharedTextInbox) : ViewModel() {
    val message = MutableStateFlow<String?>(null)
    init {
        // A GPX shared to Gritmark (or opened with it) lands here and is imported straight away.
        inbox.text.value?.takeIf { it.contains("<gpx", ignoreCase = true) }?.let { xml ->
            inbox.text.value = null
            importGpx(xml, "Imported route") { message.value = it }
        }
    }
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
    val shared by vm.message.collectAsStateWithLifecycle()
    LaunchedEffect(shared) { shared?.let { snackbar.showSnackbar(it); vm.message.value = null } }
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
            item {
                ListItem(
                    headlineContent = { Text("Plan on the web with brouter-web") },
                    supportingContent = { Text("Full-screen planner with trails and elevation. Export GPX there, then open the file with Gritmark (or Share → Gritmark) to import it.") },
                    modifier = Modifier.clickable {
                        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(dev.gritmark.activity.route.MapServices.PLANNER_WEB))) }
                    },
                )
                HorizontalDivider()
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
    private val services: dev.gritmark.activity.route.MapServices,
    settings: SettingsRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val id = handle.toRoute<RoutePlannerRoute>().id
    val draft = MutableStateFlow(RouteDraft())
    val name = MutableStateFlow("")
    val loaded = MutableStateFlow(id == 0L)
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    val speeds = MutableStateFlow<Map<ActivityType, Double>>(emptyMap())
    /** Where to open the map when the plan is empty: last recorded start point, if any. */
    val fallbackCenter = MutableStateFlow<Pair<Double, Double>?>(null)
    /** Join taps along roads and paths (BRouter) instead of straight lines. */
    val followRoads = MutableStateFlow(true)
    val type = MutableStateFlow(ActivityType.RUN)
    val routing = MutableStateFlow(0)
    val message = MutableStateFlow<String?>(null)

    val query = MutableStateFlow("")
    val results = MutableStateFlow<List<dev.gritmark.activity.route.Place>>(emptyList())
    val searching = MutableStateFlow(false)
    /** Map focus requests: a place or "my location"; the key makes repeats move the map again. */
    val focus = MutableStateFlow<Pair<Double, Double>?>(null)
    val focusKey = MutableStateFlow(0)
    val here = MutableStateFlow<Pair<Double, Double>?>(null)

    private val order = kotlinx.coroutines.sync.Mutex() // taps are routed one at a time, in order
    private var searchJob: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch {
            speeds.value = ActivityType.entries.associateWith { repo.typicalSpeed(it) }
            if (id > 0) repo.route(id)?.let { r -> draft.value = RouteDraft.of(RoutePlan.decode(r.points)); name.value = r.name; followRoads.value = r.source == "SNAPPED" }
            loaded.value = true
            repo.observeFinishedOnce().firstOrNull()?.let { a -> repo.points(a.id).firstOrNull()?.let { fallbackCenter.value = it.lat to it.lon } }
        }
    }

    fun add(lat: Double, lon: Double) = viewModelScope.launch { order.withLock { addLocked(lat to lon) } }

    private suspend fun addLocked(p: Pair<Double, Double>) {
        val last = draft.value.waypoints.lastOrNull()
        val leg = if (followRoads.value && last != null) snap(last, p) else null
        draft.value = draft.value.add(p, leg)
    }

    private suspend fun snap(a: Pair<Double, Double>, b: Pair<Double, Double>): List<Pair<Double, Double>>? {
        routing.value++
        return try {
            services.route(a, b, type.value)
        } catch (e: java.io.IOException) {
            message.value = "Couldn't follow roads: ${e.message} Joined with a straight line."
            null
        } finally { routing.value-- }
    }

    fun undo() = viewModelScope.launch { order.withLock { draft.value = draft.value.undo() } }
    fun clear() = viewModelScope.launch { order.withLock { draft.value = RouteDraft() } }
    fun loop() = viewModelScope.launch {
        order.withLock { draft.value.waypoints.firstOrNull()?.let { if (draft.value.waypoints.size >= 2) addLocked(it) } }
    }
    fun outAndBack() = viewModelScope.launch { order.withLock { draft.value = draft.value.outAndBack() } }

    fun search(q: String) {
        query.value = q
        searchJob?.cancel()
        if (q.trim().length < 3) { results.value = emptyList(); searching.value = false; return }
        searchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(400) // wait for a pause in typing
            searching.value = true
            results.value = try {
                services.search(q, here.value ?: draft.value.waypoints.lastOrNull() ?: fallbackCenter.value)
            } catch (e: java.io.IOException) { message.value = e.message; emptyList() }
            searching.value = false
        }
    }

    fun goTo(p: Pair<Double, Double>) { focus.value = p; focusKey.value++ }
    fun choose(place: dev.gritmark.activity.route.Place) { results.value = emptyList(); query.value = place.title; goTo(place.lat to place.lon) }
    fun located(p: Pair<Double, Double>) { here.value = p; goTo(p) }

    fun save(then: () -> Unit) = viewModelScope.launch {
        order.withLock {}
        val snapped = draft.value.legs.any { it.size > 2 }
        repo.saveRoute(id, name.value.trim(), draft.value.path, if (snapped) "SNAPPED" else "DRAWN")
        then()
    }
}

@SuppressLint("MissingPermission") // checked before the call
@Composable
fun RoutePlannerScreen(nav: NavController, vm: RoutePlannerViewModel = hiltViewModel()) {
    val draft by vm.draft.collectAsStateWithLifecycle()
    val name by vm.name.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val speeds by vm.speeds.collectAsStateWithLifecycle()
    val fallback by vm.fallbackCenter.collectAsStateWithLifecycle()
    val follow by vm.followRoads.collectAsStateWithLifecycle()
    val type by vm.type.collectAsStateWithLifecycle()
    val routing by vm.routing.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val searching by vm.searching.collectAsStateWithLifecycle()
    val focus by vm.focus.collectAsStateWithLifecycle()
    val focusKey by vm.focusKey.collectAsStateWithLifecycle()
    val here by vm.here.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); vm.message.value = null } }

    fun hasLocation() = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    fun locate(center: Boolean) {
        if (!hasLocation()) return
        val client = LocationServices.getFusedLocationProviderClient(context)
        runCatching {
            client.getCurrentLocation(com.google.android.gms.location.Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                .addOnSuccessListener { l -> if (l != null) { if (center) vm.located(l.latitude to l.longitude) else vm.here.value = l.latitude to l.longitude } }
        }
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { it }) locate(center = true) else vm.message.value = "Allow location to centre the map on you."
    }
    LaunchedEffect(Unit) { locate(center = false) }
    val pts = draft.path
    val dist = RoutePlan.distance(pts)
    val u = s.unitSystem

    Scaffold(
        topBar = {
            BackTopBar(if (vm.id > 0) "Edit route" else "Plan a route", { nav.popBackStack() }) {
                IconButton(enabled = draft.waypoints.isNotEmpty(), onClick = { vm.undo() }) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo last point") }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { p ->
        Column(Modifier.fillMaxSize().padding(p)) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().weight(1f)) {
                if (loaded) {
                    val center = here ?: fallback
                    RouteMap(
                        route = emptyList(), planned = pts, onTap = { la, lo -> vm.add(la, lo) }, waypoints = true, markers = draft.waypoints,
                        center = center, zoom = if (center != null) 15.0 else 3.0, here = here, focus = focus, focusKey = focusKey,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.fillMaxWidth().padding(12.dp).align(Alignment.TopCenter)) {
                    Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp, shadowElevation = 4.dp) {
                        OutlinedTextField(
                            query, vm::search, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Search a place or address") },
                            leadingIcon = { Icon(Icons.Filled.Search, null) },
                            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { vm.search("") }) { Icon(Icons.Filled.Close, "Clear search") } },
                            shape = MaterialTheme.shapes.extraLarge,
                        )
                    }
                    if (results.isNotEmpty() || searching) Surface(Modifier.padding(top = 4.dp), shape = MaterialTheme.shapes.large, tonalElevation = 6.dp, shadowElevation = 4.dp) {
                        Column {
                            if (searching && results.isEmpty()) Text("Searching…", Modifier.padding(16.dp))
                            results.take(6).forEach { r ->
                                ListItem(
                                    headlineContent = { Text(r.title) },
                                    supportingContent = r.subtitle.takeIf { it.isNotBlank() }?.let { { Text(it, maxLines = 1) } },
                                    modifier = Modifier.clickable { vm.choose(r) },
                                )
                            }
                            Text("Search by OpenStreetMap / Photon", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                androidx.compose.material3.SmallFloatingActionButton(
                    onClick = { if (hasLocation()) locate(center = true) else askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                ) { Icon(Icons.Filled.MyLocation, "My location") }
                if (routing > 0) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.BottomCenter))
            }
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Format.distance(dist, u), style = MaterialTheme.typography.headlineSmall)
                            Text(
                                if (draft.waypoints.size < 2) "Tap the map to add points" else "≈ ${Format.clock((dist / (speeds[type] ?: 2.8)).toLong())} at your usual ${type.title.lowercase()} pace",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text("Follow roads", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 8.dp))
                        androidx.compose.material3.Switch(follow, { vm.followRoads.value = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActivityType.entries.forEach { t -> FilterChip(type == t, { vm.type.value = t }, { Text(t.title) }) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistChip(enabled = draft.waypoints.size >= 2, onClick = { vm.loop() }, label = { Text("Back to start") })
                        AssistChip(enabled = draft.waypoints.size >= 2, onClick = { vm.outAndBack() }, label = { Text("Out & back") })
                        AssistChip(enabled = draft.waypoints.isNotEmpty(), onClick = { vm.clear() }, label = { Text("Clear") })
                    }
                    OutlinedTextField(name, { vm.name.value = it }, label = { Text("Route name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(enabled = pts.size >= 2 && routing == 0, onClick = { vm.save { nav.popBackStack() } }, modifier = Modifier.fillMaxWidth()) { Text("Save route") }
                    Text(
                        if (follow) "Paths come from BRouter (OpenStreetMap). Only the points you tap are sent." else "Points are joined with straight lines.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
