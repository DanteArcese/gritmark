package dev.gritmark.core

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.backup.BackupException
import dev.gritmark.core.backup.BackupManager
import dev.gritmark.core.body.BodyWeightEntry
import dev.gritmark.core.data.GritmarkDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class BackupTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private fun open() = Room.databaseBuilder(ctx, GritmarkDatabase::class.java, BackupManager.DB_NAME).allowMainThreadQueries().build()

    @Test fun schemaVersionConstantMatchesDatabase() {
        val db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        assertEquals(db.openHelper.readableDatabase.version, BackupManager.SCHEMA_VERSION)
        db.close()
    }

    @Test fun backupThenRestoreRoundTrip() = runBlocking {
        val db = open()
        db.bodyWeightDao().insert(BodyWeightEntry(timestamp = 1, weightKg = 77.7))
        val zip = ByteArrayOutputStream().also { BackupManager(ctx, db).backup(it) }.toByteArray()

        db.bodyWeightDao().insert(BodyWeightEntry(timestamp = 2, weightKg = 99.9)) // after the backup
        BackupManager(ctx, db).restore(ByteArrayInputStream(zip))                   // closes db

        val reopened = open()
        assertEquals(listOf(77.7), reopened.bodyWeightDao().observeAll().first().map { it.weightKg })
        reopened.close()
    }

    @Test fun backupLeavesOutCalendarEventIds() = runBlocking {
        val db = open()
        db.calendarEventDao().upsert(listOf(dev.gritmark.plan.calendar.CalendarEventLink(7, "1@2026-12-07", 3, "ab")))
        db.bodyWeightDao().insert(BodyWeightEntry(timestamp = 1, weightKg = 80.0))
        val zip = ByteArrayOutputStream().also { BackupManager(ctx, db).backup(it) }.toByteArray()
        // The live database keeps its rows; the backup has none.
        assertEquals(1, db.calendarEventDao().all().size)
        BackupManager(ctx, db).restore(ByteArrayInputStream(zip))
        val reopened = open()
        assertEquals(emptyList<Any>(), reopened.calendarEventDao().all())
        assertEquals(listOf(80.0), reopened.bodyWeightDao().observeAll().first().map { it.weightKg })
        reopened.close()
    }

    @Test fun rejectsNonBackups() = runBlocking {
        val db = open()
        val junk = ByteArrayOutputStream().also { o ->
            ZipOutputStream(o).use { z -> z.putNextEntry(ZipEntry("other.txt")); z.write(1); z.closeEntry() }
        }.toByteArray()
        val e = runCatching { BackupManager(ctx, db).restore(ByteArrayInputStream(junk)) }.exceptionOrNull()
        assertTrue(e is BackupException)
        // database is untouched and still open
        db.bodyWeightDao().insert(BodyWeightEntry(timestamp = 3, weightKg = 70.0))
        db.close()
    }

    @Test fun readsUserVersion() {
        val f = File.createTempFile("header", ".db")
        val header = ByteArray(100).also { "SQLite format 3\u0000".toByteArray().copyInto(it); it[63] = 4 }
        f.writeBytes(header)
        assertEquals(4, BackupManager.sqliteUserVersion(f))
        f.writeBytes(ByteArray(100))
        assertThrows(BackupException::class.java) { BackupManager.sqliteUserVersion(f) }
    }
}
