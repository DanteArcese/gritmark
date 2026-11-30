package dev.gritmark.workout.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.workout.data.Muscles
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ExerciseLibraryViewModel @Inject constructor(
    private val repo: WorkoutRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val route = handle.toRoute<ExerciseLibraryRoute>()
    val exercises = repo.observeExercises().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init { viewModelScope.launch { repo.ensureSeeded() } }

    fun pick(exerciseId: Long, then: () -> Unit) = viewModelScope.launch {
        if (route.pickForRoutine > 0) repo.addToRoutine(route.pickForRoutine, exerciseId)
        if (route.pickForWorkout > 0) repo.addExercise(route.pickForWorkout, exerciseId)
        then()
    }
}

@Composable
fun ExerciseLibraryScreen(nav: NavController, vm: ExerciseLibraryViewModel = hiltViewModel()) {
    val all by vm.exercises.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var muscle by remember { mutableStateOf<String?>(null) }
    val picking = vm.route.pickForRoutine > 0 || vm.route.pickForWorkout > 0
    val shown = all.filter { e ->
        (muscle == null || e.primaryMuscle == muscle || muscle in e.secondaryMuscles) &&
            (query.isBlank() || query.trim().split(" ").all { e.name.contains(it, ignoreCase = true) })
    }

    Scaffold(
        topBar = { BackTopBar(if (picking) "Add exercise" else "Exercises", { nav.popBackStack() }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { nav.navigate(ExerciseEditRoute()) }) { Icon(Icons.Filled.Add, "New exercise") }
        },
    ) { p ->
        Column(Modifier.fillMaxSize().padding(p)) {
            OutlinedTextField(
                query, { query = it },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                placeholder = { Text("Search exercises") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(muscle == null, { muscle = null }, { Text("All") })
                Muscles.ALL.forEach { m -> FilterChip(muscle == m, { muscle = if (muscle == m) null else m }, { Text(m) }) }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.id }) { e ->
                    ListItem(
                        headlineContent = { Text(e.name) },
                        supportingContent = { Text("${e.primaryMuscle} · ${e.equipment}${if (e.isCustom) " · custom" else ""}") },
                        modifier = Modifier.clickable {
                            if (picking) vm.pick(e.id) { nav.popBackStack() } else nav.navigate(ExerciseDetailRoute(e.id))
                        },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}
