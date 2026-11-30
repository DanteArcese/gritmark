package dev.gritmark.core.remind

import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.core.body.BodyWeightDao
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.time.Dates
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.plan.data.PlanRepository
import dev.gritmark.plan.data.SessionStatus
import dev.gritmark.plan.ui.sessionLabel
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import javax.inject.Singleton

/** Decides what (if anything) a reminder should say right now. Null = already done, stay quiet. */
@Singleton
class ReminderChecker @Inject constructor(
    private val settings: SettingsRepository,
    private val plans: PlanRepository,
    private val workouts: WorkoutRepository,
    private val activities: ActivityRepository,
    private val nutrition: NutritionRepository,
    private val body: BodyWeightDao,
) {
    suspend fun check(t: ReminderType, today: LocalDate = LocalDate.now()): ReminderMessage? {
        val dayStart = Dates.startOfDay(today)
        val dayEnd = Dates.startOfDay(today.plusDays(1)) - 1
        return when (t) {
            ReminderType.TRAINING, ReminderType.MISSED -> training(t, today, dayStart, dayEnd)
            ReminderType.WEIGH_IN -> {
                val last = body.latest()
                if (last != null && last.timestamp >= dayStart) null
                else ReminderMessage("Weigh-in", "Step on the scale and log today's weight.", ReminderLink.WEIGH_IN)
            }
            ReminderType.FOOD -> {
                val n = nutrition.observeDay(today).first().size
                val min = settings.settings.first().reminders.foodMinEntries
                if (n >= min) null
                else ReminderMessage("Log today's food", if (n == 0) "Nothing logged yet today." else "$n ${if (n == 1) "entry" else "entries"} so far today.", ReminderLink.EAT)
            }
            ReminderType.STREAK -> {
                val goal = settings.settings.first().weeklySessionGoal
                val weekStart = Dates.startOfDay(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
                val done = sessionsBetween(weekStart, dayEnd)
                ReminderMath.streak(goal, done, sessionsBetween(dayStart, dayEnd) > 0, today)
            }
        }
    }

    private suspend fun sessionsBetween(from: Long, to: Long) =
        workouts.observeHistory(from, to).first().size + activities.observeBetween(from, to).first().size

    private suspend fun training(t: ReminderType, today: LocalDate, dayStart: Long, dayEnd: Long): ReminderMessage? {
        val week = plans.observeActiveWeekOf(today).first()
        val missed = t == ReminderType.MISSED
        if (week != null && week.days.any { it.date == today }) {
            // Following a plan: remind about today's open session; rest days stay quiet.
            val open = week.days.first { it.date == today }.sessions.filter { it.second == SessionStatus.TODAY }.map { it.first }
            val s = open.firstOrNull() ?: return null
            val label = sessionLabel(s, week)
            val more = if (open.size > 1) " (+${open.size - 1} more)" else ""
            return if (missed) ReminderMessage("$label isn't logged yet", "There's still time today$more. Or mark it skipped.", ReminderLink.PLAN_SESSION, s.id)
            else ReminderMessage("$label today$more", s.description.ifBlank { "Tap to start." }, ReminderLink.PLAN_SESSION, s.id)
        }
        if (sessionsBetween(dayStart, dayEnd) > 0) return null
        return if (missed) ReminderMessage("No session logged today", "A short one still counts.", ReminderLink.TRAIN)
        else ReminderMessage("Time to train", "Pick a routine or head out for a run.", ReminderLink.TRAIN)
    }
}
