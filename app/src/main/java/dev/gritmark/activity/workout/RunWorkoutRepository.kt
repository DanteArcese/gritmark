package dev.gritmark.activity.workout

import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.data.BestEffortRow
import dev.gritmark.activity.goal.PaceRange
import dev.gritmark.activity.goal.RunningMath
import dev.gritmark.activity.goal.runningGoal
import dev.gritmark.activity.track.BestEffortDistance
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RunWorkoutRepository @Inject constructor(
    db: GritmarkDatabase,
    private val activities: ActivityRepository,
    private val settings: SettingsRepository,
) {
    private val dao = db.runWorkoutDao()

    fun observeAll() = dao.observeAll()
    suspend fun all() = dao.all()
    suspend fun get(id: Long) = dao.get(id)
    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun save(id: Long, def: RunWorkoutDef): Long {
        val name = def.name.ifBlank { "Run workout" }
        val w = RunWorkout(id, name, RunWorkoutCodec.encode(def.copy(name = name)), System.currentTimeMillis())
        return if (id > 0) { dao.update(w); id } else dao.insert(w)
    }

    /** New / Update / Unchanged per workout, for the import previews (#16). */
    suspend fun preview(defs: List<RunWorkoutDef>): List<dev.gritmark.workout.data.ItemPreview> {
        val existing = dao.all().associateBy { it.name.lowercase() }
        return defs.map { d ->
            val old = existing[d.name.lowercase()]?.def()
            val status = when {
                old == null -> dev.gritmark.workout.data.ImportStatus.NEW
                old.copy(name = d.name) == d -> dev.gritmark.workout.data.ImportStatus.UNCHANGED
                else -> dev.gritmark.workout.data.ImportStatus.UPDATE
            }
            val changes = if (status == dev.gritmark.workout.data.ImportStatus.UPDATE && old != null) buildList {
                val a = StepEngine.flatten(old); val b = StepEngine.flatten(d)
                if (a.size != b.size) add("${a.size} → ${b.size} steps")
                else if (a.map { it.length } != b.map { it.length }) add("step lengths")
                if (a.map { it.pace } != b.map { it.pace }) add("pace targets")
                if (old.notes != d.notes) add("notes")
                if (isEmpty()) add("steps")
            } else emptyList()
            dev.gritmark.workout.data.ItemPreview(d.name, status, changes)
        }
    }

    /** Adds every parsed workout; same-named ones are replaced. Returns how many were saved. */
    suspend fun import(defs: List<RunWorkoutDef>): Int {
        val existing = dao.all().associateBy { it.name.lowercase() }
        defs.forEach { save(existing[it.name.lowercase()]?.id ?: 0, it) }
        return defs.size
    }

    suspend fun export(ids: Collection<Long>?, metric: Boolean): String =
        RunWorkoutTransfer.export(dao.all().filter { ids == null || it.id in ids }.mapNotNull { it.def() }, metric)

    /**
     * Training paces from your 5K estimate (last 90 days, else all time, else your running goal).
     * Empty when there's nothing to go on; zone targets are then dropped.
     */
    suspend fun zones(): List<PaceRange> {
        fun map(rows: List<BestEffortRow>) =
            rows.mapNotNull { r -> runCatching { BestEffortDistance.valueOf(r.distanceKey) }.getOrNull()?.let { it to r.seconds } }.toMap()
        val recent = map(activities.observeBestEffortsSince(System.currentTimeMillis() - 90L * 86_400_000).first())
        val bests = recent.ifEmpty { map(activities.observeBestEfforts().first()) }
        val fiveK = RunningMath.estimate(BestEffortDistance.K5, bests)?.first
            ?: settings.settings.first().runningGoal()?.let { RunningMath.riegel(it.targetSeconds.toDouble(), it.distance.meters, 5000.0) }
        return fiveK?.let { RunningMath.zones(it) }.orEmpty()
    }

    /** The workout as it will be run: zone names replaced by pace ranges. */
    suspend fun prepare(def: RunWorkoutDef): RunWorkoutDef = StepEngine.resolveDef(def, zones())
}
