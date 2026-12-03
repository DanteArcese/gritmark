package dev.gritmark.activity

import dev.gritmark.activity.workout.AutoFinish
import dev.gritmark.activity.workout.CueTracker
import dev.gritmark.activity.workout.Cues
import dev.gritmark.activity.workout.OffPaceMonitor
import dev.gritmark.activity.workout.PaceLimit
import dev.gritmark.activity.goal.PaceRange
import dev.gritmark.activity.workout.PaceTarget
import dev.gritmark.activity.workout.QuickRun
import dev.gritmark.activity.workout.RunStep
import dev.gritmark.activity.workout.RunWorkoutDef
import dev.gritmark.activity.workout.RunWorkoutTransfer
import dev.gritmark.activity.workout.StepEngine
import dev.gritmark.activity.workout.StepLength
import dev.gritmark.activity.workout.StepType
import dev.gritmark.activity.workout.WorkoutText
import dev.gritmark.activity.workout.compare
import dev.gritmark.core.units.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #35: one-sided pace targets, auto-finish timing and quick runs. */
class TimedRunTest {
    private val mile = 1609.344
    private fun perKm(minPerMile: String) = RunWorkoutTransfer.duration(minPerMile)!! / mile * 1000

    // ---- one-sided targets

    @Test fun slowerLimitOnlyJudgesTheFastSide() {
        val t = PaceTarget(fast = 400.0, limit = PaceLimit.SLOWER)
        assertEquals(400.0 to null, t.bounds)
        assertEquals(-1, compare(380.0, t))
        assertEquals(0, compare(400.0, t))
        assertEquals(0, compare(900.0, t)) // walking is fine
    }

    @Test fun fasterLimitOnlyJudgesTheSlowSide() {
        val t = PaceTarget(slow = 300.0, limit = PaceLimit.FASTER)
        assertEquals(null to 300.0, t.bounds)
        assertEquals(0, compare(200.0, t))
        assertEquals(1, compare(320.0, t))
        assertEquals(300.0, t.reference!!, 1e-9)
    }

    @Test fun rangesStillWorkBothWays() {
        val t = PaceTarget(300.0, 320.0)
        assertEquals(-1, compare(290.0, t)); assertEquals(0, compare(310.0, t)); assertEquals(1, compare(330.0, t))
        assertEquals(310.0, t.reference!!, 1e-9)
    }

    @Test fun offPaceMonitorAlertsOnlyOnTheLimitedSide() {
        val easyCap = PaceTarget(fast = 420.0, limit = PaceLimit.SLOWER)
        val m = OffPaceMonitor()
        // Slower than the cap for a minute: never an alert.
        assertTrue((0L..60L).all { m.feed(easyCap, 600.0, it) == 0 })
        // Faster than the cap for 20 s: "ease off".
        val fast = (61L..90L).map { m.feed(easyCap, 380.0, it) }
        assertEquals(1, fast.count { it == -1 }); assertFalse(1 in fast)

        val floor = PaceTarget(slow = 300.0, limit = PaceLimit.FASTER)
        val m2 = OffPaceMonitor()
        assertTrue((0L..60L).all { m2.feed(floor, 200.0, it) == 0 })
        assertEquals(1, (61L..90L).map { m2.feed(floor, 330.0, it) }.count { it == 1 })
    }

    @Test fun zoneWithLimitResolvesToOneSide() {
        val zones = listOf(PaceRange("easy", 400.0, 440.0, ""))
        val r = StepEngine.resolve(PaceTarget(zone = "easy", limit = PaceLimit.SLOWER), zones)!!
        assertEquals(PaceLimit.SLOWER, r.limit)
        assertEquals(400.0, r.bounds!!.first!!, 1e-9)
        assertNull(r.bounds!!.second)
    }

