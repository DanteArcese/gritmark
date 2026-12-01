package dev.gritmark.progress

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.units.Format
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class CheckInViewModel @Inject constructor(private val checkIn: EnergyCheckIn, settings: SettingsRepository) : ViewModel() {
    val state = checkIn.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    fun apply() = viewModelScope.launch { checkIn.apply() }
}

private fun kcal(v: Double) = String.format(Locale.US, "%,d", Math.round(v))

/**
 * Weekly check-in (#14). [compact] (Today) only shows up when there's something to act on:
 * a new suggestion or losing too fast.
 */
@Composable
fun CheckInCard(onChangeGoal: () -> Unit, compact: Boolean = false, vm: CheckInViewModel = hiltViewModel()) {
    val c by vm.state.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val st = c ?: return
    if (compact && !st.resuggest && !st.tooFast) return
    val u = s.unitSystem
    val e = st.estimate
    SectionCard(if (compact) "Weekly check-in" else "Maintenance & targets") {
        Text("Maintenance ≈ ${kcal(e.kcal)} kcal", style = MaterialTheme.typography.titleLarge)
        Text(
            if (e.fromData) "From ${e.loggedDays} logged days and your weight trend · ${e.confidence.name.lowercase()} confidence"
            else "Formula estimate for now. Log your food on most days and weigh in a few times a week; after about 2 weeks (${e.loggedDays} of ${Maintenance.MIN_LOGGED} days so far) it comes from your own numbers.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!compact) {
            val parts = listOfNotNull(
                e.avgIntake?.let { "average intake ${kcal(it)} kcal" },
                e.trendKgPerWeek?.let { "weight ${if (it >= 0) "+" else "−"}${Format.weight(kotlin.math.abs(it), u)}/week" },
            )
            if (parts.isNotEmpty()) Text(parts.joinToString(" · ").replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium)
            val rate = Format.weight(st.goal.rateKgPerWeek, u)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Goal: " + when (st.goal.direction) { GoalDirection.MAINTAIN -> "maintain"; GoalDirection.LOSE -> "lose $rate/week"; GoalDirection.GAIN -> "gain $rate/week" } +
                        " · protein ${Format.number(st.goal.proteinGPerKg)} g/kg",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onChangeGoal) { Text("Change") }
            }
        }
        if (st.tooFast) Text(
            "You're losing about ${Format.weight(-(e.trendKgPerWeek ?: 0.0), u)} a week, faster than 1 lb. For a recomp that risks muscle: eat a bit more.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "Suggested: ${kcal(st.suggestion.kcal.toDouble())} kcal · ${st.suggestion.proteinG} g protein" +
                (st.currentKcal?.let { "  (now ${kcal(it)} kcal${st.currentProteinG?.let { p -> " · ${p.toInt()} g" }.orEmpty()})" } ?: ""),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        )
        val differs = st.currentKcal?.let { kotlin.math.abs(it - st.suggestion.kcal) >= 10 } ?: true ||
            st.currentProteinG?.let { kotlin.math.abs(it - st.suggestion.proteinG) >= 5 } ?: true
        Button(onClick = vm::apply, enabled = differs, modifier = Modifier.fillMaxWidth()) { Text(if (differs) "Apply to my targets" else "Targets match") }
        Text("Nothing changes until you tap Apply. Check back weekly.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
