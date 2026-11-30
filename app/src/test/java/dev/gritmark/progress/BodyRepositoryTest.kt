package dev.gritmark.progress

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.body.BodyRepository
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BodyRepositoryTest {
    @Test fun latestWeighInBecomesBodyWeight() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(ctx)
        val repo = BodyRepository(db.bodyWeightDao(), settings, HealthConnectManager(ctx))
        repo.add(82.0, at = 1_000)
        repo.add(80.5, at = 2_000)
        assertEquals(80.5, settings.settings.first().bodyWeightKg, 1e-9)
        repo.delete(repo.observe().first().first { it.weightKg == 80.5 })
        assertEquals(82.0, settings.settings.first().bodyWeightKg, 1e-9)
        db.close()
    }
}
