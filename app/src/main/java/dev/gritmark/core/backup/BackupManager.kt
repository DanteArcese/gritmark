package dev.gritmark.core.backup

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.gritmark.core.data.GritmarkDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

class BackupException(message: String) : IOException(message)

/**
 * Whole-app backup to a single .zip the user stores wherever they like (Drive, USB, …):
 * the Room database plus the settings file. The archive is not encrypted.
 */
@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: GritmarkDatabase,
) {
    private val dbFile get() = context.getDatabasePath(DB_NAME)
    private val settingsFile get() = File(context.filesDir, "datastore/settings.preferences_pb")

    suspend fun backup(out: OutputStream) = withContext(Dispatchers.IO) {
        // Fold the write-ahead log into the main file so one file holds everything.
        db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").use { it.moveToFirst() }
        // Zip a copy without the device-specific calendar event ids (#31).
        val copy = File(context.cacheDir, "backup-${System.nanoTime()}.db")
        try {
            dbFile.copyTo(copy, overwrite = true)
            dropDeviceOnlyRows(copy)
            ZipOutputStream(out.buffered()).use { zip -> writeEntries(zip, copy) }
        } finally {
            listOf("", "-wal", "-shm", "-journal").forEach { File(copy.path + it).delete() }
        }
    }

    private fun writeEntries(zip: ZipOutputStream, db: File) {
        zip.putNextEntry(ZipEntry(ENTRY_DB)); db.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
        if (settingsFile.exists()) {
            zip.putNextEntry(ZipEntry(ENTRY_SETTINGS)); settingsFile.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
        }
        zip.putNextEntry(ZipEntry(ENTRY_INFO))
        zip.write("gritmark-backup\nschema=${CURRENT_VERSION}\ncreated=${System.currentTimeMillis()}\n".toByteArray())
        zip.closeEntry()
    }

    /**
     * Checks the archive, then replaces the database and settings. The app must restart
     * afterwards (the caller does that); Room migrates older backups on the next open.
     */
    suspend fun restore(input: InputStream) = withContext(Dispatchers.IO) {
        val staging = File(context.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        try {
            val files = unzip(input, staging)
            val newDb = files[ENTRY_DB] ?: throw BackupException("This isn't a Gritmark backup (no database inside).")
            val version = sqliteUserVersion(newDb)
            if (version > CURRENT_VERSION) throw BackupException("This backup is from a newer version of Gritmark. Update the app first.")
            db.close()
            listOf("", "-wal", "-shm", "-journal").forEach { File(dbFile.path + it).delete() }
            dropDeviceOnlyRows(newDb)
            newDb.copyTo(dbFile, overwrite = true)
            files[ENTRY_SETTINGS]?.let { it.copyTo(settingsFile.apply { parentFile?.mkdirs() }, overwrite = true) }
        } finally {
            staging.deleteRecursively()
        }
    }

    companion object {
        const val DB_NAME = "gritmark.db"
        const val ENTRY_DB = "gritmark.db"
        const val ENTRY_SETTINGS = "settings.preferences_pb"
        const val ENTRY_INFO = "backup.txt"
        val CURRENT_VERSION: Int get() = SCHEMA_VERSION
        /** Keep in sync with @Database(version = …). Checked by BackupTest. */
        const val SCHEMA_VERSION = 15

        /** Calendar event ids point into one phone's calendar; they never travel with a backup. */
        internal fun dropDeviceOnlyRows(f: File) {
            runCatching {
                android.database.sqlite.SQLiteDatabase.openDatabase(f.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { db ->
                    db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'calendar_events'", null).use { c ->
                        if (c.moveToFirst()) db.execSQL("DELETE FROM calendar_events")
                    }
                }
            }
        }

        internal fun unzip(input: InputStream, dir: File): Map<String, File> {
            val out = HashMap<String, File>()
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    // Only known flat names: no path traversal, nothing unexpected written.
                    if (e.isDirectory || e.name !in setOf(ENTRY_DB, ENTRY_SETTINGS, ENTRY_INFO)) continue
                    val f = File(dir, e.name)
                    f.outputStream().use { zip.copyTo(it) }
                    out[e.name] = f
                }
            }
            return out
        }

        /** Reads SQLite's user_version (Room's schema version) straight from the header. */
        internal fun sqliteUserVersion(f: File): Int {
            val header = ByteArray(100)
            f.inputStream().use { if (it.read(header) < 100) throw BackupException("The database in this backup is damaged.") }
            if (!String(header, 0, 15, Charsets.US_ASCII).startsWith("SQLite format 3")) throw BackupException("The database in this backup is damaged.")
            return ((header[60].toInt() and 0xff) shl 24) or ((header[61].toInt() and 0xff) shl 16) or
                ((header[62].toInt() and 0xff) shl 8) or (header[63].toInt() and 0xff)
        }
    }
}
