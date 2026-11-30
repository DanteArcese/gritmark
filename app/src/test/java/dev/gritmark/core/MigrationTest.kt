package dev.gritmark.core

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.data.Migrations
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Every schema version must upgrade to the current one without losing data. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val dbName = "migration-test"

    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), GritmarkDatabase::class.java)

    @Test fun v1ToLatest() {
        helper.createDatabase(dbName, 1).use { db ->
            db.execSQL("INSERT INTO body_weight (id, timestamp, weightKg, note) VALUES (1, 1000, 81.5, NULL)")
        }
        // Opening with Room runs all auto/manual migrations and validates the final schema.
        val room = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), GritmarkDatabase::class.java, dbName)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        room.openHelper.writableDatabase.query("SELECT weightKg FROM body_weight WHERE id = 1").use { c ->
            c.moveToFirst(); assertEquals(81.5, c.getDouble(0), 1e-9)
        }
        room.close()
    }
}
