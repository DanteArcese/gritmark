package dev.gritmark

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dev.gritmark.core.notify.Channels
import dev.gritmark.workout.rest.RestDoneReceiver
import dev.gritmark.workout.rest.RestTimer
import javax.inject.Inject

@HiltAndroidApp
class GritmarkApp : Application() {
    @Inject lateinit var restTimer: RestTimer

    override fun onCreate() {
        super.onCreate()
        Channels.create(this)
        RestDoneReceiver.restTimerInstance = restTimer
        // osmdroid: identify ourselves to the OSM tile servers and keep tiles in app storage.
        org.osmdroid.config.Configuration.getInstance().apply {
            userAgentValue = "Gritmark/${BuildConfig.VERSION_NAME} (Android)"
            osmdroidBasePath = java.io.File(filesDir, "osmdroid")
            osmdroidTileCache = java.io.File(cacheDir, "osmdroid-tiles")
        }
    }
}
