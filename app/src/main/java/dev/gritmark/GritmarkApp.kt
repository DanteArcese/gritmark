package dev.gritmark

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dev.gritmark.core.notify.Channels
import dev.gritmark.workout.rest.RestDoneReceiver
import dev.gritmark.workout.rest.RestTimer
import javax.inject.Inject
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@HiltAndroidApp
class GritmarkApp : Application() {
    @Inject lateinit var restTimer: RestTimer
    @Inject lateinit var settings: dev.gritmark.core.settings.SettingsRepository
    @Inject lateinit var updates: dev.gritmark.core.update.UpdateManager
    @Inject lateinit var reminders: dev.gritmark.core.remind.ReminderScheduler
    @Inject lateinit var widgetData: dev.gritmark.core.widget.WidgetData
    @Inject lateinit var calendarSync: dev.gritmark.plan.calendar.CalendarSync
    @Inject lateinit var autoBackup: dev.gritmark.core.backup.AutoBackup
    private val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        dev.gritmark.core.feedback.CrashLog.install(this)
        Channels.create(this)
        RestDoneReceiver.restTimerInstance = restTimer
        // osmdroid: identify ourselves to the OSM tile servers and keep tiles in app storage.
        org.osmdroid.config.Configuration.getInstance().apply {
            userAgentValue = "Gritmark/${BuildConfig.VERSION_NAME} (Android)"
            osmdroidBasePath = java.io.File(filesDir, "osmdroid")
            osmdroidTileCache = java.io.File(cacheDir, "osmdroid-tiles")
        }
        // Reminders: (re)arm whenever their settings change, and on every app start.
        appScope.launch {
            settings.settings.map { it.reminders }.distinctUntilChanged().collect { reminders.scheduleAll(it) }
        }
        // Home-screen widget: redraw when today's numbers change while the app is running.
        appScope.launch {
            kotlinx.coroutines.flow.flow { while (true) { emit(Unit); kotlinx.coroutines.delay(60_000) } }
                .map { runCatching { widgetData.state() }.getOrNull() }
                .distinctUntilChanged()
                .collect { dev.gritmark.core.widget.TodayWidget.refresh(this@GritmarkApp) }
        }
        // Plan → device calendar (#31): re-sync shortly after anything it shows changes.
        appScope.launch {
            calendarSync.source().debounce(1500).collectLatest { runCatching { calendarSync.sync() } }
        }
        // Automatic backups: a daily job that backs up when one is due.
        appScope.launch {
            autoBackup.prefs.map { it.enabled && it.target != null }.distinctUntilChanged().collect { on ->
                // WorkManager may be unavailable (tests); a missed schedule is retried on next launch.
                runCatching { dev.gritmark.core.backup.AutoBackupWorker.schedule(this@GritmarkApp, on) }
            }
        }
        // Self-updates from GitHub Releases (only for builds made by the release workflow).
        if (updates.supported) appScope.launch {
            settings.settings.map { it.autoUpdate }.distinctUntilChanged().collect { on ->
                dev.gritmark.core.update.UpdateWorker.schedule(this@GritmarkApp, on)
                if (on) updates.checkIfStale()
            }
        }
    }
}
