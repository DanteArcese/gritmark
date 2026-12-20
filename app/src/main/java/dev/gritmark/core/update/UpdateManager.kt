package dev.gritmark.core.update

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.gritmark.BuildConfig
import dev.gritmark.MainActivity
import dev.gritmark.R
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.core.notify.Channels
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.workout.data.WorkoutRepository
import dev.gritmark.workout.rest.RestTimer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val latestTag: String?) : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Downloading(val release: ReleaseInfo, val progress: Float) : UpdateState
    data class Installing(val release: ReleaseInfo) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Keeps GitHub-built copies of Gritmark on the newest release. Only talks to GitHub: no user
 * data is sent. Updates only apply to builds from GitHub Actions (BUILD_NUMBER > 0), because
 * they're the ones signed with the project key that Android accepts as an upgrade.
 */
@Singleton
class UpdateManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val workouts: WorkoutRepository,
    private val activities: ActivityRepository,
) {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val lock = Mutex()
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    val supported: Boolean get() = BuildConfig.SELF_UPDATE && BuildConfig.BUILD_NUMBER > 0
    val currentVersion: String get() = BuildConfig.VERSION_NAME

    /** Android needs the user's one-time OK ("Install unknown apps") before Gritmark can install. */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    suspend fun check(): ReleaseInfo? = lock.withLock {
        _state.value = UpdateState.Checking
        try {
            // Network must never run on the main thread (Android throws NetworkOnMainThreadException;
            // that was the "Couldn't reach GitHub" from Settings → Check now).
            val body = withContext(Dispatchers.IO) { fetch("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest", true) }
            val latest = ReleaseParser.parseLatest(body)
            settings.setLastUpdateCheck(System.currentTimeMillis())
            if (latest != null && latest.buildNumber > BuildConfig.BUILD_NUMBER) {
                _state.value = UpdateState.Available(latest); latest
            } else {
                _state.value = UpdateState.UpToDate(latest?.tag); null
            }
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(describe(e, "api.github.com"))
            null
        }
    }

    /** Something the user would lose (a live GPS recording, the rest timer) if the app restarted now. */
    suspend fun busy(): Boolean = workouts.observeActiveWorkout().first() != null || activities.recording() != null

    private fun inForeground() = androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState
        .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)

    /** On app start: refresh the "update available" state at most every 30 min (no install). */
    suspend fun checkIfStale() {
        if (!supported || !settings.settings.first().autoUpdate) return
        if (System.currentTimeMillis() - settings.settings.first().lastUpdateCheck > 30 * 60_000) check()
    }

    /**
     * Background path: check, and install silently if allowed and nothing is in progress;
     * otherwise leave a notification.
     */
    suspend fun backgroundRun() {
        if (!supported || !settings.settings.first().autoUpdate) return
        val release = check() ?: return
        // Installing restarts the app, so never do it under the user's fingers.
        if (!canInstall() || busy() || inForeground()) { notifyAvailable(release); return }
        install(release, interactive = false)
    }

    /** Downloads, verifies and hands the APK to Android's installer. */
    suspend fun install(release: ReleaseInfo, interactive: Boolean) = lock.withLock {
        try {
            val apk = download(release)
            _state.value = UpdateState.Installing(release)
            withContext(Dispatchers.IO) { commit(apk, interactive) } // copies ~30 MB: keep it off the UI thread
        } catch (e: Exception) {
            val msg = describe(e, "github.com")
            _state.value = UpdateState.Failed(msg)
            if (!interactive) notifyFailure(msg)
        }
    }

    private suspend fun download(r: ReleaseInfo): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val file = File(dir, r.apkName)
        val expected = r.sha256Url?.let { ReleaseParser.parseSha256(fetch(it, false)) }
        http.newCall(Request.Builder().url(r.apkUrl).header("User-Agent", UA).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Download failed (${resp.code})")
            val total = resp.body.contentLength().takeIf { it > 0 } ?: r.apkSize
            val digest = MessageDigest.getInstance("SHA-256")
            resp.body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); digest.update(buf, 0, n); done += n
                        if (total > 0) _state.value = UpdateState.Downloading(r, (done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (expected != null && actual != expected) { file.delete(); throw IOException("Downloaded file is corrupted (checksum mismatch)") }
        }
        file
    }

    private fun commit(apk: File, interactive: Boolean) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            // Android 12+: no prompt when Gritmark updates itself and installed the current version.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallResultReceiver::class.java).putExtra(InstallResultReceiver.EXTRA_INTERACTIVE, interactive)
            val pi = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            session.commit(pi.intentSender)
        }
    }

    internal fun onInstallFailed(message: String?) { _state.value = UpdateState.Failed(message ?: "Install failed") }

    /** Fetches a URL as text. Replaceable in tests. Always call from a background thread. */
    internal var fetch: (url: String, json: Boolean) -> String = ::get

    private fun get(url: String, json: Boolean): String {
        val req = Request.Builder().url(url).header("User-Agent", UA)
            .apply { if (json) header("Accept", "application/vnd.github+json") }.build()
        http.newCall(req).execute().use { r ->
            if (r.code == 404) throw IOException("No release published yet")
            if (!r.isSuccessful) throw IOException("GitHub error ${r.code}")
            return r.body.string()
        }
    }

    /** A message a person can act on, never just "failed". */
    private fun describe(e: Exception, host: String): String = when (e) {
        is java.net.UnknownHostException -> "Can't find $host. Check that you're online; a VPN, Private DNS or ad blocker may be blocking it."
        is java.net.SocketTimeoutException -> "$host didn't answer in time. Try again in a moment."
        is javax.net.ssl.SSLException -> "Secure connection to $host failed. Check the phone's date and time."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "${e.javaClass.simpleName} while talking to $host"
    }

    @SuppressLint("MissingPermission") // guarded by canNotify()
    private fun notifyAvailable(r: ReleaseInfo) {
        if (!RestTimer.canNotify(context)) return
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        NotificationManagerCompat.from(context).notify(NOTIF_ID, NotificationCompat.Builder(context, Channels.UPDATES)
            .setSmallIcon(R.drawable.ic_stat_gritmark)
            .setContentTitle("Gritmark ${r.versionName} is available")
            .setContentText(if (canInstall()) "Tap to install." else "Tap to allow updates and install.")
            .setContentIntent(open).setAutoCancel(true).build())
    }

    @SuppressLint("MissingPermission")
    private fun notifyFailure(msg: String?) {
        if (!RestTimer.canNotify(context)) return
        NotificationManagerCompat.from(context).notify(NOTIF_ID, NotificationCompat.Builder(context, Channels.UPDATES)
            .setSmallIcon(R.drawable.ic_stat_gritmark).setContentTitle("Gritmark update failed").setContentText(msg ?: "It'll retry later.")
            .setAutoCancel(true).build())
    }

    companion object {
        const val NOTIF_ID = 3001
        val UA = "Gritmark/${BuildConfig.VERSION_NAME} (Android updater)"
    }
}
