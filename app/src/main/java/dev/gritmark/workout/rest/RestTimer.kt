package dev.gritmark.workout.rest

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.gritmark.MainActivity
import dev.gritmark.R
import dev.gritmark.core.notify.Channels
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class RestState(val endsAt: Long, val totalSeconds: Int)

/**
 * Rest countdown. The end is an exact alarm, so it fires with the screen off or the app killed;
 * a low-priority notification shows the live countdown meanwhile.
 */
@Singleton
class RestTimer @Inject constructor(@ApplicationContext private val context: Context) {
    private val _state = MutableStateFlow<RestState?>(null)
    val state: StateFlow<RestState?> = _state

    fun start(seconds: Int, now: Long = System.currentTimeMillis()) {
        if (seconds <= 0) return cancel()
        val s = RestState(now + seconds * 1000L, seconds)
        _state.value = s
        schedule(s.endsAt)
        showCountdown(s.endsAt)
    }

    fun adjust(deltaSeconds: Int, now: Long = System.currentTimeMillis()) {
        val cur = _state.value ?: return
        val end = cur.endsAt + deltaSeconds * 1000L
        if (end <= now) return cancel()
        start(((end - now) / 1000).toInt(), now)
    }

    fun cancel() {
        _state.value = null
        alarmManager().cancel(alarmIntent())
        NotificationManagerCompat.from(context).cancel(NOTIF_COUNTDOWN)
    }

    internal fun onFinished() {
        _state.value = null
        NotificationManagerCompat.from(context).cancel(NOTIF_COUNTDOWN)
    }

    private fun alarmManager() = context.getSystemService(AlarmManager::class.java)

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, RestDoneReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun schedule(at: Long) {
        val am = alarmManager()
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent())
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent())
    }

    @SuppressLint("MissingPermission") // guarded by canNotify()
    private fun showCountdown(endsAt: Long) {
        if (!canNotify(context)) return
        val n = NotificationCompat.Builder(context, Channels.REST_RUNNING)
            .setSmallIcon(R.drawable.ic_stat_gritmark)
            .setContentTitle("Resting")
            .setWhen(endsAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setSilent(true)
            .setTimeoutAfter((endsAt - System.currentTimeMillis()).coerceAtLeast(1000))
            .setContentIntent(openApp(context))
            .build()
        NotificationManagerCompat.from(context).notify(NOTIF_COUNTDOWN, n)
    }

    companion object {
        const val NOTIF_COUNTDOWN = 1001
        const val NOTIF_DONE = 1002

        fun canNotify(context: Context) =
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class RestDoneReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission") // guarded by canNotify()
    override fun onReceive(context: Context, intent: Intent) {
        // The singleton may not exist if the process was killed; that's fine, state is in-memory only.
        restTimerInstance?.onFinished()
        NotificationManagerCompat.from(context).cancel(RestTimer.NOTIF_COUNTDOWN)
        vibrate(context)
        if (RestTimer.canNotify(context)) {
            val n = NotificationCompat.Builder(context, Channels.REST_DONE)
                .setSmallIcon(R.drawable.ic_stat_gritmark)
                .setContentTitle("Rest over")
                .setContentText("Time for your next set")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setTimeoutAfter(60_000)
                .setContentIntent(RestTimer.openApp(context))
                .build()
            NotificationManagerCompat.from(context).notify(RestTimer.NOTIF_DONE, n)
        }
    }

    private fun vibrate(context: Context) {
        val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
        }
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400), -1))
    }

    companion object {
        /** Set by the app so the receiver can clear in-app state; null after process death. */
        @Volatile var restTimerInstance: RestTimer? = null
    }
}
