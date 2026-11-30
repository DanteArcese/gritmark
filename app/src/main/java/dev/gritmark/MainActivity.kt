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
    companion object { const val EXTRA_OPEN_SETTINGS = "open_settings" }

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var inbox: dev.gritmark.workout.ui.SharedTextInbox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val shared = sharedText(intent)
        if (shared != null) inbox.text.value = shared
        setContent {
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(UserSettings())
            GritmarkTheme(settings.themeMode) { GritmarkNav(
                    openSettingsAtStart = intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true,
                    openImportAtStart = shared?.let {
                        // Shared plan files go to plan import, anything else to routine import.
                        val plan = Regex("\"(sessions|schedule)\"\\s*:|\"gritmark\"\\s*:\\s*\"plan\"").containsMatchIn(it)
                        if (plan) dev.gritmark.core.ui.nav.ImportTarget.PLAN else dev.gritmark.core.ui.nav.ImportTarget.ROUTINES
                    },
                ) }
        }
    }

    /** Text shared to Gritmark (Share → Gritmark), e.g. routines written by an assistant. */
    private fun sharedText(i: android.content.Intent?): String? {
        if (i?.action != android.content.Intent.ACTION_SEND) return null
        i.getStringExtra(android.content.Intent.EXTRA_TEXT)?.let { return it }
        val uri = androidx.core.content.IntentCompat.getParcelableExtra(i, android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java) ?: return null
        return runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
    }
}
