package dev.gritmark.plan.calendar

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * A calendar event Gritmark wrote (#31): which planned session/date ([key]) it shows, its id in
 * the phone's calendar provider and a hash of what was written. Device-specific, so backups
 * leave this table empty.
 */
@Entity(tableName = "calendar_events")
data class CalendarEventLink(
    @PrimaryKey val eventId: Long,
    val key: String,
    val calendarId: Long,
    val hash: String,
)

@Dao
interface CalendarEventDao {
    @Query("SELECT * FROM calendar_events") suspend fun all(): List<CalendarEventLink>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(l: List<CalendarEventLink>)
    @Query("DELETE FROM calendar_events WHERE eventId IN (:ids)") suspend fun delete(ids: List<Long>)
    @Query("DELETE FROM calendar_events") suspend fun clear()
}
