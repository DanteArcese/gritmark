package dev.gritmark.plan

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.workout.RunWorkoutRepository
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.plan.calendar.CalendarPrefs
import dev.gritmark.plan.calendar.CalendarPrefsStore
import dev.gritmark.plan.calendar.CalendarStore
import dev.gritmark.plan.calendar.CalendarSync
import dev.gritmark.plan.calendar.DeviceCalendar
import dev.gritmark.plan.calendar.KnownEvent
import dev.gritmark.plan.calendar.PlanEvent
import dev.gritmark.plan.calendar.PlanEvents
import dev.gritmark.plan.data.MarkStatus
import dev.gritmark.plan.data.PlanRepository
import dev.gritmark.plan.data.PlanSession
import dev.gritmark.plan.data.SessionKind
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.ZoneId

/** Issue #31: the sync engine against an in-memory calendar provider. */
@RunWith(RobolectricTestRunner::class)
class CalendarSyncTest {
    /** Events by id: (calendar, Gritmark marker uri or null for someone else's event, title). */
    private class FakeStore : CalendarStore {
        data class Ev(val calendarId: Long, val uri: String?, val title: String)
        val events = LinkedHashMap<Long, Ev>()
        var next = 100L
        var cals = listOf(DeviceCalendar(3, "Personal", "me@example.com", "com.google", 0), DeviceCalendar(4, "Gritmark", "Gritmark", "LOCAL", 0),
            DeviceCalendar(5, "Holidays", "me@example.com", "com.google", 0, accessLevel = 200))
        override fun calendars() = cals
        override fun ours() = events.filter { it.value.uri != null }.mapNotNull { (id, e) -> PlanEvents.keyFrom(e.uri)?.let { KnownEvent(it, id, e.calendarId, "") } }
        override fun insert(calendarId: Long, e: PlanEvent, zone: ZoneId): Long { val id = next++; events[id] = Ev(calendarId, e.uri, e.title); return id }
        override fun update(eventId: Long, calendarId: Long, e: PlanEvent, zone: ZoneId): Boolean {
            if (events[eventId]?.uri == null) return false
            events[eventId] = Ev(calendarId, e.uri, e.title); return true
        }
        override fun delete(eventId: Long): Boolean = if (events[eventId]?.uri == null) false else events.remove(eventId) != null
        override fun createLocalCalendar(): Long? = 4
    }

    private lateinit var db: GritmarkDatabase
    private lateinit var plans: PlanRepository
    private lateinit var prefs: CalendarPrefsStore
    private lateinit var sync: CalendarSync
    private val store = FakeStore()

    @Before fun setUp() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        val hc = HealthConnectManager(ctx)
        val settings = SettingsRepository(ctx).also { it.setUnitSystem(UnitSystem.METRIC) }
        val workouts = WorkoutRepository(db, hc, settings)
        val acts = ActivityRepository(db, hc)
        val runs = RunWorkoutRepository(db, acts, settings)
        plans = PlanRepository(db, workouts, acts, runs, settings)
        prefs = CalendarPrefsStore(ctx).also { it.update { CalendarPrefs(enabled = true, calendarId = 3) } }
        sync = CalendarSync(ctx, store, prefs, plans, workouts, runs, settings, db)
        store.events[1] = FakeStore.Ev(3, null, "Dentist")
    }
    @After fun tearDown() = db.close()

    private suspend fun plan(start: LocalDate, weeks: Int = 2): Pair<Long, PlanSession> {
        val id = plans.createPlan("Base", start, weeks)
        plans.saveSession(PlanSession(planId = id, weekday = 1, kind = SessionKind.RUN, title = "Easy run"))
        val s = PlanSession(planId = id, weekday = 3, kind = SessionKind.RUN, title = "Intervals")
        return id to s.copy(id = plans.saveSession(s))
    }
    private fun gritmark() = store.events.filterValues { it.uri != null }

    @Test fun syncIsIdempotentAndLeavesOtherEventsAlone() = runBlocking {
        val (id, intervals) = plan(LocalDate.now().plusDays(1))
        assertEquals("Updated 4 events", sync.sync()!!.message)
        assertEquals("Up to date", sync.sync()!!.message)
        assertEquals(4, gritmark().size)
        assertEquals(4, db.calendarEventDao().all().size)

        // Skipping a session takes it off; renaming updates in place.
        val date = PlanEvents.generate(plans.plan(id)!!, listOf(intervals), CalendarPrefs(), LocalDate.now()).first().date
        plans.mark(intervals.id, date, MarkStatus.SKIPPED)
        plans.saveSession(intervals.copy(title = "Hills"))
        sync.sync()
        assertEquals(3, gritmark().size)
        assertTrue(gritmark().values.any { it.title == "Hills" })

        // Forgetting the mapping (e.g. after a restore) doesn't duplicate: events are found by marker.
        db.calendarEventDao().clear()
        sync.sync()
        assertEquals(3, gritmark().size)

        // No active plan: Gritmark's events go, the dentist stays.
        plans.setActive(id, false)
        sync.sync()
        assertEquals(0, gritmark().size)
        assertEquals("Dentist", store.events[1]!!.title)
    }

    @Test fun switchingCalendarsMovesEvents() = runBlocking {
        plan(LocalDate.now().plusDays(1))
        sync.sync()
        prefs.update { it.copy(calendarId = 4) }
        sync.sync()
        assertTrue(gritmark().values.all { it.calendarId == 4L })
        assertEquals(4, gritmark().size)
        // A view-only calendar is never written to.
        prefs.update { it.copy(calendarId = 5) }
        assertTrue(!sync.sync()!!.ok)
        assertTrue(gritmark().values.none { it.calendarId == 5L })
        // A calendar that has gone away is reported, nothing is written.
        prefs.update { it.copy(calendarId = 9) }
        assertTrue(!sync.sync()!!.ok)
        assertEquals(4, gritmark().size)
    }

    @Test fun turningOffRemovesUpcomingOnlyAndOffMeansNoSync() = runBlocking {
        plan(LocalDate.now().minusWeeks(1), weeks = 3)
        sync.sync()
        val before = gritmark().size
        prefs.update { it.copy(enabled = false) }
        assertNull(sync.sync())
        val removed = sync.remove(LocalDate.now())
        val left = gritmark().values.mapNotNull { PlanEvents.keyFrom(it.uri)?.substringAfter('@')?.let(LocalDate::parse) }
        assertEquals(before, removed + left.size)
        assertTrue(left.isNotEmpty() && left.all { it.isBefore(LocalDate.now()) })
        assertEquals(left.size, sync.remove(null))
        assertEquals(mapOf(1L to FakeStore.Ev(3, null, "Dentist")), store.events)
    }

    @Test fun icsUsesThePlan() = runBlocking {
        val (id, _) = plan(LocalDate.of(2027, 1, 4))
        val ics = sync.ics(id)!!
        assertEquals(4, Regex("BEGIN:VEVENT").findAll(ics).count())
        assertTrue(ics.contains("SUMMARY:Intervals"))
    }
}
