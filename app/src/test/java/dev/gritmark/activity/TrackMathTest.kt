package dev.gritmark.activity

import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.track.GpsMath
import dev.gritmark.activity.track.GpsSample
import dev.gritmark.activity.track.Gpx
import dev.gritmark.activity.track.SplitMath
import dev.gritmark.activity.track.TrackAccumulator
import dev.gritmark.activity.track.TrackSeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TrackMathTest {
    private val mPerDegLat = 111_195.08

    /** Builds 1 Hz fixes heading north from [startLat] at [speeds] (m/s, one per second). */
    private fun track(speeds: List<Double>, t0: Long = 0, startLat: Double = 45.0, alt: (Int) -> Double? = { null },
                      noiseM: Double = 0.0, rnd: Random = Random(1)): List<GpsSample> {
        var lat = startLat
        return speeds.mapIndexed { i, v ->
            if (i > 0) lat += v / mPerDegLat
            val nLat = if (noiseM > 0) (rnd.nextDouble() * 2 - 1) * noiseM / mPerDegLat else 0.0
            GpsSample(t0 + i * 1000L, lat + nLat, 7.0, alt(i), 5.0, v)
        }
    }

    @Test fun haversine() {
        assertEquals(mPerDegLat, GpsMath.distance(0.0, 0.0, 1.0, 0.0), 0.5)
        assertEquals(mPerDegLat / 2, GpsMath.distance(60.0, 0.0, 60.0, 1.0), 2.0) // cos(60°)
    }

    @Test fun steadyRun() {
        val acc = TrackAccumulator(ActivityType.RUN)
        track(List(1001) { 10.0 / 3 }).forEach { acc.add(it) }
        assertEquals(3333.3, acc.distance, 15.0) // smoothing lag + last partial step
        assertEquals(1000_000L, acc.movingMs)
        assertEquals(10.0 / 3, acc.averageSpeed(), 0.01)
        assertEquals(10.0 / 3, acc.currentSpeed(), 0.05)
    }

    @Test fun standingStillWithJitterAddsNoDistance() {
        val acc = TrackAccumulator(ActivityType.RUN)
        track(List(300) { 0.0 }, noiseM = 4.5).forEach { acc.add(it) } // accuracy reported as 5 m
        // i.i.d. noise this large is harsher than real GPS (which drifts slowly); a few metres is fine
        assertTrue("distance ${acc.distance}", acc.distance < 20.0)
        assertTrue(acc.autoPaused)
        assertTrue(acc.movingMs <= 10_000)
    }

    @Test fun rejectsTeleportsAndInaccurateFixes() {
        val acc = TrackAccumulator(ActivityType.RUN)
        val pts = track(List(20) { 3.0 })
        pts.take(10).forEach { acc.add(it) }
        assertFalse(acc.add(pts[10].copy(lat = pts[10].lat + 0.01))) // 1.1 km in a second
        assertFalse(acc.add(pts[10].copy(accuracy = 80.0)))
        assertFalse(acc.add(pts[5]))                                 // out of order
        pts.drop(10).forEach { acc.add(it) }
        assertEquals(57.0, acc.distance, 12.0)
    }

    @Test fun manualPauseStartsNewSegment() {
        val acc = TrackAccumulator(ActivityType.RIDE, autoPause = false)
        track(List(61) { 5.0 }).forEach { acc.add(it) }
        acc.pause()
        // resumes 2 km further north 10 minutes later: the gap must not count
        track(List(61) { 5.0 }, t0 = 660_000, startLat = 45.0 + 2300 / mPerDegLat).forEach { acc.add(it) }
        acc.finish()
        assertEquals(600.0, acc.distance, 3.0)
        assertEquals(120_000L, acc.movingMs)
        assertEquals(1, acc.points.last().segment)
    }

    @Test fun autoPauseStopsTheClock() {
        val acc = TrackAccumulator(ActivityType.RUN)
        track(List(300) { 3.0 } + List(120) { 0.0 } + List(300) { 3.0 }).forEach { acc.add(it) }
        // ~600 s running; the stop costs at most the 10 s detection window plus restart lag
        assertTrue("moving ${acc.movingMs}", acc.movingMs in 599_000..625_000)
        assertEquals(1797.0, acc.distance, 10.0)
    }

    @Test fun elevationGainIgnoresNoise() {
        val rnd = Random(7)
        val climb = TrackAccumulator(ActivityType.HIKE)
        track(List(501) { 1.0 }, alt = { 100 + it * 0.1 + (rnd.nextDouble() * 2 - 1) }).forEach { climb.add(it) }
        assertEquals(50.0, climb.elevationGain, 5.0)

        val flat = TrackAccumulator(ActivityType.HIKE)
        track(List(501) { 1.0 }, alt = { 100 + (rnd.nextDouble() * 3 - 1.5) }).forEach { flat.add(it) }
        assertTrue("flat gain ${flat.elevationGain}", flat.elevationGain < 6.0)
    }

    @Test fun splits() {
        val acc = TrackAccumulator(ActivityType.RUN, autoPause = false)
        track(List(751) { 10.0 / 3 }).forEach { acc.add(it) } // 2.5 km at 5:00/km
        acc.finish()
        val splits = SplitMath.splits(TrackSeries.of(acc.points), 1000.0)
        assertEquals(3, splits.size)
        assertEquals(300.0, splits[0].seconds, 3.0)  // smoothing delays the start by ~2 s
        assertEquals(300.0, splits[1].seconds, 1.0)
        assertEquals(500.0, splits[2].distanceMeters, 3.0)
        assertEquals(150.0, splits[2].seconds, 3.0)
    }

    @Test fun bestEffort() {
        val acc = TrackAccumulator(ActivityType.RUN, autoPause = false)
        track(List(400) { 1000.0 / 300 } + List(240) { 1000.0 / 240 } + List(300) { 1000.0 / 300 }).forEach { acc.add(it) }
        val s = TrackSeries.of(acc.points)
        assertEquals(240.0, SplitMath.bestEffort(s, 1000.0)!!, 3.0)
        assertNull(SplitMath.bestEffort(s, 5000.0))
    }

    @Test fun replayMatchesLive() {
        val live = TrackAccumulator(ActivityType.RUN)
        val pts = track(List(200) { 3.0 } + List(60) { 0.0 } + List(200) { 3.0 }, noiseM = 1.0)
        pts.forEach { live.add(it) }
        live.finish()
        val replay = TrackAccumulator.replay(ActivityType.RUN, pts.map { it to 0 })
        assertEquals(live.distance, replay.distance, 1e-9)
        assertEquals(live.movingMs, replay.movingMs)
    }

    @Test fun gpx() {
        val pts = track(List(3) { 3.0 }, alt = { 12.0 }).map { it to 0 } + track(List(2) { 3.0 }, t0 = 10_000).map { it to 1 }
        val xml = Gpx.write("Morning <run>", ActivityType.RUN, pts)
        assertEquals(2, Regex("<trkseg>").findAll(xml).count())
        assertEquals(5, Regex("<trkpt ").findAll(xml).count())
        assertTrue(xml.contains("Morning &lt;run&gt;"))
        assertTrue(xml.contains("<ele>12.0</ele>"))
        assertTrue(xml.contains("<time>1970-01-01T00:00:00Z</time>"))
    }
}
