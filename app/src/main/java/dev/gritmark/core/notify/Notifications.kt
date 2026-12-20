package dev.gritmark.core.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager

object Channels {
    const val REST_RUNNING = "rest_running"
    const val REST_DONE = "rest_done"
    const val RECORDING = "recording"
    const val UPDATES = "updates"
    const val BACKUPS = "backups"

    fun create(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(REST_RUNNING, "Rest timer", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Countdown while you rest between sets"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(REST_DONE, "Rest finished", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Alert when rest is over"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400)
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
                )
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(RECORDING, "Activity recording", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while a run or ride is being recorded"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(UPDATES, "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "New Gritmark versions from GitHub"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(BACKUPS, "Backups", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When an automatic backup fails"
            }
        )
        // One channel per reminder type so each can be silenced in Android settings.
        dev.gritmark.core.remind.ReminderType.entries.forEach { t ->
            nm.createNotificationChannel(
                NotificationChannel(t.channel, t.channelName, NotificationManager.IMPORTANCE_DEFAULT).apply { description = t.description }
            )
        }
    }
}
