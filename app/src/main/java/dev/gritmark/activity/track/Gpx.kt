package dev.gritmark.activity.track

import java.time.Instant

/** GPX 1.1 writer. One <trkseg> per recording segment (pauses split segments). */
object Gpx {
    fun write(name: String, type: ActivityType, points: List<Pair<GpsSample, Int>>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<gpx version="1.1" creator="Gritmark" xmlns="http://www.topografix.com/GPX/1/1">""").append('\n')
        append("  <metadata><name>").append(esc(name)).append("</name>")
        points.firstOrNull()?.let { append("<time>").append(Instant.ofEpochMilli(it.first.time)).append("</time>") }
        append("</metadata>\n")
        append("  <trk><name>").append(esc(name)).append("</name><type>").append(type.name.lowercase()).append("</type>\n")
        points.groupBy { it.second }.toSortedMap().values.forEach { seg ->
            append("    <trkseg>\n")
            seg.forEach { (p, _) ->
                append("      <trkpt lat=\"").append(p.lat).append("\" lon=\"").append(p.lon).append("\">")
                p.altitude?.let { append("<ele>").append(String.format(java.util.Locale.US, "%.1f", it)).append("</ele>") }
                append("<time>").append(Instant.ofEpochMilli(p.time)).append("</time></trkpt>\n")
            }
            append("    </trkseg>\n")
        }
        append("  </trk>\n</gpx>\n")
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
