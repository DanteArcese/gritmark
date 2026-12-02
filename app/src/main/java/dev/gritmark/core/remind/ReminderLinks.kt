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
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** A reminder tap waiting to be opened, and a one-shot "open the weigh-in dialog" request. */
@Singleton
class ReminderLinks @Inject constructor() {
    val pending = MutableStateFlow<Pair<ReminderLink, Long>?>(null)
    val openWeighIn = MutableStateFlow(false)
    /** Move should ask for location (if needed) and start a run as soon as it opens. */
    val startRun = MutableStateFlow(false)
    /** Date of a [ReminderLink.PLAN_DAY] link. */
    val linkDate = MutableStateFlow<java.time.LocalDate?>(null)

    companion object {
        /** The meal you're most likely logging at [hour]. */
        fun mealAt(hour: Int) = when (hour) {
            in 4..10 -> dev.gritmark.nutrition.data.Meal.BREAKFAST
            in 11..14 -> dev.gritmark.nutrition.data.Meal.LUNCH
            in 17..21 -> dev.gritmark.nutrition.data.Meal.DINNER
            else -> dev.gritmark.nutrition.data.Meal.SNACK
        }
    }
}

@HiltViewModel
class ReminderLinkViewModel @Inject constructor(
    val links: ReminderLinks,
    private val plans: PlanRepository,
    private val actions: PlanSessionActions,
    private val workouts: dev.gritmark.workout.data.WorkoutRepository,
    private val recorder: dev.gritmark.activity.record.RecordingController,
) : ViewModel() {
    /** Where to go for the pending link (starting the planned session if there is one). */
    suspend fun resolve(link: ReminderLink, sessionId: Long): Any = when (link) {
        ReminderLink.TODAY -> TodayRoute
        ReminderLink.TRAIN -> TrainRoute
        ReminderLink.EAT -> EatRoute
        ReminderLink.WEIGH_IN -> { links.openWeighIn.value = true; ProgressRoute }
        ReminderLink.PLAN_SESSION -> plans.session(sessionId)?.let { actions.prepare(it) } ?: TodayRoute
        ReminderLink.PLAN_DAY -> {
            val plan = plans.session(sessionId)?.let { plans.plan(it.planId) }
            val date = links.linkDate.value ?: java.time.LocalDate.now()
            links.linkDate.value = null
            plan?.let { dev.gritmark.plan.ui.PlanWeekRoute(it.id, dev.gritmark.plan.data.PlanSchedule.weekOf(it, date) ?: 0) } ?: TodayRoute
        }
        ReminderLink.LOG_FOOD -> java.time.LocalDateTime.now().let { n -> dev.gritmark.nutrition.ui.AddFoodRoute(n.toLocalDate().toString(), ReminderLinks.mealAt(n.hour).name) }
        ReminderLink.START_RUN ->
            if (recorder.restore()) dev.gritmark.activity.ui.RecordingRoute
            else { links.startRun.value = true; dev.gritmark.core.ui.nav.MoveRoute }
        ReminderLink.START_WORKOUT -> when {
            workouts.observeActiveWorkout().first() != null -> dev.gritmark.workout.ui.LiveWorkoutRoute
            else -> {
                // Today's planned lift, if any; otherwise pick a routine on Train.
                val today = java.time.LocalDate.now()
                val lift = plans.observeActiveWeekOf(today).first()?.days?.firstOrNull { it.date == today }?.sessions
                    ?.firstOrNull { it.first.kind == dev.gritmark.plan.data.SessionKind.LIFT && it.second == dev.gritmark.plan.data.SessionStatus.TODAY }?.first
                lift?.let { actions.prepare(it) } ?: TrainRoute
            }
        }
    }
}
