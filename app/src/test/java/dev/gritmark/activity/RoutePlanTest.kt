package dev.gritmark.activity

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.record.RecordingController
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.track.GpxReader
import dev.gritmark.activity.track.RoutePlan
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoutePlanTest {
    private val km = 1 / 111.19508 // degrees of latitude per km
    private val square = listOf(45.0 to 7.0, 45.0 + km to 7.0, 45.0 + 2 * km to 7.0)

    @Test fun distanceLoopOutAndBack() {
        assertEquals(2000.0, RoutePlan.distance(square), 1.0)
        assertEquals(4000.0, RoutePlan.distance(RoutePlan.outAndBack(square)), 1.0)
        assertEquals(4000.0, RoutePlan.distance(RoutePlan.closeLoop(square)), 1.0) // straight line back
        assertEquals(square, RoutePlan.closeLoop(RoutePlan.closeLoop(square)).dropLast(1))
        assertEquals(1000.0, RoutePlan.remaining(square, 45.0 + km + 0.00001, 7.0), 1.0)
    }

    @Test fun encodeDecode() {
        val pts = listOf(47.123456 to -122.654321, 0.0 to 0.0)
        assertEquals(pts, RoutePlan.decode(RoutePlan.encode(pts)))
        assertTrue(RoutePlan.decode("junk;1,2;3,x").let { it == listOf(1.0 to 2.0) })
    }

    @Test fun gpxReader() {
        val trk = """<?xml version="1.0"?><gpx><metadata><name>Lake &amp; Hill loop</name></metadata>
            <trk><trkseg><trkpt lat="47.1" lon="-122.2"><ele>5</ele></trkpt><trkpt lon='-122.3' lat='47.2'/></trkseg></trk></gpx>"""
        val r = GpxReader.read(trk)
        assertEquals("Lake & Hill loop", r.name)
        assertEquals(listOf(47.1 to -122.2, 47.2 to -122.3), r.points)
        val rte = GpxReader.read("""<gpx><rte><rtept lat="1" lon="2"/><rtept lat="3" lon="4"/></rte><wpt lat="9" lon="9"/></gpx>""")
        assertEquals(listOf(1.0 to 2.0, 3.0 to 4.0), rte.points) // route points beat waypoints
        assertNull(GpxReader.read("<gpx/>").name)
        assertTrue(GpxReader.read("not xml").points.isEmpty())
    }

    @Test fun recordingFollowsPlannedRoute() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        val repo = ActivityRepository(db, HealthConnectManager(ctx))
        val routeId = repo.saveRoute(0, "Two k", square)
        assertEquals(2000.0, repo.route(routeId)!!.distanceMeters, 1.0)
        assertTrue(repo.importGpxRoute("<gpx><trk><trkpt lat=\"1\" lon=\"1\"/></trk></gpx>", "x") == null) // too short

        val rec = RecordingController(ctx, repo)
        val id = rec.start(ActivityType.RUN, routeId, now = 0)
        val live = rec.stats.value!!
        assertEquals("Two k", live.plannedName)
        assertEquals(2000.0, live.remainingMeters!!, 1.0)
        assertEquals(routeId, repo.get(id)!!.plannedRouteId)
        rec.discard()
        db.close()
    }
}
