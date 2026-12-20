package dev.gritmark.core.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.gritmark.R
import dev.gritmark.core.notify.Channels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Where automatic backups go: a folder (dated copies, oldest pruned) or one file replaced each time. */
@Serializable
enum class AutoBackupMode { FOLDER, FILE }

/**
 * Automatic backup settings. Kept in their own DataStore, outside the backup itself: the folder
 * permission belongs to this phone, so a restored backup must not carry it to another one.
 */
@Serializable
data class AutoBackupPrefs(
    val enabled: Boolean = false,
    val mode: AutoBackupMode = AutoBackupMode.FOLDER,
    /** Tree URI (folder) or document URI (file) with a persisted read/write grant. */
    val target: String? = null,
    /** Shown in Settings: the folder or file name the user picked. */
    val targetLabel: String = "",
    val everyDays: Int = 1,
    val keep: Int = AutoBackups.DEFAULT_KEEP,
    val lastOk: Long? = null,
    val lastFile: String? = null,
    val lastError: String? = null,
    val lastErrorAt: Long? = null,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun decode(s: String?) = s?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: AutoBackupPrefs()
        fun encode(p: AutoBackupPrefs) = json.encodeToString(serializer(), p)
    }
}

/** The pure rules: when a backup is due, what to call it, which old copies to delete. */
object AutoBackups {
    const val DEFAULT_KEEP = 5
    const val PREFIX = "gritmark-auto-"
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")

    /** Due when there's no successful backup yet, or the last one is [everyDays] old (minus an hour of slack for the daily job's drift). */
    fun due(lastOk: Long?, now: Long, everyDays: Int): Boolean =
        lastOk == null || now - lastOk >= everyDays * 86_400_000L - 3_600_000L

    fun fileName(now: Long, zone: ZoneId = ZoneId.systemDefault()): String = "$PREFIX${stamp.format(Instant.ofEpochMilli(now).atZone(zone))}.zip"

    /** Our dated copies beyond the newest [keep] (names sort by date). Other files are never touched. */
    fun toDelete(names: List<String>, keep: Int): List<String> =
        names.filter { it.startsWith(PREFIX) && it.endsWith(".zip") }.sortedDescending().drop(keep.coerceAtLeast(1))

    /** Two intervals without a successful backup: Settings shows a warning. */
    fun overdue(lastOk: Long?, now: Long, everyDays: Int): Boolean = lastOk != null && now - lastOk > 2L * everyDays * 86_400_000L
}

/** A place backups are written: the chosen folder, or the one chosen file. */
interface BackupTarget {
    /** Names of the files in the folder (empty for a single file). */
    fun list(): List<String>
    fun create(name: String): OutputStream
    fun delete(name: String)
}

/** Storage Access Framework target (any folder or file the system picker offers). */
class SafTarget(private val context: Context, private val uri: Uri, private val mode: AutoBackupMode) : BackupTarget {
    private val resolver get() = context.contentResolver
    private val treeDoc get() = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))

    private fun children(): List<Pair<String, Uri>> {
        if (mode != AutoBackupMode.FOLDER) return emptyList()
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return resolver.query(kids, cols, null, null, null)?.use { c ->
            buildList { while (c.moveToNext()) add(c.getString(1) to DocumentsContract.buildDocumentUriUsingTree(uri, c.getString(0))) }
        }.orEmpty()
    }

    override fun list() = children().map { it.first }

    override fun create(name: String): OutputStream = when (mode) {
        AutoBackupMode.FILE -> resolver.openOutputStream(uri, "wt")
        AutoBackupMode.FOLDER -> DocumentsContract.createDocument(resolver, treeDoc, "application/zip", name)?.let { resolver.openOutputStream(it, "w") }
    } ?: throw BackupException("Couldn't write to the backup location.")

    override fun delete(name: String) {
        children().filter { it.first == name }.forEach { DocumentsContract.deleteDocument(resolver, it.second) }
    }
}

private val Context.autoBackupStore: DataStore<Preferences> by preferencesDataStore(name = "auto_backup")

@Singleton
class AutoBackupPrefsStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val key = stringPreferencesKey("prefs")
    val prefs: Flow<AutoBackupPrefs> = context.autoBackupStore.data.map { AutoBackupPrefs.decode(it[key]) }
    suspend fun update(f: (AutoBackupPrefs) -> AutoBackupPrefs) {
        context.autoBackupStore.edit { it[key] = AutoBackupPrefs.encode(f(AutoBackupPrefs.decode(it[key]))) }
    }
}

