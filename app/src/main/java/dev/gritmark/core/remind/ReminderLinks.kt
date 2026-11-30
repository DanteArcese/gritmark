package dev.gritmark.core.remind

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.ui.nav.EatRoute
import dev.gritmark.core.ui.nav.ProgressRoute
import dev.gritmark.core.ui.nav.TodayRoute
import dev.gritmark.core.ui.nav.TrainRoute
import dev.gritmark.plan.data.PlanRepository
import dev.gritmark.plan.ui.PlanSessionActions
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** A reminder tap waiting to be opened, and a one-shot "open the weigh-in dialog" request. */
@Singleton
class ReminderLinks @Inject constructor() {
    val pending = MutableStateFlow<Pair<ReminderLink, Long>?>(null)
    val openWeighIn = MutableStateFlow(false)
}

@HiltViewModel
class ReminderLinkViewModel @Inject constructor(
    val links: ReminderLinks,
    private val plans: PlanRepository,
    private val actions: PlanSessionActions,
) : ViewModel() {
    /** Where to go for the pending link (starting the planned session if there is one). */
    suspend fun resolve(link: ReminderLink, sessionId: Long): Any = when (link) {
        ReminderLink.TODAY -> TodayRoute
        ReminderLink.TRAIN -> TrainRoute
        ReminderLink.EAT -> EatRoute
        ReminderLink.WEIGH_IN -> { links.openWeighIn.value = true; ProgressRoute }
        ReminderLink.PLAN_SESSION -> plans.session(sessionId)?.let { actions.prepare(it) } ?: TodayRoute
    }
}
