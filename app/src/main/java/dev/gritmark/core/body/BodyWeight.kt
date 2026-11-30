package dev.gritmark.core.body

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "body_weight", indices = [Index("timestamp")])
data class BodyWeightEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val weightKg: Double,
    val note: String? = null,
)

@Dao
interface BodyWeightDao {
    @Query("SELECT * FROM body_weight ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<BodyWeightEntry>>

    @Query("SELECT * FROM body_weight ORDER BY timestamp DESC LIMIT 1")
    suspend fun latest(): BodyWeightEntry?

    @Insert
    suspend fun insert(entry: BodyWeightEntry): Long

    @Delete
    suspend fun delete(entry: BodyWeightEntry)
}