/**
 * Writes a backup to the chosen place on a schedule : daily or weekly, only on
 * this phone's own storage providers (no network call of Gritmark's; a cloud folder syncs itself).
 */
@Singleton
class AutoBackup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backups: BackupManager,
    private val store: AutoBackupPrefsStore,
) {
    private val lock = Mutex()
    val prefs = store.prefs

    /** Test hook: where to write instead of the picked URI. */
    internal var targetFor: (AutoBackupPrefs) -> BackupTarget? = { p ->
        p.target?.let { SafTarget(context, Uri.parse(it), p.mode) }
    }

    /** Remembers the picked folder or file and keeps access to it across restarts. */
    suspend fun choose(uri: Uri, mode: AutoBackupMode, label: String) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
        val old = prefs.first().target
        if (old != null && old != uri.toString()) runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
        store.update { it.copy(enabled = true, mode = mode, target = uri.toString(), targetLabel = label, lastError = null, lastErrorAt = null) }
    }

    suspend fun setEnabled(on: Boolean) = store.update { it.copy(enabled = on) }
    suspend fun setEveryDays(days: Int) = store.update { it.copy(everyDays = days) }

    /** Runs a backup if one is due (or [force]). Returns the error message, or null on success / nothing to do. */
    suspend fun run(force: Boolean = false, now: Long = System.currentTimeMillis()): String? = lock.withLock {
        val p = prefs.first()
        if (!p.enabled && !force) return null
        if (!force && !AutoBackups.due(p.lastOk, now, p.everyDays)) return null
        val target = targetFor(p) ?: return fail("Choose where to save backups.", now)
        val name = AutoBackups.fileName(now)
        val temp = File(context.cacheDir, "auto-backup-$now.zip")
        try {
            withContext(Dispatchers.IO) {
                // Build the whole archive first, so a failure never leaves a half-written backup in place of a good one.
                temp.outputStream().use { backups.backup(it) }
                target.create(name).use { out -> temp.inputStream().use { it.copyTo(out) } }
                if (p.mode == AutoBackupMode.FOLDER) AutoBackups.toDelete(target.list(), p.keep).forEach { runCatching { target.delete(it) } }
            }
        } catch (e: Exception) {
            val msg = when (e) {
                is SecurityException -> "Gritmark lost access to the backup location. Choose it again."
                else -> e.message?.takeIf { it.isNotBlank() } ?: "Couldn't write the backup."
            }
            return fail(msg, now)
        } finally {
            temp.delete()
        }
        store.update { it.copy(lastOk = now, lastFile = if (p.mode == AutoBackupMode.FOLDER) name else p.targetLabel, lastError = null, lastErrorAt = null) }
        null
    }

    private suspend fun fail(msg: String, now: Long): String {
        val wasFailing = prefs.first().lastError != null
        store.update { it.copy(lastError = msg, lastErrorAt = now) }
        if (!wasFailing) notifyFailure(msg) // once per failure streak
        return msg
    }

    @android.annotation.SuppressLint("MissingPermission") // guarded by canNotify()
    private fun notifyFailure(msg: String) {
        if (!dev.gritmark.workout.rest.RestTimer.canNotify(context)) return // Settings still shows the error
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.let { android.app.PendingIntent.getActivity(context, 7, it, android.app.PendingIntent.FLAG_IMMUTABLE) }
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIF_ID, NotificationCompat.Builder(context, Channels.BACKUPS)
                .setSmallIcon(R.drawable.ic_stat_gritmark)
                .setContentTitle("Automatic backup failed")
                .setContentText(msg)
                .setStyle(NotificationCompat.BigTextStyle().bigText("$msg Open Settings → Backup to fix it."))
                .setContentIntent(open).setAutoCancel(true)
                .build())
        }
    }

    companion object { private const val NOTIF_ID = 4107 }
}

/** Daily check (when the battery isn't low); [AutoBackup.run] decides whether a backup is due. */
class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps { fun autoBackup(): AutoBackup }

    override suspend fun doWork(): Result {
        EntryPointAccessors.fromApplication(applicationContext, Deps::class.java).autoBackup().run()
        return Result.success() // failures are recorded and shown; the next daily run retries
    }

    companion object {
        private const val NAME = "gritmark-auto-backup"

        fun schedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) { wm.cancelUniqueWork(NAME); return }
            val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
