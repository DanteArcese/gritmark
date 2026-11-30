package dev.gritmark.core.remind

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import dev.gritmark.MainActivity
import dev.gritmark.R
import dev.gritmark.core.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Fires a reminder (unless it's already done) and arms the next one; re-arms all after boot. */
@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var scheduler: ReminderScheduler
    @Inject lateinit var checker: ReminderChecker

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch {
            try {
                val r = settings.settings.first().reminders
                if (intent.action == ACTION_FIRE) {
                    val t = intent.getStringExtra(EXTRA_TYPE)?.let { runCatching { ReminderType.valueOf(it) }.getOrNull() }
                    if (t != null) {
                        if (r.of(t).enabled) checker.check(t)?.let { show(context, t, it) }
                        scheduler.schedule(t, r)
                    }
                } else scheduler.scheduleAll(r) // boot, update, time or zone change
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "dev.gritmark.remind.FIRE"
        const val EXTRA_TYPE = "type"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        fun show(context: Context, t: ReminderType, m: ReminderMessage) {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val open = PendingIntent.getActivity(
                context, t.notificationId,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(MainActivity.EXTRA_LINK, m.link.name)
                    .putExtra(MainActivity.EXTRA_SESSION, m.sessionId ?: 0L),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(context, t.channel)
                .setSmallIcon(R.drawable.ic_stat_gritmark)
                .setContentTitle(m.title)
                .setContentText(m.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(m.text))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            @Suppress("MissingPermission") // checked above
            NotificationManagerCompat.from(context).notify(t.notificationId, n)
        }
    }
}
