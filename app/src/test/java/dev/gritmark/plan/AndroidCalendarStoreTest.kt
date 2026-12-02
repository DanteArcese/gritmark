package dev.gritmark.plan

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.plan.calendar.AndroidCalendarStore
import dev.gritmark.plan.calendar.CalendarPrefs
import dev.gritmark.plan.calendar.PlanEvents
import dev.gritmark.plan.data.PlanSession
import dev.gritmark.plan.data.SessionKind
import dev.gritmark.plan.data.TrainingPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

/**
 * The real CalendarContract queries against a stand-in calendar provider. Covers sync adapters
 * (Google's) that drop CUSTOM_APP_PACKAGE / CUSTOM_APP_URI after syncing: Gritmark's events must
 * still be found, updated and deleted through the link in their description, and nobody else's.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidCalendarStoreTest {
    class FakeCalendarProvider : ContentProvider() {
        lateinit var db: SQLiteDatabase
        override fun onCreate(): Boolean {
            db = SQLiteDatabase.create(null)
            db.execSQL("CREATE TABLE events (_id INTEGER PRIMARY KEY AUTOINCREMENT, calendar_id INTEGER, title TEXT, description TEXT, dtstart INTEGER, dtend INTEGER, eventTimezone TEXT, availability INTEGER, hasAlarm INTEGER, customAppPackage TEXT, customAppUri TEXT, deleted INTEGER NOT NULL DEFAULT 0)")
            db.execSQL("CREATE TABLE calendars (_id INTEGER PRIMARY KEY AUTOINCREMENT, calendar_displayName TEXT, account_name TEXT, account_type TEXT, calendar_color INTEGER, calendar_access_level INTEGER, visible INTEGER, sync_events INTEGER, name TEXT, ownerAccount TEXT, calendar_timezone TEXT)")
            return true
        }
        private fun table(uri: Uri) = uri.pathSegments.first()
        override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor = db.query(table(uri), p, s, a, null, null, o)
        override fun insert(uri: Uri, v: ContentValues?): Uri = ContentUris.withAppendedId(uri, db.insert(table(uri), null, v))
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = db.update(table(uri), v, s, a)
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = db.delete(table(uri), s, a)
        override fun getType(uri: Uri): String? = null
    }

    private lateinit var provider: FakeCalendarProvider
    private lateinit var store: AndroidCalendarStore
    private val zone = ZoneId.of("UTC")
    private val plan = TrainingPlan(id = 1, name = "Base", startDate = LocalDate.of(2027, 1, 4), weeks = 1)
    private val events = PlanEvents.generate(
        plan, listOf(PlanSession(id = 7, planId = 1, weekday = 1, kind = SessionKind.RUN, title = "Easy"), PlanSession(id = 8, planId = 1, weekday = 3, kind = SessionKind.RUN, title = "Hills")),
        CalendarPrefs(), LocalDate.of(2027, 1, 1),
    )

    @Before fun setUp() {
        provider = Robolectric.setupContentProvider(FakeCalendarProvider::class.java, "com.android.calendar")
        store = AndroidCalendarStore(ApplicationProvider.getApplicationContext<Context>())
        provider.db.execSQL("INSERT INTO events (calendar_id, title, description) VALUES (3, 'Dentist', 'Bring card')")
    }

    @Test fun findsUpdatesAndDeletesItsEventsEvenWithoutTheAppMarker() {
        val a = store.insert(3, events[0], zone)!!
        val b = store.insert(3, events[1], zone)!!
        assertEquals(setOf(events[0].key, events[1].key), store.ours().map { it.key }.toSet())
        // Google's sync adapter drops the custom app columns; the description link remains.
        provider.db.execSQL("UPDATE events SET customAppPackage = NULL, customAppUri = NULL")
        assertEquals(setOf(a to events[0].key, b to events[1].key), store.ours().map { it.eventId to it.key }.toSet())
        assertTrue(store.update(a, 3, events[0].copy(title = "Easy run"), zone))
        assertTrue(store.delete(b))
        assertEquals(listOf(a), store.ours().map { it.eventId })
        // Someone else's event is never touched.
        val dentist = 1L
        assertFalse(store.delete(dentist))
        assertFalse(store.update(dentist, 3, events[0], zone))
        provider.db.rawQuery("SELECT title FROM events WHERE _id = 1", null).use { it.moveToFirst(); assertEquals("Dentist", it.getString(0)) }
        // Rows already deleted (waiting to sync) aren't listed.
        provider.db.execSQL("UPDATE events SET deleted = 1 WHERE _id = $a")
        assertTrue(store.ours().isEmpty())
    }

    @Test fun keyFromDescription() {
        assertEquals(events[0].key, PlanEvents.keyIn(events[0].description))
        assertEquals(events[0].key, PlanEvents.keyIn("edited by hand\n\n" + events[0].description + "\nmore"))
        assertEquals(null, PlanEvents.keyIn("gritmark://plan/session/7 without the marker"))
    }
}
