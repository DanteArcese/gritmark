package dev.gritmark.workout.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import dev.gritmark.workout.data.Exercise
import dev.gritmark.workout.data.ExerciseAlternatives
import dev.gritmark.workout.data.ExerciseMatcher
import dev.gritmark.workout.data.WorkoutRepository
import dev.gritmark.core.ui.nav.BackTopBar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** Pick a replacement for one exercise slot of a workout (#12). */
@Serializable data class SwapExerciseRoute(val workoutExerciseId: Long)

@HiltViewModel
class SwapExerciseViewModel @Inject constructor(private val repo: WorkoutRepository, handle: SavedStateHandle) : ViewModel() {
    val weId = handle.toRoute<SwapExerciseRoute>().workoutExerciseId
    val current = MutableStateFlow<Exercise?>(null)
    val ranked = MutableStateFlow<List<Pair<Exercise, Int>>>(emptyList())
    /** The routine has this exercise, so the swap can be made permanent. */
    val inRoutine = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            val we = repo.workoutExercise(weId) ?: return@launch
            val ex = repo.getExercise(we.exerciseId) ?: return@launch
            current.value = ex
            ranked.value = ExerciseAlternatives.rank(ex, repo.observeExercises().first())
            inRoutine.value = repo.routineItemFor(weId)?.let { item -> repo.observeRoutine(item.item.routineId).first()?.name }
        }
    }

    fun swap(e: Exercise, updateRoutine: Boolean, then: () -> Unit) = viewModelScope.launch {
        repo.swapExercise(weId, e.id, updateRoutine)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { then() } // navigation on the main thread
    }
}

@Composable
fun SwapExerciseScreen(nav: NavController, vm: SwapExerciseViewModel = hiltViewModel()) {
    val current by vm.current.collectAsStateWithLifecycle()
    val ranked by vm.ranked.collectAsStateWithLifecycle()
    val routine by vm.inRoutine.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var updateRoutine by remember { mutableStateOf(false) }
    Scaffold(topBar = { BackTopBar("Swap ${current?.name ?: "exercise"}", { nav.popBackStack() }) }) { p ->
        val q = ExerciseMatcher.normalize(query)
        val shown = ranked.filter { q.isBlank() || ExerciseMatcher.normalize(it.first.name).contains(q) }
        LazyColumn(Modifier.fillMaxSize().padding(p)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), leadingIcon = { Icon(Icons.Filled.Search, null) }, placeholder = { Text("Search exercises") })
                    Text(
                        "Keeps its place, superset, rest and rep targets; weights come from the new exercise's history.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp),
                    )
                    routine?.let { name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Also change it in \"$name\"", Modifier.weight(1f))
                            Switch(updateRoutine, { updateRoutine = it })
                        }
                    }
                }
            }
            val similar = shown.filter { it.second >= 3 }
            if (similar.isNotEmpty() && q.isBlank()) item { Header("Similar") }
            items(if (q.isBlank()) similar else emptyList(), key = { "s" + it.first.id }) { (e, _) -> ExRow(e) { vm.swap(e, updateRoutine) { nav.popBackStack() } } }
            item { Header(if (q.isBlank()) "All exercises" else "Matches") }
            items(if (q.isBlank()) shown.filter { it.second < 3 } else shown, key = { "a" + it.first.id }) { (e, _) -> ExRow(e) { vm.swap(e, updateRoutine) { nav.popBackStack() } } }
        }
    }
}

@Composable
private fun Header(t: String) = Text(t, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

@Composable
private fun ExRow(e: Exercise, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(e.name) },
        supportingContent = { Text("${e.primaryMuscle} · ${e.equipment}") },
        modifier = Modifier.clickable(onClick = onClick),
    )
    HorizontalDivider()
}
