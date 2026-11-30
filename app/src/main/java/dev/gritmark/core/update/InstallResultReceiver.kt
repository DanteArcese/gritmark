package dev.gritmark.core.update

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.IntentCompat
import dagger.hilt.android.AndroidEntryPoint
import dev.gritmark.R
import dev.gritmark.core.notify.Channels
import dev.gritmark.workout.rest.RestTimer
import javax.inject.Inject

/** Receives PackageInstaller results. On success Android restarts Gritmark as the new version. */
@AndroidEntryPoint
class InstallResultReceiver : BroadcastReceiver() {
    @Inject lateinit var updates: UpdateManager

    @SuppressLint("MissingPermission") // guarded by canNotify()
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android wants a tap (first self-update, or older Android). Show its prompt now if
                // the user started this; otherwise leave a notification that opens it.
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent.getBooleanExtra(EXTRA_INTERACTIVE, false)) {
                    runCatching { context.startActivity(confirm) }
                } else if (RestTimer.canNotify(context)) {
                    val pi = PendingIntent.getActivity(context, 1, confirm, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    NotificationManagerCompat.from(context).notify(UpdateManager.NOTIF_ID, NotificationCompat.Builder(context, Channels.UPDATES)
                        .setSmallIcon(R.drawable.ic_stat_gritmark).setContentTitle("Gritmark update ready")
                        .setContentText("Tap to install the new version.").setContentIntent(pi).setAutoCancel(true).build())
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> updates.onInstallFailed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Install failed ($status)")
        }
    }

    companion object { const val EXTRA_INTERACTIVE = "interactive" }
}
