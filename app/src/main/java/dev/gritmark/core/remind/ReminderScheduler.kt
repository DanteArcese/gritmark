package dev.gritmark.core.remind

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One alarm per reminder type, always for its next occurrence. Alarms are allowed while idle
 * (Doze) and exact where Android permits; the receiver re-arms them after each firing, after a
 * reboot, an app update or a clock/time-zone change.
 */
@Singleton
class ReminderScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    private val am get() = context.getSystemService(AlarmManager::class.java)

    fun scheduleAll(r: Reminders, now: ZonedDateTime = ZonedDateTime.now()) = ReminderType.entries.forEach { schedule(it, r, now) }

    fun schedule(t: ReminderType, r: Reminders, now: ZonedDateTime = ZonedDateTime.now()) {
        val at = ReminderMath.next(r.of(t), now)
        if (at == null) { am.cancel(intent(t)); return }
        val ms = at.toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, intent(t))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, intent(t))
    }

    private fun intent(t: ReminderType): PendingIntent = PendingIntent.getBroadcast(
        context, t.notificationId,
        Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_FIRE).putExtra(ReminderReceiver.EXTRA_TYPE, t.name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
