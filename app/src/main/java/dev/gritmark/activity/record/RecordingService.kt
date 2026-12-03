package dev.gritmark.activity.record

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.AndroidEntryPoint
import dev.gritmark.MainActivity
import dev.gritmark.R
import dev.gritmark.activity.track.GpsSample
import dev.gritmark.core.notify.Channels
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.UnitSystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Foreground service (type "location") that keeps GPS running with the screen off.
 * Location is never logged; fixes go straight to [RecordingController].
 */
@AndroidEntryPoint
class RecordingService : Service() {
    @Inject lateinit var controller: RecordingController
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var cues: CuePlayer
    private var cueJob: Job? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var updates: Job? = null
    private var requesting = false
    private val client by lazy { LocationServices.getFusedLocationProviderClient(this) }

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach { l ->
                controller.onLocation(
                    GpsSample(
                        time = l.time, lat = l.latitude, lon = l.longitude,
                        altitude = if (l.hasAltitude()) l.altitude else null,
                        accuracy = if (l.hasAccuracy()) l.accuracy.toDouble() else 50.0,
                        speed = if (l.hasSpeed()) l.speed.toDouble() else null,
                    )
                )
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopEverything(); return START_NOT_STICKY }
        when (intent?.action) {
            ACTION_PAUSE -> controller.pause()
            ACTION_RESUME -> controller.resume()
            ACTION_KEEP -> controller.keepRecording()
        }
        if (controller.isIndoor) {
            // Treadmill / indoor: a timer with cues, no GPS and no location permission needed.
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification("Indoor timer", paused = false),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
            )
        } else {
            val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!fine) { stopEverything(); return START_NOT_STICKY }
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification("Starting GPS…", paused = false),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
            )
            startLocation()
        }
        if (updates == null) updates = scope.launch {
            combine(controller.stats, settings.settings.map { it.unitSystem }) { s, u -> s to u }
                .map { (s, u) -> s?.let { Triple(text(it, u), it.status == RecordingStatus.PAUSED, it.autoFinishIn) } }
                .distinctUntilChanged()
                .collectLatest { v -> if (v != null) notify(v.first, v.second, v.third) }
        }
        if (cueJob == null) cueJob = scope.launch {
            var tracker: dev.gritmark.activity.workout.CueTracker? = null
            combine(controller.stats, settings.settings) { s, u -> s to u }.collect { (s, u) ->
                if (s == null || s.status != RecordingStatus.RECORDING) return@collect
                val t = tracker ?: dev.gritmark.activity.workout.CueTracker(if (u.unitSystem == UnitSystem.METRIC) 1000.0 else 1609.344).also { tracker = it }
                val w = s.workout
                t.feed(
                    w?.steps.orEmpty(), w?.progress?.index, w?.progress?.done ?: false, s.distanceMeters, s.movingSeconds, u.spokenSplits, u.unitSystem,
                    plan = if (s.indoor) null else w?.plan, planName = w?.name.orEmpty(),
                    currentSecPerKm = s.currentSpeedMps.takeIf { it > 0.5 && !s.indoor }?.let { 1000 / it }, offPaceAlerts = u.offPaceAlerts,
                    autoFinish = w?.autoFinish == true, endMark = w?.endMark, indoor = s.indoor,
                )
                    .forEach { cues.play(it, u.voiceCues) }
            }
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission") // checked in onStartCommand
    private fun startLocation() {
        if (requesting) return
        requesting = true
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(1000L)
            .setWaitForAccurateLocation(true)
            .build()
        client.requestLocationUpdates(req, callback, Looper.getMainLooper())
    }

    private fun stopEverything() {
        if (requesting) client.removeLocationUpdates(callback)
        requesting = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (requesting) client.removeLocationUpdates(callback)
        cues.shutdown()
        scope.cancel()
        super.onDestroy()
    }

    private fun text(s: LiveStats, u: UnitSystem): String {
        val pace = if (s.indoor) "indoor" else if (s.type.showsPace) Format.pace(s.averageSpeedMps, u) else Format.speed(s.averageSpeedMps, u)
        val step = s.workout?.let { w ->
            w.current?.let { c -> " · ${c.type.title} ${dev.gritmark.activity.workout.WorkoutText.remaining(c, w.progress.remaining, u)}" } ?: " · Workout done"
        }.orEmpty()
        return "${Format.distance(s.distanceMeters, u)} · ${Format.clock(s.movingSeconds)} · $pace$step"
    }

    @SuppressLint("MissingPermission") // notify() is a no-op without the permission
    private fun notify(text: String, paused: Boolean, savingIn: Int?) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification(text, paused, savingIn))
    }

    private fun notification(text: String, paused: Boolean, savingIn: Int? = null): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val toggle = PendingIntent.getService(
            this, 1, Intent(this, RecordingService::class.java).setAction(if (paused) ACTION_RESUME else ACTION_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val keep = PendingIntent.getService(
            this, 2, Intent(this, RecordingService::class.java).setAction(ACTION_KEEP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, Channels.RECORDING)
            .setSmallIcon(R.drawable.ic_stat_gritmark)
            .setContentTitle(savingIn?.let { "Workout complete · saving in $it s" } ?: if (paused) "Recording paused" else "Recording")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .addAction(0, if (paused) "Resume" else "Pause", toggle)
            .apply { if (savingIn != null) addAction(0, "Keep recording", keep) }
            .build()
    }

    companion object {
        const val NOTIFICATION_ID = 2001
        const val ACTION_STOP = "dev.gritmark.record.STOP"
        const val ACTION_PAUSE = "dev.gritmark.record.PAUSE"
        const val ACTION_RESUME = "dev.gritmark.record.RESUME"
        const val ACTION_KEEP = "dev.gritmark.record.KEEP"
    }
}
