package dev.gritmark.core.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import dagger.hilt.android.AndroidEntryPoint
import dev.gritmark.MainActivity
import dev.gritmark.R
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.core.remind.ReminderLink
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.time.Dates
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.nutrition.data.Nutrients
import dev.gritmark.nutrition.ui.nutrients
import dev.gritmark.plan.data.PlanRepository
import dev.gritmark.plan.data.SessionStatus
import dev.gritmark.plan.ui.sessionLabel
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** What the widget shows. */
data class WidgetState(val kcal: Double, val kcalTarget: Double?, val sessions: Int, val sessionGoal: Int, val planned: String?, val plannedDone: Boolean)

object WidgetText {
    fun title(s: WidgetState) = s.planned?.let { if (s.plannedDone) "Today: $it ✓" else "Today: $it" } ?: "Gritmark today"

    fun calories(s: WidgetState): String {
        val eaten = String.format(Locale.US, "%,d", Math.round(s.kcal))
        return s.kcalTarget?.takeIf { it > 0 }?.let { t ->
            val left = Math.round(t - s.kcal)
            "$eaten / ${String.format(Locale.US, "%,d", Math.round(t))} kcal · " + if (left >= 0) "${String.format(Locale.US, "%,d", left)} left" else "${String.format(Locale.US, "%,d", -left)} over"
        } ?: "$eaten kcal eaten"
    }

    fun sessions(s: WidgetState) =
        if (s.sessionGoal > 0) "${s.sessions} of ${s.sessionGoal} sessions this week" else "${s.sessions} session${if (s.sessions == 1) "" else "s"} this week"
}

/** Reads today's numbers for the widget. */
@Singleton
class WidgetData @Inject constructor(
    private val settings: SettingsRepository,
    private val nutrition: NutritionRepository,
    private val workouts: WorkoutRepository,
    private val activities: ActivityRepository,
    private val plans: PlanRepository,
) {
    suspend fun state(today: LocalDate = LocalDate.now()): WidgetState {
        val kcal = nutrition.observeDay(today).first().sumOf { it.nutrients()[Nutrients.ENERGY] ?: 0.0 }
        val target = nutrition.observeTargets().first()[Nutrients.ENERGY]
        val from = Dates.startOfDay(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
        val to = Dates.startOfDay(today.plusDays(1)) - 1
        val sessions = workouts.observeHistory(from, to).first().size + activities.observeBetween(from, to).first().size
        val week = plans.observeActiveWeekOf(today).first()
        val day = week?.days?.firstOrNull { it.date == today }?.sessions.orEmpty()
        val open = day.firstOrNull { it.second == SessionStatus.TODAY } ?: day.firstOrNull()
        return WidgetState(kcal, target, sessions, settings.settings.first().weeklySessionGoal,
            open?.let { sessionLabel(it.first, week) }, day.isNotEmpty() && day.none { it.second == SessionStatus.TODAY })
    }
}

/** Home-screen widget: today's calories, the week's sessions, today's plan and four quick actions. */
@AndroidEntryPoint
class TodayWidget : AppWidgetProvider() {
    @Inject lateinit var data: WidgetData

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        scope.launch {
            try {
                val s = runCatching { data.state() }.getOrNull()
                ids.forEach { manager.updateAppWidget(it, views(context, s)) }
            } finally { pending.finish() }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Redraws every placed widget (called when the day's data changes). */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, TodayWidget::class.java))
            if (ids.isEmpty()) return
            context.sendBroadcast(Intent(context, TodayWidget::class.java).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids))
        }

        fun views(context: Context, s: WidgetState?): RemoteViews = RemoteViews(context.packageName, R.layout.widget_today).apply {
            if (s != null) {
                setTextViewText(R.id.widget_title, WidgetText.title(s))
                setTextViewText(R.id.widget_line1, WidgetText.calories(s))
                setTextViewText(R.id.widget_line2, WidgetText.sessions(s))
            }
            setOnClickPendingIntent(R.id.widget_root, open(context, ReminderLink.TODAY))
            setOnClickPendingIntent(R.id.widget_food, open(context, ReminderLink.LOG_FOOD))
            setOnClickPendingIntent(R.id.widget_run, open(context, ReminderLink.START_RUN))
            setOnClickPendingIntent(R.id.widget_workout, open(context, ReminderLink.START_WORKOUT))
            setOnClickPendingIntent(R.id.widget_weigh, open(context, ReminderLink.WEIGH_IN))
        }

        private fun open(context: Context, link: ReminderLink): PendingIntent = PendingIntent.getActivity(
            context, 4000 + link.ordinal,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MainActivity.EXTRA_LINK, link.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        const val ACTION_OPEN = "dev.gritmark.action.OPEN"
    }
}
