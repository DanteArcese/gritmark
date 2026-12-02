package dev.gritmark.plan.calendar

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.gritmark.activity.workout.RunWorkoutRepository
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.plan.data.PlanRepository
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

// Separate from the settings file, which goes into backups: calendar ids belong to this phone.
private val Context.calendarStore: DataStore<Preferences> by preferencesDataStore(name = "calendar_sync")

@Singleton
class CalendarPrefsStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val key = stringPreferencesKey("prefs")
    val prefs: Flow<CalendarPrefs> = context.calendarStore.data.map { CalendarPrefs.decode(it[key]) }
    suspend fun update(f: (CalendarPrefs) -> CalendarPrefs) { context.calendarStore.edit { it[key] = CalendarPrefs.encode(f(CalendarPrefs.decode(it[key]))) } }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class CalendarModule {
    @Binds abstract fun store(s: AndroidCalendarStore): CalendarStore
}

/** Result of the last sync, for Settings. */
data class SyncResult(val ok: Boolean, val message: String, val at: Long = System.currentTimeMillis())

/**
 * Writes the active plan to the chosen device calendar (#31) and keeps it in step: every change to
 * the plan, its sessions, marks or routines re-runs [sync], which only inserts, updates or deletes
 * what differs. Only events Gritmark wrote (tracked ids that still carry its marker) are touched.
 */
@Singleton
class CalendarSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: CalendarStore,
    private val prefsStore: CalendarPrefsStore,
    private val plans: PlanRepository,
    private val workouts: WorkoutRepository,
    private val runWorkouts: RunWorkoutRepository,
    private val settings: SettingsRepository,
    db: GritmarkDatabase,
) {
    private val dao = db.calendarEventDao()
    private val lock = Mutex()
    val lastResult = MutableStateFlow<SyncResult?>(null)

    fun hasPermission() = PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    /** Everything a sync depends on; a new value means "sync again". */
    fun source(): Flow<Any?> = combine(
        prefsStore.prefs, plans.observeActiveSnapshot(), workouts.observeRoutines(), runWorkouts.observeAll(),
        settings.settings.map { it.unitSystem },
    ) { a, b, c, d, e -> listOf(a, b, c, d, e) }

    fun calendars(): List<DeviceCalendar> = if (hasPermission()) runCatching { store.calendars() }.getOrDefault(emptyList()) else emptyList()

    suspend fun createLocalCalendar(): Long? = withContext(Dispatchers.IO) { if (hasPermission()) store.createLocalCalendar() else null }

    /** The events the active plan (or plan [planId]) should have right now; also used by the .ics export. */
    suspend fun wanted(prefs: CalendarPrefs, planId: Long? = null): List<PlanEvent> {
        val s = plans.observeSnapshot(planId).first() ?: return emptyList()
        val units = settings.settings.first().unitSystem
        val routineIds = s.sessions.mapNotNull { it.routineId }.distinct()
        val lines = routineIds.associateWith { id ->
            workouts.routineItemsFull(id).map { it.exercise.name + " · " + setsText(it.item.targetSets, it.item.targetRepsMin, it.item.targetRepsMax) }
        }
        val zones = runCatching { runWorkouts.zones() }.getOrDefault(emptyList())
        val runIds = s.sessions.mapNotNull { it.runWorkoutId }.toSet()
        val runs = runWorkouts.all().filter { it.id in runIds }.mapNotNull { w ->
            w.def()?.let { d -> w.id to RunInfos.of(d, dev.gritmark.activity.workout.StepEngine.resolveDef(d, zones), units) }
        }.toMap()
        return PlanEvents.generate(s.plan, s.sessions, prefs, LocalDate.now(), s.marks, s.completed, s.routineNames, lines, runs)
    }

    /** Brings the calendar in line with the active plan. Does nothing while sync is off. */
    suspend fun sync(): SyncResult? = lock.withLock {
        withContext(Dispatchers.IO) {
            val prefs = prefsStore.prefs.first()
            if (!prefs.active) return@withContext null
            if (!hasPermission()) return@withContext SyncResult(false, "Calendar permission is off").also { lastResult.value = it }
            runCatching {
                if (store.calendars().none { it.id == prefs.calendarId && it.writable }) return@runCatching SyncResult(false, "The chosen calendar is gone. Pick another one.")
                val zone = ZoneId.systemDefault()
                val ops = CalendarSyncPlan.plan(wanted(prefs), known(), prefs.calendarId, zone.id)
                apply(ops, prefs.calendarId, zone)
                SyncResult(true, if (ops.changes == 0) "Up to date" else "Updated ${ops.changes} event${if (ops.changes == 1) "" else "s"}")
            }.getOrElse { SyncResult(false, "Sync failed: ${it.message ?: it.javaClass.simpleName}") }.also { lastResult.value = it }
        }
    }

    /**
     * Removes Gritmark's events: from [from] on (turning sync off keeps the past), or all of them.
     * Returns how many were deleted.
     */
    suspend fun remove(from: LocalDate?): Int = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!hasPermission()) return@withContext 0
            val known = known()
            val gone = known.filter { k -> from == null || k.key.substringAfter('@').let { d -> runCatching { !LocalDate.parse(d).isBefore(from) }.getOrDefault(true) } }
            var n = 0
            gone.forEach { if (store.delete(it.eventId)) n++ }
            dao.clear()
            n
        }
    }

    /** Gritmark's events as the calendar has them now, with the hash remembered for each. */
    private suspend fun known(): List<KnownEvent> {
        val tracked = dao.all().associateBy { it.eventId }
        val found = store.ours()
        // Rows whose event was deleted in the calendar app are forgotten.
        val live = found.map { it.eventId }.toSet()
        tracked.keys.filter { it !in live }.takeIf { it.isNotEmpty() }?.let { dao.delete(it) }
        return found.map { f -> tracked[f.eventId]?.takeIf { it.key == f.key }?.let { f.copy(hash = it.hash) } ?: f }
    }

    private suspend fun apply(ops: SyncOps, calendarId: Long, zone: ZoneId) {
        val zoneId = zone.id
        val rows = ArrayList<CalendarEventLink>()
        ops.delete.forEach { store.delete(it) }
        if (ops.delete.isNotEmpty()) dao.delete(ops.delete)
        ops.update.forEach { (id, e) ->
            if (store.update(id, calendarId, e, zone)) rows += CalendarEventLink(id, e.key, calendarId, e.hash(calendarId, zoneId))
            else store.insert(calendarId, e, zone)?.let { rows += CalendarEventLink(it, e.key, calendarId, e.hash(calendarId, zoneId)) }
        }
        ops.insert.forEach { e -> store.insert(calendarId, e, zone)?.let { rows += CalendarEventLink(it, e.key, calendarId, e.hash(calendarId, zoneId)) } }
        ops.keep.forEach { (id, e) -> rows += CalendarEventLink(id, e.key, calendarId, e.hash(calendarId, zoneId)) }
        if (rows.isNotEmpty()) dao.upsert(rows)
    }

    /** The plan as an iCalendar file, using the calendar times from settings (no permission needed). */
    suspend fun ics(planId: Long): String? = withContext(Dispatchers.IO) {
        val plan = plans.plan(planId) ?: return@withContext null
        PlanIcs.build(plan.name, wanted(prefsStore.prefs.first(), planId), ZoneId.systemDefault())
    }

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        fun setsText(sets: Int, min: Int, max: Int) = "$sets × " + if (min == max || max <= 0) "$min" else "$min–$max"
    }
}
