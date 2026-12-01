package dev.gritmark.plan.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface PlanDao {
    @Query("SELECT * FROM training_plans ORDER BY active DESC, startDate DESC") fun observePlans(): Flow<List<TrainingPlan>>
    @Query("SELECT * FROM training_plans WHERE active = 1 LIMIT 1") fun observeActive(): Flow<TrainingPlan?>
    @Query("SELECT * FROM training_plans WHERE id = :id") fun observePlan(id: Long): Flow<TrainingPlan?>
    @Query("SELECT * FROM training_plans WHERE id = :id") suspend fun plan(id: Long): TrainingPlan?
    @Query("SELECT * FROM training_plans") suspend fun plans(): List<TrainingPlan>
    @Insert suspend fun insertPlan(p: TrainingPlan): Long
    @Update suspend fun updatePlan(p: TrainingPlan)
    @Delete suspend fun deletePlan(p: TrainingPlan)
    @Query("UPDATE training_plans SET active = (id = :id)") suspend fun activateOnly(id: Long)
    @Query("UPDATE training_plans SET active = 0 WHERE id = :id") suspend fun deactivate(id: Long)

    @Query("SELECT * FROM plan_sessions WHERE planId = :planId ORDER BY week IS NOT NULL, week, weekday, sortOrder, id")
    fun observeSessions(planId: Long): Flow<List<PlanSession>>
    @Query("SELECT * FROM plan_sessions WHERE planId = :planId ORDER BY week IS NOT NULL, week, weekday, sortOrder, id")
    suspend fun sessions(planId: Long): List<PlanSession>
    @Query("SELECT * FROM plan_sessions WHERE id = :id") suspend fun session(id: Long): PlanSession?
    @Insert suspend fun insertSession(s: PlanSession): Long
    @Insert suspend fun insertSessions(s: List<PlanSession>)
    @Update suspend fun updateSession(s: PlanSession)
    @Delete suspend fun deleteSession(s: PlanSession)

    @Query("SELECT m.* FROM plan_marks m JOIN plan_sessions s ON s.id = m.sessionId WHERE s.planId = :planId AND m.date BETWEEN :from AND :to")
    fun observeMarks(planId: Long, from: LocalDate, to: LocalDate): Flow<List<PlanMark>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertMark(m: PlanMark)
    @Query("DELETE FROM plan_marks WHERE sessionId = :sessionId AND date = :date") suspend fun clearMark(sessionId: Long, date: LocalDate)
}
