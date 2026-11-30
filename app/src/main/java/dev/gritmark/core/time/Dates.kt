package dev.gritmark.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

object Dates {
    // Getters, not vals: the user can change locale while the app runs.
    private val dayFmt get() = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())
    private val dayYearFmt get() = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    private val timeFmt get() = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    private val shortFmt get() = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

    fun zone(): ZoneId = ZoneId.systemDefault()
    fun toDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone()).toLocalDate()
    fun startOfDay(d: LocalDate): Long = d.atStartOfDay(zone()).toInstant().toEpochMilli()
    fun endOfDay(d: LocalDate): Long = startOfDay(d.plusDays(1)) - 1

    fun day(millis: Long): String = dayFmt.format(Instant.ofEpochMilli(millis).atZone(zone()))
    fun dayYear(millis: Long): String = dayYearFmt.format(Instant.ofEpochMilli(millis).atZone(zone()))
    fun time(millis: Long): String = timeFmt.format(Instant.ofEpochMilli(millis).atZone(zone()))
    fun short(millis: Long): String = shortFmt.format(Instant.ofEpochMilli(millis).atZone(zone()))
    fun dayTitle(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (d) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        today.plusDays(1) -> "Tomorrow"
        else -> dayFmt.format(d)
    }
}
