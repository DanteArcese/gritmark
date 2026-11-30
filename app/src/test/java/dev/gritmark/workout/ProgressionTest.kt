package dev.gritmark.workout

import dev.gritmark.workout.data.DoneSet
import dev.gritmark.workout.data.Exercise
import dev.gritmark.workout.data.Progression
import dev.gritmark.workout.data.ProgressionRule
import dev.gritmark.workout.data.SetTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressionTest {
    private val kg: (Double) -> String = { "${dev.gritmark.core.units.Format.number(it)} kg" }
    private val lb: (Double) -> String = { "${dev.gritmark.core.units.Format.number(it / Progression.LB)} lb" }
    private val accessory = Progression.targets(3, 10, 12, emptyList())

    @Test fun increments() {
        val squat = Exercise(name = "Back Squat", primaryMuscle = "Quads", equipment = "Barbell")
        val curl = Exercise(name = "Barbell Curl", primaryMuscle = "Biceps", equipment = "Barbell")
        val deadlift = Exercise(name = "Deadlift", primaryMuscle = "Back", equipment = "Barbell")
        assertEquals(5.0, Progression.defaultIncrementKg(squat, false), 1e-9)
        assertEquals(2.5, Progression.defaultIncrementKg(curl, false), 1e-9)
        assertEquals(5.0, Progression.defaultIncrementKg(deadlift, false), 1e-9) // by name
        assertEquals(10 * Progression.LB, Progression.defaultIncrementKg(squat, true), 1e-9)
        assertEquals(5 * Progression.LB, Progression.defaultIncrementKg(curl, true), 1e-9)
    }

    @Test fun doubleProgression() {
        val up = Progression.suggest(ProgressionRule.DOUBLE, accessory, List(3) { DoneSet(20.0, 12, null) }, 2.5, 2.5, kg)
        assertTrue(up.increased)
        assertEquals(List(3) { 22.5 to 10 }, up.sets)
        assertEquals("+2.5 kg: you hit 12, 12, 12 last time", up.reason)

        val stay = Progression.suggest(ProgressionRule.DOUBLE, accessory, listOf(DoneSet(20.0, 12, null), DoneSet(20.0, 11, null), DoneSet(20.0, 10, null)), 2.5, 2.5, kg)
        assertFalse(stay.increased)
        assertEquals(listOf(20.0 to 12, 20.0 to 11, 20.0 to 10), stay.sets)
        assertEquals("Stay at 20 kg until every set reaches 12 (last: 12, 11, 10)", stay.reason)

        // Fewer sets last time than planned: not all sets reached the top yet.
        assertFalse(Progression.suggest(ProgressionRule.DOUBLE, accessory, List(2) { DoneSet(20.0, 12, null) }, 2.5, 2.5, kg).increased)
    }

    private val topSet = listOf(
        SetTarget(5, 5, rpeMin = 8.0, rpeMax = 9.0),
        SetTarget(8, 8, percentOfFirst = 0.875),
        SetTarget(8, 8, percentOfFirst = 0.875, amrap = true),
    )

    @Test fun topSetProgresses() {
        val last = listOf(DoneSet(100.0, 5, 8.5), DoneSet(87.5, 8, null), DoneSet(87.5, 9, null))
        val s = Progression.suggest(ProgressionRule.TOP_SET, topSet, last, 5.0, 2.5, kg)
        assertTrue(s.increased)
        assertEquals(listOf(105.0 to 5, 92.5 to 8, 92.5 to 8), s.sets) // 105 × 0.875 = 91.875 → 92.5
        assertEquals("+5 kg: top set 5 reps @ RPE 8.5 last time", s.reason)
    }

    @Test fun topSetRepeatsWhenTooHardOrShort() {
        val hard = Progression.suggest(ProgressionRule.TOP_SET, topSet, listOf(DoneSet(100.0, 5, 9.5), DoneSet(87.5, 8, null), DoneSet(87.5, 8, null)), 5.0, 2.5, kg)
        assertFalse(hard.increased)
        assertEquals(100.0, hard.sets[0].first, 1e-9)
        assertEquals("Repeat 100 kg: top set was RPE 9.5 (target ≤ 9)", hard.reason)
        val short = Progression.suggest(ProgressionRule.TOP_SET, topSet, listOf(DoneSet(100.0, 4, 9.0)), 5.0, 2.5, kg)
        assertEquals("Repeat 100 kg: top set got 4 of 5", short.reason)
    }

    @Test fun amrapBeatByThreeEarnsTheJump() {
        val last = listOf(DoneSet(100.0, 4, 9.5), DoneSet(87.5, 8, null), DoneSet(87.5, 11, null))
        val s = Progression.suggest(ProgressionRule.TOP_SET, topSet, last, 5.0, 2.5, kg)
        assertTrue(s.increased)
        assertEquals("+5 kg: AMRAP set hit 11 (target 8)", s.reason)
    }

    @Test fun imperialRounding() {
        val last = listOf(DoneSet(225 * Progression.LB, 5, 8.0))
        val s = Progression.suggest(ProgressionRule.TOP_SET, topSet, last, 10 * Progression.LB, 5 * Progression.LB, lb)
        assertEquals(235.0, s.sets[0].first / Progression.LB, 1e-6)
        assertEquals(205.0, s.sets[1].first / Progression.LB, 1e-6) // 235 × 0.875 = 205.6 → 205
        assertEquals("+10 lb: top set 5 reps @ RPE 8 last time", s.reason)
    }

    @Test fun firstTimeAndNone() {
        val first = Progression.suggest(ProgressionRule.DOUBLE, accessory, emptyList(), 2.5, 2.5, kg)
        assertNull(first.reason); assertEquals(List(3) { 0.0 to 10 }, first.sets)
        val none = Progression.suggest(ProgressionRule.NONE, accessory, listOf(DoneSet(30.0, 9, null)), 2.5, 2.5, kg)
        assertEquals(List(3) { 30.0 to 9 }, none.sets)
    }

    @Test fun deload() {
        assertFalse(Progression.shouldDeload(listOf(100.0, 102.0)))
        assertTrue(Progression.shouldDeload(listOf(100.0, 105.0, 104.0, 105.0)))
        assertFalse(Progression.shouldDeload(listOf(100.0, 105.0, 104.0, 106.0)))
        assertEquals(2, Progression.deloadSetCount(4)); assertEquals(1, Progression.deloadSetCount(3)); assertEquals(1, Progression.deloadSetCount(1))
        assertEquals(8.0 to 9.0, Progression.rirToRpe(1.0, 2.0))
        assertEquals("5 @8–9", SetTarget(5, 5, 8.0, 9.0).label)
        assertEquals("8+ · 88%", SetTarget(8, 8, amrap = true, percentOfFirst = 0.875).label)
    }
}
