package dev.gritmark.activity

import dev.gritmark.activity.route.MapServices
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.track.GpxReader
import dev.gritmark.activity.track.RouteDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutePlannerTest {
    private fun fixture(n: String) = javaClass.classLoader!!.getResource("fixtures/$n")!!.readText()
    private val a = 47.0 to 8.0
    private val b = 47.001 to 8.001
    private val c = 47.002 to 8.0

    @Test fun draftJoinsLegsAndUndoes() {
        val road = listOf(47.0001 to 8.0001, 47.0005 to 8.0002, b)
        val d = RouteDraft().add(a).add(b, road).add(c)
        assertEquals(listOf(a, b, c), d.waypoints)
        // The tapped start is kept even though the router snapped it; shared points appear once.
        assertEquals(listOf(a, 47.0001 to 8.0001, 47.0005 to 8.0002, b, c), d.path)
        assertEquals(listOf(a, 47.0001 to 8.0001, 47.0005 to 8.0002, b), d.undo().path)
        assertEquals(listOf(a), d.undo().undo().path)
        // Out & back retraces the same roads.
        val ob = RouteDraft().add(a).add(b, road).outAndBack()
        assertEquals(listOf(a, b, a), ob.waypoints)
        assertEquals(ob.path.reversed(), ob.path)
        // Existing straight routes load as waypoints.
        assertEquals(listOf(a, b, c), RouteDraft.of(listOf(a, b, c)).path)
    }

    @Test fun urls() {
        val r = MapServices.routeUrl(a, b, ActivityType.RUN)
        assertEquals("brouter.de", r.host)
        assertEquals("8.000000,47.000000|8.001000,47.001000", r.queryParameter("lonlats")) // lon,lat order
        assertEquals("hiking-mountain", r.queryParameter("profile"))
        assertEquals("gpx", r.queryParameter("format"))
        assertEquals("trekking", MapServices.profile(ActivityType.RIDE))
        val s = MapServices.searchUrl(" 1 Market St ", 37.7 to -122.4)
        assertEquals("photon.komoot.io", s.host)
        assertEquals("1 Market St", s.queryParameter("q"))
        assertEquals("37.700000", s.queryParameter("lat"))
        assertTrue(s.queryParameter("limit") != null)
    }

    @Test fun parsesResponses() {
        val places = MapServices.parsePlaces(fixture("photon_search.json"))
        assertEquals(2, places.size)
        assertEquals("Zürich HB", places[0].title)
        assertEquals("Bahnhofplatz, 8001, Zürich, Switzerland", places[0].subtitle)
        assertEquals(47.3769 to 8.5417, places[0].lat to places[0].lon)
        assertEquals("Market Street 1", places[1].title) // no name: street + number
        assertEquals(emptyList<Any>(), MapServices.parsePlaces("not json"))

        val path = GpxReader.read(fixture("brouter_route.gpx")).points
        assertEquals(4, path.size)
        assertEquals(47.3769 to 8.5417, path.first())
    }
}
