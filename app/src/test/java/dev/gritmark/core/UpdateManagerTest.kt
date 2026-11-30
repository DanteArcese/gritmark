package dev.gritmark.core

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.update.UpdateManager
import dev.gritmark.core.update.UpdateState
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UpdateManagerTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
    private val updates = UpdateManager(ctx, SettingsRepository(ctx), WorkoutRepository(db, HealthConnectManager(ctx), dev.gritmark.core.settings.SettingsRepository(ctx)), ActivityRepository(db, HealthConnectManager(ctx)))

    private val release = """{"tag_name":"v0.6.99","draft":false,"prerelease":false,"html_url":"h","body":"",
        "assets":[{"name":"gritmark-0.6.99.apk","size":1,"browser_download_url":"https://x/gritmark-0.6.99.apk"}]}"""

    /** Regression: Settings → Check now ran the request on the main thread → NetworkOnMainThreadException. */
    @Test fun checkFetchesOffTheMainThread() = runBlocking {
        assertEquals(Looper.getMainLooper(), Looper.myLooper()) // called from the UI thread, like the button
        var fetchedOn: Looper? = Looper.getMainLooper()
        updates.fetch = { _, _ -> fetchedOn = Looper.myLooper(); release }
        val found = updates.check()
        assertNotEquals(Looper.getMainLooper(), fetchedOn)
        assertEquals(99, found!!.buildNumber) // newer than this build (0)
        assertTrue(updates.state.value is UpdateState.Available)
        db.close()
    }

    @Test fun failuresSayWhatHappened() = runBlocking {
        updates.fetch = { _, _ -> throw java.net.UnknownHostException("Unable to resolve host") }
        updates.check()
        val msg = (updates.state.value as UpdateState.Failed).message
        assertTrue(msg, msg.contains("api.github.com") && msg.contains("Private DNS"))
        updates.fetch = { _, _ -> throw IllegalStateException() } // no message
        updates.check()
        assertEquals("IllegalStateException while talking to api.github.com", (updates.state.value as UpdateState.Failed).message)
        db.close()
    }
}
