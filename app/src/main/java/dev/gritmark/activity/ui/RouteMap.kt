package dev.gritmark.activity.ui

import android.graphics.Color
import android.graphics.DashPathEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.Overlay

/**
 * OpenStreetMap view (osmdroid, no API key).
 * - [route]: recorded track, (lat, lon) with null between segments (orange).
 * - [planned]: a planned route drawn underneath (blue, dashed).
 * - [follow] keeps the latest recorded point centred; otherwise the map fits the content once.
 * - [onTap] makes the map editable (route planner); [waypoints] marks each planned point.
 * - [center]/[zoom]: where to start when there's nothing to fit yet.
 */
@Composable
fun RouteMap(
    route: List<Pair<Double, Double>?>,
    modifier: Modifier = Modifier,
    follow: Boolean = false,
    planned: List<Pair<Double, Double>> = emptyList(),
    onTap: ((Double, Double) -> Unit)? = null,
    waypoints: Boolean = false,
    center: Pair<Double, Double>? = null,
    zoom: Double = 16.0,
    /** Dots to draw instead of every planned point (the tapped waypoints of a snapped route). */
    markers: List<Pair<Double, Double>>? = null,
    /** The phone's position, drawn as a blue dot. */
    here: Pair<Double, Double>? = null,
    /** Move the map to [focus] whenever [focusKey] changes (search result, my location). */
    focus: Pair<Double, Double>? = null,
    focusKey: Int = 0,
) {
    val context = LocalContext.current
    val tap by rememberUpdatedState(onTap)
    val map = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(zoom)
        }
    }
    val tapOverlay = remember {
        MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean { tap?.invoke(p.latitude, p.longitude); return tap != null }
            override fun longPressHelper(p: GeoPoint) = false
        })
    }
    val fitted = remember { booleanArrayOf(false) }
    val lastFocus = remember { intArrayOf(0) }
    DisposableEffect(Unit) { map.onResume(); onDispose { map.onPause(); map.onDetach() } }

    // osmdroid can paint outside its bounds inside Compose; clip it to its box.
    AndroidView({ map }, modifier.clipToBounds()) { m ->
        m.overlays.clear()
        m.overlays += tapOverlay
        if (planned.size >= 2) m.overlays += Polyline(m).apply {
            setPoints(planned.map { GeoPoint(it.first, it.second) })
            outlinePaint.color = Color.rgb(43, 111, 138)
            outlinePaint.strokeWidth = 9f
            if (onTap == null) outlinePaint.pathEffect = DashPathEffect(floatArrayOf(24f, 16f), 0f)
        }
        if (waypoints && planned.isNotEmpty()) m.overlays += WaypointDots(markers ?: planned, m.context.resources.displayMetrics.density)
        here?.let { m.overlays += HereDot(it, m.context.resources.displayMetrics.density) }
        val segments = mutableListOf<MutableList<GeoPoint>>(mutableListOf())
        route.forEach { p -> if (p == null) segments.add(mutableListOf()) else segments.last().add(GeoPoint(p.first, p.second)) }
        segments.filter { it.size >= 2 }.forEach { pts ->
            m.overlays += Polyline(m).apply {
                setPoints(pts)
                outlinePaint.color = Color.rgb(255, 107, 44)
                outlinePaint.strokeWidth = 10f
            }
        }
        val recorded = segments.flatten()
        val all = recorded + planned.map { GeoPoint(it.first, it.second) }
        if (focus != null && focusKey != lastFocus[0]) {
            lastFocus[0] = focusKey; fitted[0] = true
            m.controller.setZoom(maxOf(m.zoomLevelDouble, 16.0)); m.controller.animateTo(GeoPoint(focus.first, focus.second))
        }
        when {
            follow && recorded.isNotEmpty() -> m.controller.setCenter(recorded.last())
            !fitted[0] && all.size >= 2 -> { fitted[0] = true; m.post { m.zoomToBoundingBox(BoundingBox.fromGeoPoints(all).increaseByScale(1.3f), false) } }
            !fitted[0] && all.size == 1 -> { fitted[0] = true; m.controller.setCenter(all.first()) }
            !fitted[0] && center != null -> { fitted[0] = true; m.controller.setCenter(GeoPoint(center.first, center.second)) }
        }
        m.invalidate()
    }
}

/** Fixed-size dots (in screen pixels, not meters) on each planned point; the start is green. */
private class WaypointDots(private val points: List<Pair<Double, Double>>, density: Float) : Overlay() {
    private val radius = 7f * density
    private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val ring = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; color = Color.WHITE; strokeWidth = 2.5f * density
    }
    private val pt = android.graphics.Point()

    override fun draw(c: android.graphics.Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        points.forEachIndexed { i, (lat, lon) ->
            map.projection.toPixels(GeoPoint(lat, lon), pt)
            fill.color = if (i == 0) Color.rgb(78, 125, 58) else Color.rgb(43, 111, 138)
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), radius, fill)
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), radius, ring)
        }
    }
}

/** "You are here": a blue dot with a white ring. */
private class HereDot(private val at: Pair<Double, Double>, density: Float) : Overlay() {
    private val radius = 8f * density
    private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(33, 118, 255) }
    private val ring = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; color = Color.WHITE; strokeWidth = 3f * density
    }
    private val pt = android.graphics.Point()

    override fun draw(c: android.graphics.Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        map.projection.toPixels(GeoPoint(at.first, at.second), pt)
        c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), radius, fill)
        c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), radius, ring)
    }
}
