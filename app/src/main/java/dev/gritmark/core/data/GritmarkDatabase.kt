package dev.gritmark.core.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import dev.gritmark.core.body.BodyWeightDao
import dev.gritmark.core.body.BodyWeightEntry

/**
 * Single app database. Bump [version] and add a Migration (or an AutoMigration) for every
 * schema change; schemas are exported to app/schemas and checked in.
 */
@Database(
    entities = [
        BodyWeightEntry::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class GritmarkDatabase : RoomDatabase() {
    abstract fun bodyWeightDao(): BodyWeightDao
}
