package dev.gritmark.app

import android.content.Context
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.R
import dev.gritmark.core.remind.ReminderLink
import dev.gritmark.core.remind.ReminderLinks
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.core.widget.TodayWidget
import dev.gritmark.core.widget.WidgetData
import dev.gritmark.core.widget.WidgetState
import dev.gritmark.core.widget.WidgetText
import dev.gritmark.nutrition.data.Meal
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.plan.data.PlanRepository
import dev.gritmark.plan.data.PlanSession
import dev.gritmark.plan.data.SessionKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import java.time.LocalDate
import javax.inject.Inject

/** Launcher shortcuts, the Today widget and the links both use. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class ShortcutsWidgetTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var links: ReminderLinks
    @Inject lateinit var widget: WidgetData
    @Inject lateinit var nutrition: NutritionRepository
    @Inject lateinit var plans: PlanRepository
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Before fun setUp() { hilt.inject(); runBlocking { settings.setUnitSystem(UnitSystem.METRIC); settings.setWeeklySessionGoal(4) } }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) { throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e) }

    @Test fun shortcutsPointAtKnownLinks() {
        val p = ctx.resources.getXml(R.xml.shortcuts)
        val found = mutableListOf<String>()
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && p.name == "extra") found += p.getAttributeValue("http://schemas.android.com/apk/res/android", "value")
        }
        assertEquals(listOf("LOG_FOOD", "START_RUN", "START_WORKOUT", "WEIGH_IN"), found)
        found.forEach { ReminderLink.valueOf(it) }
    }

    @Test fun logFoodOpensTheMealForNow() {
        links.pending.value = ReminderLink.LOG_FOOD to 0L
        waitFor("Add to ${ReminderLinks.mealAt(java.time.LocalTime.now().hour).title}")
        // The guess can be wrong: the meal is switchable on the screen.
        val other = if (ReminderLinks.mealAt(java.time.LocalTime.now().hour) == Meal.BREAKFAST) Meal.DINNER else Meal.BREAKFAST
        compose.onAllNodesWithText(other.title).fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        compose.onAllNodesWithText(other.title)[0].performClick()
        waitFor("Add to ${other.title}")
    }

    @Test fun workoutWithoutPlanOpensTrain() {
        links.pending.value = ReminderLink.START_WORKOUT to 0L
        waitFor("Routines")
    }

    @Test fun widgetShowsTodayAndActions() = runBlocking {
        val today = LocalDate.now()
        nutrition.quickAdd(today, Meal.LUNCH, "Soup", 650.0, 30.0, 60.0, 20.0)
        val planId = plans.createPlan("Base", today.minusDays(today.dayOfWeek.value - 1L), 4)
        plans.saveSession(PlanSession(planId = planId, weekday = today.dayOfWeek.value, kind = SessionKind.RUN, title = "Tempo"))
        val s = widget.state()
        assertEquals(650.0, s.kcal, 0.5)
        assertEquals("Today: Tempo", WidgetText.title(s))
        assertTrue(WidgetText.calories(s), WidgetText.calories(s).startsWith("650 / "))
        assertEquals("0 of 4 sessions this week", WidgetText.sessions(s))
        val v = TodayWidget.views(ctx, s).apply(ctx, FrameLayout(ctx))
        assertEquals("Today: Tempo", v.findViewById<TextView>(R.id.widget_title).text.toString())
        assertTrue(v.findViewById<android.view.View>(R.id.widget_run).hasOnClickListeners())
    }

    @Test fun widgetText() {
        val s = WidgetState(2450.4, 2300.0, 1, 0, null, false)
        assertEquals("2,450 / 2,300 kcal · 150 over", WidgetText.calories(s))
        assertEquals("1 session this week", WidgetText.sessions(s))
        assertEquals("Gritmark today", WidgetText.title(s))
        assertEquals("Today: Lift A ✓", WidgetText.title(s.copy(planned = "Lift A", plannedDone = true)))
        assertEquals("300 kcal eaten", WidgetText.calories(WidgetState(300.0, null, 0, 0, null, false)))
    }

    @Test fun emptyTrainOffersImportOptions() {
        compose.onAllNodesWithText("Train").fetchSemanticsNodes() // tabs are there
        links.pending.value = ReminderLink.TRAIN to 0L
        waitFor("Copy AI prompt")
        waitFor("Copy template")
    }
}
