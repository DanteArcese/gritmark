package dev.gritmark.plan.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class SessionStatus { DONE, SKIPPED, MISSED, TODAY, UPCOMING }

/** Something finished on a day that can satisfy a planned session. */
sealed interface Completed {
    val date: LocalDate
    data class Workout(override val date: LocalDate, val id: Long, val routineId: Long?) : Completed
    data class Run(override val date: LocalDate, val id: Long) : Completed
}

data class PlannedDay(val date: LocalDate, val week: Int, val sessions: List<Pair<PlanSession, SessionStatus>>)

/** Pure scheduling rules: which sessions fall on a date, and whether each was done. */
object PlanSchedule {
    /** 1-based week of [date] in the plan, or null outside it. */
    fun weekOf(plan: TrainingPlan, date: LocalDate): Int? {
        val days = ChronoUnit.DAYS.between(plan.startDate, date)
        if (days < 0) return null
        val week = (days / 7 + 1).toInt()
        return week.takeIf { it <= plan.weeks }
    }

    fun weekStart(plan: TrainingPlan, week: Int): LocalDate = plan.startDate.plusWeeks(week - 1L)

    /** Every-week sessions for the weekday, with that week's specific sessions replacing ones of the same kind. */
    fun sessionsOn(plan: TrainingPlan, all: List<PlanSession>, date: LocalDate): List<PlanSession> {
        val week = weekOf(plan, date) ?: return emptyList()
        val wd = date.dayOfWeek.value
        val specific = all.filter { it.week == week && it.weekday == wd }
        val replaced = specific.map { it.kind }.toSet()
        val repeating = all.filter { it.week == null && it.weekday == wd && it.kind !in replaced }
        return (repeating + specific).sortedWith(compareBy({ it.kind.ordinal }, { it.sortOrder }, { it.id }))
    }

    /**
     * Status of each planned session on [date]. A lift is done by a finished workout that day
     * (its own routine preferred); a run by any recorded run that day. Each finished item satisfies
     * at most one session. Manual marks win.
     */
    fun statuses(
        planned: List<PlanSession>, date: LocalDate, today: LocalDate,
        completed: List<Completed>, marks: List<PlanMark>,
    ): List<Pair<PlanSession, SessionStatus>> {
        val pool = completed.filter { it.date == date }.toMutableList()
        val auto = HashSet<Long>()
        fun claim(s: PlanSession, match: (Completed) -> Boolean) {
            if (s.id in auto) return
            pool.firstOrNull(match)?.let { pool.remove(it); auto += s.id }
        }
        // 1) lifts claim a workout from their own routine; 2) any other workout that day counts
        //    for a remaining lift (e.g. started empty or from another routine); runs take any run.
        planned.filter { it.kind == SessionKind.LIFT && it.routineId != null }
            .forEach { s -> claim(s) { it is Completed.Workout && it.routineId == s.routineId } }
        planned.filter { it.kind == SessionKind.LIFT }.forEach { s -> claim(s) { it is Completed.Workout } }
        planned.filter { it.kind == SessionKind.RUN }.forEach { s -> claim(s) { it is Completed.Run } }
        return planned.map { s ->
            val mark = marks.firstOrNull { it.sessionId == s.id && it.date == date }
            s to when {
                mark?.status == MarkStatus.DONE || s.id in auto -> SessionStatus.DONE
                mark?.status == MarkStatus.SKIPPED -> SessionStatus.SKIPPED
                date.isBefore(today) -> SessionStatus.MISSED
                date == today -> SessionStatus.TODAY
                else -> SessionStatus.UPCOMING
            }
        }
    }

    fun week(plan: TrainingPlan, all: List<PlanSession>, week: Int, today: LocalDate, completed: List<Completed>, marks: List<PlanMark>): List<PlannedDay> {
        val start = weekStart(plan, week)
        return (0L until 7L).map { i ->
            val d = start.plusDays(i)
            PlannedDay(d, week, statuses(sessionsOn(plan, all, d), d, today, completed, marks))
        }
    }

    fun label(s: PlanSession, routineName: String?): String = when (s.kind) {
        SessionKind.LIFT -> routineName ?: s.title.ifBlank { "Lift" }
        else -> s.title.ifBlank { s.kind.title }
    }
}
