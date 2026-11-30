package dev.gritmark.plan.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.plan.data.PlanRepository
import dev.gritmark.plan.data.PlanTransfer
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class PlanCardViewModel @Inject constructor(repo: PlanRepository, private val actions: PlanSessionActions) : ViewModel() {
    val week = repo.observeActiveWeekOf(LocalDate.now()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    fun start(s: dev.gritmark.plan.data.PlanSession, go: (Any) -> Unit) = viewModelScope.launch { go(actions.prepare(s)) }
    fun mark(s: dev.gritmark.plan.data.PlanSession, date: LocalDate, st: dev.gritmark.plan.data.MarkStatus?) = viewModelScope.launch { actions.mark(s, date, st) }
}

/** Today: what's planned today (with Start) and how this week is going. Hidden without an active plan. */
@Composable
fun TodayPlanCard(nav: NavController, vm: PlanCardViewModel = hiltViewModel()) {
    val wk by vm.week.collectAsStateWithLifecycle()
    val w = wk ?: return
    val today = LocalDate.now()
    val day = w.days.firstOrNull { it.date == today }
    val before = today.isBefore(w.plan.startDate)
    SectionCard(
        if (before) "${w.plan.name} starts ${w.plan.startDate.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM"))}"
        else "Today's plan · week ${w.week} of ${w.plan.weeks}",
        Modifier.clickable { nav.navigate(PlanWeekRoute(w.plan.id)) },
    ) {
        when {
            before -> Text("First up: " + (w.days.firstNotNullOfOrNull { d -> d.sessions.firstOrNull()?.let { "${PlanTransfer.dayName(d.date.dayOfWeek.value)} – ${sessionLabel(it.first, w)}" } } ?: "nothing planned"))
            day == null || day.sessions.isEmpty() -> Text("Rest day. Nothing planned today.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> day.sessions.forEach { (s, status) ->
                SessionLine(s, status, w, today, onStart = { vm.start(s) { r -> nav.go(r) } }) { st -> vm.mark(s, today, st) }
            }
        }
        if (!before) WeekSummary(w)
    }
}

/** Train tab: the active plan's week as a strip of days, or a prompt to create one. */
@Composable
fun TrainPlanCard(nav: NavController, vm: PlanCardViewModel = hiltViewModel()) {
    val wk by vm.week.collectAsStateWithLifecycle()
    val w = wk
    if (w == null) {
        SectionCard(null) {
            Text("Follow a program? Put routines and runs on days of the week.", style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { nav.navigate(PlansRoute) }) { Text("Training plans") }
        }
        return
    }
    SectionCard("${w.plan.name} · week ${w.week} of ${w.plan.weeks}", Modifier.clickable { nav.navigate(PlanWeekRoute(w.plan.id)) }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            w.days.forEach { d ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(
                        PlanTransfer.dayName(d.date.dayOfWeek.value).take(2),
                        style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                        color = if (d.date == LocalDate.now()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (d.sessions.isEmpty()) Text("·", color = MaterialTheme.colorScheme.outline)
                    d.sessions.forEach { (_, st) -> StatusIcon(st, Modifier.padding(top = 2.dp)) }
                }
            }
        }
        Row {
            WeekSummary(w)
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        }
        Row {
            TextButton(onClick = { nav.navigate(PlanWeekRoute(w.plan.id)) }) { Text("Week view") }
            TextButton(onClick = { nav.navigate(PlansRoute) }) { Text("Plans") }
        }
    }
}
