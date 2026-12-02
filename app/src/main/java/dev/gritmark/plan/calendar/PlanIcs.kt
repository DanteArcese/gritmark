package dev.gritmark.plan.calendar

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** iCalendar (.ics, RFC 5545) export of plan events, for people who'd rather not grant calendar access. */
object PlanIcs {
    private val utc = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

    fun build(calendarName: String, events: List<PlanEvent>, zone: ZoneId, now: Instant = Instant.now()): String {
        val lines = ArrayList<String>()
        lines += "BEGIN:VCALENDAR"
        lines += "VERSION:2.0"
        lines += "PRODID:-//Gritmark//Training plan//EN"
        lines += "CALSCALE:GREGORIAN"
        lines += "METHOD:PUBLISH"
        lines += "X-WR-CALNAME:${escape(calendarName)}"
        for (e in events) {
            lines += "BEGIN:VEVENT"
            lines += "UID:${e.key}@gritmark"
            lines += "DTSTAMP:${utc.format(now)}"
            lines += "DTSTART:${utc.format(e.start.atZone(zone).toInstant())}"
            lines += "DTEND:${utc.format(e.end.atZone(zone).toInstant())}"
            lines += "SUMMARY:${escape(e.title)}"
            lines += "DESCRIPTION:${escape(e.description)}"
            lines += "URL:${e.uri}"
            lines += "END:VEVENT"
        }
        lines += "END:VCALENDAR"
        return lines.joinToString("") { fold(it) + "\r\n" }
    }

    fun escape(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\n").replace("\n", "\\n")

    /** Lines longer than 75 octets continue on the next line after a space, without splitting a character. */
    fun fold(line: String): String {
        if (line.toByteArray().size <= 75) return line
        val out = StringBuilder()
        var count = 0
        var limit = 75
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val chars = Character.charCount(cp)
            val bytes = String(Character.toChars(cp)).toByteArray().size
            if (count + bytes > limit) { out.append("\r\n "); count = 0; limit = 74 }
            out.appendCodePoint(cp); count += bytes; i += chars
        }
        return out.toString()
    }
}
