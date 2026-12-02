package dev.gritmark.workout.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ExerciseDao {
    @Query("SELECT * FROM exercises WHERE archived = 0 ORDER BY name COLLATE NOCASE")
    fun observeActive(): Flow<List<Exercise>>

    @Query("SELECT * FROM exercises WHERE id = :id")
    fun observe(id: Long): Flow<Exercise?>

    @Query("SELECT * FROM exercises WHERE id = :id")
    suspend fun get(id: Long): Exercise?

    @Query("SELECT COUNT(*) FROM exercises")
    suspend fun count(): Int

    @Insert suspend fun insert(e: Exercise): Long
    @Insert suspend fun insertAll(e: List<Exercise>)
    @Query("SELECT name FROM exercises") suspend fun names(): List<String>
    @Update suspend fun update(e: Exercise)
}

@Dao
interface RoutineDao {
    @Query("SELECT * FROM routines ORDER BY sortOrder, id")
    fun observeAll(): Flow<List<Routine>>

    @Query("SELECT * FROM routines WHERE id = :id")
    fun observe(id: Long): Flow<Routine?>

    @Query("SELECT * FROM routines WHERE id = :id")
    suspend fun get(id: Long): Routine?

    @Transaction
    @Query("SELECT * FROM routine_exercises WHERE routineId = :routineId ORDER BY sortOrder")
    fun observeItems(routineId: Long): Flow<List<RoutineExerciseWithExercise>>

    @Query("SELECT * FROM routine_exercises WHERE routineId = :routineId ORDER BY sortOrder")
    suspend fun items(routineId: Long): List<RoutineExercise>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM routines")
    suspend fun nextSortOrder(): Int

    @Insert suspend fun insert(r: Routine): Long
    @Update suspend fun update(r: Routine)
    @Delete suspend fun delete(r: Routine)
    @Insert suspend fun insertItem(i: RoutineExercise): Long
    @Query("SELECT * FROM routine_exercises WHERE id = :id") suspend fun item(id: Long): RoutineExercise?
    @Transaction @Query("SELECT * FROM routine_exercises WHERE id = :id") fun observeItem(id: Long): Flow<RoutineExerciseWithExercise?>
    @Transaction @Query("SELECT * FROM routine_exercises WHERE routineId = :routineId ORDER BY sortOrder") suspend fun itemsFull(routineId: Long): List<RoutineExerciseWithExercise>
    @Query("SELECT * FROM routine_set_targets WHERE routineExerciseId = :itemId ORDER BY setIndex") suspend fun setTargets(itemId: Long): List<RoutineSetTarget>
    @Query("DELETE FROM routine_set_targets WHERE routineExerciseId = :itemId") suspend fun clearSetTargets(itemId: Long)
    @Insert suspend fun insertSetTargets(t: List<RoutineSetTarget>)
    @Update suspend fun updateItems(i: List<RoutineExercise>)
    @Delete suspend fun deleteItem(i: RoutineExercise)
}

