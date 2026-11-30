package dev.gritmark.activity.route

import dev.gritmark.BuildConfig
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.track.GpxReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

class MapServiceException(message: String) : IOException(message)

data class Place(val title: String, val subtitle: String, val lat: Double, val lon: Double)

/**
 * The two online helpers of the route planner, both OpenStreetMap-based and key-free:
 * - Photon (photon.komoot.io) turns typed text into places. Only the text and the map's
 *   current centre (to rank nearby results first) are sent.
 * - BRouter (brouter.de) joins two points along roads and paths. Only those two points and the
 *   activity profile are sent; nothing about your recorded activities.
 * Neither is called unless you search or have "Follow roads & paths" on.
 */
@Singleton
class MapServices @Inject constructor() {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    suspend fun search(query: String, near: Pair<Double, Double>?): List<Place> =
        parsePlaces(get(searchUrl(query, near)))

    /** Path from [a] to [b] along ways suited to [type], as (lat, lon) points. */
    suspend fun route(a: Pair<Double, Double>, b: Pair<Double, Double>, type: ActivityType): List<Pair<Double, Double>> {
        val pts = GpxReader.read(get(routeUrl(a, b, type))).points
        if (pts.size < 2) throw MapServiceException("No path found between those points.")
        return pts
    }

    private suspend fun get(url: HttpUrl): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        try {
            http.newCall(req).execute().use { r ->
                when {
                    r.code == 429 -> throw MapServiceException("${url.host} is busy; try again in a minute.")
                    !r.isSuccessful -> throw MapServiceException(
                        if (url.host == BROUTER_HOST) "No path found there (${r.code}). Try a point closer to a road or path." else "Search failed (${r.code})."
                    )
                    else -> r.body.string()
                }
            }
        } catch (e: MapServiceException) {
            throw e
        } catch (e: java.net.UnknownHostException) {
            throw MapServiceException("Can't reach ${url.host}. Check that you're online.")
        } catch (e: java.net.SocketTimeoutException) {
            throw MapServiceException("${url.host} didn't answer in time.")
        } catch (e: IOException) {
            throw MapServiceException("Network error talking to ${url.host}.")
        }
    }

    companion object {
        const val PHOTON = "https://photon.komoot.io/api"
        const val BROUTER_HOST = "brouter.de"
        const val BROUTER = "https://$BROUTER_HOST/brouter"
        /** Route planner on the web whose GPX export imports straight into Gritmark. */
        const val PLANNER_WEB = "https://brouter.de/brouter-web/"
        const val USER_AGENT = "Gritmark/${BuildConfig.VERSION_NAME} (Android; personal route planner)"

        fun searchUrl(query: String, near: Pair<Double, Double>?): HttpUrl = PHOTON.toHttpUrl().newBuilder()
            .addQueryParameter("q", query.trim())
            .addQueryParameter("limit", "8")
            .apply {
                if (near != null) {
                    addQueryParameter("lat", fmt(near.first)); addQueryParameter("lon", fmt(near.second))
                }
                Locale.getDefault().language.takeIf { it in setOf("en", "de", "fr", "it") }?.let { addQueryParameter("lang", it) }
            }.build()

        /** BRouter's standard profiles: a foot profile for runs, walks and hikes, trekking for rides. */
        fun profile(type: ActivityType) = if (type == ActivityType.RIDE) "trekking" else "hiking-mountain"

        fun routeUrl(a: Pair<Double, Double>, b: Pair<Double, Double>, type: ActivityType): HttpUrl = BROUTER.toHttpUrl().newBuilder()
            .addQueryParameter("lonlats", "${fmt(a.second)},${fmt(a.first)}|${fmt(b.second)},${fmt(b.first)}")
            .addQueryParameter("profile", profile(type))
            .addQueryParameter("alternativeidx", "0")
            .addQueryParameter("format", "gpx")
            .build()

        private fun fmt(d: Double) = String.format(Locale.US, "%.6f", d)

        /** Photon GeoJSON → places: name (or street + number) and the rest of the address. */
        fun parsePlaces(json: String): List<Place> {
            val root = runCatching { Json.parseToJsonElement(json) as JsonObject }.getOrNull() ?: return emptyList()
            return (root["features"] as? JsonArray).orEmpty().mapNotNull { f ->
                val o = f as? JsonObject ?: return@mapNotNull null
                val c = ((o["geometry"] as? JsonObject)?.get("coordinates") as? JsonArray) ?: return@mapNotNull null
                val lon = (c.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val lat = (c.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val p = o["properties"] as? JsonObject ?: JsonObject(emptyMap())
                fun s(k: String) = (p[k] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                val street = listOfNotNull(s("street"), s("housenumber")).joinToString(" ").ifBlank { null }
                val title = s("name") ?: street ?: s("city") ?: return@mapNotNull null
                val rest = listOfNotNull(street.takeIf { it != title }, s("postcode"), s("city").takeIf { it != title }, s("state"), s("country"))
                Place(title, rest.distinct().joinToString(", "), lat, lon)
            }
        }
    }
}
