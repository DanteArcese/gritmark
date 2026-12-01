package dev.gritmark.app

import android.app.AlarmManager
import android.content.Context
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.core.body.BodyRepository
import dev.gritmark.core.remind.ReminderChecker
import dev.gritmark.core.remind.ReminderLink
import dev.gritmark.core.remind.ReminderReceiver
import dev.gritmark.core.remind.ReminderScheduler
import dev.gritmark.core.remind.ReminderType
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.nutrition.data.Meal
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.plan.data.PlanRepository
import dev.gritmark.plan.data.PlanSession
import dev.gritmark.plan.data.SessionKind
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZonedDateTime
import javax.inject.Inject

/** Reminders stay quiet once the thing is done, use the plan, schedule alarms and are set in Settings. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class ReminderFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var checker: ReminderChecker
    @Inject lateinit var scheduler: ReminderScheduler
    @Inject lateinit var body: BodyRepository
    @Inject lateinit var nutrition: NutritionRepository
    @Inject lateinit var workouts: WorkoutRepository
    @Inject lateinit var activities: ActivityRepository
    @Inject lateinit var plans: PlanRepository

    private val today = LocalDate.now()

    @Before fun setUp() {
        hilt.inject()
        // Turning a reminder on asks for the notification permission; grant it up front so the
        // permission screen can't interrupt the UI test.
        org.robolectric.Shadows.shadowOf(ApplicationProvider.getApplicationContext<Context>() as android.app.Application)
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        runBlocking { settings.setUnitSystem(UnitSystem.METRIC); settings.setReminders(dev.gritmark.core.remind.Reminders()) }
    }

    @Test fun skippedWhenAlreadyDone() = runBlocking {
        assertEquals(ReminderLink.WEIGH_IN, checker.check(ReminderType.WEIGH_IN)!!.link)
        body.add(80.0)
        assertNull(checker.check(ReminderType.WEIGH_IN))

        assertEquals("Nothing logged yet today.", checker.check(ReminderType.FOOD)!!.text)
        nutrition.quickAdd(today, Meal.BREAKFAST, "Oats", 300.0, 10.0, 50.0, 5.0)
        assertEquals("1 entry so far today.", checker.check(ReminderType.FOOD)!!.text)
        nutrition.quickAdd(today, Meal.LUNCH, "Soup", 300.0, 10.0, 50.0, 5.0)
        assertNull(checker.check(ReminderType.FOOD)) // default minimum is 2

        // No plan: a generic nudge until something is logged today.
        assertEquals("Time to train", checker.check(ReminderType.TRAINING)!!.title)
        assertEquals(ReminderLink.TRAIN, checker.check(ReminderType.MISSED)!!.link)
        val t0 = System.currentTimeMillis() - 600_000
        val id = activities.create(dev.gritmark.activity.track.ActivityType.WALK, t0)
        for (i in 0..60) activities.addPoint(dev.gritmark.activity.data.TrackPoint(activityId = id, timestamp = t0 + i * 1000L, lat = 47.0 + i * 1.4 / 111_195.08, lon = 8.0, altitudeMeters = null, accuracyMeters = 4.0, speedMps = 1.4, segment = 0))
        assertNotNull(activities.finish(id, t0 + 61_000))
        assertNull(checker.check(ReminderType.TRAINING))
        assertNull(checker.check(ReminderType.MISSED))
    }

    @Test fun usesTodaysPlanSession() = runBlocking {
        val planId = plans.createPlan("Base", today.minusDays(today.dayOfWeek.value - 1L), 4)
        val sid = plans.saveSession(PlanSession(planId = planId, weekday = today.dayOfWeek.value, kind = SessionKind.RUN, title = "Tempo", description = "20 min at tempo"))
        val m = checker.check(ReminderType.TRAINING)!!
        assertEquals("Tempo today", m.title); assertEquals("20 min at tempo", m.text)
        assertEquals(ReminderLink.PLAN_SESSION, m.link); assertEquals(sid, m.sessionId)
        assertEquals("Tempo isn't logged yet", checker.check(ReminderType.MISSED)!!.title)
        // A rest day in the plan stays quiet.
        plans.saveSession(plans.session(sid)!!.copy(weekday = today.plusDays(1).dayOfWeek.value))
        assertNull(checker.check(ReminderType.TRAINING))
    }

    @Test fun streakAndNotification() = runBlocking {
        settings.setWeeklySessionGoal(7)
        val m = checker.check(ReminderType.STREAK)
        val daysLeft = 8 - today.dayOfWeek.value
        // 0 of 7 done: at risk only if every remaining day is needed (i.e. it's Monday).
        if (daysLeft == 7) assertNotNull(m) else assertNull(m)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(ctx as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        ReminderReceiver.show(ctx, ReminderType.STREAK, dev.gritmark.core.remind.ReminderMessage("Weekly goal at risk", "x", ReminderLink.TRAIN))
        val nm = shadowOf(ctx.getSystemService(android.app.NotificationManager::class.java))
        assertEquals(ReminderType.STREAK.channel, nm.allNotifications.single().channelId)
    }

    @Test fun schedulesNextAlarm() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val am = shadowOf(ctx.getSystemService(AlarmManager::class.java))
        val r = settings.settings.first().reminders.let { it.with(ReminderType.WEIGH_IN, it.weighIn.copy(enabled = true, minute = 6 * 60)) }
        val now = ZonedDateTime.now().withHour(12)
        scheduler.scheduleAll(r, now)
        val next = am.scheduledAlarms.map { it.triggerAtMs }
        assertEquals(listOf(now.toLocalDate().plusDays(1).atTime(6, 0).atZone(now.zone).toInstant().toEpochMilli()), next)
        scheduler.scheduleAll(dev.gritmark.core.remind.Reminders(), now)
        assertTrue(am.scheduledAlarms.isEmpty())
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) { throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e) }

    @Test fun settingsScreenTurnsOneOn() {
        compose.onAllNodesWithContentDescription("Settings").onFirst().performClick()
        compose.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst()
            .performScrollToNode(androidx.compose.ui.test.hasText("all off", substring = true))
        compose.onAllNodesWithText("all off", substring = true).onFirst().performClick()
        waitFor("All reminders are off")
        waitFor("Weigh-in")
        val weighIn = compose.onNode(androidx.compose.ui.test.hasTestTag("reminder-WEIGH_IN"))
        weighIn.performScrollTo() // the list scrolls; tapping off-screen would miss
        weighIn.performClick()
        compose.waitUntil(15_000) { runCatching { weighIn.assertIsOn(); true }.getOrDefault(false) }
        waitFor("Skipped if you've already logged")
        compose.waitUntil(15_000) { runBlocking { settings.settings.first().reminders.weighIn.enabled } }
        waitFor("7:00")
    }
}
