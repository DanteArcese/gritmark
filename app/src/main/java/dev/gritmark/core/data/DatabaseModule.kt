package dev.gritmark.core.data

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): GritmarkDatabase =
        Room.databaseBuilder(context, GritmarkDatabase::class.java, dev.gritmark.core.backup.BackupManager.DB_NAME)
            .addMigrations(*Migrations.ALL)
            .build()

    @Provides fun bodyWeightDao(db: GritmarkDatabase) = db.bodyWeightDao()
    @Provides fun bodyMeasurementDao(db: GritmarkDatabase) = db.bodyMeasurementDao()
}