    @Test fun parsesOneSidedPaces() {
        listOf("slower than 11:30 /mi", "no faster than 11:30/mi", "max 11:30 /mi", "≥ 11:30/mi", "11:30/mi or slower", "11:30 /mi+").forEach { s ->
            val p = RunWorkoutTransfer.pace(s)
            assertNotNull(s, p)
            assertEquals(s, PaceLimit.SLOWER, p!!.limit)
            assertEquals(s, perKm("11:30"), p.bounds!!.first!!, 0.01) // the exact limit, no ±5 s
        }
        listOf("faster than 7:00 /mi", "under 7:00/mi", "≤ 7:00/mi", "7:00 /mi or faster").forEach { s ->
            val p = RunWorkoutTransfer.pace(s)!!
            assertEquals(s, PaceLimit.FASTER, p.limit)
            assertEquals(s, perKm("7:00"), p.bounds!!.second!!, 0.01)
        }
        RunWorkoutTransfer.pace("easy or slower")!!.let { assertEquals("easy", it.zone); assertEquals(PaceLimit.SLOWER, it.limit) }
        RunWorkoutTransfer.pace("tempo or faster")!!.let { assertEquals("tempo", it.zone); assertEquals(PaceLimit.FASTER, it.limit) }
        // Two-sided forms are unchanged.
        RunWorkoutTransfer.pace("8:15/mi")!!.let { assertNull(it.limit); assertEquals(10.0 / mile * 1000, it.slow!! - it.fast!!, 0.01) }
    }

    @Test fun oneSidedAndAutoFinishRoundTripThroughJson() {
        val def = RunWorkoutDef("Easy 30", listOf(
            RunStep.Single(StepType.RUN, StepLength(seconds = 1800.0), PaceTarget(zone = "easy", limit = PaceLimit.SLOWER)),
            RunStep.Single(StepType.COOLDOWN, StepLength(seconds = 300.0), PaceTarget(fast = perKm("11:30"), limit = PaceLimit.SLOWER)),
            RunStep.Single(StepType.WORK, StepLength(meters = 400.0), PaceTarget(slow = perKm("7:00"), limit = PaceLimit.FASTER)),
        ), autoFinish = true)
        val json = RunWorkoutTransfer.export(listOf(def), metric = false)
        assertTrue(json, json.contains("easy or slower"))
        assertTrue(json, json.contains("\"autoFinish\": true"))
        val back = RunWorkoutTransfer.parse(json)
        assertEquals(back.problems.toString(), 1, back.workouts.size)
        val b = back.workouts.single()
        assertEquals(true, b.autoFinish)
        val steps = StepEngine.flatten(b)
        assertEquals(StepType.RUN, steps[0].type)
        assertEquals(PaceLimit.SLOWER, steps[0].pace!!.limit)
        assertEquals(perKm("11:30"), steps[1].pace!!.bounds!!.first!!, 0.5)
        assertNull(steps[1].pace!!.bounds!!.second)
        assertEquals(PaceLimit.FASTER, steps[2].pace!!.limit)
        assertEquals(perKm("7:00"), steps[2].pace!!.bounds!!.second!!, 0.5)
        // Unset stays unset (the Settings default applies).
        assertNull(RunWorkoutTransfer.parse(RunWorkoutTransfer.export(listOf(def.copy(autoFinish = null)), false)).workouts.single().autoFinish)
    }

    @Test fun oneSidedText() {
        val t = WorkoutText.pace(PaceTarget(fast = perKm("11:30"), limit = PaceLimit.SLOWER), UnitSystem.IMPERIAL)!!
        assertTrue(t, t.contains("11:30") && t.contains("≥"))
        assertTrue(WorkoutText.pace(PaceTarget(zone = "easy", limit = PaceLimit.SLOWER), UnitSystem.IMPERIAL)!!.contains("or slower"))
    }

    // ---- auto-finish timing

    private val thirty = RunWorkoutDef("30 min", listOf(RunStep.Single(StepType.RUN, StepLength(seconds = 1800.0))), autoFinish = true)

    @Test fun endMarkIsTheEndOfTheLastStep() {
        val steps = StepEngine.flatten(thirty)
        // Moving time 0..1810 s at 3 m/s: the step ends at 1800 s / 5400 m, not at 1810 s.
        val secs = (0..1810).map { it.toDouble() }
        val meters = secs.map { it * 3 }
        assertNull(AutoFinish.endMark(steps, meters.take(1700), secs.take(1700)))
        val end = AutoFinish.endMark(steps, meters, secs)!!
        assertEquals(1800.0, end.second, 1.0)
        assertEquals(5400.0, end.first, 3.0)
    }

    @Test fun distanceStepEndMark() {
        val steps = StepEngine.flatten(RunWorkoutDef("5k", listOf(RunStep.Single(StepType.RUN, StepLength(meters = 5000.0)))))
        val secs = (0..1700).map { it.toDouble() }
        val end = AutoFinish.endMark(steps, secs.map { it * 3.2 }, secs)!!
        assertEquals(5000.0, end.first, 4.0)
        assertEquals(5000 / 3.2, end.second, 1.5)
    }

