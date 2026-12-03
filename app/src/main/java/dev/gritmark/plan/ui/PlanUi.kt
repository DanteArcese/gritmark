package dev.gritmark.plan.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.gritmark.plan.data.PlanSession
import dev.gritmark.plan.data.PlanWeek
import dev.gritmark.plan.data.SessionKind
import dev.gritmark.plan.data.SessionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Composable
fun StatusIcon(s: SessionStatus, modifier: Modifier = Modifier) {
    val (icon, tint, desc) = when (s) {
        SessionStatus.DONE -> Triple(Icons.Filled.CheckCircle, MaterialTheme.colorScheme.tertiary, "Done")
        SessionStatus.MISSED -> Triple(Icons.Filled.Error, MaterialTheme.colorScheme.error, "Missed")
        SessionStatus.SKIPPED -> Triple(Icons.Filled.Remove, MaterialTheme.colorScheme.onSurfaceVariant, "Skipped")
        SessionStatus.TODAY -> Triple(Icons.Filled.Today, MaterialTheme.colorScheme.primary, "Today")
        SessionStatus.UPCOMING -> Triple(Icons.Filled.RadioButtonUnchecked, MaterialTheme.colorScheme.outline, "Upcoming")
    }
    Icon(icon, desc, modifier, tint = tint)
}

fun sessionLabel(s: PlanSession, week: PlanWeek?) =
    if (s.kind == SessionKind.LIFT) (s.routineId?.let { week?.routineNames?.get(it) } ?: s.title.ifBlank { "Lift" }) +
        (if (s.title.isNotBlank() && s.routineId != null && s.title != week?.routineNames?.get(s.routineId)) " · ${s.title}" else "")
    else s.title.ifBlank { s.kind.title }

/** A planned run waiting to be started on the Move tab (title + description shown there). */
@Singleton
class PlannedRunInbox @Inject constructor() {
    data class PlannedRun(val title: String, val description: String, val runWorkoutId: Long? = null, val seconds: Double? = null, val meters: Double? = null)
    val pending = MutableStateFlow<PlannedRun?>(null)
}

