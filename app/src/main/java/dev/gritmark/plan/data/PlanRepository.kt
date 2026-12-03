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

/** A whole plan with everything needed to lay it out on a calendar. */
data class PlanSnapshot(
    val plan: TrainingPlan,
    val sessions: List<PlanSession>,
    val marks: List<PlanMark>,
    val completed: List<Completed>,
    val routineNames: Map<Long, String>,
)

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

    /** The whole active plan with its marks and what was done during it, live (calendar sync, #31). */
    fun observeActiveSnapshot(): Flow<PlanSnapshot?> = observeSnapshot(null)

    /** Plan [planId] (or the active one) in full, live. */
    fun observeSnapshot(planId: Long?): Flow<PlanSnapshot?> = (if (planId != null) dao.observePlan(planId) else dao.observeActive()).flatMapLatest { plan ->
        if (plan == null) return@flatMapLatest flowOf(null)
        val from = plan.startDate
        val to = plan.startDate.plusWeeks(plan.weeks.toLong()).minusDays(1)
        combine(
            dao.observeSessions(plan.id),
            dao.observeMarks(plan.id, from, to),
            workouts.observeHistory(Dates.startOfDay(from), Dates.endOfDay(to)),
            activities.observeBetween(Dates.startOfDay(from), Dates.endOfDay(to)),
            workouts.observeRoutines(),
        ) { sessions, marks, ws, acts, routines ->
            val done = ws.map { Completed.Workout(Dates.toDate(it.startedAt), it.id, it.routineId) } +
                acts.filter { it.type == ActivityType.RUN }.map { Completed.Run(Dates.toDate(it.startedAt), it.id) }
            PlanSnapshot(plan, sessions, marks, done, routines.associate { it.id to it.name })
        }
    }

    /** The active plan's week containing [date] (clamped to the plan). */
    fun observeActiveWeekOf(date: LocalDate) = observeWeek(null) { p -> PlanSchedule.weekOf(p, date) ?: if (date.isBefore(p.startDate)) 1 else p.weeks }

    // ---- import / export ----
    data class ImportResult(
        val planId: Long, val sessions: Int, val newRoutines: Int, val unresolved: List<String>,
        val status: dev.gritmark.workout.data.ImportStatus = dev.gritmark.workout.data.ImportStatus.NEW,
        val updatedRoutines: Int = 0,
    )

    /** What importing [d] would do: the plan, its routines and its run workouts (#16). */
    data class Preview(
        val plan: dev.gritmark.workout.data.ItemPreview,
        val routines: List<dev.gritmark.workout.data.ItemPreview>,
        val runWorkouts: List<dev.gritmark.workout.data.ItemPreview>,
    )

    private suspend fun existingPlan(name: String) = dao.plans().filter { PlanTransfer.key(it.name) == PlanTransfer.key(name) }.maxByOrNull { it.id }

    private suspend fun storedSigs(planId: Long): List<PlanDiff.Sig> {
        val routineNames = workouts.observeRoutines().first().associate { it.id to it.name }
        val runNames = runWorkouts.all().associate { it.id to it.name }
        return dao.sessions(planId).map { PlanDiff.ofStored(it, routineNames::get, runNames::get) }
    }

    suspend fun previewPlan(d: PlanTransfer.PlanDraft): Preview {
        val old = existingPlan(d.name)
        val planPreview = if (old == null) dev.gritmark.workout.data.ItemPreview(d.name, dev.gritmark.workout.data.ImportStatus.NEW) else {
            val changes = PlanDiff.changes(old, storedSigs(old.id), d, d.sessions.map(PlanDiff::ofDraft))
            dev.gritmark.workout.data.ItemPreview(d.name, if (changes.isEmpty()) dev.gritmark.workout.data.ImportStatus.UNCHANGED else dev.gritmark.workout.data.ImportStatus.UPDATE, changes)
        }
        return Preview(planPreview, if (d.routines.isEmpty()) emptyList() else workouts.previewRoutines(d.routines), runWorkouts.preview(d.runWorkouts))
    }

    /**
     * Imports a plan. With [mode] UPDATE (default) a plan with the same name is updated in place:
     * same id, active state kept, and sessions that still exist keep their id (so done/skipped
     * marks stay); an unchanged file changes nothing. COPY adds a new plan, as before, and makes it
     * active. [routineModes] does the same per routine name.
     */
    suspend fun importPlan(
        d: PlanTransfer.PlanDraft,
        mode: dev.gritmark.workout.data.ImportMode = dev.gritmark.workout.data.ImportMode.UPDATE,
        routineModes: Map<String, dev.gritmark.workout.data.ImportMode> = emptyMap(),
    ): ImportResult {
        val routineResult = if (d.routines.isNotEmpty()) workouts.importRoutines(d.routines, routineModes) else null
        val routines = workouts.observeRoutines().first()
        // The file's own routines first, then the newest routine with that name.
        val byName = routines.sortedBy { it.id }.associate { PlanTransfer.key(it.name) to it.id } +
            routineResult?.ids.orEmpty().mapKeys { PlanTransfer.key(it.key) }
        val unresolved = mutableListOf<String>()
        if (d.runWorkouts.isNotEmpty()) runWorkouts.import(d.runWorkouts)
        val runByName = runWorkouts.all().associateBy { PlanTransfer.key(it.name) }
        val old = if (mode == dev.gritmark.workout.data.ImportMode.UPDATE) existingPlan(d.name) else null
        val oldSigs = old?.let { storedSigs(it.id) }
        // Unchanged only if the file's routines also stayed put (a routine imported as a copy re-links sessions).
        if (old != null && (routineResult?.routines ?: 0) == 0 && PlanDiff.changes(old, oldSigs!!, d, d.sessions.map(PlanDiff::ofDraft)).isEmpty()) {
            return ImportResult(old.id, d.sessions.size, routineResult?.routines ?: 0, emptyList(), dev.gritmark.workout.data.ImportStatus.UNCHANGED, routineResult?.updated ?: 0)
        }
        return db.withTransaction {
            val planId = if (old != null) {
                dao.updatePlan(old.copy(name = d.name, startDate = d.start, weeks = d.weeks, notes = d.notes))
                old.id
            } else dao.insertPlan(TrainingPlan(name = d.name, startDate = d.start, weeks = d.weeks, notes = d.notes)).also { dao.activateOnly(it) }
            val fresh = d.sessions.mapIndexed { i, s ->
                val rid = s.routine?.let { n -> byName[PlanTransfer.key(n)] ?: null.also { unresolved += n } }
                PlanSession(
                    planId = planId, week = s.week, weekday = s.weekday, kind = s.kind, routineId = rid,
                    runWorkoutId = s.workout?.let { n -> runByName[PlanTransfer.key(n)]?.id ?: null.also { unresolved += n } },
                    title = s.title.ifBlank { s.routine.orEmpty() }, description = s.description, sortOrder = i,
                    targetSeconds = s.seconds, targetMeters = s.meters,
                )
            }
            if (old == null) dao.insertSessions(fresh) else reconcile(planId, fresh)
            ImportResult(
                planId, d.sessions.size, routineResult?.routines ?: 0, unresolved.distinct(),
                if (old == null) dev.gritmark.workout.data.ImportStatus.NEW else dev.gritmark.workout.data.ImportStatus.UPDATE, routineResult?.updated ?: 0,
            )
        }
    }

    /**
     * Replaces a plan's sessions with [fresh], reusing stored session ids where the same session
     * (same weeks, day, kind and routine/run) or at least the same slot (weeks, day, kind) still
     * exists, so their done/skipped marks are kept. Others are removed with their marks.
     */
    private suspend fun reconcile(planId: Long, fresh: List<PlanSession>) {
        val old = dao.sessions(planId).toMutableList()
        val placed = arrayOfNulls<PlanSession>(fresh.size)
        fun take(i: Int, match: (PlanSession) -> Boolean) {
            if (placed[i] != null) return
            val j = old.indexOfFirst(match)
            if (j >= 0) placed[i] = fresh[i].copy(id = old.removeAt(j).id)
        }
        fresh.indices.forEach { i ->
            val n = fresh[i]
            take(i) { it.week == n.week && it.weekday == n.weekday && it.kind == n.kind && it.routineId == n.routineId && it.runWorkoutId == n.runWorkoutId && it.title == n.title }
        }
        fresh.indices.forEach { i -> val n = fresh[i]; take(i) { it.week == n.week && it.weekday == n.weekday && it.kind == n.kind } }
        old.forEach { dao.deleteSession(it) }
        placed.forEachIndexed { i, s -> if (s != null) dao.updateSession(s) else dao.insertSession(fresh[i]) }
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
