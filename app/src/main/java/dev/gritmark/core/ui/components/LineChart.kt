package dev.gritmark.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

data class ChartPoint(val x: Double, val y: Double)

/**
 * Minimal line chart: line + dots, y range labels on the left and x labels underneath.
 * [trend] draws a second (smoothed) line over the same x axis.
 */
@Composable
fun LineChart(
    points: List<ChartPoint>,
    modifier: Modifier = Modifier,
    yLabel: (Double) -> String = { it.toInt().toString() },
    xLabel: (Double) -> String = { "" },
    trend: List<ChartPoint>? = null,
    color: Color = MaterialTheme.colorScheme.primary,
    trendColor: Color = MaterialTheme.colorScheme.tertiary,
) {
    if (points.isEmpty()) {
        Text("No data yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val all = points + (trend ?: emptyList())
    val minX = all.minOf { it.x }; val maxX = all.maxOf { it.x }
    var minY = all.minOf { it.y }; var maxY = all.maxOf { it.y }
    if (maxY - minY < 1e-9) { minY -= 1; maxY += 1 }
    val pad = (maxY - minY) * 0.1; minY -= pad; maxY += pad
    val grid = MaterialTheme.colorScheme.outlineVariant

    Column(modifier) {
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.height(160.dp).padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(yLabel(maxY), style = MaterialTheme.typography.labelSmall)
                Text(yLabel(minY), style = MaterialTheme.typography.labelSmall)
            }
            Canvas(Modifier.weight(1f).height(160.dp)) {
                fun px(p: ChartPoint) = Offset(
                    x = if (maxX == minX) size.width / 2 else ((p.x - minX) / (maxX - minX) * size.width).toFloat(),
                    y = (size.height - (p.y - minY) / (maxY - minY) * size.height).toFloat(),
                )
                for (i in 0..3) {
                    val y = size.height * i / 3f
                    drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                fun line(ps: List<ChartPoint>, c: Color, width: Float) {
                    if (ps.size < 2) return
                    val path = Path()
                    ps.forEachIndexed { i, p -> val o = px(p); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
                    drawPath(path, c, style = Stroke(width = width))
                }
                line(points, if (trend != null) c(color, 0.5f) else color, 4f)
                if (points.size <= 60) points.forEach { drawCircle(color, 6f, px(it)) }
                trend?.let { line(it, trendColor, 5f) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 40.dp, top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(xLabel(minX), style = MaterialTheme.typography.labelSmall)
            if (maxX != minX) Text(xLabel(maxX), style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun c(color: Color, alpha: Float) = color.copy(alpha = alpha)

/** Simple vertical bar chart with a label under each bar. */
@Composable
fun BarChart(values: List<Pair<String, Double>>, modifier: Modifier = Modifier, valueLabel: (Double) -> String = { it.toInt().toString() }, color: Color = MaterialTheme.colorScheme.secondary) {
    val max = (values.maxOfOrNull { it.second } ?: 0.0).coerceAtLeast(1e-9)
    Column(modifier) {
        Text("max ${valueLabel(values.maxOfOrNull { it.second } ?: 0.0)}", style = MaterialTheme.typography.labelSmall)
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val n = values.size.coerceAtLeast(1)
            val slot = size.width / n
            values.forEachIndexed { i, (_, v) ->
                val h = (v / max * size.height).toFloat()
                drawRect(color, topLeft = Offset(i * slot + slot * 0.15f, size.height - h), size = androidx.compose.ui.geometry.Size(slot * 0.7f, h))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            values.forEach { (label, _) ->
                Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1)
            }
        }
    }
}
