package dev.gritmark

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.ui.nav.GritmarkNav
import dev.gritmark.core.ui.theme.GritmarkTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_SETTINGS = "open_settings"
        const val EXTRA_LINK = "reminder_link"
        const val EXTRA_SESSION = "reminder_session"
    }

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var inbox: dev.gritmark.workout.ui.SharedTextInbox
    @Inject lateinit var reminderLinks: dev.gritmark.core.remind.ReminderLinks

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val shared = sharedText(intent)
        if (shared != null) inbox.text.value = shared
        if (savedInstanceState == null) takeReminderLink(intent)
        setContent {
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(UserSettings())
            GritmarkTheme(settings.themeMode) { GritmarkNav(
                    openSettingsAtStart = intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true,
                    openImportAtStart = shared?.let {
                        // Shared plan / run workout files go to their importers, anything else to routine import.
                        val plan = Regex("\"(sessions|schedule)\"\\s*:|\"gritmark\"\\s*:\\s*\"plan\"").containsMatchIn(it)
                        val runs = Regex("\"gritmark\"\\s*:\\s*\"run-workouts\"|\"(repeat|pace|warmup|cooldown)\"\\s*:").containsMatchIn(it)
                        when {
                            it.contains("<gpx", ignoreCase = true) -> dev.gritmark.core.ui.nav.ImportTarget.GPX
                            plan -> dev.gritmark.core.ui.nav.ImportTarget.PLAN
                            runs -> dev.gritmark.core.ui.nav.ImportTarget.RUN_WORKOUTS
                            else -> dev.gritmark.core.ui.nav.ImportTarget.ROUTINES
                        }
                    },
                ) }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        takeReminderLink(intent)
    }

    private fun takeReminderLink(i: android.content.Intent?) {
        if (takeCalendarLink(i)) return
        val link = i?.getStringExtra(EXTRA_LINK)?.let { runCatching { dev.gritmark.core.remind.ReminderLink.valueOf(it) }.getOrNull() } ?: return
        reminderLinks.pending.value = link to i.getLongExtra(EXTRA_SESSION, 0L)
        i.removeExtra(EXTRA_LINK)
    }

    /**
     * A plan session link from a calendar event (#31): gritmark://plan/session/{id}?date=…, opened
     * directly or through the calendar app's "open in app" (HANDLE_CUSTOM_EVENT). Today's session
     * starts; another day opens that plan week.
     */
    private fun takeCalendarLink(i: android.content.Intent?): Boolean {
        val uri = when (i?.action) {
            android.content.Intent.ACTION_VIEW -> i.data?.takeIf { it.scheme == dev.gritmark.plan.calendar.PlanEvents.SCHEME }?.toString()
            android.provider.CalendarContract.ACTION_HANDLE_CUSTOM_EVENT -> i.getStringExtra(android.provider.CalendarContract.EXTRA_CUSTOM_APP_URI)
            else -> null
        } ?: return false
        val id = dev.gritmark.plan.calendar.PlanEvents.sessionIdFrom(uri) ?: return false
        val date = dev.gritmark.plan.calendar.PlanEvents.keyFrom(uri)?.substringAfter('@')?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        i!!.action = null
        if (date == null || date == java.time.LocalDate.now()) {
            reminderLinks.pending.value = dev.gritmark.core.remind.ReminderLink.PLAN_SESSION to id
        } else {
            reminderLinks.linkDate.value = date
            reminderLinks.pending.value = dev.gritmark.core.remind.ReminderLink.PLAN_DAY to id
        }
        return true
    }

    /** Text shared to Gritmark (Share → Gritmark), e.g. routines written by an assistant. */
    private fun sharedText(i: android.content.Intent?): String? {
        if (i?.action == android.content.Intent.ACTION_VIEW) {
            val uri = i.data?.takeIf { it.scheme != dev.gritmark.plan.calendar.PlanEvents.SCHEME } ?: return null
            return runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
        }
        if (i?.action != android.content.Intent.ACTION_SEND) return null
        i.getStringExtra(android.content.Intent.EXTRA_TEXT)?.let { return it }
        val uri = androidx.core.content.IntentCompat.getParcelableExtra(i, android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java) ?: return null
        return runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
    }
}
