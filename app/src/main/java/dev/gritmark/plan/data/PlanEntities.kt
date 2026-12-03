package dev.gritmark.plan.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import dev.gritmark.workout.data.Routine
import java.time.LocalDate

enum class SessionKind(val title: String) { LIFT("Lift"), RUN("Run"), OTHER("Other") }

enum class MarkStatus { DONE, SKIPPED }

/** A dated, multi-week program. At most one plan is [active]. */
@Entity(tableName = "training_plans")
data class TrainingPlan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Day 1 of week 1. */
    val startDate: LocalDate,
    val weeks: Int,
    val active: Boolean = false,
    val notes: String = "",
)

/**
 * One planned session. [week] null = every week; a number = only that week, replacing that
 * weekday's every-week sessions of the same [kind] (e.g. week 7 Tuesday time trial).
 */
@Entity(
    tableName = "plan_sessions",
    foreignKeys = [
        ForeignKey(TrainingPlan::class, ["id"], ["planId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Routine::class, ["id"], ["routineId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("planId"), Index("routineId")],
)
data class PlanSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val planId: Long,
    val week: Int? = null,
    /** 1 = Monday … 7 = Sunday (java.time.DayOfWeek values). */
    val weekday: Int,
    val kind: SessionKind,
    val routineId: Long? = null,
    /** Structured run workout (issue #3); not linked yet. */
    val runWorkoutId: Long? = null,
    val title: String = "",
    val description: String = "",
    val sortOrder: Int = 0,
    /** A run's planned length without a structured workout (#35): moving time or distance. */
    val targetSeconds: Double? = null,
    val targetMeters: Double? = null,
)

/** A manual "done" or "skipped" for one session on one date. */
@Entity(
    tableName = "plan_marks",
    primaryKeys = ["sessionId", "date"],
    foreignKeys = [ForeignKey(PlanSession::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)],
)
data class PlanMark(val sessionId: Long, val date: LocalDate, val status: MarkStatus)
