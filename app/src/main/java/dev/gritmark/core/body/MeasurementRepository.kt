package dev.gritmark.core.body

import dev.gritmark.core.health.HealthConnectManager
import javax.inject.Inject
import javax.inject.Singleton

/** Body measurements; body-fat readings sync with Health Connect when that permission is granted. */
@Singleton
class MeasurementRepository @Inject constructor(
    private val dao: BodyMeasurementDao,
    private val health: HealthConnectManager,
) {
    fun observe() = dao.observeAll()
    suspend fun get(id: Long) = dao.get(id)

    suspend fun save(m: BodyMeasurement): Long {
        val id = if (m.id > 0) { dao.update(m); m.id } else dao.insert(m)
        if (m.healthConnectId == null) {
            if (m.bodyFatPct != null) health.writeBodyFat(id, m.timestamp, m.bodyFatPct) else health.deleteBodyFat(id)
        }
        return id
    }

    suspend fun delete(m: BodyMeasurement) {
        dao.delete(m)
        if (m.healthConnectId == null) health.deleteBodyFat(m.id)
    }

    /** Body-fat readings other apps wrote to Health Connect. Returns how many are new. */
    suspend fun importBodyFat(days: Long = 90): Int {
        val known = dao.healthConnectIds().toSet()
        val fresh = health.readBodyFat(days).filter { it.healthConnectId !in known }
        fresh.forEach { dao.insert(it) }
        return fresh.size
    }
}
