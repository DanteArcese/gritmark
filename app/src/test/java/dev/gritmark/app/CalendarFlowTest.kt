package dev.gritmark.app

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.plan.calendar.CalendarPrefs
import dev.gritmark.plan.calendar.CalendarPrefsStore
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import javax.inject.Inject

/** Issue #31: Settings → Calendar sync asks for permission only when turned on, then for a calendar. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class CalendarFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var prefs: CalendarPrefsStore

    @Before fun setUp() {
        hilt.inject()
        runBlocking { prefs.update { CalendarPrefs() } }
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) { throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e) }

    private fun openCalendarSettings() {
        compose.onAllNodesWithContentDescription("Settings").onFirst().performClick()
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Calendar sync"))
        compose.onAllNodesWithText("Calendar sync").onFirst().performClick()
        waitFor("Only events Gritmark created")
    }

    @Test fun turningOnExplainsPermissionFirst() {
        openCalendarSettings()
        compose.onNode(hasTestTag("calendar-sync")).performScrollTo().performClick()
        waitFor("Allow calendar access?")
        compose.onAllNodesWithText("Not now").onFirst().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Allow calendar access?").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun withPermissionAsksWhichCalendar() {
        shadowOf(ApplicationProvider.getApplicationContext<Context>() as Application)
            .grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        openCalendarSettings()
        compose.onNode(hasTestTag("calendar-sync")).performScrollTo().performClick()
        waitFor("Sync to which calendar?")
        waitFor("Create a \"Gritmark\" calendar on this phone")
    }
}
