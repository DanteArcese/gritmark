package dev.gritmark.activity.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.track.BestEffortDistance
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class PersonalBestsViewModel @Inject constructor(repo: ActivityRepository, settings: SettingsRepository) : ViewModel() {
    val efforts = repo.observeBestEfforts().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val activities = repo.observeFinished().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
}

@Composable
fun PersonalBestsScreen(nav: NavController, vm: PersonalBestsViewModel = hiltViewModel()) {
    val efforts by vm.efforts.collectAsStateWithLifecycle()
    val all by vm.activities.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    Scaffold(topBar = { BackTopBar("Personal bests", { nav.popBackStack() }) }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p)) {
            item { Header("Fastest") }
            val byKey = efforts.associateBy { it.distanceKey }
            items(BestEffortDistance.entries) { d ->
                val e = byKey[d.name]
                ListItem(
                    overlineContent = { Text(d.forTypes.joinToString { it.title }) },
                    headlineContent = { Text(d.label) },
                    supportingContent = { Text(e?.let { "${it.title} · ${Dates.dayYear(it.startedAt)}" } ?: "No effort yet") },
                    trailingContent = { e?.let { Text(Format.clock(it.seconds.toLong()), style = MaterialTheme.typography.titleMedium) } },
                    modifier = if (e != null) Modifier.clickable { nav.navigate(ActivityDetailRoute(e.activityId)) } else Modifier,
                )
                HorizontalDivider()
            }
            item { Header("Longest") }
            items(ActivityType.entries) { t ->
                val best = all.filter { it.type == t }.maxByOrNull { it.distanceMeters }
                ListItem(
                    headlineContent = { Text("Longest ${t.title.lowercase()}") },
                    supportingContent = { Text(best?.let { "${it.title} · ${Dates.dayYear(it.startedAt)}" } ?: "None yet") },
                    trailingContent = { best?.let { Text(Format.distance(it.distanceMeters, s.unitSystem), style = MaterialTheme.typography.titleMedium) } },
                    modifier = if (best != null) Modifier.clickable { nav.navigate(ActivityDetailRoute(best.id)) } else Modifier,
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable private fun Header(t: String) =
    Text(t, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
