package dev.gritmark.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.gritmark.core.units.UnitSystem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class UserSettings(
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val bodyWeightKg: Double = 75.0,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Workouts (strength sessions + runs/rides/walks/hikes) per Monday-based week. 0 = off. */
    val weeklySessionGoal: Int = 3,
    /** Run/ride/walk/hike distance per week, meters. 0 = off. */
    val weeklyDistanceGoalM: Double = 0.0,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext context: Context) {
    private val store = context.dataStore

    private object Keys {
        val UNITS = stringPreferencesKey("unit_system")
        val BODY_WEIGHT = doublePreferencesKey("body_weight_kg")
        val THEME = stringPreferencesKey("theme_mode")
        val SESSION_GOAL = intPreferencesKey("weekly_session_goal")
        val DISTANCE_GOAL = doublePreferencesKey("weekly_distance_goal_m")
    }

    val settings: Flow<UserSettings> = store.data.map { p ->
        UserSettings(
            unitSystem = p[Keys.UNITS].toEnum(UnitSystem.METRIC),
            bodyWeightKg = p[Keys.BODY_WEIGHT] ?: 75.0,
            themeMode = p[Keys.THEME].toEnum(ThemeMode.SYSTEM),
            weeklySessionGoal = p[Keys.SESSION_GOAL] ?: 3,
            weeklyDistanceGoalM = p[Keys.DISTANCE_GOAL] ?: 0.0,
        )
    }

    suspend fun setUnitSystem(v: UnitSystem) = store.edit { it[Keys.UNITS] = v.name }
    suspend fun setBodyWeightKg(v: Double) = store.edit { it[Keys.BODY_WEIGHT] = v }
    suspend fun setThemeMode(v: ThemeMode) = store.edit { it[Keys.THEME] = v.name }
    suspend fun setWeeklySessionGoal(v: Int) = store.edit { it[Keys.SESSION_GOAL] = v }
    suspend fun setWeeklyDistanceGoalM(v: Double) = store.edit { it[Keys.DISTANCE_GOAL] = v }
}

inline fun <reified E : Enum<E>> String?.toEnum(default: E): E =
    this?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: default
