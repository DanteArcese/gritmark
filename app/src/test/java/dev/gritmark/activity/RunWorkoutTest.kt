package dev.gritmark.activity

import dev.gritmark.activity.goal.RunningMath
import dev.gritmark.activity.workout.CueTracker
import dev.gritmark.activity.workout.EBlock
import dev.gritmark.activity.workout.EStep
import dev.gritmark.activity.workout.PaceTarget
import dev.gritmark.activity.workout.RunStep
import dev.gritmark.activity.workout.RunWorkoutCodec
import dev.gritmark.activity.workout.RunWorkoutDef
import dev.gritmark.activity.workout.RunWorkoutEditing
import dev.gritmark.activity.workout.RunWorkoutTransfer
import dev.gritmark.activity.workout.StepEngine
import dev.gritmark.activity.workout.StepLength
import dev.gritmark.activity.workout.StepType
import dev.gritmark.core.units.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunWorkoutTest {
    private fun single(type: StepType, sec: Double? = null, m: Double? = null, pace: PaceTarget? = null) =
        RunStep.Single(type, StepLength(sec, m), pace)

    /** 2 min warm-up, 3 × (400 m work, 60 s recovery), 2 min cool-down. */
    private val intervals = RunWorkoutDef("Intervals", listOf(
        single(StepType.WARMUP, sec = 120.0),
        RunStep.Repeat(3, listOf(single(StepType.WORK, m = 400.0, pace = PaceTarget(zone = "interval")), single(StepType.RECOVERY, sec = 60.0))),
        single(StepType.COOLDOWN, sec = 120.0),
    ))

    /** Steady 3 m/s, one point per second. */
    private fun series(seconds: Int, mps: Double = 3.0) = List(seconds + 1) { it * mps } to List(seconds + 1) { it.toDouble() }

    @Test fun flattenExpandsRepeats() {
        val f = StepEngine.flatten(intervals)
        assertEquals(8, f.size)
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7), f.map { it.index })
        assertEquals("Rep 2/3", f[3].rep)
        assertEquals(StepType.COOLDOWN, f.last().type)
    }

    @Test fun progressWalksTimeAndDistanceSteps() {
        val f = StepEngine.flatten(intervals)
        val (m, t) = series(100)
        StepEngine.progress(f, m, t).let { assertEquals(0, it.index); assertEquals(20.0, it.remaining, 1e-6) }
        val (m2, t2) = series(200)
        // 120 s warm-up (360 m), then 400 m work at 3 m/s = 133.3 s → still in work at 200 s.
        StepEngine.progress(f, m2, t2).let { p ->
            assertEquals(1, p.index); assertEquals(360.0, p.startMeters, 1e-6)
            assertEquals(400.0 - (600 - 360), p.remaining, 1e-6)
        }
        val (m3, t3) = series(2000)
        assertTrue(StepEngine.progress(f, m3, t3).done)
        val r = StepEngine.results(f, m3, t3)
        assertEquals(8, r.size)
        assertEquals(400.0, r[1].meters, 1e-6); assertEquals(133.33, r[1].seconds, 0.01)
        assertEquals(60.0, r[2].seconds, 1e-6)
        // Every step starts where the previous ended.
        assertEquals(r.sumOf { it.seconds }, 120 + 3 * (400 / 3.0 + 60) + 120, 1e-6)
    }

    @Test fun skipEndsTheStepWhereTapped() {
        val f = StepEngine.flatten(intervals)
        val (m, t) = series(100)
        val p = StepEngine.progress(f, m, t, skips = listOf(30.0))
        assertEquals(1, p.index); assertEquals(90.0, p.startMeters, 1e-6); assertEquals(30.0, p.startSeconds, 1e-6)
        assertEquals(30.0, StepEngine.results(f, m, t, listOf(30.0)).single().seconds, 1e-6)
        // A skip tapped after the last fix still advances.
        assertEquals(1, StepEngine.progress(f, m, t, skips = listOf(100.0)).index)
        assertEquals(2, StepEngine.progress(f, m, t, skips = listOf(30.0, 100.0)).index)
    }

    @Test fun zonesResolveFromTrainingPaces() {
        val zones = RunningMath.zones(25 * 60.0) // 5:00 /km 5K
        val r = StepEngine.resolveDef(intervals, zones)
        val work = (r.steps[1] as RunStep.Repeat).steps[0].pace!!
        assertEquals(291.0, work.fast!!, 0.5); assertEquals(300.0, work.slow!!, 0.5); assertEquals("interval", work.zone)
        // No zones known → zone targets dropped, the step stays.
        assertNull((StepEngine.resolveDef(intervals, emptyList()).steps[1] as RunStep.Repeat).steps[0].pace)
    }

    @Test fun parsesForgivingJson() {
        val text = """
            Here you go:
            ```json
            {"workouts": [{"name": "6x400", "steps": [
              {"type": "warm-up", "time": "10:00", "pace": "easy"},
              {"repeat": 6, "steps": [{"type": "interval", "distance": "400m", "pace": "1:30-1:35 /400m"}, {"type": "jog", "duration": "90 s"}]},
              {"type": "cooldown", "time": "10 min"},
              {"type": "work", "distance": "1 mi", "pace": "8:00/mi"},
              {"type": "work"}
            ]}]}
            ```
        """.trimIndent()
        val p = RunWorkoutTransfer.parse(text)
        val w = p.workouts.single()
        assertEquals("6x400", w.name)
        assertEquals(4, w.steps.size)
        assertEquals(600.0, (w.steps[0] as RunStep.Single).length.seconds!!, 1e-6)
        assertEquals("easy", (w.steps[0] as RunStep.Single).pace!!.zone)
        val rep = w.steps[1] as RunStep.Repeat
        assertEquals(6, rep.times); assertEquals(StepType.RECOVERY, rep.steps[1].type); assertEquals(90.0, rep.steps[1].length.seconds!!, 1e-6)
        val mile = w.steps[3] as RunStep.Single
        assertEquals(1609.344, mile.length.meters!!, 1e-6)
        assertEquals(480 / 1.609344, (mile.pace!!.fast!! + mile.pace!!.slow!!) / 2, 0.5)
        assertTrue(p.problems.any { "needs a" in it })
        // Paces per 400 m, per mile in words, per km by default.
        assertEquals(250.0, RunWorkoutTransfer.pace("1:40-1:50 /400m")!!.fast!!, 1e-6)
        assertEquals(275.0, RunWorkoutTransfer.pace("1:40-1:50 /400 m")!!.slow!!, 1e-6)
        assertEquals(300.0, RunWorkoutTransfer.pace("8:03 per mile")!!.let { (it.fast!! + it.slow!!) / 2 }, 1.0)
        assertEquals(295.0, RunWorkoutTransfer.pace("5:00")!!.fast!!, 1e-6)
    }

    @Test fun exportRoundTrips() {
        val text = RunWorkoutTransfer.export(listOf(intervals), metric = true)
        val back = RunWorkoutTransfer.parse(text).workouts.single()
        assertEquals(StepEngine.flatten(intervals).map { it.length }, StepEngine.flatten(back).map { it.length })
        assertEquals(StepEngine.flatten(intervals).map { it.type }, StepEngine.flatten(back).map { it.type })
        // Storage codec too.
        assertEquals(intervals, RunWorkoutCodec.decode(RunWorkoutCodec.encode(intervals)))
        assertEquals(listOf(12.5, 300.0), RunWorkoutCodec.skips("12.5,300"))
    }

    @Test fun editorParsesUnitsAndValidates() {
        val u = UnitSystem.IMPERIAL
        assertEquals(720.0, RunWorkoutEditing.parseDuration("12")!!, 1e-6)
        assertEquals(90.0, RunWorkoutEditing.parseDuration("1:30")!!, 1e-6)
        assertEquals(400.0, RunWorkoutEditing.parseDistance("400", u)!!, 1e-6)
        assertEquals(2 * 1609.344, RunWorkoutEditing.parseDistance("2", u)!!, 1e-6)
        assertEquals(1500.0, RunWorkoutEditing.parseDistance("1.5 km", u)!!, 1e-6)

        val k = RunWorkoutEditing::key
        val (def, errs) = RunWorkoutEditing.build("Tempo", "", listOf(
            EBlock(k(), null, listOf(EStep(k(), StepType.WARMUP, true, "10", "easy"))),
            EBlock(k(), 2, listOf(EStep(k(), StepType.WORK, true, "8", "8:00-8:10"), EStep(k(), StepType.RECOVERY, true, "2"))),
        ), u)
        assertTrue(errs.toString(), errs.isEmpty())
        val work = (def!!.steps[1] as RunStep.Repeat).steps[0]
        assertEquals(480 / 1.609344, work.pace!!.fast!!, 0.1)
        // And back to text in the same units.
        val again = RunWorkoutEditing.toEdit(def, u)
        assertEquals("8:00", again[1].steps[0].pace.substringBefore("-"))
        assertEquals("8", again[1].steps[0].length)

        val (bad, problems) = RunWorkoutEditing.build("", "", listOf(EBlock(k(), null, listOf(EStep(k(), length = "")))), u)
        assertNull(bad); assertEquals(2, problems.size)
    }

    @Test fun cueTrackerAnnouncesStepsAndSplits() {
        val f = StepEngine.flatten(intervals)
        val t = CueTracker(1000.0)
        val first = t.feed(f, 0, false, 0.0, 0, spokenSplits = true, UnitSystem.METRIC)
        assertTrue(first.single().speech.startsWith("Warm-up, 2 minutes"))
        assertTrue(t.feed(f, 0, false, 300.0, 100, true, UnitSystem.METRIC).isEmpty())
        val work = t.feed(f, 1, false, 999.0, 333, true, UnitSystem.METRIC).single()
        assertTrue(work.speech, work.speech.startsWith("Rep 1 of 3. Work, 400 meters"))
        assertTrue(work.alert)
        val split = t.feed(f, 1, false, 1001.0, 334, true, UnitSystem.METRIC).single()
        assertFalse(split.alert); assertTrue(split.speech, split.speech.startsWith("1 kilometer"))
        val done = t.feed(f, f.size, true, 3000.0, 900, false, UnitSystem.METRIC)
        assertTrue(done.single().speech.startsWith("Workout complete"))
        assertNotNull(done)
    }
}
