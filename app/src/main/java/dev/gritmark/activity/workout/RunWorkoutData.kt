package dev.gritmark.activity.workout

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** A saved structured run (v9). [steps] is a [RunWorkoutDef] in RunWorkoutTransfer.storage JSON. */
@Entity(tableName = "run_workouts")
data class RunWorkout(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val steps: String,
    val createdAt: Long,
) {
    fun def(): RunWorkoutDef? = RunWorkoutCodec.decode(steps)
}

@Dao
interface RunWorkoutDao {
    @Query("SELECT * FROM run_workouts ORDER BY name COLLATE NOCASE") fun observeAll(): Flow<List<RunWorkout>>
    @Query("SELECT * FROM run_workouts ORDER BY name COLLATE NOCASE") suspend fun all(): List<RunWorkout>
    @Query("SELECT * FROM run_workouts WHERE id = :id") suspend fun get(id: Long): RunWorkout?
    @Insert suspend fun insert(w: RunWorkout): Long
    @Update suspend fun update(w: RunWorkout)
    @Query("DELETE FROM run_workouts WHERE id = :id") suspend fun delete(id: Long)
}

object RunWorkoutCodec {
    fun encode(d: RunWorkoutDef) = RunWorkoutTransfer.storage.encodeToString(RunWorkoutDef.serializer(), d)
    fun decode(s: String): RunWorkoutDef? = runCatching { RunWorkoutTransfer.storage.decodeFromString(RunWorkoutDef.serializer(), s) }.getOrNull()
    fun skips(s: String?): List<Double> = s?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() }.orEmpty()
}