    @Test fun countdownAndTrim() {
        assertEquals(10, AutoFinish.secondsLeft(1_000, 1_000))
        assertEquals(7, AutoFinish.secondsLeft(1_000, 4_200))
        assertEquals(0, AutoFinish.secondsLeft(1_000, 30_000))
        val moving = (0L..100L).map { it * 1000 }
        assertEquals(60, AutoFinish.lastPointIndex(moving, 60.0))
        assertEquals(61, AutoFinish.lastPointIndex(moving, 60.4))
        assertEquals(100, AutoFinish.lastPointIndex(moving, 500.0))
    }

    @Test fun indoorDistanceFromTargetPaces() {
        val def = RunWorkoutDef("Tread", listOf(RunStep.Single(StepType.RUN, StepLength(seconds = 600.0), PaceTarget(300.0, 300.0))))
        val steps = StepEngine.flatten(def)
        val results = StepEngine.results(steps, listOf(0.0, 0.0), listOf(0.0, 600.0))
        assertEquals(2000.0, AutoFinish.indoorDistance(steps, results)!!, 1e-6)
        val noPace = StepEngine.flatten(thirty)
        assertNull(AutoFinish.indoorDistance(noPace, StepEngine.results(noPace, listOf(0.0, 0.0), listOf(0.0, 1800.0))))
    }

    @Test fun summaryIsSpokenWhenTheWorkoutEnds() {
        val c = Cues.finishedSummary(1200.0, 1.86 * mile, UnitSystem.IMPERIAL, indoor = false)
        assertTrue(c.speech, c.speech.startsWith("Workout complete, 20 minutes"))
        assertTrue(c.speech, c.speech.contains("1.86 miles") && c.speech.contains("per mile") && c.speech.endsWith("Saving in 10 seconds."))
        assertFalse(Cues.finishedSummary(1200.0, 0.0, UnitSystem.METRIC, indoor = true).speech.contains("kilomet"))

        val steps = StepEngine.flatten(thirty)
        val tracker = CueTracker(mile)
        tracker.feed(steps, 0, false, 0.0, 0, false, UnitSystem.IMPERIAL, autoFinish = true)
        val cues = tracker.feed(steps, 1, true, 5430.0, 1810, false, UnitSystem.IMPERIAL, autoFinish = true, endMark = 5400.0 to 1800.0)
        assertTrue(cues.toString(), cues.any { it.speech.startsWith("Workout complete, 30 minutes") })
        // Without auto-finish the plain "workout complete" cue stays.
        val t2 = CueTracker(mile); t2.feed(steps, 0, false, 0.0, 0, false, UnitSystem.IMPERIAL)
        assertFalse(t2.feed(steps, 1, true, 5430.0, 1810, false, UnitSystem.IMPERIAL).any { it.speech.contains("Saving") })
    }

    // ---- quick runs

    @Test fun quickRunDefs() {
        val d = QuickRun.def(seconds = 1800.0, easyCap = true)!!
        assertEquals(true, d.autoFinish)
        val s = StepEngine.flatten(d).single()
        assertEquals(1800.0, s.length.seconds!!, 0.0)
        assertEquals(PaceLimit.SLOWER, s.pace!!.limit); assertEquals("easy", s.pace!!.zone)
        assertNull(QuickRun.def(meters = 5000.0)!!.let { StepEngine.flatten(it).single().pace })
        assertNull(QuickRun.def())
        assertNull(QuickRun.def(seconds = 0.0))
        assertNull(QuickRun.def(seconds = 600.0, autoFinish = null)!!.autoFinish)
    }

    @Test fun plannedRunLengthFromFieldsOrText() {
        assertEquals(1500.0 to null, QuickRun.lengthOf(1500.0, null, "Easy", ""))
        assertEquals(2100.0 to null, QuickRun.lengthOf(null, null, "Easy run", "35 min conversational"))
        assertEquals(null to 5000.0, QuickRun.lengthOf(null, null, "Easy 5 km", ""))
        assertEquals(3 * mile, QuickRun.lengthOf(null, null, "Long run 3 mi", "")!!.second!!, 1e-6)
        assertNull(QuickRun.lengthOf(null, null, "Easy run", "conversational"))
    }
}
