package dev.gritmark.core.body

import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton

/** Body weight log. The latest entry also becomes the weight used for energy estimates. */
@Singleton
class BodyRepository @Inject constructor(
    private val dao: BodyWeightDao,
    private val settings: SettingsRepository,
    private val health: HealthConnectManager,
) {
    fun observe() = dao.observeAll()

    suspend fun add(weightKg: Double, at: Long = System.currentTimeMillis()) {
        val id = dao.insert(BodyWeightEntry(timestamp = at, weightKg = weightKg))
        syncLatest()
        health.writeWeight(id, at, weightKg)
    }

    suspend fun delete(e: BodyWeightEntry) {
        dao.delete(e)
        syncLatest()
        health.deleteWeight(e.id)
    }

    private suspend fun syncLatest() { dao.latest()?.let { settings.setBodyWeightKg(it.weightKg) } }
}