@Dao
interface WorkoutDao {
    @Query("SELECT * FROM workouts WHERE endedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    fun observeActive(): Flow<Workout?>

    @Query("SELECT * FROM workouts WHERE endedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun active(): Workout?

    @Query("SELECT * FROM workouts WHERE id = :id")
    suspend fun get(id: Long): Workout?

    @Transaction
    @Query("SELECT * FROM workouts WHERE id = :id")
    fun observeFull(id: Long): Flow<WorkoutFull?>

    @Transaction
    @Query("SELECT * FROM workouts WHERE id = :id")
    suspend fun full(id: Long): WorkoutFull?

    @Query(
        """
        SELECT w.id, w.routineId, w.name, w.startedAt, w.endedAt,
          (SELECT COUNT(*) FROM workout_exercises we WHERE we.workoutId = w.id) AS exerciseCount,
          (SELECT COUNT(*) FROM workout_sets s JOIN workout_exercises we ON s.workoutExerciseId = we.id
             WHERE we.workoutId = w.id AND s.completedAt IS NOT NULL) AS setCount,
          (SELECT COALESCE(SUM(s.weightKg * s.reps), 0) FROM workout_sets s JOIN workout_exercises we ON s.workoutExerciseId = we.id
             WHERE we.workoutId = w.id AND s.completedAt IS NOT NULL AND s.isWarmup = 0) AS volumeKg
        FROM workouts w WHERE w.endedAt IS NOT NULL AND w.startedAt BETWEEN :from AND :to
        ORDER BY w.startedAt DESC
        """
    )
    fun observeSummaries(from: Long = 0, to: Long = Long.MAX_VALUE): Flow<List<WorkoutSummary>>

    @Query(
        """
        SELECT w.id AS workoutId, w.startedAt AS workoutStartedAt, s.weightKg, s.reps, s.isWarmup, s.setIndex
        FROM workout_sets s
        JOIN workout_exercises we ON s.workoutExerciseId = we.id
        JOIN workouts w ON we.workoutId = w.id
        WHERE we.exerciseId = :exerciseId AND w.endedAt IS NOT NULL AND s.completedAt IS NOT NULL
        ORDER BY w.startedAt, s.setIndex
        """
    )
    fun observeExerciseHistory(exerciseId: Long): Flow<List<ExerciseSetRow>>

    /** Sets from the most recent finished workout that contained this exercise. */
    @Query(
        """
        SELECT s.* FROM workout_sets s
        WHERE s.workoutExerciseId = (
            SELECT we.id FROM workout_exercises we JOIN workouts w ON we.workoutId = w.id
            WHERE we.exerciseId = :exerciseId AND w.endedAt IS NOT NULL
              AND EXISTS (SELECT 1 FROM workout_sets x WHERE x.workoutExerciseId = we.id AND x.completedAt IS NOT NULL)
            ORDER BY w.startedAt DESC LIMIT 1)
          AND s.completedAt IS NOT NULL
        ORDER BY s.setIndex
        """
    )
    suspend fun lastSets(exerciseId: Long): List<WorkoutSet>

    /** Like [lastSets], but only from workouts that started before [before] (editing an old workout). */
    @Query(
        """
        SELECT s.* FROM workout_sets s
        WHERE s.workoutExerciseId = (
            SELECT we.id FROM workout_exercises we JOIN workouts w ON we.workoutId = w.id
            WHERE we.exerciseId = :exerciseId AND w.endedAt IS NOT NULL AND w.startedAt < :before
              AND EXISTS (SELECT 1 FROM workout_sets x WHERE x.workoutExerciseId = we.id AND x.completedAt IS NOT NULL)
            ORDER BY w.startedAt DESC LIMIT 1)
          AND s.completedAt IS NOT NULL
        ORDER BY s.setIndex
        """
    )
    suspend fun lastSetsBefore(exerciseId: Long, before: Long): List<WorkoutSet>

    @Insert suspend fun insert(w: Workout): Long
    @Query("SELECT startedAt FROM workouts") suspend fun startTimes(): List<Long>
    @Update suspend fun update(w: Workout)
    @Delete suspend fun delete(w: Workout)

    @Insert suspend fun insertExercise(e: WorkoutExercise): Long
    @Update suspend fun updateExercise(e: WorkoutExercise)
    @Delete suspend fun deleteExercise(e: WorkoutExercise)
    @Query("SELECT * FROM workout_exercises WHERE id = :id") suspend fun workoutExercise(id: Long): WorkoutExercise?
    @Query("UPDATE workout_exercises SET sortOrder = sortOrder + 1 WHERE workoutId = :workoutId AND sortOrder > :after")
    suspend fun shiftExercisesAfter(workoutId: Long, after: Int)
    @Query("UPDATE workout_sets SET workoutExerciseId = :to WHERE id IN (:ids)") suspend fun moveSets(ids: List<Long>, to: Long)
    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM workout_exercises WHERE workoutId = :workoutId")
    suspend fun nextExerciseOrder(workoutId: Long): Int

    @Insert suspend fun insertSet(s: WorkoutSet): Long
    @Insert suspend fun insertSets(s: List<WorkoutSet>)
    @Update suspend fun updateSet(s: WorkoutSet)

    // Field-level updates: the live workout screen edits one field at a time and must never
    // overwrite another field with a stale copy of the row.
    @Query("UPDATE workout_sets SET weightKg = :kg WHERE id = :id") suspend fun setWeight(id: Long, kg: Double)
    @Query("UPDATE workout_sets SET reps = :reps WHERE id = :id") suspend fun setReps(id: Long, reps: Int)
    @Query("UPDATE workout_sets SET rpe = :rpe WHERE id = :id") suspend fun setRpe(id: Long, rpe: Double?)
    @Query("UPDATE workout_sets SET isWarmup = :warm WHERE id = :id") suspend fun setWarmup(id: Long, warm: Boolean)
    @Query("UPDATE workout_sets SET completedAt = :at WHERE id = :id") suspend fun setCompleted(id: Long, at: Long?)
    @Query("UPDATE workout_sets SET weightKg = :kg, reps = :reps WHERE id = :id") suspend fun setWeightReps(id: Long, kg: Double, reps: Int)
    @Query("UPDATE workout_exercises SET notes = :notes WHERE id = :id") suspend fun setExerciseNotes(id: Long, notes: String)
    @Query("UPDATE workout_exercises SET restSeconds = :rest WHERE id = :id") suspend fun setExerciseRest(id: Long, rest: Int)
    @Query("UPDATE workout_exercises SET suggestion = :text, deloadSuggested = :deload WHERE id = :id") suspend fun setSuggestion(id: Long, text: String, deload: Boolean)
    @Query("UPDATE workouts SET notes = :notes WHERE id = :id") suspend fun setWorkoutNotes(id: Long, notes: String)
    @Query("UPDATE workouts SET name = :name WHERE id = :id") suspend fun setWorkoutName(id: Long, name: String)
    @Delete suspend fun deleteSet(s: WorkoutSet)
    @Query("SELECT * FROM workout_sets WHERE workoutExerciseId = :weId ORDER BY setIndex")
    suspend fun sets(weId: Long): List<WorkoutSet>

    @Query("DELETE FROM workout_sets WHERE workoutExerciseId IN (SELECT id FROM workout_exercises WHERE workoutId = :workoutId) AND completedAt IS NULL")
    suspend fun deleteIncompleteSets(workoutId: Long)

    @Query("DELETE FROM workout_exercises WHERE workoutId = :workoutId AND id NOT IN (SELECT workoutExerciseId FROM workout_sets)")
    suspend fun deleteEmptyExercises(workoutId: Long)
}
