package dev.gritmark.core.data

import androidx.room.TypeConverter
import java.time.LocalDate

class Converters {
    @TypeConverter fun localDateToString(d: LocalDate?): String? = d?.toString()
    @TypeConverter fun stringToLocalDate(s: String?): LocalDate? = s?.let(LocalDate::parse)

    @TypeConverter fun stringListToString(l: List<String>?): String? = l?.joinToString("|")
    @TypeConverter fun stringToStringList(s: String?): List<String>? =
        s?.let { if (it.isEmpty()) emptyList() else it.split("|") }
}
