package dev.gritmark.core

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.backup.AutoBackup
import dev.gritmark.core.backup.AutoBackupMode
import dev.gritmark.core.backup.AutoBackupPrefsStore
import dev.gritmark.core.backup.AutoBackups
import dev.gritmark.core.backup.BackupManager
import dev.gritmark.core.backup.BackupTarget
import dev.gritmark.core.data.GritmarkDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.OutputStream
import java.time.ZoneOffset
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
class AutoBackupTest {
    private val day = 86_400_000L
    private lateinit var ctx: Context
    private lateinit var db: GritmarkDatabase
    private lateinit var auto: AutoBackup
    private lateinit var dir: File

    /** A folder on disk standing in for the picked SAF folder. */
    private inner class DirTarget(var broken: Boolean = false) : BackupTarget {
        override fun list() = dir.list().orEmpty().toList()
        override fun create(name: String): OutputStream { if (broken) throw SecurityException("revoked"); return File(dir, name).outputStream() }
        override fun delete(name: String) { File(dir, name).delete() }
    }

    @Before fun setUp() = runBlocking {
        ctx = ApplicationProvider.getApplicationContext()
        db = Room.databaseBuilder(ctx, GritmarkDatabase::class.java, BackupManager.DB_NAME).allowMainThreadQueries().build()
        db.openHelper.writableDatabase // create the file
        dir = File(ctx.cacheDir, "backups-${System.nanoTime()}").apply { mkdirs() }
        val store = AutoBackupPrefsStore(ctx)
        auto = AutoBackup(ctx, BackupManager(ctx, db), store)
        store.update { it.copy(enabled = true, mode = AutoBackupMode.FOLDER, target = "content://test/tree", targetLabel = "Backups") }
    }

    @After fun tearDown() {
        runBlocking { AutoBackupPrefsStore(ctx).update { dev.gritmark.core.backup.AutoBackupPrefs() } } // don't leak into other tests
        db.close(); dir.deleteRecursively()
    }

    @Test fun rules() {
        assertTrue(AutoBackups.due(null, 0, 1))
        assertFalse(AutoBackups.due(1_000, 1_000 + day / 2, 1))
        assertTrue(AutoBackups.due(1_000, 1_000 + day - 30 * 60_000, 1)) // the daily job drifts a little
        assertFalse(AutoBackups.due(1_000, 1_000 + 3 * day, 7))
        assertTrue(AutoBackups.due(1_000, 1_000 + 7 * day, 7))
        assertEquals("gritmark-auto-2026-12-21-0914.zip", AutoBackups.fileName(1_797_844_440_000, ZoneOffset.UTC))
        val names = listOf("gritmark-auto-2026-12-01-0900.zip", "notes.txt", "gritmark-auto-2026-12-03-0900.zip", "gritmark-auto-2026-12-02-0900.zip", "gritmark-backup.zip")
        assertEquals(listOf("gritmark-auto-2026-12-01-0900.zip"), AutoBackups.toDelete(names, 2))
        assertTrue(AutoBackups.overdue(0, 3 * day, 1)); assertFalse(AutoBackups.overdue(0, day, 1)); assertFalse(AutoBackups.overdue(null, 99 * day, 1))
    }

    @Test fun backsUpWhenDueAndKeepsTheLastFive() = runBlocking {
        auto.targetFor = { DirTarget() }
        File(dir, "my-notes.txt").writeText("not ours")
        val t0 = 1_797_844_440_000
        repeat(7) { i -> assertNull(auto.run(now = t0 + i * day)) }
        // Not due again the same day.
        assertNull(auto.run(now = t0 + 6 * day + 60_000))
        val ours = dir.list()!!.filter { it.startsWith(AutoBackups.PREFIX) }.sorted()
        assertEquals(5, ours.size)
        assertEquals(AutoBackups.fileName(t0 + 6 * day), ours.last())
        assertTrue(File(dir, "my-notes.txt").exists())
        // A real backup inside: the database and the info entry.
        val entries = ZipInputStream(File(dir, ours.last()).inputStream()).use { z -> generateSequence { z.nextEntry?.name }.toList() }
        assertTrue(entries.toString(), BackupManager.ENTRY_DB in entries && BackupManager.ENTRY_INFO in entries)
        val p = auto.prefs.first()
        assertEquals(t0 + 6 * day, p.lastOk); assertEquals(ours.last(), p.lastFile); assertNull(p.lastError)
    }

    @Test fun failureIsRecordedAndClearsOnSuccess() = runBlocking {
        val target = DirTarget(broken = true)
        auto.targetFor = { target }
        val err = auto.run(now = 1_000)
        assertNotNull(err)
        assertTrue(err!!, err.contains("Choose it again"))
        auto.prefs.first().let { assertNull(it.lastOk); assertNotNull(it.lastError) }
        assertTrue(dir.list()!!.isEmpty()) // nothing half-written
        target.broken = false
        assertNull(auto.run(now = 2_000))
        auto.prefs.first().let { assertEquals(2_000L, it.lastOk); assertNull(it.lastError) }
    }

    @Test fun offOrNoLocationDoesNothingUnlessForced() = runBlocking {
        auto.targetFor = { DirTarget() }
        AutoBackupPrefsStore(ctx).update { it.copy(enabled = false) }
        assertNull(auto.run(now = 1_000))
        assertTrue(dir.list()!!.isEmpty())
        assertNull(auto.run(force = true, now = 1_000)) // "Back up now"
        assertEquals(1, dir.list()!!.size)
        auto.targetFor = { null }
        assertEquals("Choose where to save backups.", auto.run(force = true, now = 2_000))
    }
}
