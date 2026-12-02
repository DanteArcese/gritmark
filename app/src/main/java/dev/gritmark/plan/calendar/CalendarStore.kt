package dev.gritmark.plan.calendar

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

data class DeviceCalendar(
    val id: Long,
    val name: String,
    val account: String,
    val accountType: String,
    val color: Int,
    /** CalendarContract access level; below CAL_ACCESS_CONTRIBUTOR events can't be added. */
    val accessLevel: Int = CalendarContract.Calendars.CAL_ACCESS_OWNER,
    /** Shown in calendar apps (unticked calendars are still writable). */
    val visible: Boolean = true,
    /** Synced with its account; off means events stay on this phone. */
    val synced: Boolean = true,
) {
    val isLocal get() = accountType == CalendarContract.ACCOUNT_TYPE_LOCAL
    val writable get() = accessLevel >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
    /** Google names an account's main calendar after the address. */
    val isPrimary get() = !isLocal && name.equals(account, ignoreCase = true)
}

/** The phone's calendars, as far as plan sync needs them. Faked in tests. */
interface CalendarStore {
    /** Every calendar on the phone, writable or not (see [DeviceCalendar.writable]). */
    fun calendars(): List<DeviceCalendar>
    /** Every live event carrying Gritmark's marker, in any calendar (hash unknown: ""). */
    fun ours(): List<KnownEvent>
    fun insert(calendarId: Long, e: PlanEvent, zone: ZoneId): Long?
    /** Rewrites an event, only if it carries Gritmark's marker. */
    fun update(eventId: Long, calendarId: Long, e: PlanEvent, zone: ZoneId): Boolean
    /** Deletes an event, only if it carries Gritmark's marker. */
    fun delete(eventId: Long): Boolean
    /** A calendar on this phone only (not synced to any account), named "Gritmark". */
    fun createLocalCalendar(): Long?
}

/**
 * [CalendarStore] over Android's CalendarContract provider. Events written to a Google account's
 * calendar are synced to Google Calendar by Android, not by Gritmark. Gritmark's events are marked
 * with its package name and a gritmark:// link in CUSTOM_APP_PACKAGE / CUSTOM_APP_URI; updates and
 * deletes always require that marker, so other events are never touched.
 */
@Singleton
class AndroidCalendarStore @Inject constructor(@ApplicationContext private val context: Context) : CalendarStore {
    private val resolver get() = context.contentResolver
    private val pkg get() = context.packageName

    override fun calendars(): List<DeviceCalendar> {
        val cols = arrayOf(
            Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE, Calendars.CALENDAR_COLOR,
            Calendars.CALENDAR_ACCESS_LEVEL, Calendars.VISIBLE, Calendars.SYNC_EVENTS,
        )
        // No filter: the picker shows unusable calendars too, with the reason, so nothing just goes missing.
        return resolver.query(Calendars.CONTENT_URI, cols, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) add(
                    DeviceCalendar(
                        c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getInt(4),
                        accessLevel = c.getInt(5), visible = c.getInt(6) != 0, synced = c.isNull(7) || c.getInt(7) != 0,
                    ),
                )
            }
        }.orEmpty().sortedWith(compareBy({ !it.writable }, { it.account.lowercase() }, { !it.isPrimary }, { it.name.lowercase() }))
    }

    /** Gritmark's events: marked with its package, or (when a sync adapter dropped that) with its link in the description. */
    private val ours = "(${Events.CUSTOM_APP_PACKAGE} = ? OR ${Events.DESCRIPTION} LIKE ?)"
    private fun oursArgs() = arrayOf(pkg, "%" + PlanEvents.DESCRIPTION_MARK + "%")

    override fun ours(): List<KnownEvent> {
        val cols = arrayOf(Events._ID, Events.CALENDAR_ID, Events.CUSTOM_APP_URI, Events.DESCRIPTION)
        return resolver.query(Events.CONTENT_URI, cols, "$ours AND ${Events.DELETED} = 0", oursArgs(), null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val key = PlanEvents.keyFrom(c.getString(2)) ?: PlanEvents.keyIn(c.getString(3)) ?: continue
                    add(KnownEvent(key, c.getLong(0), c.getLong(1), ""))
                }
            }
        }.orEmpty()
    }

    private fun values(calendarId: Long, e: PlanEvent, zone: ZoneId) = ContentValues().apply {
        put(Events.CALENDAR_ID, calendarId)
        put(Events.TITLE, e.title)
        put(Events.DESCRIPTION, e.description)
        put(Events.DTSTART, e.start.atZone(zone).toInstant().toEpochMilli())
        put(Events.DTEND, e.end.atZone(zone).toInstant().toEpochMilli())
        put(Events.EVENT_TIMEZONE, zone.id)
        put(Events.AVAILABILITY, Events.AVAILABILITY_BUSY)
        put(Events.HAS_ALARM, 0)
        put(Events.CUSTOM_APP_PACKAGE, pkg)
        put(Events.CUSTOM_APP_URI, e.uri)
    }

    override fun insert(calendarId: Long, e: PlanEvent, zone: ZoneId): Long? =
        resolver.insert(Events.CONTENT_URI, values(calendarId, e, zone))?.lastPathSegment?.toLongOrNull()

    private val ourEvent get() = "${Events._ID} = ? AND $ours"

    override fun update(eventId: Long, calendarId: Long, e: PlanEvent, zone: ZoneId): Boolean =
        resolver.update(Events.CONTENT_URI, values(calendarId, e, zone), ourEvent, arrayOf(eventId.toString()) + oursArgs()) > 0

    override fun delete(eventId: Long): Boolean =
        resolver.delete(Events.CONTENT_URI, ourEvent, arrayOf(eventId.toString()) + oursArgs()) > 0

    override fun createLocalCalendar(): Long? {
        val account = "Gritmark"
        val uri: Uri = Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(Calendars.ACCOUNT_NAME, account)
            .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        val v = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, account)
            put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, "gritmark")
            put(Calendars.CALENDAR_DISPLAY_NAME, "Gritmark")
            put(Calendars.CALENDAR_COLOR, 0xFF2E7D32.toInt())
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
            put(Calendars.OWNER_ACCOUNT, account)
            put(Calendars.VISIBLE, 1)
            put(Calendars.SYNC_EVENTS, 1)
            put(Calendars.CALENDAR_TIME_ZONE, ZoneId.systemDefault().id)
        }
        return runCatching { resolver.insert(uri, v)?.lastPathSegment?.toLongOrNull() }.getOrNull()
    }
}
