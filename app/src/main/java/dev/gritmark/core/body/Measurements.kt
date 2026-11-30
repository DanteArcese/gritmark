package dev.gritmark.core.body

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import kotlin.math.log10

/**
 * Body measurements on a date (v10). Lengths in meters, body fat in percent; every field is
 * optional. [healthConnectId] is set for body-fat readings imported from Health Connect.
 */
@Entity(tableName = "body_measurements", indices = [Index("timestamp"), Index(value = ["healthConnectId"], unique = true)])
data class BodyMeasurement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val waistM: Double? = null,
    val neckM: Double? = null,
    val hipsM: Double? = null,
    val chestM: Double? = null,
    val armM: Double? = null,
    val thighM: Double? = null,
    val bodyFatPct: Double? = null,
    val note: String = "",
    val healthConnectId: String? = null,
)

/** The measurable fields, for forms and charts. */
enum class Measure(val title: String, val isLength: Boolean, val get: (BodyMeasurement) -> Double?) {
    WAIST("Waist", true, { it.waistM }),
    NECK("Neck", true, { it.neckM }),
    HIPS("Hips", true, { it.hipsM }),
    CHEST("Chest", true, { it.chestM }),
    ARM("Arm", true, { it.armM }),
    THIGH("Thigh", true, { it.thighM }),
    BODY_FAT("Body fat", false, { it.bodyFatPct });

    fun set(m: BodyMeasurement, v: Double?) = when (this) {
        WAIST -> m.copy(waistM = v); NECK -> m.copy(neckM = v); HIPS -> m.copy(hipsM = v); CHEST -> m.copy(chestM = v)
        ARM -> m.copy(armM = v); THIGH -> m.copy(thighM = v); BODY_FAT -> m.copy(bodyFatPct = v)
    }
}

@Dao
interface BodyMeasurementDao {
    @Query("SELECT * FROM body_measurements ORDER BY timestamp DESC") fun observeAll(): Flow<List<BodyMeasurement>>
    @Query("SELECT * FROM body_measurements WHERE id = :id") suspend fun get(id: Long): BodyMeasurement?
    @Query("SELECT healthConnectId FROM body_measurements WHERE healthConnectId IS NOT NULL") suspend fun healthConnectIds(): List<String>
    @Insert suspend fun insert(m: BodyMeasurement): Long
    @Update suspend fun update(m: BodyMeasurement)
    @Delete suspend fun delete(m: BodyMeasurement)
}

/**
 * U.S. Navy circumference method (Hodgdon & Beckett), with lengths in centimeters:
 * - men:   %BF = 495 / (1.0324 − 0.19077·log10(waist − neck) + 0.15456·log10(height)) − 450
 * - women: %BF = 495 / (1.29579 − 0.35004·log10(waist + hips − neck) + 0.22100·log10(height)) − 450
 * Measure the waist at the navel for men and at the narrowest point for women, the neck below the
 * larynx, the hips at the widest point. Typical error is a few percentage points.
 */
object NavyBodyFat {
    fun estimate(sex: String, heightM: Double?, waistM: Double?, neckM: Double?, hipsM: Double?): Double? {
        val h = heightM?.takeIf { it > 1.0 }?.times(100) ?: return null
        val w = waistM?.times(100) ?: return null
        val n = neckM?.times(100) ?: return null
        val pct = when (sex) {
            "M" -> (w - n).takeIf { it > 0 }?.let { 495 / (1.0324 - 0.19077 * log10(it) + 0.15456 * log10(h)) - 450 }
            "F" -> {
                val hp = hipsM?.times(100) ?: return null
                (w + hp - n).takeIf { it > 0 }?.let { 495 / (1.29579 - 0.35004 * log10(it) + 0.22100 * log10(h)) - 450 }
            }
            else -> null
        }
        return pct?.takeIf { it in 2.0..70.0 }
    }
}

/** "Weight flat, waist down": compares the weight trend with waist over the same window. */
object Recomp {
    data class Change(val weightKg: Double?, val waistM: Double?, val days: Int) {
        fun verdict(): String? {
            val w = weightKg ?: return null
            val c = waistM ?: return null
            val wFlat = kotlin.math.abs(w) < 0.5
            val cDown = c <= -0.005
            val cUp = c >= 0.005
            return when {
                cDown && (wFlat || w > 0) -> "Waist down while weight holds: recomposition on track"
                cDown && w < 0 -> "Losing weight and waist"
                cUp && w > 0 -> "Weight and waist both up"
                !cDown && !cUp && wFlat -> "Weight and waist steady"
                else -> null
            }
        }
    }

    /**
     * Change over the last [days] days: weight from its smoothed trend ([weightTrend], by day),
     * waist from the first and last measurements in the window (at least two needed).
     */
    fun change(weightTrend: List<Pair<java.time.LocalDate, Double>>, waist: List<Pair<java.time.LocalDate, Double>>, today: java.time.LocalDate, days: Int = 28): Change {
        val from = today.minusDays(days.toLong())
        val wt = weightTrend.filter { !it.first.isBefore(from) }.sortedBy { it.first }
        val ws = waist.filter { !it.first.isBefore(from) }.sortedBy { it.first }
        return Change(
            if (wt.size >= 2) wt.last().second - wt.first().second else null,
            if (ws.size >= 2) ws.last().second - ws.first().second else null,
            days,
        )
    }
}
