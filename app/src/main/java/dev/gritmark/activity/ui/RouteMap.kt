package dev.gritmark.activity.ui

import android.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline

/**
 * OpenStreetMap route (osmdroid, no API key). [route] holds (lat, lon) with null between
 * segments. [follow] keeps the latest point centred (live recording); otherwise the map fits
 * the whole route once.
 */
@Composable
fun RouteMap(route: List<Pair<Double, Double>?>, modifier: Modifier = Modifier, follow: Boolean = false) {
    val context = LocalContext.current
    val map = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(16.0)
        }
    }
    val fitted = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) { map.onResume(); onDispose { map.onPause(); map.onDetach() } }

    // osmdroid can paint outside its bounds inside Compose; clip it to its box.
    AndroidView({ map }, modifier.clipToBounds()) { m ->
        m.overlays.clear()
        val segments = mutableListOf<MutableList<GeoPoint>>(mutableListOf())
        route.forEach { p -> if (p == null) segments.add(mutableListOf()) else segments.last().add(GeoPoint(p.first, p.second)) }
        segments.filter { it.size >= 2 }.forEach { pts ->
            m.overlays += Polyline(m).apply {
                setPoints(pts)
                outlinePaint.color = Color.rgb(255, 107, 44)
                outlinePaint.strokeWidth = 10f
            }
        }
        val all = segments.flatten()
        if (all.isNotEmpty()) {
            if (follow) m.controller.setCenter(all.last())
            else if (!fitted[0]) {
                fitted[0] = true
                if (all.size == 1) m.controller.setCenter(all.first())
                else m.post { m.zoomToBoundingBox(BoundingBox.fromGeoPoints(all).increaseByScale(1.3f), false) }
            }
        }
        m.invalidate()
    }
}
