package dev.gritmark.plan.data

import androidx.room.withTransaction
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.time.Dates
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** A plan week with everything a screen needs. */
data class PlanWeek(
    val plan: TrainingPlan,
    val week: Int,
    val days: List<PlannedDay>,
    val routineNames: Map<Long, String>,
) {
    val counts: Map<SessionStatus, Int> get() = days.flatMap { d -> d.sessions.map { it.second } }.groupingBy { it }.eachCount()
}

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class PlanRepository @Inject constructor(
    private val db: GritmarkDatabase,
    private val workouts: WorkoutRepository,
    private val activities: ActivityRepository,
    private val runWorkouts: dev.gritmark.activity.workout.RunWorkoutRepository,
    private val settings: dev.gritmark.core.settings.SettingsRepository,
) {
    private val dao = db.planDao()

    fun observePlans() = dao.observePlans()
    fun observeActive() = dao.observeActive()
    fun observePlan(id: Long) = dao.observePlan(id)
    fun observeSessions(planId: Long) = dao.observeSessions(planId)
    suspend fun plan(id: Long) = dao.plan(id)
    suspend fun session(id: Long) = dao.session(id)

    suspend fun createPlan(name: String, start: LocalDate, weeks: Int, activate: Boolean = true): Long = db.withTransaction {
        val id = dao.insertPlan(TrainingPlan(name = name, startDate = start, weeks = weeks.coerceIn(1, 104)))
        if (activate) dao.activateOnly(id)
        id
    }

    suspend fun updatePlan(p: TrainingPlan) = db.withTransaction {
        dao.updatePlan(p.copy(weeks = p.weeks.coerceIn(1, 104)))
        if (p.active) dao.activateOnly(p.id)
    }

    suspend fun setActive(id: Long, active: Boolean) = if (active) dao.activateOnly(id) else dao.deactivate(id)
    suspend fun deletePlan(id: Long) { dao.plan(id)?.let { dao.deletePlan(it) } }

    suspend fun saveSession(s: PlanSession): Long = if (s.id == 0L) dao.insertSession(s) else { dao.updateSession(s); s.id }
    suspend fun deleteSession(id: Long) { dao.session(id)?.let { dao.deleteSession(it) } }

    suspend fun mark(sessionId: Long, date: LocalDate, status: MarkStatus?) =
        if (status == null) dao.clearMark(sessionId, date) else dao.upsertMark(PlanMark(sessionId, date, status))

    /** Week [week] of plan [planId] (or of the active plan when [planId] is null), live. */
    fun observeWeek(planId: Long?, week: (TrainingPlan) -> Int): Flow<PlanWeek?> =
        (if (planId != null) dao.observePlan(planId) else dao.observeActive()).flatMapLatest { plan ->
            if (plan == null) return@flatMapLatest flowOf(null)
            val w = week(plan).coerceIn(1, plan.weeks)
            val from = PlanSchedule.weekStart(plan, w)
            val to = from.plusDays(6)
            combine(
                dao.observeSessions(plan.id),
                dao.observeMarks(plan.id, from, to),
                workouts.observeHistory(Dates.startOfDay(from), Dates.endOfDay(to)),
                activities.observeBetween(Dates.startOfDay(from), Dates.endOfDay(to)),
                workouts.observeRoutines(),
            ) { sessions, marks, ws, acts, routines ->
                val done = ws.map { Completed.Workout(Dates.toDate(it.startedAt), it.id, it.routineId) } +
                    acts.filter { it.type == ActivityType.RUN }.map { Completed.Run(Dates.toDate(it.startedAt), it.id) }
                PlanWeek(plan, w, PlanSchedule.week(plan, sessions, w, LocalDate.now(), done, marks), routines.associate { it.id to it.name })
            }
        }

    /** The active plan's week containing [date] (clamped to the plan). */
    fun observeActiveWeekOf(date: LocalDate) = observeWeek(null) { p -> PlanSchedule.weekOf(p, date) ?: if (date.isBefore(p.startDate)) 1 else p.weeks }

    // ---- import / export ----
    data class ImportResult(val planId: Long, val sessions: Int, val newRoutines: Int, val unresolved: List<String>)

    suspend fun importPlan(d: PlanTransfer.PlanDraft): ImportResult {
        val routineResult = if (d.routines.isNotEmpty()) workouts.importRoutines(d.routines) else null
        val routines = workouts.observeRoutines().first()
        // Newest routine wins when names repeat (the ones just imported).
        val byName = routines.sortedBy { it.id }.associateBy { PlanTransfer.key(it.name) }
        val unresolved = mutableListOf<String>()
        if (d.runWorkouts.isNotEmpty()) runWorkouts.import(d.runWorkouts)
        val runByName = runWorkouts.all().associateBy { PlanTransfer.key(it.name) }
        return db.withTransaction {
            val planId = dao.insertPlan(TrainingPlan(name = d.name, startDate = d.start, weeks = d.weeks, notes = d.notes))
            dao.activateOnly(planId)
            dao.insertSessions(d.sessions.mapIndexed { i, s ->
                val rid = s.routine?.let { n -> byName[PlanTransfer.key(n)]?.id ?: null.also { unresolved += n } }
                PlanSession(
                    planId = planId, week = s.week, weekday = s.weekday, kind = s.kind, routineId = rid,
                    runWorkoutId = s.workout?.let { n -> runByName[PlanTransfer.key(n)]?.id ?: null.also { unresolved += n } },
                    title = s.title.ifBlank { s.routine.orEmpty() }, description = s.description, sortOrder = i,
                )
            })
            ImportResult(planId, d.sessions.size, routineResult?.routines ?: 0, unresolved.distinct())
        }
    }

    suspend fun exportPlan(planId: Long): String? {
        val plan = dao.plan(planId) ?: return null
        val sessions = dao.sessions(planId)
        val routines = workouts.observeRoutines().first().associateBy { it.id }
        val used = sessions.mapNotNull { it.routineId }.distinct().mapNotNull { routines[it] }
        val routineJson = used.map { it to workouts.routineItemsFull(it.id) }
        val runs = runWorkouts.all().mapNotNull { w -> w.def()?.let { w.id to it } }.toMap()
        val imperial = settings.settings.first().unitSystem == dev.gritmark.core.units.UnitSystem.IMPERIAL
        return PlanTransfer.export(plan, sessions, routines.mapValues { it.value.name }, routineJson, runs, imperial)
    }
}
